package com.aruncharak.gamestream

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

data class FaceMaskItem(
    val id: String,
    val name: String
)

object FaceMaskManager {

    val catalog = listOf(
        FaceMaskItem("none", "No Mask"),
        FaceMaskItem("hero_red", "Red Web Hero"),
        FaceMaskItem("hero_blue", "Blue Cape Hero"),
        FaceMaskItem("cyber", "Cyber Visor")
    )

    fun isDownloaded(context: Context, mask: FaceMaskItem): Boolean = true

    fun loadBitmap(context: Context, maskId: String): Bitmap? {
        return when (maskId) {
            "hero_red" -> drawRedWebHeroMask()
            "hero_blue" -> drawBlueCapeHeroMask()
            "cyber" -> drawCyberVisorMask()
            else -> null
        }
    }

    private fun drawRedWebHeroMask(): Bitmap {
        val size = 512
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Red mask base
        p.color = Color.parseColor("#E53935")
        c.drawOval(RectF(76f, 56f, 436f, 456f), p)

        // Dark web lines
        p.color = Color.parseColor("#212121")
        p.style = Paint.Style.STROKE
        p.strokeWidth = 6f
        val cx = size / 2f
        val cy = size / 2f
        for (i in 0 until 12) {
            val angle = Math.toRadians(i * 30.0)
            c.drawLine(
                cx, cy,
                (cx + 185 * Math.cos(angle)).toFloat(),
                (cy + 205 * Math.sin(angle)).toFloat(),
                p
            )
        }
        c.drawOval(RectF(140f, 130f, 372f, 382f), p)
        c.drawOval(RectF(195f, 195f, 317f, 317f), p)

        // Left & Right White Hero Eyes with black border
        val leftEye = Path().apply {
            moveTo(118f, 200f)
            quadTo(175f, 150f, 232f, 215f)
            quadTo(175f, 255f, 118f, 200f)
            close()
        }
        val rightEye = Path().apply {
            moveTo(394f, 200f)
            quadTo(337f, 150f, 280f, 215f)
            quadTo(337f, 255f, 394f, 200f)
            close()
        }

        p.style = Paint.Style.FILL
        p.color = Color.BLACK
        c.drawPath(leftEye, p)
        c.drawPath(rightEye, p)

        p.color = Color.WHITE
        p.style = Paint.Style.FILL
        val leftInner = Path().apply {
            moveTo(132f, 200f)
            quadTo(175f, 164f, 218f, 210f)
            quadTo(175f, 240f, 132f, 200f)
            close()
        }
        val rightInner = Path().apply {
            moveTo(380f, 200f)
            quadTo(337f, 164f, 294f, 210f)
            quadTo(337f, 240f, 380f, 200f)
            close()
        }
        c.drawPath(leftInner, p)
        c.drawPath(rightInner, p)

        return bmp
    }

    private fun drawBlueCapeHeroMask(): Bitmap {
        val size = 512
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Blue domino mask
        p.color = Color.parseColor("#1E88E5")
        val maskPath = Path().apply {
            moveTo(64f, 195f)
            quadTo(155f, 145f, 256f, 185f)
            quadTo(357f, 145f, 448f, 195f)
            quadTo(415f, 275f, 320f, 265f)
            quadTo(256f, 245f, 192f, 265f)
            quadTo(97f, 275f, 64f, 195f)
            close()
        }
        c.drawPath(maskPath, p)

        p.style = Paint.Style.STROKE
        p.strokeWidth = 8f
        p.color = Color.parseColor("#FFD600")
        c.drawPath(maskPath, p)

        // Glowing eye cutouts
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        c.drawOval(RectF(122f, 192f, 208f, 232f), p)
        c.drawOval(RectF(304f, 192f, 390f, 232f), p)

        return bmp
    }

    private fun drawCyberVisorMask(): Bitmap {
        val size = 512
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Visor frame
        p.color = Color.parseColor("#E6141824")
        c.drawRoundRect(RectF(66f, 185f, 446f, 272f), 28f, 28f, p)

        // Neon cyan visor glow
        p.style = Paint.Style.STROKE
        p.strokeWidth = 9f
        p.color = Color.parseColor("#00E5FF")
        c.drawRoundRect(RectF(66f, 185f, 446f, 272f), 28f, 28f, p)

        // Horizontal scanner line
        p.strokeWidth = 5f
        p.color = Color.parseColor("#FF4081")
        c.drawLine(90f, 228f, 422f, 228f, p)

        return bmp
    }
}