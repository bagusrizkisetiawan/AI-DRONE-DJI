package id.co.alphanusa.perisaipilot.core.drone.sim

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.max

/** Menggambar pandangan kamera drone simulasi ke [Bitmap] (Canvas software). */
internal class SimRenderer(private val world: SimWorld) {
    val bitmap: Bitmap = Bitmap.createBitmap(world.imageWidth, world.imageHeight, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    private val width = world.imageWidth.toFloat()
    private val height = world.imageHeight.toFloat()

    private val skyPaint = Paint()
    private val groundPaint = Paint().apply { color = Color.rgb(46, 74, 52) }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(90, 190, 230, 190)
        strokeWidth = 1f
    }
    private val boundaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 240, 240, 240)
        strokeWidth = 2f
    }
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(80, 0, 0, 0) }
    private val rect = RectF()

    fun render() {
        val horizon = world.horizonV.coerceIn(-1f, height + 1f)
        skyPaint.shader = LinearGradient(0f, 0f, 0f, max(1f, horizon), Color.rgb(24, 58, 110), Color.rgb(140, 180, 210), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width, horizon, skyPaint)
        canvas.drawRect(0f, horizon, width, height, groundPaint)

        drawGrid()
        drawPeople()
    }

    private fun drawGrid() {
        val half = SimWorld.FIELD_HALF + 6f
        var g = -half
        while (g <= half) {
            drawWorldLine(g, -half, g, half, gridPaint)
            drawWorldLine(-half, g, half, g, gridPaint)
            g += GRID_STEP
        }
        val f = SimWorld.FIELD_HALF
        drawWorldLine(-f, -f, f, -f, boundaryPaint)
        drawWorldLine(f, -f, f, f, boundaryPaint)
        drawWorldLine(f, f, -f, f, boundaryPaint)
        drawWorldLine(-f, f, -f, -f, boundaryPaint)
    }

    /** Garis di tanah, dipotong ke bagian di depan kamera dengan subdivisi sederhana. */
    private fun drawWorldLine(x0: Float, y0: Float, x1: Float, y1: Float, paint: Paint) {
        var previous: Projected? = null
        for (i in 0..LINE_SEGMENTS) {
            val t = i / LINE_SEGMENTS.toFloat()
            val point = world.project(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t, 0f)
            if (point != null && previous != null) {
                canvas.drawLine(previous.u, previous.v, point.u, point.v, paint)
            }
            previous = point
        }
    }

    private fun drawPeople() {
        val ordered = world.people
            .mapNotNull { person -> world.project(person.x, person.y, 0f)?.let { person to it } }
            .sortedByDescending { (_, feet) -> feet.depth }
        for ((person, feet) in ordered) {
            val head = world.project(person.x, person.y, person.heightM) ?: continue
            val scale = world.focalPx / feet.depth
            val halfWidth = SimWorld.PERSON_HALF_WIDTH_M * scale
            val total = feet.v - head.v
            if (total < 2f) continue

            rect.set(feet.u - halfWidth * 1.1f, feet.v - halfWidth * 0.25f, feet.u + halfWidth * 1.1f, feet.v + halfWidth * 0.25f)
            canvas.drawOval(rect, shadowPaint)

            val hip = feet.v - total * 0.47f
            val shoulder = feet.v - total * 0.82f
            val headRadius = total * 0.075f

            bodyPaint.color = Color.rgb(40, 44, 60) // celana
            rect.set(feet.u - halfWidth * 0.7f, hip, feet.u - halfWidth * 0.08f, feet.v)
            canvas.drawRoundRect(rect, halfWidth * 0.2f, halfWidth * 0.2f, bodyPaint)
            rect.set(feet.u + halfWidth * 0.08f, hip, feet.u + halfWidth * 0.7f, feet.v)
            canvas.drawRoundRect(rect, halfWidth * 0.2f, halfWidth * 0.2f, bodyPaint)

            bodyPaint.color = person.shirtColor // baju
            rect.set(feet.u - halfWidth, shoulder, feet.u + halfWidth, hip + total * 0.04f)
            canvas.drawRoundRect(rect, halfWidth * 0.45f, halfWidth * 0.45f, bodyPaint)

            bodyPaint.color = Color.rgb(224, 172, 130) // kepala
            canvas.drawCircle(feet.u, head.v + headRadius, headRadius, bodyPaint)
        }
    }

    private companion object {
        const val GRID_STEP = 2f
        const val LINE_SEGMENTS = 24
    }
}
