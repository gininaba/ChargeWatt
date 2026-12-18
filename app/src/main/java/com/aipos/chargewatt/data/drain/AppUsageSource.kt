package com.aipos.chargewatt.data.drain

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import com.aipos.chargewatt.domain.model.AppDrainEntry
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

interface AppUsageSource {
    fun hasUsageAccess(): Boolean
    suspend fun queryTopApps(windowHours: Int): List<AppDrainEntry>
    fun trimBackgroundProcesses(packageName: String)
}

@Singleton
class AndroidAppUsageSource @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : AppUsageSource {

    @Suppress("DEPRECATION")
    override fun hasUsageAccess(): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    override suspend fun queryTopApps(windowHours: Int): List<AppDrainEntry> = withContext(Dispatchers.IO) {
        if (!hasUsageAccess()) return@withContext emptyList()
        val usageStatsManager = context.getSystemService(UsageStatsManager::class.java)
            ?: return@withContext emptyList()
        val powerManager = context.getSystemService(PowerManager::class.java)
        val pm = context.packageManager

        val launchableLabels = resolveLaunchableApps(pm)
        if (launchableLabels.isEmpty()) return@withContext emptyList()

        val nowMs = System.currentTimeMillis()
        val startMs = (nowMs - windowHours.coerceIn(1, 48) * 3_600_000L).coerceAtLeast(0L)

        val intervalsByPkg = LinkedHashMap<String, MutableList<Pair<Long, Long>>>()
        val lastUsedMap = LinkedHashMap<String, Long>()
        val activeStartByActivity = HashMap<Pair<String, String>, Long>()

        val events = runCatching { usageStatsManager.queryEvents(startMs, nowMs) }.getOrNull()
        if (events != null) {
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: continue
                if (pkg == context.packageName || pkg !in launchableLabels) continue
                val ts = event.timeStamp
                val activityKey = pkg to event.className.orEmpty()
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        activeStartByActivity.putIfAbsent(activityKey, ts)
                        val prevLast = lastUsedMap[pkg] ?: 0L
                        if (ts > prevLast) lastUsedMap[pkg] = ts
                    }
                    UsageEvents.Event.ACTIVITY_PAUSED,
                    UsageEvents.Event.ACTIVITY_STOPPED -> {
                        val startedAt = activeStartByActivity.remove(activityKey)
                        if (startedAt != null && ts > startedAt) {
                            intervalsByPkg.getOrPut(pkg) { mutableListOf() } += (startedAt to ts)
                        }
                        val prevLast = lastUsedMap[pkg] ?: 0L
                        if (ts > prevLast) lastUsedMap[pkg] = ts
                    }
                }
            }
            for ((activityKey, startedAt) in activeStartByActivity) {
                if (nowMs > startedAt) {
                    intervalsByPkg.getOrPut(activityKey.first) { mutableListOf() } += (startedAt to nowMs)
                }
            }
        }

        val foregroundTotals = LinkedHashMap<String, Long>()
        for ((pkg, intervals) in intervalsByPkg) {
            val mergedMs = mergeIntervalsDurationMs(intervals)
            if (mergedMs > 0L) {
                foregroundTotals[pkg] = mergedMs
            }
        }

        // Fallback to aggregated usage stats if UsageEvents returned empty on a device
        if (foregroundTotals.isEmpty()) {
            val aggregated = runCatching {
                usageStatsManager.queryAndAggregateUsageStats(startMs, nowMs)
            }.getOrDefault(emptyMap())
            for ((pkg, stats) in aggregated) {
                if (pkg == context.packageName || pkg !in launchableLabels) continue
                val fgMs = stats.totalTimeInForeground
                if (fgMs > 0L) {
                    foregroundTotals[pkg] = fgMs
                    lastUsedMap[pkg] = stats.lastTimeUsed
                }
            }
        }

        val totalActiveMs = foregroundTotals.values.sum().coerceAtLeast(1L)
        foregroundTotals.entries
            .asSequence()
            .filter { it.value >= 1_000L }
            .sortedByDescending { it.value }
            .take(MAX_APPS)
            .map { (pkg, fgMs) ->
                val unrestricted = runCatching {
                    powerManager?.isIgnoringBatteryOptimizations(pkg) == true
                }.getOrDefault(false)
                val forceStopped = runCatching {
                    val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0L))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getApplicationInfo(pkg, 0)
                    }
                    (appInfo.flags and ApplicationInfo.FLAG_STOPPED) != 0
                }.getOrDefault(false)
                AppDrainEntry(
                    packageName = pkg,
                    appLabel = launchableLabels[pkg] ?: pkg,
                    foregroundTimeMs = fgMs,
                    shareOfActivePct = ((fgMs * 100.0) / totalActiveMs).coerceIn(0.0, 100.0),
                    lastTimeUsedEpochMs = lastUsedMap[pkg] ?: 0L,
                    isUnrestrictedBackground = unrestricted,
                    isForceStopped = forceStopped,
                )
            }
            .toList()
    }

    override fun trimBackgroundProcesses(packageName: String) {
        if (packageName.isBlank() || packageName == context.packageName) return
        val activityManager = context.getSystemService(ActivityManager::class.java) ?: return
        runCatching { activityManager.killBackgroundProcesses(packageName) }
    }

    private fun resolveLaunchableApps(pm: PackageManager): Map<String, String> {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }
        val map = LinkedHashMap<String, String>(resolved.size)
        for (info in resolved) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == context.packageName || pkg in map) continue
            val label = runCatching { info.loadLabel(pm).toString() }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: pkg
            map[pkg] = label
        }
        return map
    }

    companion object {
        private const val MAX_APPS = 25

        /**
         * Merges overlapping or adjacent [start, end] activity intervals for a package so
         * multi-activity transitions never double-count or drop foreground time.
         */
        internal fun mergeIntervalsDurationMs(intervals: List<Pair<Long, Long>>): Long {
            val valid = intervals.filter { it.second > it.first }.sortedBy { it.first }
            if (valid.isEmpty()) return 0L
            var total = 0L
            var curStart = valid[0].first
            var curEnd = valid[0].second
            for (i in 1 until valid.size) {
                val (s, e) = valid[i]
                if (s <= curEnd) {
                    if (e > curEnd) curEnd = e
                } else {
                    total += curEnd - curStart
                    curStart = s
                    curEnd = e
                }
            }
            total += curEnd - curStart
            return total
        }
    }
}
