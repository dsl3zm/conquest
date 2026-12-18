package com.lysinger.conquest.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

object Palette {
    val OceanDeep = Color(0xFF081626)
    val Ocean = Color(0xFF123354)
    val OceanLight = Color(0xFF1F5684)
    val Shallows = Color(0x553C8DC4)
    val Gold = Color(0xFFE8C46A)
    val GoldDeep = Color(0xFFB8913A)
    val GoldFaint = Color(0x55E8C46A)
    val Ivory = Color(0xFFFBF8F1)
    val Parchment = Color(0xFFE6DABA)
    val Ink = Color(0xFF0B1420)
    val Panel = Color(0xF20D1A29)
    val PanelLine = Color(0x33E8C46A)
    val Muted = Color(0xFF9FB0C3)
    val AttackRed = Color(0xFFE5483F)

    /** Player colours, in seat-colour order. */
    val players = listOf(
        Color(0xFFD9443F), // crimson
        Color(0xFF3D7FE0), // azure
        Color(0xFF2FA866), // emerald
        Color(0xFFE3A52B), // amber
        Color(0xFF8E5BD8), // violet
        Color(0xFF1FAFB0), // teal
    )
    val playerNames = listOf("Crimson", "Azure", "Emerald", "Amber", "Violet", "Teal")

    fun player(i: Int) = players[i.mod(players.size)]
    fun territoryFill(i: Int) = lerp(player(i), Parchment, 0.16f)
    fun badge(i: Int) = lerp(player(i), Ink, 0.28f)

    val continents = listOf(
        Color(0xFF9CB380), Color(0xFFC9A66B), Color(0xFFB98A7A), Color(0xFF8FA9B8),
        Color(0xFFB3A2C4), Color(0xFFCFC07A), Color(0xFF86B2A2), Color(0xFFC79A9A),
    )

    val oceanBrush = Brush.verticalGradient(listOf(Ocean, OceanDeep))
}

@Composable
fun ConquestTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Gold,
            onPrimary = Palette.Ink,
            surface = Color(0xFF102235),
            onSurface = Palette.Ivory,
            surfaceContainerHigh = Color(0xFF15293F),
            background = Palette.OceanDeep,
        ),
        content = content,
    )
}
