package com.demircantv.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Colours from the design canvas ("DemircanTV arayüzü"). */
object Dtv {
    val Ground = Color(0xFF0F1418)
    val Rail = Color(0xFF0A0E11)
    val Panel = Color(0xFF161D22)
    val PanelHigh = Color(0xFF1E272E)
    val Text = Color(0xFFE8EDF0)
    val TextSoft = Color(0xFFC9D2D8)
    val Muted = Color(0xFF8B98A1)
    val Accent = Color(0xFFFF6B45)
    val OnAccent = Color(0xFF101418)
    val AccentSoft = Color(0x2EFF6B45)
    val AccentText = Color(0xFFFFB8A3)
    val Live = Color(0xFFE5322D)
    val Watched = Color(0xFF2FA84F)
    val Line = Color(0x2EFFFFFF)
}

private val scheme = darkColorScheme(
    primary = Dtv.Accent,
    onPrimary = Dtv.OnAccent,
    secondary = Dtv.AccentText,
    onSecondary = Dtv.OnAccent,
    background = Dtv.Ground,
    onBackground = Dtv.Text,
    surface = Dtv.Panel,
    onSurface = Dtv.Text,
    surfaceVariant = Dtv.PanelHigh,
    onSurfaceVariant = Dtv.Muted,
    outline = Dtv.Line,
    error = Dtv.Live,
)

@Composable
fun DemircanTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
