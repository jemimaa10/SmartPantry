package com.example.mts

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.mts.ui.SmartPantryRoot
import com.example.mts.ui.theme.SmartPantryTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** A screen a notification asked to open, cleared once the app has navigated to it. */
    private val openTarget = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openTarget.value = intent.getStringExtra(EXTRA_OPEN)
        setContent {
            SmartPantryTheme { SmartPantryRoot(openTarget) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_OPEN)?.let { openTarget.value = it }
    }

    companion object {
        const val EXTRA_OPEN = "open"
        const val OPEN_EXPIRY = "expiry"
        const val OPEN_PLANNER = "planner"
    }
}
