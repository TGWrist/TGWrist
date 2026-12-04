package com.tgwrist.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.dynamicColorScheme
import com.tgwrist.app.runtime.Config

@Composable
fun TGWristTheme(
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val backgroundTheme by Config.backgroundThemeFlow.collectAsState()

    val colorScheme = when (backgroundTheme) {
        1 -> wearColorScheme
        2 -> wearColorSchemeBlack
        else -> dynamicColorScheme(context) ?: wearColorScheme // 0 = 自动（默认）
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = MaterialTheme.typography,
        content = content
    )
}