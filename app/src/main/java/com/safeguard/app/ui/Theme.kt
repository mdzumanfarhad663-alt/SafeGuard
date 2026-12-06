package com.safeguard.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Green = Color(0xFF2E7D32)
val Red = Color(0xFFC62828)

@Composable
fun SafeGuardTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) darkColorScheme(
        primary = Color(0xFF81C784), secondary = Color(0xFFA5D6A7)
    ) else lightColorScheme(
        primary = Green, secondary = Color(0xFF558B2F), background = Color(0xFFF7F9F7)
    )
    MaterialTheme(colorScheme = scheme, content = content)
}
