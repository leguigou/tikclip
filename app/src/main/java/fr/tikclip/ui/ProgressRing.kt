package fr.tikclip.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** Anneau d’avancement autour d’un bouton rond : [value] de 0 à 100, -1 tourne sans fin (taille inconnue). */
internal class ProgressRing(context: Context, color: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3f * context.resources.displayMetrics.density
        this.color = color
    }
    private val track = Paint(paint).apply { this.color = 0x44FFFFFF }
    private val box = RectF()
    private var spin = 0f
    var value = 0
        set(v) { field = v; invalidate() }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onDraw(canvas: Canvas) {
        val inset = paint.strokeWidth / 2 + 1
        box.set(inset, inset, width - inset, height - inset)
        canvas.drawOval(box, track)
        if (value < 0) {
            spin = (spin + 8f) % 360f
            canvas.drawArc(box, spin - 90f, 90f, false, paint)
            postInvalidateOnAnimation()
        } else canvas.drawArc(box, -90f, 3.6f * value.coerceIn(0, 100), false, paint)
    }
}
