package com.imkolganov.datagate.ui.theme

import com.imkolganov.datagate.ui.tv.tvFocusBorder
import com.imkolganov.datagate.ui.components.AppCards
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.imkolganov.datagate.R
import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.PI

/** Shown when the holiday look is switched off. */
@Composable
fun NewYearGrumpDialog(onKeepOff: () -> Unit, onRestore: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeepOff,
        title = { Text(stringResource(R.string.new_year_off_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HolidayGrump(Modifier.size(160.dp))
                Text(stringResource(R.string.new_year_off_text), textAlign = TextAlign.Center)
            }
        },
        confirmButton = {
            TextButton(onClick = onRestore, modifier = Modifier.tvFocusBorder(shape = AppCards.shape)) { Text(stringResource(R.string.new_year_off_restore)) }
        },
        dismissButton = {
            TextButton(onClick = onKeepOff, modifier = Modifier.tvFocusBorder(shape = AppCards.shape)) { Text(stringResource(R.string.new_year_off_keep)) }
        },
    )
}

private val Fur = Color(0xFF6FA83A)
private val FurDark = Color(0xFF4C7F27)
private val Horn = Color(0xFFE8D9A8)
private val Ink = Color(0xFF1F2A14)
private val HatRed = Color(0xFFC62833)

/** Our own holiday grump: a round furry ball with horns and a sly grin. Drawn on a 160 x 160 grid. */
@Composable
private fun HolidayGrump(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        scale(size.minDimension / 160f, pivot = Offset.Zero) {
            val center = Offset(80f, 92f)
            // Feet
            drawOval(FurDark, Offset(48f, 140f), Size(28f, 15f))
            drawOval(FurDark, Offset(84f, 140f), Size(28f, 15f))
            // Horns
            drawPath(polygon(34f to 62f, 24f to 28f, 58f to 45f), Horn)
            drawPath(polygon(126f to 62f, 136f to 28f, 102f to 45f), Horn)
            // Fur: tufts around a round body
            for (i in 0 until 26) {
                val angle = i * 2.0 * PI / 26
                val tuft = center + Offset(cos(angle).toFloat() * 49f, sin(angle).toFloat() * 49f)
                drawCircle(Fur, 9f, tuft)
            }
            drawCircle(Fur, 51f, center)
            // One thick frowning brow over half-closed eyes
            drawCircle(Color.White, 12f, Offset(63f, 84f))
            drawCircle(Color.White, 12f, Offset(97f, 84f))
            drawCircle(Ink, 5f, Offset(66f, 87f))
            drawCircle(Ink, 5f, Offset(94f, 87f))
            drawPath(
                polygon(46f to 66f, 80f to 76f, 114f to 66f, 112f to 80f, 80f to 85f, 48f to 80f),
                FurDark,
            )
            // Lopsided grin with a single fang
            val grin = Path().apply {
                moveTo(56f, 109f)
                quadraticTo(84f, 130f, 112f, 100f)
            }
            drawPath(grin, Ink, style = Stroke(width = 4f, cap = StrokeCap.Round))
            drawPath(polygon(70f to 117f, 81f to 119f, 75f to 130f), Color.White)
            // Santa hat pulled low between the horns
            drawPath(polygon(52f to 48f, 108f to 48f, 92f to 14f, 134f to 6f, 74f to 6f), HatRed)
            line(Color.White, 54f, 48f, 106f, 48f, 12f)
            drawCircle(Color.White, 8f, Offset(134f, 8f))
        }
    }
}

private fun DrawScope.line(color: Color, x1: Float, y1: Float, x2: Float, y2: Float, width: Float) =
    drawLine(color, Offset(x1, y1), Offset(x2, y2), width, StrokeCap.Round)

private fun polygon(vararg points: Pair<Float, Float>): Path = Path().apply {
    points.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x, y) else lineTo(x, y) }
    close()
}
