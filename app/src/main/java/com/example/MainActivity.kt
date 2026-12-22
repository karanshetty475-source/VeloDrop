package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.navigation.AlterSendRoot
import com.example.ui.theme.AlterSendTheme
import com.example.viewmodel.AlterSendViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: AlterSendViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()
            AlterSendTheme(themeMode = prefs.themeMode) {
                AlterSendRoot(viewModel = viewModel)
            }
        }
    }
}
