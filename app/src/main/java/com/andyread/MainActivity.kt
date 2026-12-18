package com.andyread

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.animation.doOnEnd
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.andyread.domain.model.ViewportScrollDirection
import com.andyread.ui.navigation.AndyReadNavHost
import com.andyread.ui.theme.AndyReadTheme

class MainActivity : ComponentActivity() {

    private val appContainer by lazy {
        (application as AndyReadApplication).container
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)

        splashScreen.setOnExitAnimationListener { splashViewProvider ->
            try {
                val rootView = splashViewProvider.view
                // Android 12+ may hand over a warm/lockscreen SplashScreenView whose platform
                // iconView is null; core-splashscreen's getter uses `!!`, so guard defensively.
                val iconView = runCatching { splashViewProvider.iconView }.getOrNull()

                val animators = buildList {
                    add(ObjectAnimator.ofFloat(rootView, View.ALPHA, 1f, 0f))
                    if (iconView != null) {
                        add(ObjectAnimator.ofFloat(iconView, View.SCALE_X, 1f, 1.12f))
                        add(ObjectAnimator.ofFloat(iconView, View.SCALE_Y, 1f, 1.12f))
                    }
                }

                AnimatorSet().apply {
                    interpolator = DecelerateInterpolator()
                    duration = 240L
                    playTogether(animators)
                    doOnEnd { runCatching { splashViewProvider.remove() } }
                    start()
                }
            } catch (_: Throwable) {
                runCatching { splashViewProvider.remove() }
            }
        }

        enableEdgeToEdge()

        setContent {
            AndyReadTheme {
                AndyReadNavHost(container = appContainer)
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val volumeController = appContainer.volumeKeyController
        if (volumeController.isInterceptionEnabled) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        volumeController.dispatch(ViewportScrollDirection.DOWN)
                    }
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        volumeController.dispatch(ViewportScrollDirection.UP)
                    }
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }
}
