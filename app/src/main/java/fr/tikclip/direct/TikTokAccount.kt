package fr.tikclip.direct

import android.content.Context
import android.webkit.CookieManager
import java.io.File

/**
 * Session TikTok de l’utilisateur, s’il s’est connecté depuis la page « Compte TikTok ».
 * Les cookies restent dans le stockage privé de l’app (inaccessible aux autres apps, exclu des sauvegardes)
 * et ne sont envoyés qu’à tiktok.com. Se déconnecter efface le fichier et les cookies de la page web.
 */
internal object TikTokAccount {
    private const val HOST = "https://www.tiktok.com"
    private const val FILE = "tiktok-session.txt"
    /** Cookies utiles à TikTok pour reconnaître la session. */
    private val kept = setOf("sessionid","sessionid_ss","sid_tt","sid_guard","uid_tt","uid_tt_ss","sid_ucp_v1","ssid_ucp_v1",
        "tt_csrf_token","tt_chain_token","ttwid","msToken","odin_tt","passport_csrf_token","cmpl_token","multi_sids","store-idc","tt-target-idc")

    private fun file(context:Context) = File(context.applicationContext.noBackupFilesDir,FILE)

    fun connected(context:Context) = file(context).isFile

    /** Chemin du fichier de cookies (format Netscape) pour yt-dlp, ou null sans connexion. */
    fun cookieFile(context:Context):String? = file(context).takeIf { it.isFile }?.path

    /** En-tête Cookie pour les pages tiktok.com lues directement, ou null sans connexion. */
    @Volatile var header:String? = null
        private set

    fun load(context:Context) {
        header = runCatching {
            file(context).takeIf { it.isFile }?.readLines()?.filter { !it.startsWith("#") && it.isNotBlank() }
                ?.mapNotNull { line -> line.split('\t').takeIf { it.size >= 7 }?.let { "${it[5]}=${it[6]}" } }
                ?.joinToString("; ")?.ifEmpty { null }
        }.getOrNull()
        PublicFeed.cookie = header
    }

    /** La page de connexion a-t-elle obtenu une session ? */
    fun signedIn(cookies:String?) = cookies?.split(";")?.any { it.trim().startsWith("sessionid=") && it.trim().length > 12 } == true

    /** Enregistre les cookies de la page de connexion (après connexion réussie). */
    fun save(context:Context, cookies:String) {
        val expiry = System.currentTimeMillis()/1000 + 60L*86400
        val lines = cookies.split(";").mapNotNull { part ->
            val name = part.substringBefore('=').trim()
            val value = part.substringAfter('=',"").trim()
            if (name !in kept || value.isEmpty() || '\t' in value || '\n' in value) null
            else ".tiktok.com\tTRUE\t/\tTRUE\t$expiry\t$name\t$value"
        }
        val target = file(context)
        val temporary = File(target.parentFile,"$FILE.tmp")
        temporary.writeText("# Netscape HTTP Cookie File\n" + lines.joinToString("\n") + "\n")
        temporary.renameTo(target)
        load(context)
    }

    fun cookies():String? = CookieManager.getInstance().getCookie(HOST)

    fun logout(context:Context, done:() -> Unit = {}) {
        file(context).delete()
        load(context)
        CookieManager.getInstance().removeAllCookies { done() }
        CookieManager.getInstance().flush()
    }
}
