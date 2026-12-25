package com.aminechraibi.freellmapicompanion

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aminechraibi.freellmapicompanion.ui.FreeLLMApp
import com.aminechraibi.freellmapicompanion.ui.MainViewModel
import com.aminechraibi.freellmapicompanion.ui.theme.FreeLLMAPICompanionTheme
import com.aminechraibi.freellmapicompanion.widget.WidgetCommandWorker

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleWidgetCommandIntent(intent)
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            FreeLLMAPICompanionTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor,
                accentPreset = settings.accentPreset
            ) {
                FreeLLMApp(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWidgetCommandIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.onResumeRefresh()
    }

    private fun handleWidgetCommandIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_SETUP, false) == true) {
            intent.removeExtra(EXTRA_OPEN_SETUP)
            viewModel.openSetupWizard()
            return
        }
        val cmd = intent?.getStringExtra(WidgetCommandWorker.KEY_COMMAND) ?: return
        intent.removeExtra(WidgetCommandWorker.KEY_COMMAND)
        viewModel.executeWidgetCommand(cmd)
    }

    companion object {
        const val EXTRA_OPEN_SETUP = "extra_open_setup"
    }
}
