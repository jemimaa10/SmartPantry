package com.example.mts

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.example.mts.ui.SmartPantryRoot
import com.example.mts.ui.theme.SmartPantryTheme
import com.example.mts.widget.ExpiryWidget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private val openTarget = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openTarget.value = intent.getStringExtra(EXTRA_OPEN)
        setContent {
            SmartPantryTheme { SmartPantryRoot(openTarget) }
        }
    }

    override fun onStop() {
        super.onStop()
        // Pantry edits, sign-in and sign-out all happen in the app: show them on the widget once it is left.
        val app = application as SmartPantryApp
        app.scope.launch { runCatching { ExpiryWidget.refresh(app) } }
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
