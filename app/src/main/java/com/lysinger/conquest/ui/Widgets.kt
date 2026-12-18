package com.lysinger.conquest.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun GoldButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = true,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(12.dp)
    val bg = if (primary) Brush.verticalGradient(listOf(Palette.Gold, Palette.GoldDeep))
    else Brush.verticalGradient(listOf(Color(0xFF1C3350), Color(0xFF13253B)))
    Box(
        modifier
            .height(46.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .clip(shape)
            .background(bg)
            .border(1.dp, if (primary) Palette.Gold else Palette.PanelLine, shape)
            .clickable(enabled = enabled) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (primary) Palette.Ink else Palette.Ivory,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            maxLines = 1,
        )
    }
}

/** A row of mutually exclusive choices. */
@Composable
fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x33000000))
            .border(1.dp, Palette.PanelLine, RoundedCornerShape(10.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEach { o ->
            val on = o == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (on) Palette.Gold else Color.Transparent)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(o)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(o),
                    color = if (on) Palette.Ink else Palette.Ivory,
                    fontSize = 13.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun ColorDot(color: Color, size: Dp = 12.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(CircleShape).background(color).border(1.dp, Palette.Ivory.copy(alpha = 0.7f), CircleShape))
}

@Composable
fun DiceFace(value: Int, attacker: Boolean, lost: Boolean = false, size: Dp = 30.dp) {
    val face = if (attacker) Palette.AttackRed else Palette.Ivory
    val pip = if (attacker) Color.White else Palette.Ink
    Canvas(Modifier.size(size).alpha(if (lost) 0.4f else 1f)) {
        val r = this.size.minDimension
        drawRoundRect(face, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r * 0.2f))
        val d = r * 0.09f
        fun dot(x: Float, y: Float) = drawCircle(pip, d, Offset(r * x, r * y))
        val lo = 0.27f; val mid = 0.5f; val hi = 0.73f
        when (value) {
            1 -> dot(mid, mid)
            2 -> { dot(lo, lo); dot(hi, hi) }
            3 -> { dot(lo, lo); dot(mid, mid); dot(hi, hi) }
            4 -> { dot(lo, lo); dot(hi, lo); dot(lo, hi); dot(hi, hi) }
            5 -> { dot(lo, lo); dot(hi, lo); dot(mid, mid); dot(lo, hi); dot(hi, hi) }
            else -> { dot(lo, lo); dot(hi, lo); dot(lo, mid); dot(hi, mid); dot(lo, hi); dot(hi, hi) }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier = modifier,
        color = Palette.Gold,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 2.sp,
    )
}

@Composable
fun RowScope.Spring() = Box(Modifier.weight(1f))
