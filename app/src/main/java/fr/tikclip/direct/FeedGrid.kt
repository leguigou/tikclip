package fr.tikclip.direct

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import fr.tikclip.feed.Links
import fr.tikclip.ui.Glyph
import fr.tikclip.ui.GlyphDrawable
import fr.tikclip.ui.Kit
import fr.tikclip.ui.LikeEffect
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Grille des miniatures, comme DigTube : deux vidéos par ligne, défilement infini (24 miniatures de plus en descendant,
 * puis la suite demandée à TikTok). Toucher une miniature la lit dans le lecteur. Posée par-dessus le lecteur, fermée par Retour.
 */
internal class FeedGrid(
    private val activity: Activity,
    private val kit: Kit,
    private val host: FrameLayout,
    private val clips: () -> List<String>,
    private val current: () -> Int,
    private val title: () -> String,
    private val loading: () -> Boolean,
    private val more: () -> Unit,
    private val pick: (Int) -> Unit,
    private val seen: (String) -> Boolean = { false },
    private val subtitleExtra: () -> String? = { null },
) {
    private var limit = STEP
    private var rendered = ArrayList<String>()
    private val profiles by lazy { Profiles(activity) }
    private var panel: FrameLayout? = null
    private lateinit var scroll: ScrollView
    private lateinit var grid: LinearLayout
    private lateinit var subtitle: TextView
    private lateinit var footer: FrameLayout
    private var shown = 0
    private var tileWidth = 0
    val showing get() = panel != null

    fun show() {
        if (panel != null) return
        val root = FrameLayout(activity).apply {
            setBackgroundColor(kit.ground)
            isClickable = true
            setOnApplyWindowInsetsListener { v, i ->
                val bars = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, 0)
                (scroll.getChildAt(0) as View).setPadding(kit.dp(12), kit.dp(4), kit.dp(12), bars.bottom + kit.dp(16))
                WindowInsets.CONSUMED
            }
        }
        val column = kit.column()
        val head = kit.row().apply { setPadding(kit.dp(4), kit.dp(6), kit.dp(12), kit.dp(6)) }
        head.addView(FrameLayout(activity).apply {
            background = kit.ripple(ColorDrawable(Color.TRANSPARENT), 12)
            contentDescription = "Retour à la vidéo"
            isFocusable = true
            addView(kit.icon(Glyph.BACK, kit.ink), FrameLayout.LayoutParams(kit.dp(24), kit.dp(24), Gravity.CENTER))
            setOnClickListener { hide() }
        }, LinearLayout.LayoutParams(kit.dp(48), kit.dp(48)))
        val titles = kit.column().apply { setPadding(kit.dp(4), 0, 0, 0) }
        titles.addView(kit.label(title(), 20, kit.ink, true).apply { isAccessibilityHeading = true })
        subtitle = kit.label("", 13, kit.muted)
        titles.addView(subtitle)
        head.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        column.addView(head)
        grid = kit.column()
        val body = kit.column().apply {
            setPadding(kit.dp(12), kit.dp(4), kit.dp(12), kit.dp(16))
            addView(grid, LinearLayout.LayoutParams(-1, -2))
        }
        footer = FrameLayout(activity)
        body.addView(footer, LinearLayout.LayoutParams(-1, kit.dp(72)))
        scroll = ScrollView(activity).apply {
            addView(body)
            // Défilement infini : à l’approche du bas, le fil charge la suite.
            setOnScrollChangeListener { _, _, y, _, _ -> if (y + height >= body.height - kit.dp(900)) next() }
        }
        column.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(column, FrameLayout.LayoutParams(-1, -1))
        host.addView(root, FrameLayout.LayoutParams(-1, -1))
        panel = root
        tileWidth = (activity.resources.displayMetrics.widthPixels - kit.dp(24) - kit.dp(8)) / 2
        shown = 0
        rendered.clear()
        limit = maxOf(STEP, current() + STEP)
        sync()
        // On ouvre la grille sur la vidéo en cours.
        scroll.post { grid.getChildAt(current() / 2)?.let { scroll.scrollTo(0, (it.top - kit.dp(80)).coerceAtLeast(0)) } }
        if (LikeEffect.animate()) {
            root.alpha = 0f; root.translationY = kit.dp(40).toFloat()
            root.animate().alpha(1f).translationY(0f).setDuration(220).start()
        }
    }

    fun hide() {
        val root = panel ?: return
        panel = null
        root.animate().alpha(0f).translationY(kit.dp(40).toFloat()).setDuration(180).withEndAction { host.removeView(root) }.start()
    }

    /** Fin de la grille atteinte : d’abord les miniatures déjà connues, puis la suite demandée à TikTok. */
    private fun next() {
        if (shown < clips().size) { limit = shown + STEP; sync() } else more()
    }

    /** Ajoute les vidéos arrivées depuis le dernier affichage et met à jour le pied de page. */
    fun sync() {
        if (panel == null) return
        val list = clips()
        // Des nouveautés sont arrivées en tête de liste : on redessine (la position de défilement est gardée).
        if (shown > list.size || list.subList(0, minOf(shown, list.size)) != rendered) { grid.removeAllViews(); shown = 0; rendered.clear() }
        val end = minOf(list.size, maxOf(limit, shown))
        val gap = kit.dp(8)
        while (shown < end) {
            val row = (grid.getChildAt(grid.childCount - 1) as? LinearLayout)?.takeIf { it.childCount < 2 }
                ?: LinearLayout(activity).also { grid.addView(it, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = kit.dp(14) }) }
            val i = shown++
            rendered += list[i]
            row.addView(tile(list[i], i), LinearLayout.LayoutParams(tileWidth, -2).apply { if (row.childCount == 0) marginEnd = gap })
        }
        subtitle.text = "${list.size} vidéo${if (list.size > 1) "s" else ""}" + (subtitleExtra()?.let { " · $it" } ?: "")
        footer.removeAllViews()
        if (list.isEmpty() && !loading()) footer.addView(kit.label("Aucune vidéo pour l’instant. Suis des comptes avec la loupe : leurs vidéos arriveront ici.",
            14, kit.muted).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        if (loading()) footer.addView(ProgressBar(activity).apply { isIndeterminate = true },
            FrameLayout.LayoutParams(kit.dp(32), kit.dp(32), Gravity.CENTER))
        // Pas assez de vidéos pour remplir l’écran : on demande la suite tout de suite.
        scroll.post { if (panel != null && grid.height < scroll.height + kit.dp(400)) next() }
    }

    private fun tile(url: String, index: Int): View {
        val id = Links.id(url) ?: url.substringAfterLast('/')
        val name = url.substringAfter("/@", "").substringBefore("/")
        val box = kit.column().apply {
            isFocusable = true
            contentDescription = "Lire la vidéo de @$name"
            background = kit.ripple(ColorDrawable(Color.TRANSPARENT), 14)
            setOnClickListener { hide(); pick(index) }
        }
        val frame = FrameLayout(activity).apply {
            background = kit.rounded(if (kit.night) 0xFF26263A.toInt() else 0xFFE6E2F2.toInt(), 14)
            clipToOutline = true
        }
        val image = ImageView(activity).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        frame.addView(image, FrameLayout.LayoutParams(-1, -1))
        frame.addView(View(activity).apply {
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0x88000000.toInt(), 0))
        }, FrameLayout.LayoutParams(-1, kit.dp(48), Gravity.BOTTOM))
        val views = kit.label("", 13, Color.WHITE, true).apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(GlyphDrawable(Glyph.PLAY, Color.WHITE, kit.dp(14)), null, null, null)
            compoundDrawablePadding = kit.dp(3)
            setShadowLayer(kit.dp(3).toFloat(), 0f, kit.dp(1).toFloat(), 0x99000000.toInt())
            visibility = View.GONE
        }
        frame.addView(views, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(kit.dp(8), 0, 0, kit.dp(6)) })
        if (index == current()) {
            frame.foreground = GradientDrawable().apply { setStroke(kit.dp(3), kit.accentEnd); cornerRadius = kit.dp(14).toFloat() }
            frame.addView(kit.label("En cours", 11, Color.WHITE, true).apply {
                setPadding(kit.dp(7), kit.dp(2), kit.dp(7), kit.dp(2))
                background = kit.rounded(kit.accent, 8)
            }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(kit.dp(8), kit.dp(8), 0, 0) })
        }
        if (index != current() && seen(id)) {
            image.alpha = .55f
            frame.addView(kit.label("Vue", 11, Color.WHITE, true).apply {
                setPadding(kit.dp(7), kit.dp(2), kit.dp(7), kit.dp(2))
                background = kit.rounded(0xAA000000.toInt(), 8)
            }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, kit.dp(8), kit.dp(8), 0) })
        }
        box.addView(frame, LinearLayout.LayoutParams(-1, tileWidth * 16 / 11))
        box.addView(kit.label("@$name", 14, kit.ink, true).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(kit.dp(2), kit.dp(6), kit.dp(2), 0)
        })
        val text = kit.label("", 13, kit.muted).apply {
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(kit.dp(2), kit.dp(2), kit.dp(2), 0)
        }
        box.addView(text)
        fun show(meta: VideoMeta?) {
            meta?.text?.takeIf { it.isNotBlank() }?.let { text.text = it.trim() }
            meta?.views?.takeIf { it > 0 }?.let { views.text = ChannelSearch.compact(it); views.visibility = View.VISIBLE }
        }
        show(Covers.get(id) ?: profiles.clip(id)?.let { VideoMeta(it.cover, it.text, it.views) })
        load(id, url, image) { activity.runOnUiThread { show(it) } }
        if (LikeEffect.animate() && index >= shown - 6) {
            box.alpha = 0f
            box.animate().alpha(1f).setDuration(200).start()
        }
        return box
    }

    /** Miniature : mémoire, fichier, liste du fil, profiles.db, puis yt-dlp en dernier recours. */
    private fun load(id: String, url: String, image: ImageView, meta: (VideoMeta?) -> Unit) {
        memory.get(id)?.let { image.setImageBitmap(it); return }
        image.tag = id
        val file = File(File(activity.cacheDir, "covers").apply { mkdirs() }, "$id.jpg")
        val known = Covers.get(id)
        val pool = if (file.isFile || known?.cover != null) quick else slow
        pool.execute {
            if (panel == null) return@execute
            var info = Covers.get(id) ?: profiles.clip(id)?.let { VideoMeta(it.cover, it.text, it.views) }
            var bitmap = if (file.isFile) runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull() else null
            if (bitmap != null) fr.tikclip.Storage.touch(file)
            if (bitmap == null && info?.cover == null) {
                info = runCatching { Profiles.fetchThumb(activity, url) }.getOrNull()
                info?.let { Covers.put(id, it.cover, it.text, it.views) }
            }
            if (info != null) meta(info)
            if (bitmap == null) bitmap = info?.cover?.let { download(it, file) }
            bitmap ?: return@execute
            memory.put(id, bitmap)
            activity.runOnUiThread { if (image.tag == id) image.setImageBitmap(bitmap) }
        }
    }

    private fun download(cover: String, file: File): Bitmap? = runCatching {
        val conn = URL(cover).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 5000; conn.readTimeout = 8000
            val raw = conn.inputStream.use { BitmapFactory.decodeStream(it) } ?: return@runCatching null
            val w = 360
            val scaled = Bitmap.createScaledBitmap(raw, w, (w * raw.height / raw.width.toFloat()).toInt().coerceAtLeast(1), true)
            file.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            scaled
        } finally { conn.disconnect() }
    }.getOrNull()

    companion object {
        private const val STEP = 24
        private val quick = Executors.newFixedThreadPool(3)
        private val slow = Executors.newFixedThreadPool(2)
        private val memory = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        }
        /** Images de la grille en mémoire vive (octets). */
        fun memoryBytes() = memory.size().toLong()
        fun evict() = memory.evictAll()
    }
}
