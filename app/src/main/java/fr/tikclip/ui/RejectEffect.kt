package fr.tikclip.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Effet « pas intéressé » (pouce vers le bas), à l’opposé de la gerbe du cœur :
 *  1. le pouce s’enfonce, devient rouge et secoue la tête (« non »), un anneau rouge se resserre, vibration de refus ;
 *  2. la photo du créateur passe en gris, un trait rouge la barre, puis elle s’efface ;
 *  3. la vidéo s’éteint en noir et blanc, s’assombrit et glisse vers le bas avant la suivante.
 * Comme [LikeEffect], l’effet suit l’horloge réelle image par image (pas de ValueAnimator coupé par Android).
 */
internal object RejectEffect {
    private const val RED = 0xFFE0245E.toInt()
    private const val DURATION = 720L

    fun play(button: View, icon: android.widget.ImageView, avatar: View?, video: TextureView, done: () -> Unit) {
        button.performHapticFeedback(HapticFeedbackConstants.REJECT)
        val root = button.rootView.findViewById<ViewGroup>(android.R.id.content)
        if (!LikeEffect.animate() || root == null || !button.isAttachedToWindow || root.width == 0) { done(); return }
        icon.setImageDrawable(GlyphDrawable(Glyph.DISLIKE, RED))

        fun bounds(view: View): RectF {
            val at = IntArray(2).also(view::getLocationInWindow)
            val origin = IntArray(2).also(root::getLocationInWindow)
            val x = (at[0] - origin[0]).toFloat()
            val y = (at[1] - origin[1]).toFloat()
            return RectF(x, y, x + view.width, y + view.height)
        }
        val thumb = bounds(button)
        val face = avatar?.takeIf { it.visibility == View.VISIBLE && it.width > 0 }?.let { a ->
            // La photo occupe le haut du support (48 dp) ; le trait la barre en diagonale.
            val r = bounds(a)
            RectF(r.left, r.top, r.right, r.top + min(r.width(), r.height()))
        }
        val overlay = Overlay(root.context, thumb, face)
        root.addView(overlay, ViewGroup.LayoutParams(-1, -1))

        val avatarPaint = Paint()
        val videoPaint = Paint()
        avatar?.setLayerType(View.LAYER_TYPE_HARDWARE, avatarPaint)
        val start = SystemClock.uptimeMillis()
        val travel = video.height * .35f

        fun finish() {
            root.removeView(overlay)
            button.scaleX = 1f; button.scaleY = 1f; button.translationX = 0f
            icon.setImageDrawable(GlyphDrawable(Glyph.DISLIKE, android.graphics.Color.WHITE))
            avatar?.apply { alpha = 1f; setLayerType(View.LAYER_TYPE_NONE, null) }
            video.setLayerPaint(null)
            video.translationY = 0f
            done()
        }

        val frame = object : Runnable {
            override fun run() {
                val t = SystemClock.uptimeMillis() - start
                fun part(from: Long, to: Long) = ((t - from).toFloat() / (to - from)).coerceIn(0f, 1f)
                // 1. Pouce : s’enfonce, puis secoue de gauche à droite en s’amortissant.
                val press = part(0, 110)
                val release = part(110, 420)
                val scale = if (t < 110) 1f - .2f * press else .8f + .2f * release
                button.scaleX = scale; button.scaleY = scale
                button.translationX = if (t in 110..460) (sin(release * 4 * PI) * (1 - release) * button.width * .18f).toFloat() else 0f
                overlay.ring = part(0, 380)
                // 2. Photo du créateur : grise, barrée, puis effacée.
                avatar?.let {
                    avatarPaint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1f - part(0, 260)) })
                    it.setLayerPaint(avatarPaint)
                    it.alpha = 1f - part(380, 600)
                }
                overlay.slash = part(120, 340)
                overlay.slashAlpha = 1f - part(380, 600)
                // 3. Vidéo : noir et blanc, plus sombre, puis glisse vers le bas.
                val fade = part(140, 440)
                val light = 1f - .45f * fade
                videoPaint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply {
                    setSaturation(1f - fade)
                    postConcat(ColorMatrix().apply { setScale(light, light, light, 1f) })
                })
                video.setLayerPaint(videoPaint)
                val drop = part(420, DURATION)
                video.translationY = travel * drop * drop
                video.alpha = min(video.alpha, 1f - drop)
                overlay.invalidate()
                if (t < DURATION && overlay.isAttachedToWindow) root.postOnAnimation(this) else finish()
            }
        }
        root.postOnAnimation(frame)
    }

    /** Anneau rouge qui se resserre sur le pouce, et trait rouge en travers de la photo. */
    private class Overlay(context: Context, val thumb: RectF, val face: RectF?) : View(context) {
        var ring = 0f
        var slash = 0f
        var slashAlpha = 1f
        private val density = context.resources.displayMetrics.density
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = RED }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = RED; strokeCap = Paint.Cap.ROUND }

        init {
            isClickable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas) {
            if (ring in 0.001f..0.999f) {
                val r = thumb.width() / 2
                stroke.strokeWidth = density * (1.5f + 3f * ring)
                stroke.alpha = (255 * (1 - ring)).toInt()
                canvas.drawCircle(thumb.centerX(), thumb.centerY(), r * (2.4f - 1.4f * ring), stroke)
            }
            val f = face ?: return
            if (slash > 0f && slashAlpha > 0f) {
                val inset = f.width() * .12f
                line.strokeWidth = max(3f, density * 3.5f)
                line.alpha = (255 * slashAlpha).toInt()
                val x0 = f.left + inset
                val y0 = f.top + inset
                canvas.drawLine(x0, y0, x0 + (f.width() - 2 * inset) * slash, y0 + (f.height() - 2 * inset) * slash, line)
            }
        }
    }
}
