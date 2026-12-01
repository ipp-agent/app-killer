package com.appkiller

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.appkiller.shizuku.ShizukuManager
import com.appkiller.ui.MainScreen
import com.appkiller.ui.MainViewModel
import com.appkiller.ui.theme.AppKillerTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AppKillerTheme {
                MainScreen(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ShizukuManager.refresh()
        viewModel.onResume()
    }
}
