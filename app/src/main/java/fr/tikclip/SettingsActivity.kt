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
 * Page « Paramètres », au style des réglages de DigTube : cartes arrondies par thème (Apparence, Lecture,
 * Abonnements, Captures, Mesures, Application), chacune avec sa pastille d’icône.
 */
class SettingsActivity : Activity() {
    private val kit by lazy { Kit(this) }
    private val settings by lazy { Settings(this) }
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var body: LinearLayout
    private val log get() = File(filesDir, "direct-v1.csv")

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Settings.themed(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        body = kit.page("Paramètres", "TikClip ${runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty()}")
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
            box.addView(switch("Préparer la vidéo suivante", "Démarrage plus rapide, un peu plus de données mobiles.", settings.preload) { settings.preload = it })
            box.addView(kit.label("En pause : ‹ et › avancent d’une image, maintenus ils défilent. Glisser le doigt horizontalement sur la vidéo fait défiler plusieurs images.",
                13, kit.muted).apply { setPadding(0, kit.dp(10), 0, 0) })
        }
        val count = Channels(this).count()
        card(Glyph.CHANNELS, "Abonnements", "$count compte${if (count > 1) "s" else ""} suivi${if (count > 1) "s" else ""} sur ${Channels.LIMIT}, enregistrés sur ce téléphone.") { box ->
            box.addView(switch("Photo du créateur sur la vidéo", "Avec la pastille « + » pour suivre. Lit le profil public de chaque nouveau créateur.",
                settings.avatars) { settings.avatars = it })
            box.addView(link(Glyph.TRASH, "Vider les profils enregistrés") {
                fr.tikclip.direct.Profiles(this).clear(); File(cacheDir, "covers").deleteRecursively()
                toast("Profils et vignettes effacés : ils seront relus depuis TikTok")
            })
            box.addView(link(Glyph.LIST, "Voir mes abonnements") { startActivity(Intent(this, SubscriptionsActivity::class.java)) })
            if (count > 0) box.addView(link(Glyph.TRASH, "Retirer tous les abonnements", danger = true) {
                kit.sheet(Glyph.TRASH, "Retirer les $count abonnements ?", "La liste « Mes comptes » sera vide. Cette action ne touche pas TikTok.", "Tout retirer") {
                    Channels(this).replace(emptyList()); render(); true
                }
            })
        }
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
        card(Glyph.CAMERA, "Captures", "Images PNG enregistrées dans Pictures/TikClip.") { box ->
            box.addView(switch("Miniature après une capture", "Popin avec Voir et Partager.", settings.capturePreview) { settings.capturePreview = it })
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
        card(Glyph.DOWNLOAD, "Application", null) { box ->
            box.addView(link(Glyph.DOWNLOAD, "Rechercher une mise à jour") {
                setResult(RESULT_OK, Intent().putExtra(EXTRA_CHECK_UPDATE, true)); finish()
            })
            box.addView(kit.label("Téléchargement depuis tikclip.deloffre.fr. Le fichier est vérifié avant l’installation par Android.",
                13, kit.muted).apply { setPadding(0, kit.dp(6), 0, 0) })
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
