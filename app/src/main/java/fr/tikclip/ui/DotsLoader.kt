package fr.tikclip.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Chargement façon TikTok : une boule rose et une boule turquoise qui tournent l’une autour de l’autre
 * et échangent leur place, celle de devant un peu plus grosse. Remplace la roue de chargement d’Android.
 */
internal class DotsLoader(context: Context) : View(context) {
    private val red = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = RED }
    private val cyan = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CYAN }
    private val start = SystemClock.uptimeMillis()

    init { contentDescription = "Chargement" }

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val radius = size * .16f
        val reach = size * .17f
        val t = ((SystemClock.uptimeMillis() - start) % PERIOD) / PERIOD.toFloat()
        val angle = 2 * PI * t
        val cx = width / 2f
        val cy = height / 2f
        // Rose : de gauche à droite en passant devant ; turquoise : l’inverse, en passant derrière.
        val x = (-cos(angle) * reach).toFloat()
        val depth = sin(angle).toFloat()
        val redScale = 1f + .12f * depth
        val cyanScale = 1f - .12f * depth
        fun red() = canvas.drawCircle(cx + x, cy, radius * redScale, red)
        fun cyan() = canvas.drawCircle(cx - x, cy, radius * cyanScale, cyan)
        if (depth >= 0) { cyan(); red() } else { red(); cyan() }
        if (isShown) postInvalidateOnAnimation()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) invalidate()
    }

    companion object {
        const val RED = 0xFFFE2C55.toInt()
        const val CYAN = 0xFF25F4EE.toInt()
        private const val PERIOD = 900L
    }
}
