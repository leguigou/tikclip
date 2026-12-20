package fr.tikclip.direct

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Bibliothèque « Mes comptes » : les vidéos de toutes les chaînes suivies, enregistrées dans profiles.db.
 * La grille et le fil Mes comptes s’affichent depuis la base, puis on ne demande à TikTok que les nouveautés
 * et, en descendant, les pages plus anciennes.
 *
 * Pour ne pas se faire bloquer par TikTok : une chaîne active (vidéo de moins de 2 jours) est relue au plus toutes
 * les 30 min, une chaîne calme toutes les 3 h, une chaîne endormie (plus de 14 jours) toutes les 12 h ; au plus
 * [BATCH] chaînes par mise à jour, les plus anciennement relues d’abord ; la fiche du compte (nom, photo, compteurs)
 * n’est relue qu’une fois par jour ; toutes les requêtes passent par [Gate].
 */
internal class Library(context:Context, private val channels:Channels) {
    private val app = context.applicationContext
    private val profiles = Profiles(app)
    private val main = Handler(Looper.getMainLooper())
    private val running = AtomicInteger(0)
    /** Heure de la dernière lecture des vidéos de chaque chaîne (ms). */
    private val checks = app.getSharedPreferences("library-checks", Context.MODE_PRIVATE)

    /** Délai avant de relire une chaîne, selon la date de sa dernière vidéo (±15 % pour éviter un rythme régulier). */
    private fun freshness(name:String):Long {
        val newest = profiles.clips(name).maxOfOrNull { date(it) } ?: 0L
        val age = System.currentTimeMillis() / 1000 - newest
        val base = when {
            newest == 0L -> FRESH_MS
            age < 2 * 86_400 -> FRESH_MS
            age < 14 * 86_400 -> 3 * 3_600_000L
            else -> 12 * 3_600_000L
        }
        return base + (base * ((name.hashCode() and 0xff) / 255.0 * .3 - .15)).toLong()
    }

    private fun due(name:String) = System.currentTimeMillis() - checks.getLong(name, 0) >= freshness(name)

    /** Mise à jour en cours (nouveautés ou pages anciennes). */
    val busy get() = running.get() > 0

    /** Vidéos enregistrées de toutes les chaînes suivies, de la plus récente à la plus ancienne. */
    fun clips():List<Clip> {
        val names = channels.names()
        return names.flatMap { profiles.clips(it) }.sortedByDescending { date(it) }
    }

    /** Date de publication (s) : celle de TikTok, sinon celle codée dans l’identifiant de la vidéo. */
    private fun date(clip:Clip) = clip.created.takeIf { it > 0 } ?: (clip.id.toLongOrNull()?.ushr(32) ?: 0)

    /** Nouveautés de chaque chaîne suivie, deux à la fois. [changed] est appelé sur le fil principal à chaque arrivée. */
    fun refresh(force:Boolean = false, changed:() -> Unit) {
        // Les chaînes à relire, les plus anciennement relues d’abord, [BATCH] au plus ; rien si TikTok nous a mis en pause.
        val names = if (!Gate.open()) emptyList() else channels.names().filter { force || due(it) }
            .sortedBy { checks.getLong(it, 0) }.take(BATCH)
        if (names.isEmpty() || running.get() > 0) { main.post(changed); return }
        val left = AtomicInteger(names.size)
        running.incrementAndGet()
        for (name in names) pool.execute {
            val added = runCatching { latest(name, force) }.getOrDefault(0)
            val last = left.decrementAndGet() == 0
            if (last) running.decrementAndGet()
            if (added > 0 || last) main.post(changed)
        }
    }

    /** Lit la première page d’une chaîne si elle n’a pas été relue récemment. Renvoie le nombre de nouvelles vidéos. */
    private fun latest(name:String, force:Boolean):Int {
        var account = profiles.account(name)
        if (!force && !due(name)) return 0
        checks.edit().putLong(name, System.currentTimeMillis()).apply()
        // Fiche du compte relue au plus une fois par jour (ou si son identifiant manque).
        if (account?.secUid == null || System.currentTimeMillis() - account.updated > ACCOUNT_MS) {
            val read = Profiles.fetchAccount(app, name)
            profiles.saveAccount(if (read.secUid == null && account?.secUid != null) read.copy(secUid = account.secUid) else read)
            account = profiles.account(name) ?: return 0
        }
        account ?: return 0
        if (account.secUid == null) return fromEmbed(name)
        var page = Profiles.fetchClips(app, account, 0)
        var added = profiles.saveClips(page.items)
        if (account.cursor == 0L) profiles.progress(name, page.cursor, !page.more)
        else {
            // Toute la page est nouvelle : il y en a peut-être d’autres juste avant (3 pages au plus).
            var pages = 1
            var total = added.size
            while (page.items.isNotEmpty() && added.size == page.items.size && page.more && pages++ < 3) {
                page = Profiles.fetchClips(app, account, page.cursor)
                added = profiles.saveClips(page.items)
                total += added.size
            }
            return total
        }
        return added.size
    }

    /** Chaîne que TikTok ne détaille pas (sans secUid) : vidéos de sa page publique, sans pagination. */
    private fun fromEmbed(name:String):Int {
        val links = runCatching { PublicFeed.fetch(name, false) }.getOrDefault(emptyList())
        val clips = links.mapNotNull { url ->
            val id = url.substringAfterLast('/')
            val meta = Covers.get(id)
            if (id.toLongOrNull() == null) null
            else Clip(id, name, url, meta?.cover, meta?.views, null, id.toLong().ushr(32), meta?.text.orEmpty(), false)
        }
        val added = profiles.saveClips(clips).size
        profiles.account(name)?.let { if (it.cursor == 0L) profiles.progress(name, 1, true) }
        return added
    }

    /**
     * Une page plus ancienne pour la chaîne dont les vidéos chargées s’arrêtent le plus récemment,
     * pour garder l’ordre chronologique. [done] reçoit false quand tout est chargé.
     */
    fun older(done:(Boolean) -> Unit) {
        running.incrementAndGet()
        pool.execute {
            val more = runCatching {
                val next = channels.names().mapNotNull { profiles.account(it) }
                    .filter { !it.complete && it.secUid != null && it.cursor > 0 }
                    .maxByOrNull { it.cursor } ?: return@runCatching false
                var cursor = next.cursor
                var page:ClipPage
                var tries = 0
                do {
                    page = Profiles.fetchClips(app, next, cursor)
                    profiles.saveClips(page.items)
                    cursor = page.cursor
                } while (page.items.isEmpty() && page.more && ++tries < 6)
                profiles.progress(next.name, cursor, !page.more)
                true
            }.getOrDefault(false)
            running.decrementAndGet()
            main.post { done(more) }
        }
    }

    companion object {
        const val FRESH_MS = 30 * 60_000L
        private const val ACCOUNT_MS = 24 * 3_600_000L
        /** Chaînes relues au plus par mise à jour (environ 1 min de requêtes espacées). */
        const val BATCH = 20
        private val pool = Executors.newFixedThreadPool(2)
    }
}
