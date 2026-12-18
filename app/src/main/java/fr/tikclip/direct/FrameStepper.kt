package fr.tikclip.direct

import android.os.Handler
import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters

/**
 * Image par image, comme le lecteur direct de DigTube : chaque pas vise l’horodatage exact de l’image voisine
 * (connu grâce aux images déjà affichées, sinon estimé d’après la cadence), et les pas demandés pendant qu’une
 * image se prépare sont mis en file pour un défilement continu (bouton maintenu ou glissement du doigt).
 */
@UnstableApi
internal class FrameStepper(private val exo: ExoPlayer, private val shown: (Long) -> Unit) {
    private val times = FrameTimes()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var intervalUs = 33_333L
    private var queued = 0
    private var busy = false
    private var targetMs = -1L
    private var closed = false
    private val timeout = Runnable { if (busy) finish() }

    /** Prêt pour un nouveau pas (le précédent est affiché). */
    val idle get() = !busy && queued == 0

    /** Position de l’image affichée, en millisecondes (−1 si inconnue). */
    val positionMs get() = times.latest.takeIf { it >= 0 }?.let(times::atMs) ?: exo.currentPosition

    private val listener = androidx.media3.exoplayer.video.VideoFrameMetadataListener { timestampUs, _, format, _ ->
        if (format.frameRate > 1f) intervalUs = (1_000_000 / format.frameRate).toLong().coerceIn(4_000, 200_000)
        times.observe(timestampUs)
        main.post { if (busy && !closed) finish() }
    }

    init { exo.setVideoFrameMetadataListener(listener) }

    fun step(count: Int) {
        if (closed || count == 0) return
        exo.pause()
        queued = (queued + count).coerceIn(-8, 8)
        if (!busy) next()
    }

    /** Fin du geste : on oublie les pas encore en file. */
    fun endGesture() { queued = 0 }

    private fun next() {
        if (queued == 0 || closed) return
        val direction = if (queued > 0) 1 else -1
        queued -= direction
        val origin = times.latest.takeIf { it >= 0 } ?: (exo.currentPosition * 1_000)
        // En avant : première image strictement après l’image affichée. En arrière : l’image précédente connue,
        // sinon une cadence plus tôt.
        val ms = if (direction > 0) times.afterMs(origin)
            else times.atMs(times.previous(origin, intervalUs) ?: (origin - intervalUs).coerceAtLeast(0))
        val end = exo.duration
        if ((direction > 0 && end > 0 && ms >= end) || (direction < 0 && origin <= 0)) { queued = 0; return }
        val bounded = ms.coerceAtLeast(0)
        busy = true
        targetMs = bounded
        exo.setSeekParameters(SeekParameters.EXACT)
        exo.seekTo(bounded)
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, 700)
    }

    private fun finish() {
        busy = false
        main.removeCallbacks(timeout)
        shown(positionMs)
        if (queued != 0) main.post { next() }
    }

    fun close() {
        closed = true
        queued = 0
        main.removeCallbacksAndMessages(null)
        runCatching { exo.clearVideoFrameMetadataListener(listener) }
    }
}
