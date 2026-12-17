package com.appkiller

import android.app.AlertDialog
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.appkiller.shizuku.ShizukuManager
import com.appkiller.ui.MainScreen
import com.appkiller.ui.MainViewModel
import com.appkiller.ui.theme.AppKillerTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private var showingCrashReport = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val crashReport = CrashHandler.consume(this)
        if (crashReport != null) {
            showingCrashReport = true
            showCrashReport(crashReport)
            return
        }
        setContent {
            AppKillerTheme {
                MainScreen(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (showingCrashReport) return
        ShizukuManager.refresh()
        viewModel.onResume()
    }

    override fun onPause() {
        super.onPause()
        viewModel.onPause()
    }

    /** Shown instead of the UI so the previous crash can be read/screenshotted even if it recurs. */
    private fun showCrashReport(report: String) {
        val textView = TextView(this).apply {
            text = report
            textSize = 11f
            setTextIsSelectable(true)
            setPadding(48, 32, 48, 32)
        }
        AlertDialog.Builder(this)
            .setTitle("上次启动崩溃")
            .setView(ScrollView(this).apply { addView(textView) })
            .setPositiveButton("清除并重新打开") { _, _ -> recreate() }
            .setNegativeButton("退出") { _, _ -> finish() }
            .setCancelable(false)
            .show()
    }
}
