package fr.tikclip.feed

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.provider.MediaStore

// Takes ownership of the supplied bitmap. Call from an I/O worker.
internal fun Context.storePng(copy: Bitmap, name: String): Boolean = storePngUri(copy,name) != null

/** Comme [storePng], mais renvoie l’adresse de l’image enregistrée (pour la voir ou la partager), ou null. */
internal fun Context.storePngUri(copy: Bitmap, name: String): android.net.Uri? {
    val result = runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME,name)
            put(MediaStore.Images.Media.MIME_TYPE,"image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/TikClip")
            put(MediaStore.Images.Media.IS_PENDING,1)
        }
        val uri = checkNotNull(contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values))
        try {
            checkNotNull(contentResolver.openOutputStream(uri)).use {
                check(copy.compress(Bitmap.CompressFormat.PNG,100,it))
            }
            check(contentResolver.update(uri,ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING,0) },null,null)>0)
        } catch (e: Exception) {
            contentResolver.delete(uri,null,null)
            throw e
        }
        uri
    }
    copy.recycle()
    return result.getOrNull()
}
