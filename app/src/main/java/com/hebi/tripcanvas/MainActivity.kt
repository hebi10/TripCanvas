package com.hebi.tripcanvas

import android.content.Intent
import androidx.compose.runtime.CompositionLocalProvider
import com.hebi.tripcanvas.update.LocalPlayUpdates
import com.hebi.tripcanvas.update.PlayUpdates
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat

class MainActivity : ComponentActivity() {
    private lateinit var playUpdates: PlayUpdates
    private var resolvedDarkMode: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        playUpdates = PlayUpdates(this, savedInstanceState)
        enableEdgeToEdge()

        setContent {
            CompositionLocalProvider(LocalPlayUpdates provides playUpdates) {
                TripApp(onThemeResolved = ::applySystemBarTheme)
            }
        }
    }

    private fun applySystemBarTheme(dark: Boolean) {
        if (resolvedDarkMode == dark) return
        resolvedDarkMode = dark

        val background = if (dark) 0xFF111111.toInt() else android.graphics.Color.WHITE
        val barStyle = if (dark) {
            SystemBarStyle.dark(background)
        } else {
            SystemBarStyle.light(background, background)
        }
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)

        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
    }

    override fun onResume() {
        super.onResume()
        playUpdates.resume()
    }

    override fun onPause() {
        playUpdates.pause()
        super.onPause()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        playUpdates.result(requestCode, resultCode)
    }

    override fun onDestroy() {
        playUpdates.close()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        playUpdates.save(outState)
        super.onSaveInstanceState(outState)
    }
}
