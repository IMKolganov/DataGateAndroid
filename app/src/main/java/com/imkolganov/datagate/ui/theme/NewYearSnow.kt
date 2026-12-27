package com.imkolganov.datagate.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import kotlin.math.sin
import kotlin.random.Random

private class Flake(random: Random) {
    val x = random.nextFloat()
    val y = random.nextFloat()
    val radiusDp = 1.5f + random.nextFloat() * 2.5f
    /** Screen heights per second; bigger flakes look closer, so they fall faster. */
    val speed = 0.02f + radiusDp * 0.012f
    val phase = random.nextFloat() * 6.28f
    val alpha = 0.35f + random.nextFloat() * 0.45f
}

/** Screen background that lets the snow drawn underneath show through in the holiday look. */
@Composable
fun screenBackgroundColor(): Color =
    if (LocalNewYearTheme.current) Color.Transparent else MaterialTheme.colorScheme.background

/**
 * Background snowfall for the holiday look; draws nothing otherwise.
 * Put it before the content so that cards and buttons stay on top.
 */
@Composable
fun NewYearSnow(modifier: Modifier = Modifier) {
    if (!LocalNewYearTheme.current) return

    val flakes = remember { Random(31).let { random -> List(70) { Flake(random) } } }
    val seconds = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) {
            withFrameNanos { seconds.floatValue = (it - start) / 1_000_000_000f }
        }
    }
    // White snow would be invisible on the light background.
    val color = if (MaterialTheme.colorScheme.background.luminance() > 0.5f) {
        Color(0xFF8FB4D6)
    } else {
        Color.White
    }

    Canvas(modifier = modifier.clipToBounds()) {
        // Read in the draw phase only, so a new frame redraws without recomposing.
        val time = seconds.floatValue
        val sway = 10.dp.toPx()
        flakes.forEach { flake ->
            drawCircle(
                color = color.copy(alpha = flake.alpha),
                radius = flake.radiusDp.dp.toPx(),
                center = Offset(
                    x = flake.x * size.width + sin(time + flake.phase) * sway,
                    y = (flake.y + time * flake.speed) % 1f * size.height,
                ),
            )
        }
    }
}
