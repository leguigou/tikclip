package fr.tikclip.direct

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import fr.tikclip.Settings
import fr.tikclip.ui.Glyph
import fr.tikclip.ui.GlyphDrawable
import fr.tikclip.ui.Kit
import fr.tikclip.ui.LikeEffect
import java.util.concurrent.Executors

/**
 * Page « Mes j’aime » : les vidéos aimées avec le cœur, en grille de vignettes, de la plus récente à la plus ancienne.
 * Toucher une vignette relit les vidéos aimées à partir de celle-ci. Appui long : retirer le J’aime.
 */
class LikesActivity : Activity() {
    private val kit by lazy { Kit(this) }
    private val likes by lazy { Likes(this) }
    private lateinit var body: LinearLayout

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Settings.themed(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LikeEffect.force = Settings(this).animations
        val play = FrameLayout(this).apply {
            background = kit.ripple(kit.gradient(), Kit.PILL)
            contentDescription = "Tout lire"
            isFocusable = true
            addView(kit.icon(Glyph.PLAY, Color.WHITE), FrameLayout.LayoutParams(kit.dp(20), kit.dp(20), Gravity.CENTER))
            setOnClickListener { likes.all().firstOrNull()?.let { watch(it.url) } }
            layoutParams = LinearLayout.LayoutParams(kit.dp(44), kit.dp(44))
        }
        body = kit.page("Mes j’aime", "", play)
        render()
    }

    override fun onDestroy() {
        thumbs.execute { likes.forget() }
        super.onDestroy()
    }

    private fun watch(url: String) {
        setResult(RESULT_OK, Intent().putExtra(EXTRA_URL, url))
        finish()
    }

    private fun render() {
        val all = likes.all()
        window.decorView.findViewWithTag<android.widget.TextView>("subtitle")?.text = when (all.size) {
            0 -> "Aucune vidéo aimée"
            1 -> "1 vidéo · enregistrée sur ce téléphone"
            else -> "${all.size} vidéos · enregistrées sur ce téléphone"
        }
        body.removeAllViews()
        if (all.isEmpty()) { empty(); return }
        body.addView(kit.label("Touche une vignette pour la revoir. Appui long pour retirer le J’aime.", 13, kit.muted).apply {
            setPadding(kit.dp(2), 0, 0, kit.dp(10))
        })
        // Grille de 3 colonnes au format vertical 9:16, comme un profil TikTok.
        val gap = kit.dp(6)
        val size = (resources.displayMetrics.widthPixels - kit.dp(32) - 2 * gap) / 3
        all.chunked(3).forEachIndexed { r, line ->
            val row = LinearLayout(this)
            line.forEachIndexed { c, like ->
                row.addView(tile(like, r * 3 + c), LinearLayout.LayoutParams(size, size * 16 / 9).apply { if (c < 2) marginEnd = gap })
            }
            body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = gap })
        }
    }

    private fun tile(like: Like, index: Int): View {
        val tile = FrameLayout(this).apply {
            background = kit.rounded(if (kit.night) 0xFF26263A.toInt() else 0xFFE6E2F2.toInt(), 14)
            clipToOutline = true
            isFocusable = true
            contentDescription = "Revoir la vidéo de @${like.author}"
            foreground = kit.ripple(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT), 14)
            setOnClickListener { watch(like.url) }
            setOnLongClickListener { remove(like, this); true }
        }
        val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        tile.addView(image, FrameLayout.LayoutParams(-1, -1))
        if (like.thumb == null) tile.addView(kit.icon(Glyph.PLAY, kit.muted), FrameLayout.LayoutParams(kit.dp(28), kit.dp(28), Gravity.CENTER))
        else thumbs.execute {
            val bitmap = runCatching { BitmapFactory.decodeFile(like.thumb.path) }.getOrNull()
            runOnUiThread { if (bitmap != null && !isDestroyed) image.setImageBitmap(bitmap) }
        }
        tile.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0x99000000.toInt(), 0))
        }, FrameLayout.LayoutParams(-1, kit.dp(56), Gravity.BOTTOM))
        tile.addView(kit.label("@${like.author}", 12, Color.WHITE, true).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(kit.dp(3).toFloat(), 0f, kit.dp(1).toFloat(), 0x99000000.toInt())
        }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(kit.dp(8), 0, kit.dp(8), kit.dp(6)) })
        tile.addView(ImageView(this).apply { setImageDrawable(GlyphDrawable(Glyph.HEART_FILLED, 0xFFF0306B.toInt())) },
            FrameLayout.LayoutParams(kit.dp(18), kit.dp(18), Gravity.TOP or Gravity.END).apply { setMargins(0, kit.dp(6), kit.dp(6), 0) })
        if (LikeEffect.animate() && index < 15) {
            tile.alpha = 0f
            tile.scaleX = .92f; tile.scaleY = .92f
            tile.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(index * 30L).setDuration(220).start()
        }
        return tile
    }

    private fun remove(like: Like, tile: View) {
        kit.sheet(Glyph.HEART, "Retirer le J’aime ?", "La vidéo de @${like.author} ne sera plus dans « Mes j’aime ».", "Retirer") {
            LikeEffect.play(tile, false, kit.effectColors(), kit.muted)
            likes.unlike(like.id)
            tile.animate().alpha(0f).scaleX(.8f).scaleY(.8f).setDuration(220).withEndAction { render() }.start()
            kit.actionBanner("J’aime retiré", "@${like.author}", "Annuler", Glyph.BACK, {
                likes.like(like.id, like.url, like.author, like.added); render()
            })
            true
        }
    }

    private fun empty() {
        val box = kit.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(kit.dp(24), kit.dp(48), kit.dp(24), kit.dp(24))
        }
        box.addView(kit.badge(Glyph.HEART, 72), LinearLayout.LayoutParams(kit.dp(72), kit.dp(72)))
        box.addView(kit.label("Aucune vidéo aimée pour l’instant", 18, kit.ink, true).apply {
            gravity = Gravity.CENTER; setPadding(0, kit.dp(16), 0, kit.dp(6))
        })
        box.addView(kit.label("Touche le cœur à droite d’une vidéo pour la retrouver ici et la revoir quand tu veux.",
            14, kit.muted).apply { gravity = Gravity.CENTER })
        body.addView(box, LinearLayout.LayoutParams(-1, -2))
    }

    companion object {
        const val EXTRA_URL = "url"
        private val thumbs = Executors.newSingleThreadExecutor()
    }
}
