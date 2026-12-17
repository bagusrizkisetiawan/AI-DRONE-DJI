package id.co.alphanusa.perisaipilot.feature.pilot.components

import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import id.co.alphanusa.perisaipilot.core.aipilot.AiPilotState
import id.co.alphanusa.perisaipilot.core.aipilot.BoundingBox
import id.co.alphanusa.perisaipilot.core.aipilot.LABEL_PERSON
import id.co.alphanusa.perisaipilot.core.aipilot.PilotStatus
import id.co.alphanusa.perisaipilot.core.designsystem.theme.HudMono
import id.co.alphanusa.perisaipilot.core.designsystem.theme.PerisaiColors

/** SurfaceView tempat drone menggambar video (DJI putCameraStreamSurface / simulator). */
@Composable
fun VideoSurface(
    onAttach: (Surface, Int, Int) -> Unit,
    onDetach: (Surface) -> Unit,
    modifier: Modifier = Modifier,
) {
    val attach by rememberUpdatedState(onAttach)
    val detach by rememberUpdatedState(onDetach)
    AndroidView(
        modifier = modifier,
        factory = { context ->
            SurfaceView(context).apply {
                holder.addCallback(
                    object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) = Unit

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            attach(holder.surface, width, height)
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            detach(holder.surface)
                        }
                    },
                )
            }
        },
    )
}

/**
 * Lapisan deteksi di atas video: kotak semua orang, target terkunci, dan
 * garis error dari tengah layar ke target. Ketuk kotak untuk mengunci.
 * Koordinat ternormalisasi 0..1 terhadap area video (16:9).
 */
@Composable
fun DetectionOverlay(
    ai: AiPilotState,
    onTap: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tap by rememberUpdatedState(onTap)
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontFamily = HudMono, fontWeight = FontWeight.Bold, fontSize = 10.sp)

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { offset -> tap(offset.x / size.width, offset.y / size.height) }
            },
    ) {
        drawCrosshair()

        val lockedId = ai.lockedId
        val candidateId = if (lockedId != null) ai.candidateId else null
        for (track in ai.tracks) {
            if (track.id == lockedId) continue
            val isPerson = track.label == LABEL_PERSON
            if (track.id == candidateId) {
                // Kandidat: kotak putus-putus kuning, operator mengetuk untuk mengonfirmasi.
                val box = track.box
                drawRect(
                    color = PerisaiColors.Warning,
                    topLeft = Offset(box.left * size.width, box.top * size.height),
                    size = Size(box.width * size.width, box.height * size.height),
                    style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
                )
                drawLabel(textMeasurer, boxLabel(track, candidateId), box, labelStyle.copy(color = Color(0xFF041F44)), PerisaiColors.Warning)
                continue
            }
            val color = if (isPerson) PerisaiColors.Primary else PerisaiColors.OnSurface.copy(alpha = 0.35f)
            drawBracketBox(track.box, color, strokeWidth = 1.5.dp.toPx())
            if (isPerson) {
                drawLabel(textMeasurer, boxLabel(track, candidateId), track.box, labelStyle.copy(color = Color(0xFF041F44)), color)
            }
        }

        val target = ai.lockedTarget ?: return@Canvas
        val visible = ai.tracks.any { it.id == target.id }
        val color = when (ai.status) {
            PilotStatus.FOLLOWING -> PerisaiColors.Success
            PilotStatus.TARGET_LOST, PilotStatus.VIDEO_STALE, PilotStatus.LINK_LOST -> PerisaiColors.Danger
            else -> PerisaiColors.Warning
        }
        val box = target.box
        val topLeft = Offset(box.left * size.width, box.top * size.height)
        val boxSize = Size(box.width * size.width, box.height * size.height)
        drawRect(
            color = color,
            topLeft = topLeft,
            size = boxSize,
            style = Stroke(
                width = 2.5.dp.toPx(),
                pathEffect = if (visible) null else PathEffect.dashPathEffect(floatArrayOf(12f, 8f)),
            ),
        )
        drawRect(color = color.copy(alpha = 0.08f), topLeft = topLeft, size = boxSize)
        drawLabel(textMeasurer, "TARGET #${target.id}", box, labelStyle.copy(color = Color(0xFF041F44)), color)

        if (ai.status == PilotStatus.FOLLOWING) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val targetCenter = Offset(box.centerX * size.width, box.centerY * size.height)
            drawLine(color.copy(alpha = 0.8f), center, targetCenter, strokeWidth = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
            drawCircle(color, radius = 3.dp.toPx(), center = targetCenter)
        }
    }
}

private fun DrawScope.drawCrosshair() {
    val c = Offset(size.width / 2f, size.height / 2f)
    val arm = 14.dp.toPx()
    val gap = 5.dp.toPx()
    val color = PerisaiColors.OnSurface.copy(alpha = 0.6f)
    val w = 1.dp.toPx()
    drawLine(color, Offset(c.x - arm, c.y), Offset(c.x - gap, c.y), w)
    drawLine(color, Offset(c.x + gap, c.y), Offset(c.x + arm, c.y), w)
    drawLine(color, Offset(c.x, c.y - arm), Offset(c.x, c.y - gap), w)
    drawLine(color, Offset(c.x, c.y + gap), Offset(c.x, c.y + arm), w)
}

/** Kotak gaya PERISAI: hanya sudut-sudutnya (seperti TacticalCorners). */
private fun DrawScope.drawBracketBox(box: BoundingBox, color: Color, strokeWidth: Float) {
    val l = box.left * size.width
    val t = box.top * size.height
    val r = box.right * size.width
    val b = box.bottom * size.height
    val arm = minOf((r - l), (b - t)) * 0.28f
    listOf(
        Triple(Offset(l, t), 1f, 1f),
        Triple(Offset(r, t), -1f, 1f),
        Triple(Offset(l, b), 1f, -1f),
        Triple(Offset(r, b), -1f, -1f),
    ).forEach { (corner, dx, dy) ->
        drawLine(color, corner, Offset(corner.x + arm * dx, corner.y), strokeWidth)
        drawLine(color, corner, Offset(corner.x, corner.y + arm * dy), strokeWidth)
    }
}

private fun DrawScope.drawLabel(
    textMeasurer: androidx.compose.ui.text.TextMeasurer,
    text: String,
    box: BoundingBox,
    style: TextStyle,
    background: Color,
) {
    val layout = textMeasurer.measure(text, style)
    val padH = 4.dp.toPx()
    val padV = 1.dp.toPx()
    val width = layout.size.width + padH * 2
    val height = layout.size.height + padV * 2
    val x = (box.left * size.width).coerceIn(0f, (size.width - width).coerceAtLeast(0f))
    val above = box.top * size.height - height - 2.dp.toPx()
    val y = if (above >= 0f) above else box.bottom * size.height + 2.dp.toPx()
    drawRect(background, topLeft = Offset(x, y), size = Size(width, height))
    drawText(layout, topLeft = Offset(x + padH, y + padV))
}
