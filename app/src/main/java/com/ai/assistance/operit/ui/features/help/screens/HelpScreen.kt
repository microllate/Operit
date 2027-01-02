package com.ai.assistance.operit.ui.features.help.screens

import androidx.compose.runtime.Composable

@Composable
fun HelpScreen(onBackPressed: () -> Unit = {}) {
    androidx.compose.material3.Text("Online help is disabled in this local build.")
}
