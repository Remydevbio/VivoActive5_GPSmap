package com.remydevbio.runpath

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.remydevbio.runpath.ui.PlannerScreen

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val colors = if (isSystemInDarkTheme())
                darkColorScheme(primary = Color(0xFFFFB38A), onPrimary = Color(0xFF4A1C00), secondaryContainer = Color(0xFF5A3A28))
            else lightColorScheme(primary = Color(0xFFB84300), onPrimary = Color.White, secondaryContainer = Color(0xFFFFE0CF), onSecondaryContainer = Color(0xFF3A1500))
            MaterialTheme(colorScheme = colors) { PlannerScreen(vm) }
        }
    }
}
