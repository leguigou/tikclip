package fr.tikclip.direct

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import fr.tikclip.Settings
import fr.tikclip.ui.Glyph
import fr.tikclip.ui.GlyphDrawable
import fr.tikclip.ui.Kit
import fr.tikclip.ui.LikeEffect
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Profil complet d’un compte TikTok, comme dans l’app TikTok : photo, nom, compteurs, bio, Suivre,
 * puis la grille des vidéos qui se charge petit à petit en descendant.
 * Tout est gardé dans profiles.db : la page s’ouvre aussitôt avec ce qui est connu, puis ne télécharge que les nouveautés.
 */
class ProfileActivity : Activity() {
    private val kit by lazy { Kit(this) }
    private val profiles by lazy { Profiles(this) }
    private val channels by lazy { Channels(this) }
    private val search by lazy { ChannelSearch(this, kit, channels, { emptyList() }, { }, { }) }
    private lateinit var name: String
    private var current: String? = null
    private lateinit var body: LinearLayout
    private lateinit var header: LinearLayout
    private lateinit var grid: LinearLayout
    private lateinit var footer: LinearLayout
    private lateinit var status: TextView
    private var account: Account? = null
    private var clips = emptyList<Clip>()
    private var shown = 0
    private var fetching = false
    private var failed: String? = null
    private var tileSize = 0

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Settings.themed(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LikeEffect.force = Settings(this).animations
        name = intent.getStringExtra(EXTRA_NAME) ?: run { finish(); return }
        current = intent.getStringExtra(EXTRA_CURRENT)
        val open = FrameLayout(this).apply {
            background = kit.ripple(ColorDrawable(Color.TRANSPARENT), 12)
            contentDescription = "Ouvrir dans TikTok"
            isFocusable = true
            addView(kit.icon(Glyph.EXTERNAL, kit.ink), FrameLayout.LayoutParams(kit.dp(22), kit.dp(22), Gravity.CENTER))
            setOnClickListener {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.tiktok.com/@$name"))) }
            }
            layoutParams = LinearLayout.LayoutParams(kit.dp(44), kit.dp(44))
        }
        body = kit.page("@$name", null, open)
        header = kit.column()
        body.addView(header, LinearLayout.LayoutParams(-1, -2))
        grid = kit.column()
        body.addView(grid, LinearLayout.LayoutParams(-1, -2).apply { topMargin = kit.dp(12) })
        footer = kit.column().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, kit.dp(16), 0, kit.dp(16)) }
        body.addView(footer, LinearLayout.LayoutParams(-1, -2))
        tileSize = (resources.displayMetrics.widthPixels - kit.dp(32) - 2 * kit.dp(3)) / 3
        // Défilement : à l’approche du bas, on affiche la suite (d’abord depuis la base, puis depuis TikTok).
        (body.parent as ScrollView).setOnScrollChangeListener { v, _, y, _, _ ->
            val scroll = v as ScrollView
            if (y + scroll.height >= body.height - kit.dp(600)) more()
        }
        account = profiles.account(name)
        clips = profiles.clips(name)
        renderHeader()
        more()
        // Profil relu il y a moins de 15 min (ici ou par la mise à jour des comptes) : pas de nouvelle requête.
        val known = account
        if (known == null || clips.isEmpty() || known.secUid == null || System.currentTimeMillis() - known.updated > 15 * 60_000L) refresh()
    }

    // ——— Fiche ———

    private fun renderHeader() {
        header.removeAllViews()
        val a = account
        val known = channels.all().firstOrNull { it.name == name }
        // Bandeau : TikTok n’a pas de bannière de profil, on compose celle-ci avec les miniatures des dernières vidéos.
        header.addView(banner(), LinearLayout.LayoutParams(-1, kit.dp(136)).apply { topMargin = kit.dp(4) })
        val top = kit.row().apply { gravity = Gravity.TOP }
        val names = kit.column().apply { setPadding(0, kit.dp(56), 0, 0) }
        names.addView(kit.label(a?.title ?: known?.title ?: name, 26, kit.ink, true).apply {
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            if (a?.verified == true) {
                setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, GlyphDrawable(Glyph.CHECK, kit.accent, kit.dp(20)), null)
                compoundDrawablePadding = kit.dp(6)
            }
        }, LinearLayout.LayoutParams(-2, -2))
        names.addView(kit.label("@$name", 15, kit.muted).apply { setPadding(0, kit.dp(2), 0, kit.dp(14)) })
        val stats = kit.row()
        fun stat(value: Long?, label: String) = kit.column().apply {
            addView(kit.label(value?.let(ChannelSearch::compact) ?: "–", 19, kit.ink, true))
            addView(kit.label(label, 13, kit.muted))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        stats.addView(stat(a?.following, "Suivis"))
        stats.addView(stat(a?.followers ?: known?.followers, "Abonnés"))
        stats.addView(stat(a?.likes, "J’aime"))
        names.addView(stats)
        top.addView(names, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = kit.dp(12) })
        // Photo cerclée qui chevauche le bas du bandeau.
        val ring = FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(kit.ground) }
            setPadding(kit.dp(4), kit.dp(4), kit.dp(4), kit.dp(4))
            addView(search.avatar(name, a?.avatar ?: known?.avatar, 96), FrameLayout.LayoutParams(-1, -1))
            // Photo en grand, avec le bouton disquette pour l’enregistrer.
            contentDescription = "Voir la photo de profil en grand"
            isFocusable = true
            setOnClickListener { AvatarViewer.show(this@ProfileActivity, kit, name, a?.avatar ?: known?.avatar) }
        }
        top.addView(ring, LinearLayout.LayoutParams(kit.dp(104), kit.dp(104)))
        header.addView(top, LinearLayout.LayoutParams(-1, -2).apply { topMargin = -kit.dp(52) })

        val actions = kit.row().apply { setPadding(0, kit.dp(16), 0, 0) }
        actions.addView(search.followButton(name, a?.let { Profile(it.name, it.title, it.avatar, it.followers, emptyList()) }),
            LinearLayout.LayoutParams(0, kit.dp(44), 1f).apply { marginEnd = kit.dp(8) })
        actions.addView(kit.button("▶  Tout lire") { clips.firstOrNull()?.let { play(it) } }.apply {
            minHeight = kit.dp(44); gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, kit.dp(44), 1f))
        header.addView(actions)
        a?.bio?.takeIf { it.isNotBlank() }?.let {
            header.addView(kit.label(it, 14, kit.ink).apply { setPadding(0, kit.dp(14), 0, 0); setLineSpacing(0f, 1.15f) })
        }
        status = kit.label("", 12, kit.muted).apply { setPadding(0, kit.dp(12), 0, 0) }
        header.addView(status)
        showStatus()
    }

    /** Bandeau : jusqu’à 3 miniatures récentes, légèrement floutées et assombries ; dégradé violet → rose sinon. */
    private fun banner(): View {
        val frame = FrameLayout(this).apply {
            background = kit.gradient(20)
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, kit.dp(20).toFloat())
            }
        }
        val picks = clips.filter { !it.pinned }.ifEmpty { clips }.take(3)
        if (picks.isNotEmpty()) {
            val strip = LinearLayout(this)
            picks.forEach { clip ->
                val image = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    if (android.os.Build.VERSION.SDK_INT >= 31)
                        setRenderEffect(android.graphics.RenderEffect.createBlurEffect(6f, 6f, android.graphics.Shader.TileMode.CLAMP))
                }
                cover(clip, image)
                strip.addView(image, LinearLayout.LayoutParams(0, -1, 1f))
            }
            frame.addView(strip, FrameLayout.LayoutParams(-1, -1))
        }
        frame.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x22000000, 0x88000000.toInt()))
        }, FrameLayout.LayoutParams(-1, -1))
        return frame
    }

    private fun showStatus(text: String? = null) {
        val a = account
        status.text = text ?: listOfNotNull(
            "${clips.size} vidéo${if (clips.size > 1) "s" else ""} enregistrée${if (clips.size > 1) "s" else ""}" +
                (a?.videos?.takeIf { it > 0 }?.let { " sur $it" } ?: ""),
            a?.let { "mis à jour ${ago(it.updated)}" }
        ).joinToString(" · ")
    }

    private fun ago(ms: Long): String {
        val minutes = (System.currentTimeMillis() - ms) / 60_000
        return when {
            minutes < 1 -> "à l’instant"
            minutes < 60 -> "il y a $minutes min"
            minutes < 48 * 60 -> "il y a ${minutes / 60} h"
            else -> "il y a ${minutes / 1440} j"
        }
    }

    // ——— Mises à jour ———

    /** Relit la fiche puis les vidéos les plus récentes, jusqu’à retrouver celles déjà enregistrées. */
    private fun refresh() {
        fetching = true
        showStatus(if (clips.isEmpty()) "Chargement du profil…" else "Recherche des nouveautés…")
        footerState()
        work.execute {
            val result = runCatching {
                val old = profiles.account(name)
                var fresh = Profiles.fetchAccount(this, name, true)
                if (fresh.secUid == null && old?.secUid != null) fresh = fresh.copy(secUid = old.secUid)
                profiles.saveAccount(fresh)
                if (channels.isFollowed(name)) channels.follow(name, Profile(name, fresh.title, fresh.avatar, fresh.followers, emptyList()))
                if (fresh.secUid == null) return@runCatching "hidden"
                var page = Profiles.fetchClips(this, fresh, 0, true)
                var added = profiles.saveClips(page.items)
                if (old == null || old.cursor == 0L) profiles.progress(name, page.cursor, !page.more)
                else {
                    // Nouveautés : on continue tant que toute la page est nouvelle (5 pages au plus).
                    var pages = 1
                    while (page.items.isNotEmpty() && added.size == page.items.size && page.more && pages++ < 5) {
                        page = Profiles.fetchClips(this, fresh, page.cursor, true)
                        added = profiles.saveClips(page.items)
                    }
                }
                "ok"
            }.getOrElse { android.util.Log.w("Profile", it.javaClass.simpleName); "error" }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                fetching = false
                failed = if (result == "ok") null else result
                val before = clips.map { it.id }.toSet()
                account = profiles.account(name)
                clips = profiles.clips(name)
                val newer = clips.count { it.id !in before }
                renderHeader()
                regrid(maxOf(shown + newer, PAGE))
                if (result == "ok" && before.isNotEmpty() && newer > 0)
                    kit.actionBanner("$newer nouvelle${if (newer > 1) "s" else ""} vidéo${if (newer > 1) "s" else ""}", "@$name", "OK", Glyph.SPARK, {})
            }
        }
    }

    /** Suite de la grille : 18 vignettes de plus depuis la base, ou une page de plus depuis TikTok. */
    private fun more() {
        if (shown < clips.size) { append(minOf(clips.size, shown + PAGE)); return }
        val a = account ?: return
        if (fetching || a.complete || a.secUid == null || a.cursor == 0L || failed != null) { footerState(); return }
        fetching = true
        footerState()
        work.execute {
            val ok = runCatching {
                var cursor = a.cursor
                var page: ClipPage
                var tries = 0
                // Une semaine sans vidéo renvoie une page vide : on recule encore un peu.
                do {
                    page = Profiles.fetchClips(this, a, cursor, true)
                    profiles.saveClips(page.items)
                    cursor = page.cursor
                } while (page.items.isEmpty() && page.more && ++tries < 6)
                profiles.progress(name, cursor, !page.more)
            }.isSuccess
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                fetching = false
                failed = if (ok) null else "error"
                account = profiles.account(name)
                clips = profiles.clips(name)
                showStatus()
                if (shown < clips.size) append(minOf(clips.size, shown + PAGE)) else footerState()
            }
        }
    }

    private fun footerState() {
        footer.removeAllViews()
        val a = account
        when {
            fetching -> footer.addView(android.widget.ProgressBar(this).apply { isIndeterminate = true },
                LinearLayout.LayoutParams(kit.dp(32), kit.dp(32)))
            failed == "hidden" -> {
                footer.addView(kit.label(if (TikTokAccount.connected(this))
                    "TikTok ne montre pas les vidéos de ce compte, même avec ta session (compte privé non suivi, ou restreint)."
                else "TikTok ne montre pas les vidéos de ce compte sans connexion. Connecte ton compte TikTok pour voir les comptes réservés aux adultes ou aux abonnés.",
                    14, kit.muted).apply { gravity = Gravity.CENTER })
                if (!TikTokAccount.connected(this)) footer.addView(kit.button("Se connecter à TikTok", true) {
                    startActivityForResult(Intent(this, LoginActivity::class.java), LOGIN)
                }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = kit.dp(12) })
            }
            failed != null -> {
                footer.addView(kit.label("TikTok ne répond pas pour l’instant.", 14, kit.muted).apply { gravity = Gravity.CENTER })
                footer.addView(kit.button("Réessayer") { failed = null; if (account?.cursor == 0L || clips.isEmpty()) refresh() else more() },
                    LinearLayout.LayoutParams(-2, -2).apply { topMargin = kit.dp(10) })
            }
            shown < clips.size -> Unit
            a?.complete == true && clips.isNotEmpty() -> footer.addView(kit.label("Toutes les vidéos sont chargées", 13, kit.muted))
            clips.isEmpty() && a != null && a.secUid != null -> footer.addView(kit.label("Aucune vidéo publique", 14, kit.muted))
        }
    }

    // ——— Grille ———

    private fun regrid(count: Int) {
        grid.removeAllViews()
        shown = 0
        append(minOf(clips.size, count))
    }

    private fun append(count: Int) {
        val gap = kit.dp(3)
        while (shown < count) {
            val row = (grid.getChildAt(grid.childCount - 1) as? LinearLayout)?.takeIf { it.childCount < 3 }
                ?: LinearLayout(this).also { grid.addView(it, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = gap }) }
            val i = shown++
            row.addView(tile(clips[i], i), LinearLayout.LayoutParams(tileSize, tileSize * 4 / 3).apply { if (row.childCount < 2) marginEnd = gap })
        }
        footerState()
    }

    private fun tile(clip: Clip, index: Int): View {
        val tile = FrameLayout(this).apply {
            background = kit.rounded(if (kit.night) 0xFF26263A.toInt() else 0xFFE6E2F2.toInt(), 6)
            clipToOutline = true
            isFocusable = true
            contentDescription = "Lire la vidéo" + (clip.views?.let { ", ${ChannelSearch.compact(it)} vues" } ?: "")
            foreground = kit.ripple(ColorDrawable(Color.TRANSPARENT), 6)
            setOnClickListener { play(clip) }
        }
        val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        tile.addView(image, FrameLayout.LayoutParams(-1, -1))
        cover(clip, image)
        tile.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0x88000000.toInt(), 0))
        }, FrameLayout.LayoutParams(-1, kit.dp(44), Gravity.BOTTOM))
        clip.views?.let {
            tile.addView(kit.label(ChannelSearch.compact(it), 13, Color.WHITE, true).apply {
                setCompoundDrawablesRelativeWithIntrinsicBounds(GlyphDrawable(Glyph.PLAY, Color.WHITE, kit.dp(14)), null, null, null)
                compoundDrawablePadding = kit.dp(3)
                setShadowLayer(kit.dp(3).toFloat(), 0f, kit.dp(1).toFloat(), 0x99000000.toInt())
            }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(kit.dp(6), 0, 0, kit.dp(5)) })
        }
        if (clip.pinned) tile.addView(kit.label("Épinglée", 11, Color.WHITE, true).apply {
            setPadding(kit.dp(6), kit.dp(2), kit.dp(6), kit.dp(2))
            background = kit.rounded(0xFFF0306B.toInt(), 6)
        }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(kit.dp(5), kit.dp(5), 0, 0) })
        if (clip.url == current) {
            tile.foreground = GradientDrawable().apply { setStroke(kit.dp(3), kit.accentEnd); cornerRadius = kit.dp(6).toFloat() }
            tile.addView(kit.label("Vient d’être vue", 11, Color.WHITE, true).apply {
                setPadding(kit.dp(6), kit.dp(2), kit.dp(6), kit.dp(2))
                background = kit.rounded(kit.accent, 6)
            }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, kit.dp(5), kit.dp(5), 0) })
        }
        if (LikeEffect.animate() && index % PAGE < 12) {
            tile.alpha = 0f
            tile.animate().alpha(1f).setStartDelay((index % PAGE) * 25L).setDuration(200).start()
        }
        return tile
    }

    /** Couverture : mémoire, puis fichier enregistré, puis TikTok (gardée ensuite sur le téléphone). */
    private fun cover(clip: Clip, image: ImageView) {
        covers.get(clip.id)?.let { image.setImageBitmap(it); return }
        val file = File(File(cacheDir, "covers").apply { mkdirs() }, "${clip.id}.jpg")
        image.tag = clip.id
        images.execute {
            var bitmap = if (file.isFile) runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull() else null
            if (bitmap != null) fr.tikclip.Storage.touch(file)
            if (bitmap == null && clip.cover != null) bitmap = runCatching {
                val conn = URL(clip.cover).openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 5000; conn.readTimeout = 8000
                    val raw = conn.inputStream.use { BitmapFactory.decodeStream(it) } ?: return@runCatching null
                    // Réduite à la taille d’une vignette avant d’être enregistrée.
                    val w = 270
                    val scaled = Bitmap.createScaledBitmap(raw, w, (w * raw.height / raw.width.toFloat()).toInt().coerceAtLeast(1), true)
                    file.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 80, it) }
                    scaled
                } finally { conn.disconnect() }
            }.getOrNull()
            bitmap ?: return@execute
            covers.put(clip.id, bitmap)
            runOnUiThread { if (image.tag == clip.id) image.setImageBitmap(bitmap) }
        }
    }

    // ——— Lecture ———

    private fun play(clip: Clip) {
        setResult(RESULT_OK, Intent()
            .putExtra(EXTRA_NAME, name)
            .putStringArrayListExtra(EXTRA_URLS, ArrayList(clips.map { it.url }))
            .putExtra(EXTRA_START, clip.url))
        finish()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == LOGIN && resultCode == RESULT_OK) { failed = null; refresh() }
    }

    companion object {
        const val EXTRA_NAME = "name"
        const val EXTRA_URLS = "urls"
        const val EXTRA_START = "start"
        const val EXTRA_CURRENT = "current"
        private const val PAGE = 18
        private const val LOGIN = 40
        private val work = Executors.newSingleThreadExecutor()
        private val images = Executors.newFixedThreadPool(3)
        private val covers = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        }
        /** Couvertures des profils en mémoire vive (octets). */
        fun memoryBytes() = covers.size().toLong()
        fun evict() = covers.evictAll()
    }
}
