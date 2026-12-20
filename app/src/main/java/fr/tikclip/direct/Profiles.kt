package fr.tikclip.direct

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import org.json.JSONObject

/** Fiche d’un compte TikTok telle que lue sur son profil. */
internal data class Account(
    val name:String, val title:String?, val avatar:String?, val bio:String?, val verified:Boolean, val private:Boolean,
    val following:Long?, val followers:Long?, val likes:Long?, val videos:Long?, val secUid:String?,
    val status:Int?, val updated:Long, val cursor:Long, val complete:Boolean
)

/** Vidéo d’un compte : lien, couverture, vues, durée (s) et date de publication (s). */
internal data class Clip(val id:String, val author:String, val url:String, val cover:String?, val views:Long?,
                         val duration:Int?, val created:Long, val text:String, val pinned:Boolean)

/** Une page de vidéos et la suite : [cursor] pour la page suivante, [more] s’il en reste. */
internal data class ClipPage(val items:List<Clip>, val cursor:Long, val more:Boolean)

/**
 * Profils et vidéos déjà vus, enregistrés sur le téléphone dans profiles.db.
 * La page profil s’affiche tout de suite depuis cette base, puis ne télécharge que les nouveautés.
 */
internal class Profiles(context:Context) : SQLiteOpenHelper(context.applicationContext,"profiles.db",null,1) {
    override fun onCreate(db:SQLiteDatabase) {
        db.execSQL("""CREATE TABLE accounts(name TEXT PRIMARY KEY, title TEXT, avatar TEXT, bio TEXT, verified INTEGER, private INTEGER,
            following INTEGER, followers INTEGER, likes INTEGER, videos INTEGER, sec_uid TEXT, status INTEGER,
            updated INTEGER NOT NULL, cursor INTEGER NOT NULL DEFAULT 0, complete INTEGER NOT NULL DEFAULT 0)""")
        db.execSQL("""CREATE TABLE clips(id TEXT PRIMARY KEY, author TEXT NOT NULL, url TEXT NOT NULL, cover TEXT, views INTEGER,
            duration INTEGER, created INTEGER NOT NULL, text TEXT, pinned INTEGER NOT NULL DEFAULT 0)""")
        db.execSQL("CREATE INDEX clips_author ON clips(author, created DESC)")
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int) = Unit

    private fun Cursor.long(i:Int) = if (isNull(i)) null else getLong(i)

    fun account(name:String):Account? = readableDatabase.query("accounts",null,"name=?",arrayOf(name),null,null,null).use { c ->
        if (!c.moveToFirst()) null else Account(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getInt(4)==1,c.getInt(5)==1,
            c.long(6),c.long(7),c.long(8),c.long(9),c.getString(10),c.long(11)?.toInt(),c.getLong(12),c.getLong(13),c.getInt(14)==1)
    }

    /** Vidéos enregistrées du compte : épinglées d’abord, puis de la plus récente à la plus ancienne. */
    fun clips(name:String):List<Clip> = readableDatabase.query("clips",null,"author=?",arrayOf(name),null,null,"pinned DESC, created DESC").use { c ->
        buildList { while (c.moveToNext()) add(Clip(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.long(4),
            c.long(5)?.toInt(),c.getLong(6),c.getString(7).orEmpty(),c.getInt(8)==1)) }
    }

    /** Vidéo enregistrée (toutes chaînes confondues), pour sa miniature. */
    fun clip(id:String):Clip? = readableDatabase.query("clips",null,"id=?",arrayOf(id),null,null,null).use { c ->
        if (!c.moveToFirst()) null else Clip(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.long(4),
            c.long(5)?.toInt(),c.getLong(6),c.getString(7).orEmpty(),c.getInt(8)==1)
    }

    fun known(name:String):Set<String> = readableDatabase.query("clips",arrayOf("id"),"author=?",arrayOf(name),null,null,null).use { c ->
        buildSet { while (c.moveToNext()) add(c.getString(0)) }
    }

    /** Met à jour la fiche, sans toucher à l’avancement du chargement des vidéos. */
    fun saveAccount(a:Account) {
        val values = ContentValues().apply {
            put("name",a.name); put("title",a.title); put("avatar",a.avatar); put("bio",a.bio)
            put("verified",if (a.verified) 1 else 0); put("private",if (a.private) 1 else 0)
            put("following",a.following); put("followers",a.followers); put("likes",a.likes); put("videos",a.videos)
            put("sec_uid",a.secUid); put("status",a.status); put("updated",a.updated)
        }
        val db = writableDatabase
        if (db.update("accounts",values,"name=?",arrayOf(a.name)) == 0) db.insert("accounts",null,values)
    }

    /** Avancement : où reprendre les vidéos plus anciennes, et si on a tout. */
    fun progress(name:String, cursor:Long, complete:Boolean) {
        writableDatabase.update("accounts",ContentValues().apply { put("cursor",cursor); put("complete",if (complete) 1 else 0) },
            "name=?",arrayOf(name))
    }

    /** Ajoute ou rafraîchit des vidéos (vues et couverture changent). Renvoie les identifiants nouveaux. */
    fun saveClips(items:List<Clip>):Set<String> {
        val db = writableDatabase
        val fresh = HashSet<String>()
        db.beginTransaction()
        try {
            for (clip in items) {
                val values = ContentValues().apply {
                    put("id",clip.id); put("author",clip.author); put("url",clip.url); put("cover",clip.cover); put("views",clip.views)
                    put("duration",clip.duration); put("created",clip.created); put("text",clip.text); put("pinned",if (clip.pinned) 1 else 0)
                }
                if (db.update("clips",values,"id=?",arrayOf(clip.id)) == 0) { db.insert("clips",null,values); fresh += clip.id }
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        return fresh
    }

    fun forget(name:String) {
        writableDatabase.delete("clips","author=?",arrayOf(name))
        writableDatabase.delete("accounts","name=?",arrayOf(name))
    }

    fun clear() {
        writableDatabase.delete("clips",null,null)
        writableDatabase.delete("accounts",null,null)
    }

    companion object {
        /** Lecture du profil sur TikTok (réseau, hors du fil principal). */
        fun fetchAccount(context:Context, name:String, foreground:Boolean = false):Account {
            val json = JSONObject(Gate.call(foreground) { module(context).callAttr("profile",name,TikTokAccount.cookieFile(context)).toString() })
            fun long(key:String) = if (json.isNull(key)) null else json.optLong(key)
            fun text(key:String) = if (json.isNull(key)) null else json.optString(key).ifEmpty { null }
            return Account(json.optString("name",name),text("title"),text("avatar"),text("bio"),json.optBoolean("verified"),
                json.optBoolean("private"),long("following"),long("followers"),long("likes"),long("videos"),text("secUid"),
                if (json.isNull("status")) null else json.optInt("status"),System.currentTimeMillis(),0,false)
        }

        /** Une page de vidéos à partir de [cursor] (0 : les plus récentes). */
        fun fetchClips(context:Context, account:Account, cursor:Long, foreground:Boolean = false):ClipPage {
            val json = JSONObject(Gate.call(foreground) { module(context).callAttr("videos",account.secUid,account.name,cursor,TikTokAccount.cookieFile(context)).toString() })
            val items = json.getJSONArray("items")
            return ClipPage((0 until items.length()).map { i ->
                val o = items.getJSONObject(i)
                Clip(o.getString("id"),account.name,o.getString("url"),if (o.isNull("cover")) null else o.optString("cover"),
                    if (o.isNull("views")) null else o.optLong("views"),if (o.isNull("duration")) null else o.optInt("duration"),
                    o.optLong("created"),o.optString("text"),o.optBoolean("pinned"))
            },json.optLong("cursor"),json.optBoolean("more"))
        }

        /** Miniature d’une vidéo seule, via yt-dlp (secours de la grille). */
        fun fetchThumb(context:Context, url:String):VideoMeta {
            val json = JSONObject(Gate.call(false) { module(context).callAttr("thumb",url,TikTokAccount.cookieFile(context)).toString() })
            return VideoMeta(if (json.isNull("cover")) null else json.optString("cover"),
                if (json.isNull("text")) null else json.optString("text"), if (json.isNull("views")) null else json.optLong("views"))
        }

        private fun module(context:Context) = run {
            if (!Python.isStarted()) Python.start(AndroidPlatform(context.applicationContext))
            Python.getInstance().getModule("profile_feed")
        }
    }
}
