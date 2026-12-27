package com.imkolganov.datagate.ui.theme

import androidx.compose.ui.platform.LocalContext
import android.provider.Settings
import android.os.PowerManager
import android.content.Context
import android.app.ActivityManager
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

/** A "3 GB" device reports a bit less than that; a "6 GB" one likewise. */
private const val WEAK_RAM_BYTES = 2_500_000_000L
private const val STRONG_RAM_BYTES = 5_000_000_000L
private const val WEAK_CORES = 4
private const val STRONG_CORES = 8

/** How often the snow is redrawn. Slow snow looks fine at 30 frames a second. */
enum class SnowRate(val minFrameNanos: Long) {
    /** Battery saver or system animations switched off: keep the colors, drop the snow. */
    OFF(0),
    LOW(33_000_000),
    MEDIUM(16_000_000),
    /** Every frame the display offers. */
    FULL(0),
}

fun snowRate(
    lowRamDevice: Boolean,
    totalRamBytes: Long,
    cores: Int,
    powerSave: Boolean,
    animationsOff: Boolean,
): SnowRate = when {
    powerSave || animationsOff -> SnowRate.OFF
    lowRamDevice || totalRamBytes < WEAK_RAM_BYTES || cores < WEAK_CORES -> SnowRate.LOW
    totalRamBytes >= STRONG_RAM_BYTES && cores >= STRONG_CORES -> SnowRate.FULL
    else -> SnowRate.MEDIUM
}

private fun snowRate(context: Context): SnowRate {
    val activity = context.getSystemService(ActivityManager::class.java)
    val memory = ActivityManager.MemoryInfo().also { activity.getMemoryInfo(it) }
    return snowRate(
        lowRamDevice = activity.isLowRamDevice,
        totalRamBytes = memory.totalMem,
        cores = Runtime.getRuntime().availableProcessors(),
        powerSave = context.getSystemService(PowerManager::class.java).isPowerSaveMode,
        animationsOff = Settings.Global.getFloat(
            context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
        ) == 0f,
    )
}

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
    val context = LocalContext.current
    val rate = remember(context) { snowRate(context) }
    if (rate == SnowRate.OFF) return

    val flakes = remember { Random(31).let { random -> List(70) { Flake(random) } } }
    val seconds = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(rate) {
        val start = withFrameNanos { it }
        var drawn = start
        // Frame times jitter, so a frame a little early still counts.
        val threshold = rate.minFrameNanos - 2_000_000
        while (true) {
            withFrameNanos {
                // Without a new value nothing is redrawn.
                if (it - drawn >= threshold) {
                    drawn = it
                    seconds.floatValue = (it - start) / 1_000_000_000f
                }
            }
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
