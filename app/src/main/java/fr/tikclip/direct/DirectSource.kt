package fr.tikclip.direct

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

// The temporary media address stays inside the same Python session as the public page.
internal class ClipSession(context: Context) {
    private val clip: PyObject
    val received = AtomicLong()
    val fromMemory = AtomicLong()
    // Cache only small clips with a known size. Publish only a complete contiguous copy.
    private var buffer: ByteArray? = null
    private var filled = 0
    @Synchronized fun cached(): ByteArray? = buffer?.takeIf { it.size == filled }

    private var released = false

    init {
        if (!Python.isStarted()) Python.start(AndroidPlatform(context))
        clip = checkNotNull(Python.getInstance().getModule("direct_player").callAttr("Clip",TikTokAccount.cookieFile(context)))
    }

    fun resolve(link: String) = clip.callAttr("resolve",link).toString()

    /** Légende de la vidéo lue par yt-dlp (vide si inconnue). */
    fun text(): String = runCatching { clip.callAttr("text").toString() }.getOrDefault("")

    @Synchronized fun open(offset: Long): Long {
        if (released) throw IOException("closed")
        val response = clip.callAttr("open",offset).toString()
        val size = response.toLongOrNull() ?: throw IOException(response)
        if (offset == 0L && size in 1L..(12L*1024*1024) && size != buffer?.size?.toLong()) {
            buffer = ByteArray(size.toInt())
            filled = 0
        }
        return size
    }

    @Synchronized fun read(position: Long, length: Int): ByteArray {
        if (released) throw IOException("closed")
        return checkNotNull(clip.callAttr("read",length)).toJava(ByteArray::class.java)
            .also { block ->
                received.addAndGet(block.size.toLong())
                val target = buffer
                if (target != null && position <= filled && position + block.size in (filled+1L)..target.size.toLong()) {
                    val skip = filled - position.toInt()
                    block.copyInto(target, filled, skip)
                    filled += block.size - skip
                }
            }
    }

    /** La session est passée au lecteur : le préchargement s’arrête sans toucher au flux. */
    @Volatile var claimed = false

    /**
     * Télécharge d’avance toute la vidéo suivante en mémoire (12 Mo au plus) : elle démarre alors instantanément.
     * S’arrête dès que le lecteur prend la session ([claimed]).
     */
    fun prefetch() {
        val size = synchronized(this) { if (claimed || released) return; runCatching { open(0) }.getOrDefault(-1L) }
        if (size <= 0 || size > 12L * 1024 * 1024) { synchronized(this) { if (!claimed) closeStream() }; return }
        var position = 0L
        while (true) {
            val block = synchronized(this) {
                if (claimed || released || cached() != null) null else runCatching { read(position, 65536) }.getOrNull()
            } ?: break
            if (block.isEmpty()) break
            position += block.size
        }
        synchronized(this) { if (!claimed && !released) closeStream() }
    }

    @Synchronized fun closeStream() {
        if (!released) clip.callAttr("close")
    }

    @Synchronized fun release() {
        if (released) return
        released = true
        buffer = null
        try { clip.callAttr("release") } finally { clip.close() }
    }
}

@UnstableApi
internal class DirectSource(private val session: ClipSession): BaseDataSource(true) {
    private var request: DataSpec? = null
    private var remaining = 0L
    private var position = 0L
    private var memory: ByteArray? = null
    override fun getUri(): Uri? = request?.uri

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        position = dataSpec.position
        memory = session.cached()
        val available = memory?.let {
            if (position > it.size) throw IOException("outside_clip")
            it.size - position
        } ?: guarded { session.open(position) }
        remaining = when {
            dataSpec.length == C.LENGTH_UNSET.toLong() -> available
            available < 0 -> dataSpec.length
            else -> minOf(available,dataSpec.length)
        }
        request = dataSpec
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val count = if (remaining < 0) length else minOf(remaining,length.toLong()).toInt()
        memory?.let {
            it.copyInto(buffer,offset,position.toInt(),position.toInt()+count)
            position += count
            remaining -= count
            session.fromMemory.addAndGet(count.toLong())
            bytesTransferred(count)
            return count
        }
        val block = guarded { session.read(position,minOf(count,65536)) }
        if (block.isEmpty()) {
            if (remaining > 0) throw IOException("incomplete")
            return C.RESULT_END_OF_INPUT
        }
        block.copyInto(buffer,offset)
        position += block.size
        if (remaining > 0) remaining -= block.size
        bytesTransferred(block.size)
        return block.size
    }

    override fun close() {
        try { if (memory == null) guarded { session.closeStream() } }
        finally {
            memory = null
            if (request != null) {
                request = null
                transferEnded()
            }
        }
    }

    private inline fun <T> guarded(action: () -> T): T = try {
        action()
    } catch (_: RuntimeException) {
        throw IOException("stream_error")
    }
}
