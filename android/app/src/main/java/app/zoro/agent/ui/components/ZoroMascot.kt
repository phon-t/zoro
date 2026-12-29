package app.zoro.agent.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.zoro.agent.ui.theme.LocalZoroSemanticColors
import kotlin.math.PI
import kotlin.math.sin

enum class MascotPose {
    IDLE,
    THINKING,
    HAPPY,
    SORRY,
    SLEEPING
}

/**
 * Zoro side-profile chicken mascot logo with handcrafted character animations per pose:
 * - IDLE: calm stillness, occasional natural blink, subtle crest feather rustle
 * - THINKING: attentive micro head-tilt, eye scanning across screen, perked crest
 * - HAPPY: crisp squash-and-stretch settle, happy curved eye, subtle ink sparkle ticks
 * - SORRY: gentle shy tilt, worried brow, tiny animated sweat drop
 * - SLEEPING: calm slow breathing rhythm, closed eye, drifting tiny 'z'
 */
@Composable
fun ZoroMascot(
    pose: MascotPose = MascotPose.IDLE,
    size: Dp = 48.dp,
    modifier: Modifier = Modifier,
    badgeCircle: Boolean = true
) {
    val semantic = LocalZoroSemanticColors.current
    val primary = MaterialTheme.colorScheme.primary

    val transition = rememberInfiniteTransition(label = "zoro_character")

    // Main cycle (0..1) used for blinks, rustles, and drifting details
    val cycle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "cycle"
    )

    // Smooth organic wave (-1..1) for breathing, scanning, and crest movement
    val wave by transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (pose) {
                    MascotPose.THINKING -> 1400
                    MascotPose.HAPPY -> 900
                    MascotPose.SLEEPING -> 2200
                    else -> 2600
                },
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "wave"
    )

    val isBlinking = pose == MascotPose.IDLE && (cycle in 0.92f..0.955f)
    val badgeFill = semantic.mascotBackdrop
    val ink = Color(0xFF17161A)
    val birdWhite = Color(0xFFFFFFFF)

    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = "Zoro mascot (${pose.name.lowercase()})" }
    ) {
        val w = this.size.width
        val h = this.size.height
        val s = minOf(w, h) / 120f
        val pivot = Offset(64f * s, 68f * s)

        if (badgeCircle) {
            drawCircle(
                color = badgeFill,
                radius = 58f * s,
                center = Offset(w / 2f, h / 2f)
            )
        }

        // Character-driven subtle transform per pose (no generic linear bobbing!)
        val tiltDeg = when (pose) {
            MascotPose.THINKING -> wave * 3.8f
            MascotPose.HAPPY -> wave * 2.5f
            MascotPose.SORRY -> 5.5f + wave * 1.2f
            MascotPose.SLEEPING -> 2.5f
            MascotPose.IDLE -> 0f
        }
        val scaleX = when (pose) {
            MascotPose.HAPPY -> 1f - wave * 0.032f
            MascotPose.SLEEPING -> 1f + wave * 0.022f
            else -> 1f
        }
        val scaleY = when (pose) {
            MascotPose.HAPPY -> 1f + wave * 0.036f
            MascotPose.SLEEPING -> 1f - wave * 0.024f
            else -> 1f
        }
        val crestRustleDeg = when (pose) {
            MascotPose.IDLE -> if (cycle in 0.40f..0.52f) sin((cycle - 0.40f) / 0.12f * PI).toFloat() * 5f else 0f
            MascotPose.THINKING -> -4f + wave * 3f
            MascotPose.HAPPY -> -6f + wave * 4f
            MascotPose.SORRY -> 7f
            MascotPose.SLEEPING -> 6f + wave * 1.5f
        }

        rotate(degrees = tiltDeg, pivot = pivot) {
            scale(scaleX = scaleX, scaleY = scaleY, pivot = Offset(64f * s, 92f * s)) {
                // Three chunky solid-black crest/tail petals with independent micro-rustle
                rotate(degrees = crestRustleDeg, pivot = Offset(48f * s, 54f * s)) {
                    val petal1 = Path().apply {
                        moveTo(51f * s, 50f * s)
                        cubicTo(43f * s, 36f * s, 38f * s, 22f * s, 46f * s, 19f * s)
                        cubicTo(54f * s, 16f * s, 63f * s, 31f * s, 61f * s, 48f * s)
                        close()
                    }
                    val petal2 = Path().apply {
                        moveTo(47f * s, 55f * s)
                        cubicTo(33f * s, 46f * s, 22f * s, 38f * s, 27f * s, 31f * s)
                        cubicTo(32f * s, 24f * s, 46f * s, 33f * s, 54f * s, 48f * s)
                        close()
                    }
                    val petal3 = Path().apply {
                        moveTo(45f * s, 63f * s)
                        cubicTo(31f * s, 62f * s, 22f * s, 57f * s, 25f * s, 50f * s)
                        cubicTo(28f * s, 44f * s, 41f * s, 47f * s, 49f * s, 55f * s)
                        close()
                    }
                    drawPath(petal1, ink)
                    drawPath(petal2, ink)
                    drawPath(petal3, ink)
                }

                // Pure solid white round bird silhouette + tiny horizontal right beak
                val bird = Path().apply {
                    moveTo(40f * s, 68f * s)
                    cubicTo(40f * s, 50f * s, 54f * s, 38f * s, 70f * s, 38f * s)
                    cubicTo(85f * s, 38f * s, 95f * s, 50f * s, 95f * s, 65f * s)
                    cubicTo(95f * s, 68f * s, 94.6f * s, 70.5f * s, 94f * s, 72.5f * s)
                    lineTo(105f * s, 73.2f * s)
                    cubicTo(108f * s, 73.5f * s, 108.5f * s, 78.2f * s, 105f * s, 78.8f * s)
                    lineTo(92f * s, 79.8f * s)
                    cubicTo(87f * s, 89f * s, 77f * s, 95f * s, 66f * s, 95f * s)
                    cubicTo(50f * s, 95f * s, 40f * s, 84f * s, 40f * s, 68f * s)
                    close()
                }
                drawPath(bird, birdWhite)

                // Expressive single black eye + pose micro-details
                when {
                    pose == MascotPose.HAPPY -> {
                        val arc = Path().apply {
                            moveTo(57f * s, 73f * s)
                            quadraticTo(64.5f * s, 62f * s, 72f * s, 73f * s)
                        }
                        drawPath(arc, ink, style = Stroke(width = 4.6f * s, cap = StrokeCap.Round))
                        // Crisp anime joy ticks
                        val tickAlpha = 0.55f + (wave + 1f) * 0.22f
                        drawLine(
                            primary.copy(alpha = tickAlpha),
                            Offset(93f * s, 34f * s),
                            Offset(101f * s, 26f * s),
                            strokeWidth = 3f * s,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            primary.copy(alpha = tickAlpha),
                            Offset(99f * s, 41f * s),
                            Offset(106f * s, 39f * s),
                            strokeWidth = 2.6f * s,
                            cap = StrokeCap.Round
                        )
                    }
                    pose == MascotPose.SLEEPING || isBlinking -> {
                        val arc = Path().apply {
                            moveTo(57f * s, 72f * s)
                            quadraticTo(64.5f * s, 78f * s, 72f * s, 72f * s)
                        }
                        drawPath(arc, ink, style = Stroke(width = 4.2f * s, cap = StrokeCap.Round))
                        if (pose == MascotPose.SLEEPING) {
                            val zLift = cycle * 16f * s
                            val zAlpha = sin(cycle * PI).toFloat().coerceIn(0f, 1f) * 0.85f
                            val zPath = Path().apply {
                                moveTo(86f * s, 38f * s - zLift)
                                lineTo(96f * s, 38f * s - zLift)
                                lineTo(86f * s, 47f * s - zLift)
                                lineTo(96f * s, 47f * s - zLift)
                            }
                            drawPath(
                                zPath,
                                ink.copy(alpha = zAlpha),
                                style = Stroke(width = 2.6f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                        }
                    }
                    pose == MascotPose.SORRY -> {
                        drawOval(
                            color = ink,
                            topLeft = Offset(58.5f * s, 66f * s),
                            size = Size(11f * s, 14.5f * s)
                        )
                        drawLine(
                            color = ink,
                            start = Offset(56f * s, 60f * s),
                            end = Offset(70f * s, 57f * s),
                            strokeWidth = 3f * s,
                            cap = StrokeCap.Round
                        )
                        // Subtle anime sweat drop sliding down
                        val dropY = (36f + cycle * 14f) * s
                        val dropAlpha = sin(cycle * PI).toFloat() * 0.8f
                        val drop = Path().apply {
                            moveTo(85f * s, dropY)
                            cubicTo(89f * s, dropY + 7f * s, 89f * s, dropY + 12f * s, 85f * s, dropY + 12f * s)
                            cubicTo(81f * s, dropY + 12f * s, 81f * s, dropY + 7f * s, 85f * s, dropY)
                            close()
                        }
                        drawPath(drop, primary.copy(alpha = dropAlpha))
                    }
                    pose == MascotPose.THINKING -> {
                        // Eye gently scans left-to-right across the screen
                        val scanX = (60f + wave * 3.8f) * s
                        drawOval(
                            color = ink,
                            topLeft = Offset(scanX, 62.5f * s),
                            size = Size(12.2f * s, 17f * s)
                        )
                        // Subtle minimalist thinking dots
                        val dotA = 0.45f + (wave + 1f) * 0.25f
                        drawCircle(primary.copy(alpha = dotA), 3.2f * s, Offset(94f * s, 38f * s))
                        drawCircle(primary.copy(alpha = 1f - dotA * 0.45f), 4.6f * s, Offset(102f * s, 28f * s))
                    }
                    else -> {
                        drawOval(
                            color = ink,
                            topLeft = Offset(57.5f * s, 63f * s),
                            size = Size(13f * s, 18f * s)
                        )
                    }
                }
            }
        }
    }
}
