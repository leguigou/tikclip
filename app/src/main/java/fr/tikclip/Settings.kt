package fr.tikclip

import android.content.Context
import android.content.res.Configuration

/** Réglages de TikClip, enregistrés sur le téléphone. */
internal class Settings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Thème : [SYSTEM] suit le téléphone, sinon [LIGHT] ou [DARK]. */
    var theme: String
        get() = prefs.getString("theme", SYSTEM) ?: SYSTEM
        set(value) = prefs.edit().putString("theme", value).apply()

    /** Les vidéos démarrent sans le son. */
    var startMuted: Boolean
        get() = prefs.getBoolean("start_muted", true)
        set(value) = prefs.edit().putBoolean("start_muted", value).apply()

    /** Effets d’animation (capture, abonnement…), même si Android a réduit les animations. */
    var animations: Boolean
        get() = prefs.getBoolean("animations", true)
        set(value) = prefs.edit().putBoolean("animations", value).apply()

    /** Préparer la vidéo suivante en arrière-plan (plus rapide, consomme un peu plus de données). */
    /** Ne plus reproposer les vidéos déjà vues dans Découvrir / Pour toi et Mes comptes. */
    var hideSeen: Boolean
        get() = prefs.getBoolean("hide_seen", true)
        set(value) = prefs.edit().putBoolean("hide_seen", value).apply()

    var preload: Boolean
        get() = prefs.getBoolean("preload", true)
        set(value) = prefs.edit().putBoolean("preload", value).apply()

    /** Photo du créateur et bouton « + » sur la vidéo (une requête par nouveau créateur). */
    var avatars: Boolean
        get() = prefs.getBoolean("avatars", true)
        set(value) = prefs.edit().putBoolean("avatars", value).apply()

    /** Popin avec la miniature après une capture PNG. */
    var capturePreview: Boolean
        get() = prefs.getBoolean("capture_preview", true)
        set(value) = prefs.edit().putBoolean("capture_preview", value).apply()

    /** Glisser dans « Pour toi » des vidéos proches de tes j’aime, des vidéos vues jusqu’au bout et de tes hashtags préférés. */
    var mixTastes: Boolean
        get() = prefs.getBoolean("mix_tastes", true)
        set(value) = prefs.edit().putBoolean("mix_tastes", value).apply()

    /** Ligne technique sur la vidéo : résolution, temps de résolution du lien et de première image, code d’erreur. */
    var techInfo: Boolean
        get() = prefs.getBoolean("tech_info", false)
        set(value) = prefs.edit().putBoolean("tech_info", value).apply()

    /** Limite du cache des miniatures, en Mo. */
    var coverBudgetMb: Int
        get() = prefs.getInt("cover_budget_mb", Storage.DEFAULT_MB)
        set(value) = prefs.edit().putInt("cover_budget_mb", value).apply()

    companion object {
        const val SYSTEM = "system"
        const val LIGHT = "light"
        const val DARK = "dark"

        /** À appeler dans attachBaseContext : applique le thème choisi (clair, sombre ou celui du téléphone). */
        fun themed(base: Context): Context {
            val mode = when (Settings(base).theme) {
                LIGHT -> Configuration.UI_MODE_NIGHT_NO
                DARK -> Configuration.UI_MODE_NIGHT_YES
                else -> return base
            }
            val config = Configuration(base.resources.configuration)
            config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
            return base.createConfigurationContext(config)
        }
    }
}
