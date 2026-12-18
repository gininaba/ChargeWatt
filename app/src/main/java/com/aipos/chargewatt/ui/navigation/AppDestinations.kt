package com.aipos.chargewatt.ui.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.aipos.chargewatt.R
import kotlinx.serialization.Serializable

@Serializable
data object MeterRoute

@Serializable
data object DrainRoute

@Serializable
data object HistoryRoute

@Serializable
data class SessionDetailRoute(val sessionId: Long)

@Serializable
data class SessionComparisonRoute(
    val sessionAId: Long,
    val sessionBId: Long,
)

@Serializable
data object HealthRoute

@Serializable
data object SettingsRoute

enum class TopLevelDestination(
    val route: Any,
    @param:StringRes val labelRes: Int,
    @param:DrawableRes val outlinedIconRes: Int,
    @param:DrawableRes val filledIconRes: Int,
) {
    METER(
        route = MeterRoute,
        labelRes = R.string.nav_meter,
        outlinedIconRes = R.drawable.ic_speed_outlined,
        filledIconRes = R.drawable.ic_speed_filled,
    ),
    DRAIN(
        route = DrainRoute,
        labelRes = R.string.nav_drain,
        outlinedIconRes = R.drawable.ic_drain_outlined,
        filledIconRes = R.drawable.ic_drain_filled,
    ),
    HISTORY(
        route = HistoryRoute,
        labelRes = R.string.nav_history,
        outlinedIconRes = R.drawable.ic_history_outlined,
        filledIconRes = R.drawable.ic_history_filled,
    ),
    HEALTH(
        route = HealthRoute,
        labelRes = R.string.nav_health,
        outlinedIconRes = R.drawable.ic_battery_saver_outlined,
        filledIconRes = R.drawable.ic_battery_saver_filled,
    ),
    SETTINGS(
        route = SettingsRoute,
        labelRes = R.string.nav_settings,
        outlinedIconRes = R.drawable.ic_settings_outlined,
        filledIconRes = R.drawable.ic_settings_filled,
    ),
}

