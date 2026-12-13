package com.kathamotion.nativeapp

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.kathamotion.nativeapp.model.DemoStory
import com.kathamotion.nativeapp.ui.KathaStudioApp

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, true)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        val prefs = getSharedPreferences("kathamotion_native_prefs", Context.MODE_PRIVATE)
        val savedJson = prefs.getString("autosave_json", null) ?: DemoStory.defaultJson

        val studioDarkScheme = darkColorScheme(
            primary = Color(0xFFF59E0B),
            secondary = Color(0xFF38BDF8),
            background = Color(0xFF0B0D12),
            surface = Color(0xFF111622),
            onPrimary = Color(0xFF0B0D12),
            onBackground = Color.White,
            onSurface = Color.White
        )

        setContent {
            MaterialTheme(colorScheme = studioDarkScheme) {
                KathaStudioApp(
                    initialJson = savedJson,
                    onSaveJsonPref = { json ->
                        prefs.edit().putString("autosave_json", json).apply()
                    }
                )
            }
        }
    }
}
