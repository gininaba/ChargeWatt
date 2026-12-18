package com.aipos.chargewatt

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.core.animation.doOnEnd
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.data.preferences.StartupPrefs
import com.aipos.chargewatt.domain.model.ThemeMode
import com.aipos.chargewatt.service.ChargingSessionService
import com.aipos.chargewatt.ui.ChargeWattApp
import com.aipos.chargewatt.ui.components.WhatsNewCatalog
import com.aipos.chargewatt.ui.theme.ChargeWattTheme
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class AppThemeState(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useDynamicColor: Boolean = true,
    val skipSplashAnimation: Boolean = false,
    val isReady: Boolean = false,
    val shouldShowWhatsNew: Boolean = false,
)

@HiltViewModel
class MainViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    startupPrefs: StartupPrefs,
) : ViewModel() {
    val themeState: StateFlow<AppThemeState> = preferencesRepository.preferences
        .map { prefs ->
            AppThemeState(
                themeMode = prefs.themeMode,
                useDynamicColor = prefs.useDynamicColor,
                skipSplashAnimation = prefs.skipSplashAnimation,
                isReady = true,
                shouldShowWhatsNew = prefs.lastSeenWhatsNewId < WhatsNewCatalog.CURRENT_RELEASE_ID,
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = AppThemeState(
                themeMode = startupPrefs.themeMode,
                useDynamicColor = startupPrefs.useDynamicColor,
                skipSplashAnimation = startupPrefs.skipSplashAnimation,
            ),
        )

    fun dismissWhatsNew() {
        viewModelScope.launch {
            preferencesRepository.setLastSeenWhatsNewId(WhatsNewCatalog.CURRENT_RELEASE_ID)
        }
    }
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var startupPrefs: StartupPrefs

    private val mainViewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            setTheme(R.style.Theme_ChargeWatt)
        }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        configureSplashScreen()
        handleLaunchIntent(intent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        setContent {
            val themeState by mainViewModel.themeState.collectAsStateWithLifecycle()
            val darkTheme = when (themeState.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        lightScrim = Color.TRANSPARENT,
                        darkScrim = Color.TRANSPARENT,
                    ) { darkTheme },
                    navigationBarStyle = SystemBarStyle.auto(
                        lightScrim = Color.TRANSPARENT,
                        darkScrim = Color.TRANSPARENT,
                    ) { darkTheme },
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                }
                onDispose {}
            }

            ChargeWattTheme(
                darkTheme = darkTheme,
                dynamicColor = themeState.useDynamicColor,
            ) {
                ChargeWattApp(
                    showWhatsNew = themeState.isReady && themeState.shouldShowWhatsNew,
                    onDismissWhatsNew = mainViewModel::dismissWhatsNew,
                )
            }
        }
    }

    private fun configureSplashScreen() {
        val skipSplash = startupPrefs.skipSplashAnimation
        if (!skipSplash) {
            val contentView: View = findViewById(android.R.id.content)
            val deadlineMs = SystemClock.elapsedRealtime() + SPLASH_MAX_WAIT_MS
            contentView.viewTreeObserver.addOnPreDrawListener(
                object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        val ready = mainViewModel.themeState.value.isReady ||
                            SystemClock.elapsedRealtime() >= deadlineMs
                        if (ready) {
                            contentView.viewTreeObserver.removeOnPreDrawListener(this)
                        }
                        return ready
                    }
                }
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splashScreenView ->
                if (skipSplash ||
                    mainViewModel.themeState.value.skipSplashAnimation ||
                    !ValueAnimator.areAnimatorsEnabled()
                ) {
                    splashScreenView.remove()
                    return@setOnExitAnimationListener
                }
                val fadeOut = ObjectAnimator.ofFloat(splashScreenView, View.ALPHA, 1f, 0f).apply {
                    duration = SPLASH_EXIT_DURATION_MS
                    interpolator = DecelerateInterpolator()
                }
                val iconView = splashScreenView.iconView
                AnimatorSet().apply {
                    if (iconView != null) {
                        playTogether(
                            fadeOut,
                            ObjectAnimator.ofFloat(iconView, View.SCALE_X, 1f, 1.08f).apply {
                                duration = SPLASH_EXIT_DURATION_MS
                                interpolator = DecelerateInterpolator()
                            },
                            ObjectAnimator.ofFloat(iconView, View.SCALE_Y, 1f, 1.08f).apply {
                                duration = SPLASH_EXIT_DURATION_MS
                                interpolator = DecelerateInterpolator()
                            },
                        )
                    } else {
                        play(fadeOut)
                    }
                    doOnEnd { splashScreenView.remove() }
                    start()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(launchIntent: Intent?) {
        if (launchIntent?.getBooleanExtra(EXTRA_AUTO_START_RECORDING, false) == true) {
            launchIntent.removeExtra(EXTRA_AUTO_START_RECORDING)
            runCatching { ChargingSessionService.start(this) }
        }
    }

    companion object {
        const val EXTRA_AUTO_START_RECORDING = "com.aipos.chargewatt.extra.AUTO_START_RECORDING"
        private const val SPLASH_MAX_WAIT_MS = 450L
        private const val SPLASH_EXIT_DURATION_MS = 280L
    }
}
