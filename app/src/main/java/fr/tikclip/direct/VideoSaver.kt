package fr.tikclip.direct

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.IOException

/**
 * Enregistre une vidéo TikTok en MP4 dans Movies/TikClip (galerie du téléphone).
 * Reprend la copie déjà en mémoire si la vidéo a été entièrement lue, sinon la télécharge
 * dans une session à part (le lecteur n’est pas interrompu). À appeler hors du fil principal.
 */
internal object VideoSaver {
    const val FOLDER = "Movies/TikClip"

    fun save(context: Context, link: String, memory: ByteArray?, name: String, progress: (Int) -> Unit): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, FOLDER)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException("store")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("store")).use { out ->
                if (memory != null) { out.write(memory); progress(100) }
                else download(context, link) { block, percent -> out.write(block); progress(percent) }
            }
            if (resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null) <= 0)
                throw IOException("store")
            return uri
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    private fun download(context: Context, link: String, sink: (ByteArray, Int) -> Unit) {
        val resolved = fr.tikclip.feed.Links.resolveVideo(link)?.second ?: throw IOException("invalid_link")
        val clip = ClipSession(context)
        try {
            clip.claimed = true
            val result = clip.resolve(resolved)
            if (result != "ok") throw IOException(result)
            val size = clip.open(0)
            var position = 0L
            while (true) {
                val block = clip.read(position, 65536)
                if (block.isEmpty()) break
                position += block.size
                sink(block, if (size > 0) percent(position, size) else -1)
            }
            if (position == 0L || (size > 0 && position < size)) throw IOException("incomplete")
        } finally {
            clip.release()
        }
    }

    fun percent(done: Long, total: Long): Int = if (total <= 0) -1 else (done * 100 / total).toInt().coerceIn(0, 100)
}
