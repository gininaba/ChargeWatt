package com.aipos.chargewatt.data.preferences

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.aipos.chargewatt.domain.model.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lightweight synchronous mirror of launch-critical appearance preferences so
 * MainActivity can decide whether to skip the splash pre-draw hold and render
 * Frame 1 with the saved theme without blocking on asynchronous DataStore I/O.
 */
@Singleton
class StartupPrefs @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val skipSplashAnimation: Boolean
        get() = prefs.getBoolean(KEY_SKIP_SPLASH_ANIMATION, false)

    val themeMode: ThemeMode
        get() = prefs.getString(KEY_THEME_MODE, null)
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.SYSTEM

    val useDynamicColor: Boolean
        get() = prefs.getBoolean(KEY_USE_DYNAMIC_COLOR, true)

    fun setSkipSplashAnimation(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_SKIP_SPLASH_ANIMATION, enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit { putString(KEY_THEME_MODE, mode.name) }
    }

    fun setUseDynamicColor(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_USE_DYNAMIC_COLOR, enabled) }
    }

    fun syncFromDataStore(
        themeMode: ThemeMode,
        useDynamicColor: Boolean,
        skipSplashAnimation: Boolean,
    ) {
        if (prefs.contains(KEY_THEME_MODE) &&
            this.themeMode == themeMode &&
            this.useDynamicColor == useDynamicColor &&
            this.skipSplashAnimation == skipSplashAnimation
        ) {
            return
        }
        prefs.edit {
            putString(KEY_THEME_MODE, themeMode.name)
            putBoolean(KEY_USE_DYNAMIC_COLOR, useDynamicColor)
            putBoolean(KEY_SKIP_SPLASH_ANIMATION, skipSplashAnimation)
        }
    }

    companion object {
        private const val PREFS_NAME = "chargewatt_startup_prefs"
        private const val KEY_SKIP_SPLASH_ANIMATION = "skip_splash_animation"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_USE_DYNAMIC_COLOR = "use_dynamic_color"
    }
}
