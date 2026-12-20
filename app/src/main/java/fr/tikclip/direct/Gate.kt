package fr.tikclip.direct

import android.os.SystemClock
import kotlin.random.Random

/**
 * Régulateur des requêtes vers TikTok, pour ne pas se faire bloquer :
 *  - les requêtes d’arrière-plan (nouveautés des comptes, miniatures, photos) passent une par une, espacées de
 *    1,5 à 2,5 s (délai irrégulier, comme une personne), et au plus [HOURLY] par heure ;
 *  - les requêtes demandées par l’utilisateur (ouvrir un profil, une recherche) passent vite, espacées de 0,4 s ;
 *  - après plusieurs refus de TikTok (429, 403, « trop de requêtes »), tout l’arrière-plan se met en pause
 *    10 min, puis 20, 40… jusqu’à 2 h ; un succès remet le compteur à zéro.
 */
internal object Gate {
    private const val GAP_MS = 1500L
    private const val JITTER_MS = 1000
    private const val FOREGROUND_GAP_MS = 400L
    const val HOURLY = 150
    private const val PAUSE_MS = 10 * 60_000L
    private const val MAX_PAUSE_MS = 2 * 3_600_000L

    /** Arrière-plan en pause ou quota horaire atteint : la requête n’est pas faite. */
    class Paused : Exception("Pause des requêtes TikTok")

    private val lock = Any()
    private var nextBackground = 0L
    private var nextForeground = 0L
    private val recent = ArrayDeque<Long>()
    private var strikes = 0
    private var pause = PAUSE_MS
    @Volatile var pausedUntil = 0L
        private set
    @Volatile var total = 0
        private set

    /** Requêtes d’arrière-plan de la dernière heure. */
    fun lastHour(): Int = synchronized(lock) { prune(SystemClock.elapsedRealtime()); recent.size }

    /** Minutes de pause restantes (0 si pas de pause). */
    fun pauseMinutes(): Long = ((pausedUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0) + 59_999) / 60_000

    /** L’arrière-plan peut-il interroger TikTok maintenant ? */
    fun open(): Boolean = synchronized(lock) {
        val now = SystemClock.elapsedRealtime()
        prune(now)
        now >= pausedUntil && recent.size < HOURLY
    }

    private fun prune(now: Long) { while (recent.isNotEmpty() && now - recent.first() > 3_600_000L) recent.removeFirst() }

    /** Exécute [block] (hors du fil principal) en respectant l’espacement ; [foreground] : demandé par l’utilisateur. */
    fun <T> call(foreground: Boolean = false, block: () -> T): T {
        val wait: Long
        synchronized(lock) {
            val now = SystemClock.elapsedRealtime()
            if (foreground) {
                val slot = maxOf(now, nextForeground)
                nextForeground = slot + FOREGROUND_GAP_MS
                wait = slot - now
            } else {
                prune(now)
                if (now < pausedUntil || recent.size >= HOURLY) throw Paused()
                val slot = maxOf(now, nextBackground, nextForeground - FOREGROUND_GAP_MS)
                nextBackground = slot + GAP_MS + Random.nextInt(JITTER_MS)
                recent.addLast(slot)
                wait = slot - now
            }
        }
        if (wait > 0) Thread.sleep(wait)
        total++
        return try {
            block().also { synchronized(lock) { strikes = 0; pause = PAUSE_MS } }
        } catch (e: Exception) {
            if (refused(e)) synchronized(lock) {
                if (++strikes >= 3) {
                    pausedUntil = SystemClock.elapsedRealtime() + pause
                    pause = minOf(pause * 2, MAX_PAUSE_MS)
                    strikes = 0
                }
            }
            throw e
        }
    }

    /** Refus de TikTok qui ressemble à une limitation (et non à une vidéo absente ou un compte privé). */
    fun refused(e: Throwable): Boolean {
        val text = generateSequence(e) { it.cause }.mapNotNull { it.message }.joinToString(" ").lowercase()
        return listOf("429", "too many", "rate limit", "http error 403", "http_403", "10201", "10202", "captcha", "verify")
            .any { it in text }
    }
}
