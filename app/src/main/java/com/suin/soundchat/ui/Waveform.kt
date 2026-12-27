package com.suin.soundchat.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun OscilloscopeWaveform(
    samples: FloatArray,
    active: Boolean,
    modifier: Modifier = Modifier,
    label: String = ""
) {
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(120.dp)
            .clip(shape)
            .background(Surface)
            .border(1.dp, Outline, shape)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            val width = size.width
            val height = size.height
            val centerY = height / 2f
            val amplitude = height * 0.31f

            if (width <= 0f || height <= 0f) {
                return@Canvas
            }

            val gradient = Brush.horizontalGradient(
                colors = listOf(Cyan, Mint, NeonGreen),
                startX = 0f,
                endX = width
            )

            // 오실로스코프 배경 격자.
            for (i in 0..6) {
                val y = height * i / 6f

                drawLine(
                    color = TextMuted.copy(alpha = 0.15f),
                    start = Offset(0f, y),
                    end = Offset(width, y),
                    strokeWidth = 0.5.dp.toPx()
                )
            }

            for (i in 0..12) {
                val x = width * i / 12f

                drawLine(
                    color = TextMuted.copy(alpha = 0.08f),
                    start = Offset(x, 0f),
                    end = Offset(x, height),
                    strokeWidth = 0.5.dp.toPx()
                )
            }

            drawLine(
                color = Cyan.copy(alpha = 0.12f),
                start = Offset(0f, centerY),
                end = Offset(width, centerY),
                strokeWidth = 1.dp.toPx()
            )

            if (samples.isEmpty() && !active) {
                // 대기 상태의 장식용 다중 파형.
                val points = 240

                for (line in 0 until 18) {
                    val path = Path()

                    for (i in 0..points) {
                        val t = i.toDouble() / points

                        val envelope =
                            sin(PI * t) * sin(PI * t)

                        val wave =
                            (0.05 + envelope * 0.95) *
                                sin(39.0 * t + line * 0.13) *
                                (
                                    0.63 + 0.37 *
                                        cos(
                                            14.0 * t +
                                                line * 0.17 - 1.0
                                        )
                                    )

                        val x = width * t.toFloat()

                        val y = centerY -
                            wave.toFloat() * amplitude

                        if (i == 0) {
                            path.moveTo(x, y)
                        } else {
                            path.lineTo(x, y)
                        }
                    }

                    val central = line == 8 || line == 9

                    if (central) {
                        drawPath(
                            path = path,
                            brush = gradient,
                            alpha = 0.08f,
                            style = Stroke(
                                width = 7.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )

                        drawPath(
                            path = path,
                            brush = gradient,
                            alpha = 0.18f,
                            style = Stroke(
                                width = 4.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }

                    drawPath(
                        path = path,
                        brush = gradient,
                        alpha = if (central) 0.95f else 0.21f,
                        style = Stroke(
                            width = if (central) {
                                2.dp.toPx()
                            } else {
                                0.8.dp.toPx()
                            },
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            } else {
                // 실제 송수신 PCM 파형.
                val path = Path()

                when (samples.size) {
                    0 -> {
                        path.moveTo(0f, centerY)
                        path.lineTo(width, centerY)
                    }

                    1 -> {
                        val sample = samples[0]
                            .coerceIn(-1f, 1f)

                        val y = centerY - sample * amplitude

                        path.moveTo(0f, y)
                        path.lineTo(width, y)
                    }

                    else -> {
                        val lastIndex = samples.lastIndex

                        for (i in samples.indices) {
                            val x = width *
                                i.toFloat() / lastIndex

                            val sample = samples[i]
                                .coerceIn(-1f, 1f)

                            val y = centerY -
                                sample * amplitude

                            if (i == 0) {
                                path.moveTo(x, y)
                            } else {
                                path.lineTo(x, y)
                            }
                        }
                    }
                }

                drawPath(
                    path = path,
                    brush = gradient,
                    alpha = 0.08f,
                    style = Stroke(
                        width = 8.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )

                drawPath(
                    path = path,
                    brush = gradient,
                    alpha = 0.22f,
                    style = Stroke(
                        width = 4.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )

                drawPath(
                    path = path,
                    brush = gradient,
                    alpha = if (active) 1f else 0.65f,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }
        }

        if (label.isNotEmpty()) {
            Text(
                text = label,
                color = if (active) Mint else TextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                letterSpacing = 0.8.sp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(
                        horizontal = 12.dp,
                        vertical = 8.dp
                    )
            )
        }
    }
}
