package com.imkolganov.datagate.ui.theme

import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Park
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** True while the holiday look is on; provided by [DataGateAndroidTheme]. */
val LocalNewYearTheme = staticCompositionLocalOf { false }

/** Surrounds the round connect button with holiday icons and puts a Santa hat on it. */
@Composable
fun NewYearButtonDecorations(content: @Composable () -> Unit) {
    if (!LocalNewYearTheme.current) {
        content()
        return
    }
    Box(
        modifier = Modifier.width(288.dp).height(188.dp),
        contentAlignment = Alignment.Center,
    ) {
        val colors = MaterialTheme.colorScheme
        DecorIcon(Icons.Filled.AcUnit, colors.primary, 28.dp, Alignment.TopStart, 20.dp, 12.dp)
        DecorIcon(Icons.Filled.Park, colors.primary, 44.dp, Alignment.BottomStart, 0.dp, (-12).dp)
        DecorIcon(Icons.Filled.Star, colors.tertiary, 30.dp, Alignment.TopEnd, (-16).dp, 8.dp)
        DecorIcon(Icons.Filled.CardGiftcard, colors.secondary, 38.dp, Alignment.BottomEnd, (-2).dp, (-16).dp)
        DecorIcon(Icons.Filled.AcUnit, colors.tertiary, 18.dp, Alignment.CenterStart, 8.dp, (-8).dp)
        DecorIcon(Icons.Filled.AcUnit, colors.primary, 20.dp, Alignment.CenterEnd, (-8).dp, (-4).dp)
        content()
        // Drawn over the button; a Canvas takes no touches or TV focus.
        Canvas(modifier = Modifier.size(188.dp)) {
            rotate(degrees = -38f) {
                drawSantaHat(Offset(center.x, center.y - 86.dp.toPx()), width = 54.dp.toPx())
            }
        }
    }
}

@Composable
private fun BoxScope.DecorIcon(
    icon: ImageVector,
    tint: Color,
    size: Dp,
    alignment: Alignment,
    x: Dp,
    y: Dp,
) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.align(alignment).offset(x, y).size(size),
    )
}

/**
 * Hat with its brim centered at [brim] and its tip flopping to the left. The crown and the flap are
 * separate fills: one self-crossing outline would leave parts of the hat see-through.
 */
private fun DrawScope.drawSantaHat(brim: Offset, width: Float) {
    val u = width / 54f
    fun x(v: Float) = brim.x + v * u
    fun y(v: Float) = brim.y + v * u
    val red = Color(0xFFC62833)

    val crown = Path().apply {
        moveTo(x(-25f), y(0f))
        quadraticTo(x(-20f), y(-40f), x(4f), y(-40f))
        quadraticTo(x(20f), y(-36f), x(25f), y(0f))
        close()
    }
    val flap = Path().apply {
        moveTo(x(4f), y(-40f))
        quadraticTo(x(-26f), y(-44f), x(-32f), y(-16f))
        lineTo(x(-23f), y(-13f))
        quadraticTo(x(-20f), y(-28f), x(-6f), y(-28f))
        close()
    }
    drawPath(crown, red)
    drawPath(flap, red)
    drawLine(Color.White, Offset(x(-25f), y(0f)), Offset(x(25f), y(0f)), 11f * u, StrokeCap.Round)
    drawCircle(Color.White, 7f * u, Offset(x(-28f), y(-12f)))
}

/**
 * Puts a small Santa hat on the top left corner of a button in the holiday look.
 * Must come first in the modifier chain, otherwise the button shape clips the hat.
 */
@Composable
fun Modifier.newYearHat(): Modifier {
    if (!LocalNewYearTheme.current) return this
    return drawWithContent {
        drawContent()
        val brim = Offset(20.dp.toPx(), 4.dp.toPx())
        rotate(degrees = -18f, pivot = brim) {
            drawSantaHat(brim, width = 30.dp.toPx())
        }
    }
}

/** Two Christmas baubles hanging on threads of different length. */
@Composable
fun NewYearBaubles(modifier: Modifier = Modifier) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Bauble(Color(0xFFC62833), threadLength = 36.dp, diameter = 52.dp)
        Bauble(Color(0xFFD39A14), threadLength = 14.dp, diameter = 38.dp)
    }
}

@Composable
private fun Bauble(color: Color, threadLength: Dp, diameter: Dp) {
    val thread = MaterialTheme.colorScheme.outline
    Canvas(modifier = Modifier.width(diameter).height(threadLength + diameter + 6.dp)) {
        val radius = size.width / 2f
        val center = Offset(radius, size.height - radius)
        val top = center.y - radius
        val cap = Size(radius * 0.55f, 7.dp.toPx())

        drawLine(thread, Offset(radius, 0f), Offset(radius, top - cap.height), 1.5.dp.toPx())
        drawCircle(
            color = Color(0xFFB8942F),
            radius = 3.dp.toPx(),
            center = Offset(radius, top - cap.height + 1.dp.toPx()),
            style = Stroke(1.5.dp.toPx()),
        )
        drawCircle(color, radius, center)

        val ball = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, radius)) }
        clipPath(ball) {
            val wave = Path().apply {
                val step = size.width / 6f
                moveTo(0f, center.y)
                for (i in 1..6) lineTo(i * step, center.y + if (i % 2 == 0) 0f else step * 0.7f)
            }
            drawPath(wave, Color.White.copy(alpha = 0.85f), style = Stroke(3.dp.toPx()))
        }
        // Light from the upper left and shade on the lower right give the ball its volume.
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.55f), Color.Transparent, Color.Black.copy(alpha = 0.28f)),
                center = center - Offset(radius * 0.4f, radius * 0.4f),
                radius = radius * 1.7f,
            ),
            radius = radius,
            center = center,
        )
        drawRect(Color(0xFFD4AF37), Offset(radius - cap.width / 2f, top - cap.height + 2.dp.toPx()), cap)
    }
}
