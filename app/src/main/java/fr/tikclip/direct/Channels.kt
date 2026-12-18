package fr.tikclip.direct

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Compte TikTok suivi : pseudo, et ce que la recherche a pu lire de son profil public. */
internal data class Channel(val name:String, val title:String?, val avatar:String?, val followers:Long?, val added:Long)

/**
 * Comptes suivis, enregistrés sur le téléphone dans channels.db (comme les abonnements de DigTube).
 * Au premier lancement, reprend la liste « Mes comptes » des versions précédentes.
 */
internal class Channels(context:Context) : SQLiteOpenHelper(context.applicationContext,"channels.db",null,1) {
    override fun onCreate(db:SQLiteDatabase) {
        db.execSQL("CREATE TABLE channels(name TEXT PRIMARY KEY, title TEXT, avatar TEXT, followers INTEGER, added INTEGER NOT NULL)")
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int) = Unit

    /** Reprise unique de l’ancienne liste (préférence « accounts »), sans perdre l’ordre. */
    fun migrate(prefs:SharedPreferences) {
        if (prefs.getBoolean("channels_db",false)) return
        val old = runCatching { PublicFeed.accounts(prefs.getString("accounts","").orEmpty()) }.getOrDefault(emptyList())
        if (old.isNotEmpty() && all().isEmpty()) replace(old)
        prefs.edit().putBoolean("channels_db",true).apply()
    }

    /** Du plus récemment ajouté au plus ancien. */
    fun all():List<Channel> = readableDatabase.query("channels",null,null,null,null,null,"added DESC, name").use { c ->
        buildList {
            while (c.moveToNext()) add(Channel(c.getString(0),c.getString(1),c.getString(2),
                if (c.isNull(3)) null else c.getLong(3),c.getLong(4)))
        }
    }
    fun names() = all().map { it.name }
    fun count() = all().size
    fun isFollowed(name:String) = readableDatabase.query("channels",arrayOf("name"),"name=?",arrayOf(name),null,null,null).use { it.moveToFirst() }

    /** Ajoute ou complète un compte. Renvoie false si la limite de [LIMIT] comptes est atteinte. */
    fun follow(name:String, profile:Profile? = null):Boolean {
        val known = isFollowed(name)
        if (!known && count() >= LIMIT) return false
        val values = ContentValues().apply {
            put("name",name)
            profile?.title?.let { put("title",it) }
            profile?.avatar?.let { put("avatar",it) }
            profile?.followers?.let { put("followers",it) }
        }
        if (known) { if (values.size() > 1) writableDatabase.update("channels",values,"name=?",arrayOf(name)) }
        else writableDatabase.insert("channels",null,values.apply { put("added",System.currentTimeMillis()) })
        return true
    }

    fun unfollow(name:String) { writableDatabase.delete("channels","name=?",arrayOf(name)) }

    /** Remplace la liste (saisie groupée « Modifier mes comptes ») en gardant les infos déjà connues. */
    fun replace(names:List<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            val keep = names.toSet()
            all().filter { it.name !in keep }.forEach { db.delete("channels","name=?",arrayOf(it.name)) }
            names.forEachIndexed { i,name ->
                db.insertWithOnConflict("channels",null,ContentValues().apply {
                    put("name",name)
                    put("added",now-i)
                },SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    companion object { const val LIMIT = 50 }
}
