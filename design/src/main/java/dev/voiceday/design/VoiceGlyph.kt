package dev.voiceday.design

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale

val Ink = Color(0xFF231B2B)
val Coral = Color(0xFFFF9276)
val Peach = Color(0xFFFFE0D1)
val Lavender = Color(0xFFE8DFFF)
val Lemon = Color(0xFFFFE28A)
val Mint = Color(0xFFCDEEDB)

enum class Glyph { Mic, Calendar, Bell, Timer, Overlay, Keyboard, Check, Arrow, Back, Settings }

@Composable
fun VoiceGlyph(glyph: Glyph, modifier: Modifier = Modifier, tint: Color = Ink) {
    Canvas(modifier) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(1.8f, cap = StrokeCap.Round)
            fun line(x: Float, y: Float, endX: Float, endY: Float) {
                drawLine(tint, Offset(x, y), Offset(endX, endY), 1.8f, StrokeCap.Round)
            }
            fun box(x: Float, y: Float, width: Float, height: Float, radius: Float) {
                drawRoundRect(tint, Offset(x, y), Size(width, height), CornerRadius(radius), style = stroke)
            }
            when (glyph) {
                Glyph.Mic -> {
                    box(8.7f, 2.8f, 6.6f, 12.5f, 3.3f)
                    drawArc(tint, 0f, 180f, false, Offset(5f, 6f), Size(14f, 13f), style = stroke)
                    line(12f, 19f, 12f, 22f)
                }
                Glyph.Calendar -> {
                    box(3f, 5f, 18f, 16f, 3f)
                    line(7f, 3f, 7f, 8f)
                    line(17f, 3f, 17f, 8f)
                    line(3f, 10f, 21f, 10f)
                    drawCircle(tint, 1.7f, Offset(9f, 15.5f))
                    drawCircle(tint, 1.7f, Offset(15f, 15.5f))
                }
                Glyph.Bell -> {
                    val path = Path().apply {
                        moveTo(5f, 17f)
                        lineTo(6.7f, 14.5f)
                        lineTo(6.7f, 9f)
                        quadraticTo(6.7f, 3.5f, 12f, 3.5f)
                        quadraticTo(17.3f, 3.5f, 17.3f, 9f)
                        lineTo(17.3f, 14.5f)
                        lineTo(19f, 17f)
                        close()
                    }
                    drawPath(path, tint, style = stroke)
                    line(10f, 21f, 14f, 21f)
                }
                Glyph.Timer -> {
                    drawCircle(tint, 8f, Offset(12f, 13f), style = stroke)
                    line(10f, 2.5f, 14f, 2.5f)
                    line(12f, 8f, 12f, 13f)
                    line(12f, 13f, 15f, 15f)
                }
                Glyph.Overlay -> {
                    box(2.5f, 3.5f, 16f, 14f, 2.5f)
                    drawCircle(tint, 4.7f, Offset(17.5f, 17.5f))
                }
                Glyph.Keyboard -> {
                    box(2.5f, 6f, 19f, 12f, 2.5f)
                    for (i in 0..3) drawCircle(tint, .9f, Offset(6.5f + i * 3.7f, 10.5f))
                    line(8f, 14.5f, 16f, 14.5f)
                }
                Glyph.Check -> {
                    line(4.5f, 12f, 9.3f, 17f)
                    line(9.3f, 17f, 19.5f, 6.5f)
                }
                Glyph.Arrow, Glyph.Back -> {
                    val end = if (glyph == Glyph.Arrow) 19f else 5f
                    val bend = if (glyph == Glyph.Arrow) 13f else 11f
                    line(5f, 12f, 19f, 12f)
                    line(bend, 6f, end, 12f)
                    line(bend, 18f, end, 12f)
                }
                Glyph.Settings -> {
                    line(4f, 7f, 20f, 7f)
                    line(4f, 17f, 20f, 17f)
                    drawCircle(tint, 2.4f, Offset(9f, 7f))
                    drawCircle(tint, 2.4f, Offset(15f, 17f))
                }
            }
        }
    }
}
