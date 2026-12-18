package fr.tikclip.direct

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File

/** Vidéo aimée : lien TikTok, créateur, et la petite image prise au moment du J’aime. */
internal data class Like(val id:String, val url:String, val author:String, val thumb:File?, val added:Long)

/**
 * Vidéos aimées, enregistrées sur le téléphone dans likes.db (rien n’est envoyé à TikTok).
 * La vignette est l’image affichée quand on a touché le cœur, en JPEG dans files/likes.
 */
internal class Likes(context:Context) : SQLiteOpenHelper(context.applicationContext,"likes.db",null,1) {
    private val folder = File(context.applicationContext.filesDir,"likes")

    override fun onCreate(db:SQLiteDatabase) {
        db.execSQL("CREATE TABLE likes(id TEXT PRIMARY KEY, url TEXT NOT NULL, author TEXT NOT NULL, added INTEGER NOT NULL)")
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int) = Unit

    fun thumb(id:String) = File(folder,"$id.jpg")

    /** Du plus récent au plus ancien. */
    fun all():List<Like> = readableDatabase.query("likes",arrayOf("id","url","author","added"),null,null,null,null,"added DESC").use { c ->
        buildList {
            while (c.moveToNext()) {
                val id = c.getString(0)
                add(Like(id,c.getString(1),c.getString(2),thumb(id).takeIf { it.isFile },c.getLong(3)))
            }
        }
    }
    fun count() = all().size
    fun isLiked(id:String) = id.isNotEmpty() &&
        readableDatabase.query("likes",arrayOf("id"),"id=?",arrayOf(id),null,null,null).use { it.moveToFirst() }

    fun like(id:String, url:String, author:String, added:Long = System.currentTimeMillis()) {
        writableDatabase.insertWithOnConflict("likes",null,ContentValues().apply {
            put("id",id); put("url",url); put("author",author); put("added",added)
        },SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Retire le J’aime. La vignette est gardée tant qu’un « Annuler » reste possible : voir [forget]. */
    fun unlike(id:String) { writableDatabase.delete("likes","id=?",arrayOf(id)) }

    /** Efface les vignettes des vidéos qui ne sont plus aimées. */
    fun forget() {
        val kept = all().map { "${it.id}.jpg" }.toSet()
        folder.listFiles()?.filter { it.name !in kept }?.forEach { it.delete() }
    }

    fun clear() {
        writableDatabase.delete("likes",null,null)
        folder.listFiles()?.forEach { it.delete() }
    }

    /** Enregistre la vignette (appel hors du fil principal). */
    fun saveThumb(id:String, bitmap:android.graphics.Bitmap) {
        folder.mkdirs()
        runCatching { thumb(id).outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,82,it) } }
    }
}
