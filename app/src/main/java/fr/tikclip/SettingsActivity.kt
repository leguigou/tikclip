package fr.tikclip

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.Toast
import fr.tikclip.direct.Channels
import fr.tikclip.direct.SubscriptionsActivity
import fr.tikclip.ui.Glyph
import fr.tikclip.ui.Kit
import fr.tikclip.ui.LikeEffect
import java.io.File
import java.util.concurrent.Executors

/**
 * Paramètres au style de DigTube : un menu de rubriques groupées (icône teintée, résumé, chevron) avec une barre
 * de recherche qui retrouve un réglage par mot-clé, puis une sous-page par rubrique.
 */
class SettingsActivity : Activity() {
    /** Rubriques des paramètres : titre, icône, teinte et mots-clés pour la recherche. */
    private enum class Page(val title: String, val glyph: Glyph, val tint: Int, val keywords: String) {
        ACCOUNT("Compte TikTok", Glyph.LOGOUT, 0xFFF0306B.toInt(), "connexion connecter déconnecter session pour toi recommandations privé adulte"),
        SUBSCRIPTIONS("Abonnements", Glyph.CHANNELS, 0xFF7C5CFF.toInt(), "comptes chaînes suivre suivis photo avatar créateur retirer"),
        LIKES("J’aime", Glyph.HEART_FILLED, 0xFFE0245E.toInt(), "cœur coeur aimer aimées favoris revoir"),
        BLOCKED("Profils masqués", Glyph.DISLIKE, 0xFF64748B.toInt(), "liste noire bloquer bloqués masquer pouce pas intéressé retirer"),
        TASTES("Recommandations", Glyph.SPARK, 0xFFEC4899.toInt(), "hashtags similaires goûts mélange pour toi découvrir suggestions"),
        APPEARANCE("Apparence", Glyph.SPARK, 0xFF8B5CF6.toInt(), "thème clair sombre nuit téléphone animations effets couleurs"),
        PLAYBACK("Lecture vidéo", Glyph.PLAY, 0xFF3B82F6.toInt(), "son muet préchargement suivante déjà vues historique image par image infos techniques résolution erreur diagnostic"),
        CAPTURES("Captures", Glyph.CAMERA, 0xFF14B8A6.toInt(), "png image photo miniature popin partager"),
        STATS("Statistiques et mesures", Glyph.LIST, 0xFFF59E0B.toInt(), "stats temps chargement première image réseau données csv exporter mesures"),
        STORAGE("Stockage", Glyph.HISTORY, 0xFF10B981.toInt(), "cache profils vignettes miniatures base données vider espace limite alloué mémoire taille mo go navigateur"),
        UPDATES("Mises à jour", Glyph.DOWNLOAD, 0xFF6366F1.toInt(), "version apk télécharger installer nouvelle")
    }

    private var page: Page? = null
    private var query = ""
    private val kit by lazy { Kit(this) }
    private val settings by lazy { Settings(this) }
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var body: LinearLayout
    private val log get() = File(filesDir, "direct-v1.csv")

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Settings.themed(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = savedInstanceState?.getString("page")?.let { runCatching { Page.valueOf(it) }.getOrNull() }
        show(page)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("page", page?.name)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Retour : d’une rubrique vers le menu")
    override fun onBackPressed() { if (page != null) show(null) else super.onBackPressed() }

    private val version get() = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty()

    /** Menu (page null) ou rubrique. */
    private fun show(target: Page?) {
        page = target
        body = if (target == null) kit.page("Paramètres", "TikClip $version")
            else kit.page(target.title, null, null) { show(null) }
        render()
    }

    override fun onResume() {
        super.onResume()
        if (::body.isInitialized) render()
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    private fun render() {
        body.removeAllViews()
        when (page) {
            null -> menu()
            Page.ACCOUNT -> account()
            Page.SUBSCRIPTIONS -> subscriptions()
            Page.LIKES -> likes()
            Page.BLOCKED -> blockedPage()
            Page.TASTES -> tastes()
            Page.APPEARANCE -> appearance()
            Page.PLAYBACK -> playback()
            Page.CAPTURES -> captures()
            Page.STATS -> stats()
            Page.STORAGE -> storage()
            Page.UPDATES -> updates()
        }
    }

    private fun plural(n: Int, word: String) = "$n $word${if (n > 1) "s" else ""}"

    /** Résumé affiché sous chaque rubrique du menu. */
    private fun summary(p: Page): String = when (p) {
        Page.ACCOUNT -> if (fr.tikclip.direct.TikTokAccount.connected(this)) "Connecté · Pour toi activé" else "Non connecté · contenus publics"
        Page.SUBSCRIPTIONS -> plural(Channels(this).count(), "compte") + " suivi" + if (Channels(this).count() > 1) "s" else ""
        Page.LIKES -> plural(fr.tikclip.direct.Likes(this).count(), "vidéo") + " aimée" + if (fr.tikclip.direct.Likes(this).count() > 1) "s" else ""
        Page.BLOCKED -> fr.tikclip.direct.Blocked(this).count().let { if (it == 0) "Aucun profil masqué" else plural(it, "profil") + " masqué" + if (it > 1) "s" else "" }
        Page.TASTES -> if (settings.mixTastes) "Similaires et hashtags mélangés à Pour toi" else "Mélange désactivé"
        Page.APPEARANCE -> "Thème " + when (settings.theme) { Settings.LIGHT -> "clair"; Settings.DARK -> "sombre"; else -> "du téléphone" } +
            if (settings.animations) " · animations" else ""
        Page.PLAYBACK -> listOf(if (settings.startMuted) "Sans le son" else "Avec le son",
            if (settings.hideSeen) "vues masquées" else "vues affichées").joinToString(" · ")
        Page.CAPTURES -> "PNG dans Pictures/TikClip"
        Page.STATS -> "Temps de chargement, données, export CSV"
        Page.STORAGE -> "Miniatures ${Storage.label(size(Storage.covers(this)))} sur ${Storage.budget(Storage.budgetMb(this))} · caches, données"
        Page.UPDATES -> "Version installée · $version"
    }

    private fun size(file: File): Long = if (file.isDirectory) file.listFiles().orEmpty().sumOf(::size) else file.length()

    private fun menu() {
        val groups = listOf(
            "Ton compte" to listOf(Page.ACCOUNT, Page.SUBSCRIPTIONS, Page.LIKES, Page.BLOCKED),
            "Ton expérience" to listOf(Page.TASTES, Page.APPEARANCE, Page.PLAYBACK, Page.CAPTURES),
            "Données et performances" to listOf(Page.STATS, Page.STORAGE),
            "Application" to listOf(Page.UPDATES)
        )
        val search = kit.input("Rechercher un réglage", query).apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(fr.tikclip.ui.GlyphDrawable(Glyph.SEARCH, kit.muted, kit.dp(20)), null, null, null)
            compoundDrawablePadding = kit.dp(10)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        }
        body.addView(kit.clearable(search), LinearLayout.LayoutParams(-1, -2).apply { topMargin = kit.dp(4) })
        val results = kit.column()
        body.addView(results, LinearLayout.LayoutParams(-1, -2))
        fun normalize(value: String) = java.text.Normalizer.normalize(value.lowercase(), java.text.Normalizer.Form.NFD)
            .filter { it.isLetterOrDigit() || it == ' ' }
        fun fill() {
            results.removeAllViews()
            val terms = normalize(query).split(' ').filter(String::isNotEmpty)
            var position = 0
            groups.forEach { (heading, pages) ->
                val matches = pages.filter { p -> terms.all { it in normalize("$heading ${p.title} ${summary(p)} ${p.keywords}") } }
                if (matches.isEmpty()) return@forEach
                results.addView(kit.label(heading, 14, kit.muted, true).apply {
                    isAccessibilityHeading = true
                    setPadding(kit.dp(8), kit.dp(20), 0, kit.dp(8))
                })
                val group = kit.column().apply {
                    background = kit.rounded(kit.card, 18)
                    clipToOutline = true
                    elevation = if (kit.night) 0f else kit.dp(1).toFloat()
                }
                matches.forEachIndexed { index, p ->
                    if (index > 0) group.addView(View(this).apply { setBackgroundColor(kit.line) },
                        LinearLayout.LayoutParams(-1, 1).apply { setMargins(kit.dp(68), 0, kit.dp(16), 0) })
                    group.addView(entry(p))
                }
                results.addView(group)
                if (LikeEffect.animate() && query.isEmpty()) {
                    group.alpha = 0f; group.translationY = kit.dp(12).toFloat()
                    group.animate().alpha(1f).translationY(0f).setStartDelay(position++ * 50L).setDuration(220).start()
                }
            }
            if (results.childCount == 0) results.addView(kit.label("Aucun réglage trouvé. Essaie un autre mot.", 14, kit.muted)
                .apply { gravity = Gravity.CENTER; setPadding(kit.dp(12), kit.dp(24), kit.dp(12), kit.dp(24)) })
        }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { query = s?.toString().orEmpty(); fill() }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
        fill()
    }

    /** Ligne du menu : pastille teintée, titre, résumé, chevron. */
    private fun entry(p: Page): View {
        val summary = summary(p)
        val item = kit.row().apply {
            setPadding(kit.dp(14), kit.dp(12), kit.dp(12), kit.dp(12))
            background = kit.ripple(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT), 12)
            isFocusable = true
            contentDescription = "${p.title}, $summary"
            setOnClickListener {
                getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
                show(p)
            }
        }
        item.addView(android.widget.FrameLayout(this).apply {
            fun alpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a shl 24)
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(alpha(p.tint, if (kit.night) 67 else 43), alpha(p.tint, 14))).apply { cornerRadius = kit.dp(12).toFloat() }
            addView(kit.icon(p.glyph, p.tint), android.widget.FrameLayout.LayoutParams(kit.dp(22), kit.dp(22), Gravity.CENTER))
        }, LinearLayout.LayoutParams(kit.dp(40), kit.dp(40)))
        item.addView(kit.column().apply {
            setPadding(kit.dp(14), 0, kit.dp(6), 0)
            addView(kit.label(p.title, 16, kit.ink, true))
            addView(kit.label(summary, 13, kit.muted).apply { setPadding(0, kit.dp(2), 0, 0) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        item.addView(kit.icon(Glyph.CHEVRON, kit.muted), LinearLayout.LayoutParams(kit.dp(18), kit.dp(18)))
        return item
    }

    private fun account() {
        val connected = fr.tikclip.direct.TikTokAccount.connected(this)
        card(Glyph.LOGOUT, "Compte TikTok", if (connected) "Connecté · session enregistrée sur ce téléphone."
            else "Non connecté · seuls les comptes et vidéos publics sont visibles.") { box ->
            box.addView(kit.label(if (connected)
                "TikClip lit les profils et vidéos avec ta session : fil « Pour toi » avec tes recommandations, comptes privés que tu suis, contenus réservés aux adultes. Ton mot de passe n’est jamais vu par TikClip."
            else "Connecte-toi pour avoir tes recommandations « Pour toi » et voir aussi les comptes privés que tu suis et les profils réservés aux adultes. La connexion se fait sur la page officielle de TikTok ; TikClip garde seulement la session, jamais le mot de passe.",
                13, kit.muted).apply { setPadding(0, 0, 0, kit.dp(4)) })
            if (connected) box.addView(link(Glyph.LOGOUT, "Se déconnecter", danger = true) {
                kit.sheet(Glyph.LOGOUT, "Se déconnecter de TikTok ?", "La session sera effacée de ce téléphone. TikClip reviendra aux contenus publics.", "Se déconnecter") {
                    fr.tikclip.direct.TikTokAccount.logout(this) { runOnUiThread { render() } }; true
                }
            }) else box.addView(link(Glyph.LINK, "Se connecter à TikTok") {
                kit.sheet(Glyph.LINK, "Se connecter à TikTok", "TikTok n’autorise pas officiellement les apps tierces : il peut te demander une vérification, et en cas d’usage intensif limiter ton compte. La session reste sur ce téléphone et tu peux te déconnecter à tout moment.", "Continuer") {
                    startActivityForResult(Intent(this, fr.tikclip.direct.LoginActivity::class.java), LOGIN); true
                }
            })
        }
    }

    private fun appearance() {
        card(Glyph.SPARK, "Apparence", null) { box ->
            box.addView(kit.label("Thème", 14, kit.muted, true).apply { setPadding(0, kit.dp(4), 0, kit.dp(8)) })
            val chips = kit.row()
            listOf(Settings.SYSTEM to "Téléphone", Settings.LIGHT to "Clair", Settings.DARK to "Sombre").forEach { (value, name) ->
                chips.addView(chip(name, settings.theme == value) { settings.theme = value; recreate() })
            }
            box.addView(chips)
            box.addView(switch("Effets d’animation", "Capture, abonnement, listes. Même si Android réduit les animations.",
                settings.animations) { settings.animations = it; LikeEffect.force = it })
        }
    }

    private fun playback() {
        card(Glyph.PLAY, "Lecture", null) { box ->
            box.addView(switch("Démarrer sans le son", "Le son s’active ensuite depuis le menu ⋯.", settings.startMuted) { settings.startMuted = it })
            box.addView(switch("Masquer les vidéos déjà vues", "Dans Pour toi / Découvrir et Mes comptes. Une vidéo compte comme vue dès sa première image.",
                settings.hideSeen) { settings.hideSeen = it })
            val seen = fr.tikclip.direct.History(this).count()
            if (seen > 0) box.addView(link(Glyph.HISTORY, "Effacer l’historique ($seen vidéo${if (seen > 1) "s" else ""} vue${if (seen > 1) "s" else ""})") {
                kit.sheet(Glyph.HISTORY, "Effacer l’historique ?", "Les vidéos déjà vues pourront de nouveau être proposées.", "Effacer") {
                    fr.tikclip.direct.History(this).clear(); render(); true
                }
            })
            box.addView(switch("Infos techniques sur la vidéo", "Résolution, temps de chargement du lien et de la première image, code d’erreur.",
                settings.techInfo) { settings.techInfo = it })
            box.addView(switch("Préparer la vidéo suivante", "Démarrage plus rapide, un peu plus de données mobiles.", settings.preload) { settings.preload = it })
            box.addView(kit.label("En pause : ‹ et › avancent d’une image, maintenus ils défilent. Glisser le doigt horizontalement sur la vidéo fait défiler plusieurs images.",
                13, kit.muted).apply { setPadding(0, kit.dp(10), 0, 0) })
        }
    }

    private fun subscriptions() {
        val count = Channels(this).count()
        card(Glyph.CHANNELS, "Abonnements", "$count compte${if (count > 1) "s" else ""} suivi${if (count > 1) "s" else ""}, sans limite, enregistrés sur ce téléphone.") { box ->
            box.addView(switch("Photo du créateur sur la vidéo", "Avec la pastille « + » pour suivre. Lit le profil public de chaque nouveau créateur.",
                settings.avatars) { settings.avatars = it })
            box.addView(link(Glyph.LIST, "Voir mes abonnements") { startActivity(Intent(this, SubscriptionsActivity::class.java)) })
            if (count > 0) box.addView(link(Glyph.TRASH, "Retirer tous les abonnements", danger = true) {
                kit.sheet(Glyph.TRASH, "Retirer les $count abonnements ?", "La liste « Mes comptes » sera vide. Cette action ne touche pas TikTok.", "Tout retirer") {
                    Channels(this).replace(emptyList()); render(); true
                }
            })
        }
    }

    private fun likes() {
        val liked = fr.tikclip.direct.Likes(this).count()
        card(Glyph.HEART_FILLED, "J’aime", "$liked vidéo${if (liked > 1) "s" else ""} aimée${if (liked > 1) "s" else ""}, enregistrée${if (liked > 1) "s" else ""} sur ce téléphone.") { box ->
            box.addView(kit.label("Touche le cœur à droite d’une vidéo, ou touche deux fois la vidéo. Appui long sur le cœur : Mes j’aime.",
                13, kit.muted).apply { setPadding(0, 0, 0, kit.dp(4)) })
            box.addView(link(Glyph.HEART, "Voir mes j’aime") { startActivityForResult(Intent(this, fr.tikclip.direct.LikesActivity::class.java), LIKES) })
            if (liked > 0) box.addView(link(Glyph.TRASH, "Effacer tous les j’aime", danger = true) {
                kit.sheet(Glyph.TRASH, "Effacer les $liked j’aime ?", "Les vidéos aimées et leurs vignettes seront supprimées de ce téléphone.", "Tout effacer") {
                    fr.tikclip.direct.Likes(this).clear(); render(); true
                }
            })
        }
    }

    /** Liste noire : profils masqués avec le pouce vers le bas, chacun retirable. */
    private fun blockedPage() {
        val store = fr.tikclip.direct.Blocked(this)
        val all = store.all()
        card(Glyph.DISLIKE, "Profils masqués", if (all.isEmpty()) "Aucun profil masqué." else "${plural(all.size, "profil")} dont les vidéos ne sont plus proposées.") { box ->
            box.addView(kit.label("Touche le pouce vers le bas sur la vidéo d’un compte que tu ne suis pas pour ne plus voir ses vidéos dans Pour toi, les hashtags et les vidéos similaires.",
                13, kit.muted).apply { setPadding(0, 0, 0, kit.dp(6)) })
            val day = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.FRENCH)
            all.forEach { entry ->
                val row = kit.row().apply { setPadding(0, kit.dp(8), 0, kit.dp(8)) }
                val texts = kit.column()
                texts.addView(kit.label("@${entry.name}", 16, kit.ink, true))
                texts.addView(kit.label("Masqué le ${day.format(java.util.Date(entry.added))}", 13, kit.muted))
                row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(chip("Retirer", false) {
                    store.unblock(entry.name)
                    toast("@${entry.name} pourra de nouveau être proposé")
                    render()
                })
                box.addView(row)
            }
            if (all.size > 1) box.addView(link(Glyph.TRASH, "Vider la liste", danger = true) {
                kit.sheet(Glyph.TRASH, "Vider la liste noire ?", "Les ${all.size} profils pourront de nouveau être proposés.", "Vider") {
                    all.forEach { store.unblock(it.name) }; render(); true
                }
            })
        }
    }

    /** Mélange de « Pour toi » : vidéos similaires à tes j’aime et vidéos vues jusqu’au bout, et tes hashtags préférés. */
    private fun tastes() {
        val mixer = fr.tikclip.direct.Mixer(this)
        val seeds = mixer.seeds().size
        val top = mixer.tagCounts().entries.sortedByDescending { it.value }.take(8).map { it.key }
        card(Glyph.SPARK, "Recommandations", "Avec ton compte TikTok connecté.") { box ->
            box.addView(switch("Mélanger mes goûts à Pour toi", "Une fois sur trois, des vidéos similaires à celles que tu aimes ou regardes jusqu’au bout, ou de tes hashtags préférés.",
                settings.mixTastes) { settings.mixTastes = it })
            box.addView(kit.label("Touche un #hashtag sous une vidéo pour voir ses vidéos. Menu ⋯ › Vidéos similaires pour des vidéos proches de celle en cours.",
                13, kit.muted).apply { setPadding(0, kit.dp(8), 0, kit.dp(4)) })
            box.addView(kit.label(if (seeds == 0) "Aucun goût noté pour l’instant." else "${plural(seeds, "vidéo")} de référence" +
                if (top.isEmpty()) "" else " · hashtags : " + top.joinToString(" ") { "#$it" }, 14, kit.ink).apply { setPadding(0, kit.dp(6), 0, kit.dp(4)) })
            if (seeds > 0 || top.isNotEmpty()) box.addView(link(Glyph.TRASH, "Effacer mes goûts", danger = true) {
                kit.sheet(Glyph.TRASH, "Effacer tes goûts ?", "Les vidéos de référence et les hashtags notés seront oubliés. Tes j’aime sont gardés.", "Effacer") {
                    mixer.clear(); render(); true
                }
            })
        }
    }

    private fun captures() {
        card(Glyph.CAMERA, "Captures", "Images PNG enregistrées dans Pictures/TikClip.") { box ->
            box.addView(switch("Miniature après une capture", "Popin avec Voir et Partager.", settings.capturePreview) { settings.capturePreview = it })
        }
    }

    private fun stats() {
        statistics()
        // Régulation des requêtes vers TikTok (anti-blocage).
        card(Glyph.REFRESH, "Requêtes vers TikTok", "Espacées et limitées pour ne pas être bloqué.") { box ->
            val gate = fr.tikclip.direct.Gate
            val pause = gate.pauseMinutes()
            box.addView(kit.label("${gate.lastHour()} requête${if (gate.lastHour() > 1) "s" else ""} d’arrière-plan la dernière heure, sur ${gate.HOURLY} au plus." +
                if (pause > 0) "\nTikTok a refusé plusieurs requêtes : pause de l’arrière-plan encore $pause min." else "", 14, kit.ink)
                .apply { setPadding(0, kit.dp(2), 0, kit.dp(4)) })
            box.addView(kit.label("Une requête toutes les 1,5 à 2,5 s au plus ; comptes relus selon leur activité (30 min à 12 h) ; " +
                "photos de profil gardées 7 jours ; pause automatique de 10 min à 2 h si TikTok limite.", 13, kit.muted))
        }
        card(Glyph.HISTORY, "Mesures", "Temps de chargement et de lecture, gardés sur ce téléphone (${log.length() / 1024} Ko).") { box ->
            box.addView(link(Glyph.UPLOAD, "Exporter en CSV") {
                if (!log.exists()) { toast("Aucune mesure pour l’instant"); return@link }
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    type = "text/csv"
                    addCategory(Intent.CATEGORY_OPENABLE)
                    putExtra(Intent.EXTRA_TITLE, "TikClip-Direct-${System.currentTimeMillis()}.csv")
                }, EXPORT)
            })
            box.addView(link(Glyph.TRASH, "Effacer les mesures", danger = true) {
                kit.sheet(Glyph.TRASH, "Effacer les mesures ?", "Les fichiers de mesures de ce téléphone seront supprimés.", "Effacer") {
                    log.delete(); File(filesDir, "direct-previous.csv").delete(); render(); true
                }
            })
        }
    }

    /** Une catégorie de l’espace occupé : couleur dans la barre, taille, détail et action « Vider » (null = non vidable). */
    private class CacheRow(val glyph: Glyph, val color: Int, val title: String, val detail: String, val bytes: Long,
                           val amount: String, val bulk: Boolean = true, val clear: (() -> Unit)?)

    /** Dossiers temporaires du navigateur intégré (connexion TikTok, Pour toi). */
    private fun browserDirs() = cacheDir.listFiles().orEmpty().filter { it.name !in setOf("covers", "updates") }

    /**
     * Stockage façon DigTube : limite du cache des miniatures, total en grand avec barre segmentée,
     * détail par catégorie du plus gros au plus petit, « Vider » par ligne, « Tout vider », puis tes données personnelles.
     */
    private fun storage() {
        card(Glyph.HISTORY, "Cache des miniatures", "Espace maximal alloué aux miniatures. Les moins récemment vues partent en premier.") { box ->
            val current = Storage.budgetMb(this)
            val chips = kit.row()
            Storage.budgets.forEach { (mb, name) ->
                chips.addView(chip("$name · ${Storage.budget(mb)}", current == mb) {
                    settings.coverBudgetMb = mb
                    io.execute {
                        val freed = Storage.trimCovers(applicationContext)
                        runOnUiThread {
                            if (isDestroyed) return@runOnUiThread
                            if (freed > 0) toast("${Storage.label(freed)} libérés")
                            render()
                        }
                    }
                })
            }
            box.addView(android.widget.HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(chips)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = kit.dp(6) })
            box.addView(kit.label("Tes captures, j’aime, abonnements et historique ne comptent pas dans cette limite et sont conservés.",
                13, kit.muted).apply { setPadding(0, kit.dp(8), 0, 0) })
        }
        card(Glyph.LIST, "Espace utilisé", "Détail de ce que TikClip garde sur ce téléphone.") { box ->
            val content = kit.column()
            content.addView(kit.label("Calcul de l’espace utilisé…", 14, kit.muted).apply { setPadding(kit.dp(2), kit.dp(12), 0, kit.dp(12)) })
            box.addView(content)
            // La mémoire vive se lit ici ; les tailles disque en arrière-plan.
            val ram = fr.tikclip.direct.FeedGrid.memoryBytes() + fr.tikclip.direct.ProfileActivity.memoryBytes()
            io.execute {
                val covers = Storage.covers(this)
                val coverBytes = Storage.size(covers)
                val coverCount = Storage.count(covers)
                val limit = Storage.budgetMb(this) * 1024L * 1024
                val profilesDb = Storage.database(this, "profiles.db")
                val (accounts, clips) = runCatching {
                    val db = fr.tikclip.direct.Profiles(this).readableDatabase
                    fun count(table: String) = db.rawQuery("select count(*) from $table", null).use { it.moveToFirst(); it.getInt(0) }
                    count("accounts") to count("clips")
                }.getOrDefault(0 to 0)
                val browser = browserDirs().sumOf(Storage::size)
                val updates = Storage.size(Storage.updates(this))
                val measures = log.length() + File(filesDir, "direct-previous.csv").length()
                val engine = Storage.size(File(filesDir, "chaquopy"))
                val personal = listOf("channels.db", "likes.db", "history.db").sumOf { Storage.database(this, it) } +
                    Storage.size(File(filesDir, "likes")) + Storage.size(File(dataDir, "shared_prefs")) + Storage.size(noBackupFilesDir)
                val rows = listOf(
                    CacheRow(Glyph.IMAGE, kit.accent, "Miniatures des vidéos", "Aperçus de la grille, des profils et des bandeaux.",
                        coverBytes, "${plural(coverCount, "image")} · ${(coverBytes * 100 / maxOf(limit, 1)).coerceAtMost(100)} % de la limite de ${Storage.budget(Storage.budgetMb(this))}") {
                        covers.deleteRecursively()
                        fr.tikclip.direct.FeedGrid.evict(); fr.tikclip.direct.ProfileActivity.evict()
                    },
                    CacheRow(Glyph.CHANNELS, 0xFF16B8A0.toInt(), "Profils et vidéos enregistrés",
                        "Ouvre la grille et les profils tout de suite ; seules les nouveautés sont redemandées à TikTok.",
                        profilesDb, "${plural(accounts, "profil")} · ${plural(clips, "vidéo")}") { fr.tikclip.direct.Profiles(this).clear() },
                    CacheRow(Glyph.SPARK, 0xFFEC4899.toInt(), "Recommandations en réserve",
                        "Vidéos « Pour toi » reçues et pas encore vues : le fil démarre tout de suite avec elles.",
                        Storage.database(this, "reserve.db"), "Gardées 7 jours au plus") { fr.tikclip.direct.Reserve(this).clear() },
                    CacheRow(Glyph.EXTERNAL, 0xFF4F7DFF.toInt(), "Navigateur TikTok", "Fichiers temporaires de la connexion et de « Pour toi ». Tu restes connecté.",
                        browser, "Cache du navigateur intégré") {
                        runCatching { android.webkit.WebView(this).apply { clearCache(true); destroy() } }
                        browserDirs().forEach { it.deleteRecursively() }
                    },
                    CacheRow(Glyph.DOWNLOAD, 0xFF8A8FA3.toInt(), "Mises à jour téléchargées", "Fichiers d’installation de TikClip déjà utilisés.",
                        updates, if (updates > 0) "Fichier APK conservé" else "Aucun fichier") {
                        Storage.updates(this).listFiles().orEmpty().forEach { it.deleteRecursively() }
                    },
                    CacheRow(Glyph.LIST, 0xFFF5A524.toInt(), "Mesures de lecture", "Servent aux statistiques. Non vidées par « Tout vider ».",
                        measures, if (measures > 0) "Fichiers CSV" else "Aucune mesure", bulk = false) {
                        log.delete(); File(filesDir, "direct-previous.csv").delete()
                    },
                    CacheRow(Glyph.PLAY, 0xFF9B6BFF.toInt(), "Moteur de lecture", "yt-dlp et Python, nécessaires pour lire les vidéos : non vidable.",
                        engine, "Installé avec l’application", bulk = false, clear = null),
                    CacheRow(Glyph.SPARK, kit.accentEnd, "Images en mémoire vive", "Prêtes à l’affichage, libérées automatiquement si le téléphone manque de mémoire.",
                        0, "${Storage.label(ram)} sur 28 Mo") {
                        fr.tikclip.direct.FeedGrid.evict(); fr.tikclip.direct.ProfileActivity.evict()
                    },
                )
                runOnUiThread { if (!isDestroyed && content.isAttachedToWindow) renderStorage(content, rows, personal) }
            }
        }
    }

    private fun renderStorage(content: LinearLayout, all: List<CacheRow>, personal: Long) {
        content.removeAllViews()
        val rows = all.sortedByDescending { it.bytes }
        val total = rows.sumOf { it.bytes }
        content.addView(kit.label("Espace occupé par TikClip", 13, kit.muted, true).apply { setPadding(kit.dp(2), kit.dp(8), 0, 0) })
        content.addView(kit.label(Storage.label(total + personal), 28, kit.ink, true))
        val bar = kit.row().apply {
            background = kit.rounded(kit.surface, 999)
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            clipToOutline = true
        }
        (rows.map { it.color to it.bytes } + (kit.accentSurface to personal)).filter { it.second > 0 }.forEach { (color, bytes) ->
            bar.addView(View(this).apply { setBackgroundColor(color) },
                LinearLayout.LayoutParams(0, -1, maxOf(bytes.toFloat() / maxOf(total + personal, 1), .015f)))
        }
        content.addView(bar, LinearLayout.LayoutParams(-1, kit.dp(14)).apply { setMargins(0, kit.dp(8), 0, kit.dp(10)) })

        rows.forEach { item ->
            val line = kit.row().apply {
                background = kit.rounded(kit.surface, 18)
                setPadding(kit.dp(12), kit.dp(10), kit.dp(8), kit.dp(10))
            }
            line.addView(android.widget.FrameLayout(this).apply {
                background = kit.rounded((item.color and 0xFFFFFF) or 0x2E000000, 12)
                addView(kit.icon(item.glyph, item.color), android.widget.FrameLayout.LayoutParams(kit.dp(18), kit.dp(18), Gravity.CENTER))
            }, LinearLayout.LayoutParams(kit.dp(38), kit.dp(38)))
            val copy = kit.column().apply { setPadding(kit.dp(12), 0, kit.dp(8), 0) }
            val titleRow = kit.row()
            titleRow.addView(kit.label(item.title, 15, kit.ink, true).apply { maxLines = 2 }, LinearLayout.LayoutParams(0, -2, 1f))
            titleRow.addView(kit.label(if (item.bytes > 0) Storage.label(item.bytes) else "—", 14, item.color, true).apply { setPadding(kit.dp(6), 0, 0, 0) })
            copy.addView(titleRow)
            copy.addView(kit.label(item.detail, 12, kit.muted))
            copy.addView(kit.label(item.amount, 12, kit.ink).apply { setPadding(0, kit.dp(2), 0, 0) })
            line.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
            item.clear?.let { clear ->
                line.addView(kit.label("Vider", 13, item.color, true).apply {
                    gravity = Gravity.CENTER
                    minHeight = kit.dp(36)
                    setPadding(kit.dp(14), 0, kit.dp(14), 0)
                    background = kit.ripple(android.graphics.drawable.GradientDrawable().apply {
                        setColor(kit.card); cornerRadius = kit.dp(18).toFloat(); setStroke(kit.dp(1), (item.color and 0xFFFFFF) or 0x66000000)
                    }, 18)
                    isFocusable = true
                    contentDescription = "Vider : ${item.title}"
                    setOnClickListener {
                        io.execute {
                            runCatching { if (item.glyph == Glyph.EXTERNAL) runOnUiThread { clear() } else clear() }
                            runOnUiThread {
                                if (isDestroyed) return@runOnUiThread
                                toast(if (item.bytes > 0) "${item.title} : ${Storage.label(item.bytes)} libérés" else "${item.title} : vidé")
                                render()
                            }
                        }
                    }
                })
            }
            content.addView(line, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, kit.dp(4), 0, kit.dp(4)) })
        }

        val bulk = rows.filter { it.bulk && it.clear != null }
        val freeable = bulk.sumOf { it.bytes }
        content.addView(link(Glyph.TRASH, "Tout vider · ${Storage.label(freeable)}", danger = true) {
            kit.sheet(Glyph.TRASH, "Vider tous les caches ?",
                "${Storage.label(freeable)} seront libérés. Miniatures et profils se rechargeront au fil de la navigation.\n\n" +
                    "Tes abonnements, j’aime, historique, réglages, connexion TikTok et mesures sont conservés.", "Tout vider") {
                bulk.filter { it.glyph == Glyph.EXTERNAL }.forEach { runCatching { it.clear?.invoke() } }
                io.execute {
                    bulk.filter { it.glyph != Glyph.EXTERNAL }.forEach { runCatching { it.clear?.invoke() } }
                    runOnUiThread { if (!isDestroyed) { toast("Caches vidés : ${Storage.label(freeable)} libérés"); render() } }
                }
                true
            }
        }.apply { setPadding(kit.dp(4), kit.dp(10), kit.dp(4), kit.dp(4)) })

        // Les données personnelles ne sont pas un cache : jamais vidées ici.
        val mine = kit.row().apply {
            background = kit.rounded(kit.accentSurface, 18)
            setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10))
        }
        mine.addView(kit.icon(Glyph.HEART_FILLED, kit.accent), LinearLayout.LayoutParams(kit.dp(20), kit.dp(20)))
        val copy = kit.column().apply { setPadding(kit.dp(12), 0, 0, 0) }
        copy.addView(kit.label("Tes données personnelles · ${Storage.label(personal)}", 14, kit.ink, true))
        copy.addView(kit.label("Abonnements, j’aime, historique des vidéos vues, réglages et connexion TikTok : jamais touchés ici.", 12, kit.muted))
        mine.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        content.addView(mine, LinearLayout.LayoutParams(-1, -2).apply { topMargin = kit.dp(10) })
    }

    private fun updates() {
        card(Glyph.DOWNLOAD, "Mises à jour", "Version installée · $version") { box ->
            box.addView(link(Glyph.DOWNLOAD, "Rechercher une mise à jour") {
                setResult(RESULT_OK, Intent().putExtra(EXTRA_CHECK_UPDATE, true)); finish()
            })
            box.addView(kit.label("Téléchargement depuis tikclip.deloffre.fr. Le fichier est vérifié avant l’installation par Android.",
                13, kit.muted).apply { setPadding(0, kit.dp(6), 0, 0) })
        }
    }

    /**
     * Statistiques de lecture tirées des mesures (anciennement le bouton Stats sur la vidéo) :
     * vidéos lues, temps médians de résolution du lien et de première image, données téléchargées.
     */
    private fun statistics() {
        card(Glyph.LIST, "Statistiques", "Calculées sur ce téléphone à partir des mesures de lecture.") { box ->
            val grid = kit.column()
            box.addView(grid)
            grid.addView(kit.label("Calcul…", 14, kit.muted))
            io.execute {
                val rows = runCatching { log.readLines().drop(1).map { it.split(',') }.filter { it.size >= 12 } }.getOrDefault(emptyList())
                fun median(values: List<Long>) = values.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }
                val played = rows.count { it[2] == "frame" }
                val opened = rows.count { it[2] == "open" }
                val resolve = median(rows.filter { it[2] == "resolved" }.mapNotNull { it[4].toLongOrNull()?.takeIf { v -> v >= 0 } })
                val first = median(rows.filter { it[2] == "frame" }.mapNotNull { it[5].toLongOrNull()?.takeIf { v -> v >= 0 } })
                val bytes = rows.filter { it[2] == "leave" }.sumOf { it[6].toLongOrNull() ?: 0 }
                val since = rows.firstOrNull()?.get(0)?.toLongOrNull()
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    grid.removeAllViews()
                    fun tile(value: String, label: String) = kit.column().apply {
                        background = kit.rounded(kit.surface, 14)
                        setPadding(kit.dp(14), kit.dp(12), kit.dp(14), kit.dp(12))
                        addView(kit.label(value, 22, kit.ink, true))
                        addView(kit.label(label, 13, kit.muted))
                    }
                    listOf(
                        listOf(tile("$played", "vidéos lues"), tile(if (opened > 0) "${100 * played / opened} %" else "–", "lues sans erreur")),
                        listOf(tile(resolve?.let { "$it ms" } ?: "–", "résolution du lien (médiane)"), tile(first?.let { "$it ms" } ?: "–", "première image (médiane)")),
                        listOf(tile("%.1f Mo".format(java.util.Locale.FRENCH, bytes / 1_048_576.0), "téléchargés"),
                            tile(since?.let { java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT, java.util.Locale.FRENCH).format(java.util.Date(it)) } ?: "–", "depuis le"))
                    ).forEach { pair ->
                        val row = LinearLayout(this)
                        pair.forEachIndexed { i, v -> row.addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i == 0) marginEnd = kit.dp(8) }) }
                        grid.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = kit.dp(8) })
                    }
                }
            }
        }
    }

    /** Carte de réglages : pastille d’icône, titre, détail et contenu. Arrivée en cascade. */
    private fun card(glyph: Glyph, title: String, detail: String?, content: (LinearLayout) -> Unit) {
        val card = kit.column().apply {
            background = kit.rounded(kit.card, 18)
            elevation = if (kit.night) 0f else kit.dp(1).toFloat()
            setPadding(kit.dp(16), kit.dp(14), kit.dp(16), kit.dp(14))
        }
        val head = kit.row()
        head.addView(kit.badge(glyph, 36), LinearLayout.LayoutParams(kit.dp(36), kit.dp(36)))
        val titles = kit.column().apply { setPadding(kit.dp(12), 0, 0, 0) }
        titles.addView(kit.label(title, 18, kit.ink, true).apply { isAccessibilityHeading = true })
        detail?.let { titles.addView(kit.label(it, 13, kit.muted)) }
        head.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(head, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = kit.dp(6) })
        content(card)
        val position = body.childCount
        body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = kit.dp(if (position == 0) 4 else 12) })
        if (LikeEffect.animate()) {
            card.alpha = 0f
            card.translationY = kit.dp(14).toFloat()
            card.animate().alpha(1f).translationY(0f).setStartDelay(position * 45L).setDuration(240).start()
        }
    }

    @Suppress("UseSwitchCompatOrMaterialCode")
    private fun switch(title: String, detail: String, value: Boolean, change: (Boolean) -> Unit): View {
        val row = kit.row().apply { setPadding(0, kit.dp(10), 0, kit.dp(6)) }
        val texts = kit.column()
        texts.addView(kit.label(title, 16, kit.ink))
        texts.addView(kit.label(detail, 13, kit.muted))
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        val toggle = Switch(this).apply {
            isChecked = value
            contentDescription = title
            thumbTintList = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(kit.accent, if (kit.night) 0xFFB0B0C0.toInt() else Color.WHITE))
            trackTintList = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(kit.accentSurface, kit.line))
            setOnCheckedChangeListener { _, on -> change(on) }
        }
        row.addView(toggle)
        row.setOnClickListener { toggle.toggle() }
        return row
    }

    private fun link(glyph: Glyph, title: String, danger: Boolean = false, action: () -> Unit) = kit.row().apply {
        minimumHeight = kit.dp(48)
        setPadding(kit.dp(4), kit.dp(4), kit.dp(4), kit.dp(4))
        background = kit.ripple(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT), 12)
        isFocusable = true
        val ink = if (danger) 0xFFE0245E.toInt() else kit.accent
        addView(kit.icon(glyph, ink), LinearLayout.LayoutParams(kit.dp(22), kit.dp(22)))
        addView(kit.label(title, 16, if (danger) ink else kit.ink).apply { setPadding(kit.dp(14), 0, 0, 0) },
            LinearLayout.LayoutParams(0, -2, 1f))
        addView(kit.icon(Glyph.CHEVRON, kit.muted), LinearLayout.LayoutParams(kit.dp(18), kit.dp(18)))
        setOnClickListener { action() }
    }

    private fun chip(text: String, selected: Boolean, action: () -> Unit) = kit.label(text, 14, if (selected) kit.ground else kit.ink, true).apply {
        gravity = Gravity.CENTER
        minHeight = kit.dp(36)
        setPadding(kit.dp(16), 0, kit.dp(16), 0)
        background = kit.ripple(kit.rounded(if (selected) kit.ink else kit.surface, 12), 12)
        isFocusable = true
        isSelected = selected
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = kit.dp(8) }
        setOnClickListener { if (!selected) action() }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    @Deprecated("Document provider result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == LOGIN) { render(); return }
        if (requestCode == LIKES) {
            // Vidéo choisie dans « Mes j’aime » : le lecteur la relit.
            val url = data?.getStringExtra(fr.tikclip.direct.LikesActivity.EXTRA_URL)
            if (resultCode == RESULT_OK && url != null) { setResult(RESULT_OK, Intent().putExtra(EXTRA_LIKE_URL, url)); finish() } else render()
            return
        }
        if (requestCode != EXPORT || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        io.execute {
            val ok = runCatching {
                checkNotNull(contentResolver.openOutputStream(uri, "wt")).use { out -> log.inputStream().use { it.copyTo(out) } }
            }.isSuccess
            runOnUiThread { toast(if (ok) "CSV exporté" else "Export impossible") }
        }
    }

    companion object {
        private const val EXPORT = 30
        private const val LIKES = 31
        private const val LOGIN = 32
        const val EXTRA_LIKE_URL = "like_url"
        const val EXTRA_CHECK_UPDATE = "check_update"
    }
}
