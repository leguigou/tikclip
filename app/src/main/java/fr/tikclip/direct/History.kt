package fr.tikclip.direct

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Vidéos déjà vues (identifiant TikTok + date), dans history.db sur le téléphone.
 * Sert à ne plus reproposer une vidéo dans Découvrir / Pour toi et Mes comptes.
 */
internal class History(context:Context) : SQLiteOpenHelper(context.applicationContext,"history.db",null,1) {
    override fun onCreate(db:SQLiteDatabase) { db.execSQL("CREATE TABLE seen(id TEXT PRIMARY KEY, at INTEGER NOT NULL)") }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int) = Unit

    private var cache:HashSet<String>? = null

    @Synchronized fun ids():Set<String> = cache ?: readableDatabase.query("seen",arrayOf("id"),null,null,null,null,null).use { c ->
        HashSet<String>().apply { while (c.moveToNext()) add(c.getString(0)) }
    }.also { cache = it }

    @Synchronized fun seen(id:String) = id in ids()

    @Synchronized fun mark(id:String) {
        if (id.isEmpty() || !ids().let { (it as HashSet).add(id) }) return
        writableDatabase.insertWithOnConflict("seen",null,ContentValues().apply { put("id",id); put("at",System.currentTimeMillis()) },
            SQLiteDatabase.CONFLICT_REPLACE)
        // Au-delà de 20 000 vidéos, on oublie les plus anciennes.
        if (cache!!.size > 20_000) {
            writableDatabase.execSQL("DELETE FROM seen WHERE id IN (SELECT id FROM seen ORDER BY at LIMIT 2000)")
            cache = null
        }
    }

    @Synchronized fun count() = ids().size

    @Synchronized fun clear() { writableDatabase.delete("seen",null,null); cache = null }
}
