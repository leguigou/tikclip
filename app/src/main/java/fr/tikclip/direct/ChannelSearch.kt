package fr.tikclip.direct

import android.app.Activity
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import fr.tikclip.ui.Glyph
import fr.tikclip.ui.GlyphDrawable
import fr.tikclip.ui.Kit
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Recherche de comptes TikTok, au style des feuilles de DigTube : champ de recherche, comptes suivis, idées et
 * comptes vus dans le fil filtrés pendant la frappe, et recherche du pseudo exact sur TikTok (profil public).
 * Onglet « Vidéos » (si [videos] est fourni) : recherche de vidéos par mots-clés sur TikTok, recherches récentes et
 * hashtags préférés ; les résultats se lisent dans le fil (page TikTok cachée, au mieux avec le compte connecté).
 */
internal class ChannelSearch(
    private val activity: Activity,
    private val kit: Kit,
    private val channels: Channels,
    private val seen: () -> List<String>,
    private val changed: () -> Unit,
    private val watch: (String) -> Unit,
    private val videos: ((String) -> Unit)? = null,
) {
    private val recent = activity.getSharedPreferences("video-search", android.content.Context.MODE_PRIVATE)
    private fun recents() = recent.getString("recent", "").orEmpty().lines().filter { it.isNotBlank() }
    private fun remember(query: String) = recent.edit()
        .putString("recent", (listOf(query) + recents().filter { !it.equals(query, true) }).take(10).joinToString("\n")).apply()
    private fun forget(query: String) = recent.edit().putString("recent", recents().filter { it != query }.joinToString("\n")).apply()
    private val dp = kit::dp
    private var dialog: Dialog? = null
    private var token = 0

    companion object {
        private val network = Executors.newFixedThreadPool(2)
        private val avatars = object : android.util.LruCache<String, Bitmap>(64) {}
        private val profiles = HashMap<String, Profile>()

        fun compact(count: Long): String = android.icu.text.CompactDecimalFormat.getInstance(
            java.util.Locale.FRENCH, android.icu.text.CompactDecimalFormat.CompactStyle.SHORT).format(count)
    }

    fun show(initial: String = "", startOnVideos: Boolean = false) {
        var onVideos = startOnVideos && videos != null
        dialog?.dismiss()
        val sheet = kit.column().apply {
            background = GradientDrawable().apply {
                setColor(kit.card)
                val r = dp(24).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            setPadding(dp(18), dp(10), dp(18), dp(12))
        }
        val window = Dialog(activity).also { dialog = it }
        sheet.addView(View(activity).apply { background = kit.rounded(kit.line, Kit.PILL) },
            LinearLayout.LayoutParams(dp(40), dp(5)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(12) })
        val head = kit.row()
        head.addView(kit.badge(Glyph.SEARCH, 40), LinearLayout.LayoutParams(dp(40), dp(40)))
        val title = kit.label("", 18, kit.ink, true).apply { isAccessibilityHeading = true }
        val subtitle = kit.label("", 13, kit.muted)
        head.addView(kit.column().apply {
            setPadding(dp(12), 0, 0, 0)
            addView(title)
            addView(subtitle)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(closeButton { window.dismiss() })
        sheet.addView(head)
        // Onglets Comptes / Vidéos, comme les filtres de DigTube.
        val tabs = kit.row().apply {
            background = kit.rounded(kit.surface, 14)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        if (videos != null) sheet.addView(tabs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        val field = kit.input("", initial).apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(GlyphDrawable(Glyph.SEARCH, kit.muted, dp(20)), null, null, null)
            compoundDrawablePadding = dp(10)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
        }
        // Croix pour effacer la saisie, visible dès qu’il y a du texte.
        sheet.addView(kit.clearable(field), LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(14), 0, dp(6)) })
        val list = kit.column()
        val maxHeight = (activity.resources.displayMetrics.heightPixels * .6f).toInt()
        sheet.addView(ScrollView(activity).apply { addView(list) }, LinearLayout.LayoutParams(-1, maxHeight))

        fun searchVideos(query: String) {
            val q = query.trim().replace(Regex("\\s+"), " ")
            if (q.length < 2) { field.error = "Tape au moins 2 caractères"; return }
            if (!q.startsWith("#")) remember(q)
            window.dismiss()
            videos?.invoke(q)
        }

        fun fillVideos(query: String) {
            val q = query.trim()
            if (q.length >= 2) list.addView(actionRow(Glyph.SEARCH, "Chercher « $q »", "Vidéos TikTok pour ces mots-clés") { searchVideos(q) })
            val past = recents().filter { q.isEmpty() || it.contains(q, true) }
            if (past.isNotEmpty()) {
                list.addView(header("Recherches récentes"))
                past.forEach { item ->
                    list.addView(actionRow(Glyph.HISTORY, item, null, remove = { forget(item); list.removeAllViews(); fillVideos(field.text.toString()) }) { searchVideos(item) })
                }
            }
            val tags = Mixer(activity).tagCounts().entries.sortedByDescending { it.value }.map { it.key }
                .filter { q.isEmpty() || it.contains(q.removePrefix("#"), true) }.take(8)
            if (tags.isNotEmpty()) {
                list.addView(header("Tes hashtags"))
                tags.forEach { tag -> list.addView(actionRow(Glyph.SPARK, "#$tag", "Vidéos de ce hashtag") { searchVideos("#$tag") }) }
            }
            if (list.childCount == 0) list.addView(kit.label(
                "Tape des mots-clés, par exemple « recette pâtes » ou « chat drôle ». Les résultats se lisent dans le fil.",
                14, kit.muted).apply { gravity = Gravity.CENTER; setPadding(dp(8), dp(24), dp(8), dp(24)) }, LinearLayout.LayoutParams(-1, -2))
        }

        fun fill(query: String) {
            token++
            list.removeAllViews()
            if (onVideos) { fillVideos(query); return }
            val key = query.trim().removePrefix("@").lowercase()
            val exact = PublicFeed.handle(query)
            val followed = channels.all().filter { key.isEmpty() || key in it.name || it.title?.lowercase()?.contains(key) == true }
            val followedNames = channels.names().toSet()
            val others = (seen() + PublicFeed.ideas).distinct()
                .filter { it !in followedNames && (key.isEmpty() || key in it) }.take(if (key.isEmpty()) 12 else 30)
            if (exact != null && exact !in followedNames) list.addView(lookupRow(exact))
            if (followed.isNotEmpty()) {
                list.addView(header("Mes comptes · ${followed.size}"))
                followed.forEach { list.addView(channelRow(it.name, it.title, it.avatar, it.followers) { fill(field.text.toString()) }) }
            }
            val ideas = others.filter { it != exact }
            if (ideas.isNotEmpty()) {
                list.addView(header(if (key.isEmpty()) "Idées" else "Suggestions"))
                ideas.forEach { name ->
                    val p = profiles[name]
                    list.addView(channelRow(name, p?.title, p?.avatar, p?.followers) { fill(field.text.toString()) })
                }
            }
            if (list.childCount == 0) list.addView(kit.label(
                if (key.isEmpty()) "Ajoute un compte en tapant son pseudo." else "Aucun compte pour « ${query.trim()} ». Vérifie le pseudo.",
                14, kit.muted).apply { gravity = Gravity.CENTER; setPadding(0, dp(24), 0, dp(24)) }, LinearLayout.LayoutParams(-1, -2))
        }
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = fill(s?.toString().orEmpty())
            override fun afterTextChanged(s: Editable?) = Unit
        })
        fun mode() {
            title.text = if (onVideos) "Chercher des vidéos" else "Chercher une chaîne"
            subtitle.text = if (onVideos) "Mots-clés ou #hashtag" else "Pseudo ou lien de profil TikTok"
            field.hint = if (onVideos) "recette pâtes, chat drôle, #astuce…" else "@pseudo ou lien tiktok.com/@…"
            field.error = null
            tabs.removeAllViews()
            listOf(false to "Comptes", true to "Vidéos").forEach { (videosTab, name) ->
                val selected = videosTab == onVideos
                tabs.addView(kit.label(name, 14, if (selected) kit.ground else kit.ink, true).apply {
                    gravity = Gravity.CENTER
                    minHeight = dp(36)
                    background = kit.ripple(kit.rounded(if (selected) kit.ink else kit.surface, 11), 11)
                    isSelected = selected
                    isFocusable = true
                    contentDescription = "Onglet $name"
                    setOnClickListener { if (!selected) { onVideos = videosTab; mode(); fill(field.text.toString()) } }
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }
        mode()
        field.setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            if (onVideos) { searchVideos(field.text.toString()); return@setOnEditorActionListener true }
            val name = PublicFeed.handle(field.text.toString())
            if (name == null) field.error = "Pseudo TikTok invalide" else {
                fill(field.text.toString())
                (list.getChildAt(0) as? LinearLayout)?.takeIf { it.tag == "lookup" }?.performClick()
            }
            true
        }
        fill(initial)
        window.setContentView(sheet)
        window.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(activity.resources.displayMetrics.widthPixels, -2)
            setGravity(Gravity.BOTTOM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(.55f)
            attributes = attributes.apply { windowAnimations = fr.tikclip.R.style.SheetMotion }
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        }
        window.show()
        field.requestFocus()
    }

    private fun closeButton(close: () -> Unit) = FrameLayout(activity).apply {
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x263446a3),
            GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(kit.surface) }, null)
        contentDescription = "Fermer"
        isFocusable = true
        addView(kit.icon(Glyph.CLOSE, kit.ink), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        setOnClickListener { close() }
        layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
    }

    /** Ligne d’action de l’onglet Vidéos : icône, texte, détail, croix pour retirer (recherches récentes). */
    private fun actionRow(glyph: Glyph, text: String, detail: String?, remove: (() -> Unit)? = null, action: () -> Unit) = kit.row().apply {
        minimumHeight = dp(52)
        setPadding(dp(4), dp(6), dp(4), dp(6))
        background = kit.ripple(ColorDrawable(Color.TRANSPARENT), 12)
        isFocusable = true
        addView(FrameLayout(activity).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(kit.surface) }
            addView(kit.icon(glyph, kit.accent), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(38), dp(38)))
        addView(kit.column().apply {
            setPadding(dp(12), 0, dp(8), 0)
            addView(kit.label(text, 16, kit.ink, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            detail?.let { addView(kit.label(it, 13, kit.muted)) }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        remove?.let { addView(closeButton(it).apply { contentDescription = "Retirer « $text »" }) }
        setOnClickListener { action() }
    }

    private fun header(text: String) = kit.label(text, 13, kit.muted, true).apply {
        setPadding(dp(4), dp(14), 0, dp(6))
        isAccessibilityHeading = true
    }

    /** Ligne « Chercher @pseudo sur TikTok » : ouvre la page publique du profil et affiche le résultat dessous. */
    private fun lookupRow(name: String): View {
        val box = kit.column()
        val row = kit.row().apply {
            tag = "lookup"
            setPadding(dp(10), dp(10), dp(14), dp(10))
            background = kit.ripple(kit.rounded(kit.accentSurface, 18), 18)
            isFocusable = true
        }
        row.addView(kit.badge(Glyph.SEARCH, 40), LinearLayout.LayoutParams(dp(40), dp(40)))
        val text = kit.column().apply { setPadding(dp(12), 0, dp(8), 0) }
        text.addView(kit.label("Chercher @$name sur TikTok", 16, kit.accent, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        val detail = kit.label("Toucher pour vérifier le profil public", 12, kit.muted)
        text.addView(detail)
        row.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        val cached = profiles[name]
        if (cached != null) { box.removeAllViews(); box.addView(result(cached)) }
        row.setOnClickListener {
            val expected = ++token
            row.isEnabled = false
            detail.text = "Recherche du profil…"
            network.execute {
                val found = runCatching { PublicFeed.lookup(name, true) }
                activity.runOnUiThread {
                    if (expected != token || dialog?.isShowing != true) return@runOnUiThread
                    row.isEnabled = true
                    found.onSuccess { profile ->
                        if (profile.videos.isEmpty() && profile.title == null) {
                            detail.text = "Profil introuvable ou sans vidéo publique accessible"
                            addAnyway(box, name)
                            return@onSuccess
                        }
                        profiles[name] = profile
                        box.removeAllViews()
                        box.addView(result(profile))
                    }.onFailure { error ->
                        detail.text = if (error is NotPublic)
                            "TikTok ne montre pas ce profil sans connexion : compte privé, restreint, ou pseudo différent. Vérifie l’orthographe exacte."
                            else "TikTok ne répond pas. Réessaie dans un instant."
                        addAnyway(box, name)
                    }
                }
            }
        }
        return box
    }

    /**
     * Le compte n’a pas pu être vérifié : on peut l’ajouter quand même. Ses vidéos apparaîtront dans « Mes comptes »
     * si TikTok les rend accessibles plus tard.
     */
    private fun addAnyway(box: LinearLayout, name: String) {
        if (box.findViewWithTag<View>("anyway") != null || channels.isFollowed(name)) return
        box.addView(kit.button("Ajouter @$name quand même") {
            channels.follow(name)
            changed()
            box.findViewWithTag<View>("anyway")?.let { button ->
                fr.tikclip.ui.FollowEffect.play(button, true, kit.effectColors(), kit.muted)
                button.isEnabled = false
                (button as TextView).text = "Abonné ✓ · @$name"
            }
        }.apply { tag = "anyway" }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(8) })
    }

    /** Carte du profil trouvé : photo, nom, abonnés, nombre de vidéos lues, boutons Suivre et Voir. */
    private fun result(profile: Profile): View {
        val card = kit.column().apply {
            background = kit.rounded(kit.surface, 18)
            setPadding(dp(14), dp(14), dp(14), dp(12))
        }
        val top = kit.row()
        top.addView(avatar(profile.name, profile.avatar, 56), LinearLayout.LayoutParams(dp(56), dp(56)))
        val names = kit.column().apply { setPadding(dp(14), 0, 0, 0) }
        names.addView(kit.label(profile.title ?: "@${profile.name}", 16, kit.ink, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        names.addView(kit.label(listOfNotNull("@${profile.name}",
            profile.followers?.let { "${compact(it)} abonnés" },
            profile.videos.size.takeIf { it > 0 }?.let { "$it vidéos récentes" }).joinToString(" · "), 13, kit.muted))
        top.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(top)
        val actions = kit.row().apply { setPadding(0, dp(12), 0, 0) }
        val follow = followButton(profile.name, profile)
        actions.addView(follow, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        if (profile.videos.isNotEmpty()) actions.addView(kit.button("Voir les vidéos") { dialog?.dismiss(); watch(profile.name) },
            LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(actions)
        return card.also { it.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) } }
    }

    /** « Suivre » en dégradé ; « Abonné ✓ » en teinte douce, toucher pour se désabonner. */
    fun followButton(name: String, profile: Profile?, refresh: (() -> Unit)? = null): TextView {
        fun paint(view: TextView) {
            val on = channels.isFollowed(name)
            view.text = if (on) "Abonné ✓" else "Suivre"
            view.setTextColor(if (on) kit.ink else kit.onAccent)
            view.background = kit.ripple(if (on) kit.rounded(kit.card, Kit.PILL) else kit.gradient(), Kit.PILL)
            view.contentDescription = if (on) "Ne plus suivre @$name" else "Suivre @$name"
        }
        return kit.button("Suivre") {}.apply {
            minHeight = dp(40)
            setPadding(dp(16), 0, dp(16), 0)
            paint(this)
            setOnClickListener {
                if (channels.isFollowed(name)) {
                    kit.sheet(Glyph.CLOSE, "Ne plus suivre @$name ?", "Ses vidéos ne seront plus dans « Mes comptes ».", "Ne plus suivre") {
                        channels.unfollow(name); paint(this)
                        fr.tikclip.ui.FollowEffect.play(this, false, kit.effectColors(), kit.muted)
                        changed(); refresh?.invoke(); true
                    }
                } else {
                    channels.follow(name, profile ?: profiles[name])
                    paint(this); changed()
                    fr.tikclip.ui.FollowEffect.play(this, true, kit.effectColors(), kit.muted)
                    if (profile == null) complete(name)
                }
            }
        }
    }

    private fun channelRow(name: String, title: String?, avatar: String?, followers: Long?, refresh: () -> Unit): View {
        val row = kit.row().apply {
            setPadding(dp(6), dp(8), dp(4), dp(8))
            background = kit.ripple(ColorDrawable(Color.TRANSPARENT), 18)
            isFocusable = true
            contentDescription = "Voir les vidéos de @$name"
            setOnClickListener { dialog?.dismiss(); watch(name) }
        }
        row.addView(avatar(name, avatar, 44), LinearLayout.LayoutParams(dp(44), dp(44)))
        val names = kit.column().apply { setPadding(dp(12), 0, dp(8), 0) }
        names.addView(kit.label(title ?: "@$name", 16, kit.ink, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        val detail = listOfNotNull(if (title != null) "@$name" else null, followers?.let { "${compact(it)} abonnés" })
            .ifEmpty { listOf(if (channels.isFollowed(name)) "Dans Mes comptes" else "Compte TikTok public") }
        names.addView(kit.label(detail.joinToString(" · "), 12, kit.muted)
            .apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        row.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(followButton(name, null, refresh))
        return row
    }

    /** Photo de profil ronde, ou initiale sur pastille violette tant qu’elle n’est pas chargée. */
    fun avatar(name: String, url: String?, size: Int): View {
        val frame = FrameLayout(activity).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(kit.accentSurface) }
            clipToOutline = true
        }
        frame.addView(kit.label(name.first().uppercase(), if (size >= 56) 20 else 16, kit.accent, true).apply { gravity = Gravity.CENTER },
            FrameLayout.LayoutParams(-1, -1))
        if (url == null) return frame
        val image = ImageView(activity).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        frame.addView(image, FrameLayout.LayoutParams(-1, -1))
        avatars.get(url)?.let { image.setImageBitmap(it); return frame }
        network.execute {
            val bitmap = runCatching {
                val conn = URL(url).openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 5000; conn.readTimeout = 6000
                    conn.inputStream.use { BitmapFactory.decodeStream(it) }
                } finally { conn.disconnect() }
            }.getOrNull() ?: return@execute
            avatars.put(url, bitmap)
            activity.runOnUiThread { if (image.isAttachedToWindow) image.setImageBitmap(bitmap) }
        }
        return frame
    }

    /** Complète en arrière-plan le nom et la photo d’un compte suivi depuis le lecteur. */
    fun complete(name: String, done: ((Profile) -> Unit)? = null) {
        network.execute {
            if (!Gate.open()) return@execute
            val profile = runCatching { PublicFeed.lookup(name) }.getOrNull() ?: return@execute
            remember(profile)
            activity.runOnUiThread {
                profiles[name] = profile
                if (channels.isFollowed(name)) channels.follow(name, profile)
                if (!activity.isDestroyed) done?.invoke(profile)
            }
        }
    }

    /** Profil déjà lu (photo, nom), ou lecture en arrière-plan puis [done]. */
    fun profile(name: String, done: (Profile) -> Unit) {
        profiles[name]?.let { done(it); return }
        remembered(name)?.let { profiles[name] = it; done(it); return }
        complete(name, done)
    }

    /** Photos et noms des créateurs vus dans le fil, gardés 7 jours sur le téléphone : une seule requête par créateur. */
    private val known = activity.getSharedPreferences("creators", android.content.Context.MODE_PRIVATE)

    private fun remember(p: Profile) {
        if (known.all.size > 3000) known.edit().clear().apply()
        known.edit().putString(p.name, org.json.JSONObject().put("t", p.title ?: "").put("a", p.avatar ?: "")
            .put("f", p.followers ?: -1).put("at", System.currentTimeMillis()).toString()).apply()
    }

    private fun remembered(name: String): Profile? = runCatching {
        val o = org.json.JSONObject(known.getString(name, null) ?: return null)
        if (System.currentTimeMillis() - o.getLong("at") > 7 * 86_400_000L) return null
        Profile(name, o.optString("t").ifEmpty { null }, o.optString("a").ifEmpty { null }, o.optLong("f").takeIf { it >= 0 }, emptyList())
    }.getOrNull()
}
