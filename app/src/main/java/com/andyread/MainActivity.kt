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
            val iconView = splashViewProvider.iconView
            val rootView = splashViewProvider.view

            val scaleX = ObjectAnimator.ofFloat(iconView, View.SCALE_X, 1f, 1.12f)
            val scaleY = ObjectAnimator.ofFloat(iconView, View.SCALE_Y, 1f, 1.12f)
            val fadeOut = ObjectAnimator.ofFloat(rootView, View.ALPHA, 1f, 0f)

            AnimatorSet().apply {
                interpolator = DecelerateInterpolator()
                duration = 260L
                playTogether(scaleX, scaleY, fadeOut)
                doOnEnd { splashViewProvider.remove() }
                start()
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
