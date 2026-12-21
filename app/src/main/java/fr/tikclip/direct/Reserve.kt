package fr.tikclip.direct

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import fr.tikclip.feed.Links

/**
 * Réserve des recommandations reçues de TikTok (« Pour toi », vidéos similaires, hashtags), dans reserve.db.
 * Au lancement, le fil démarre tout de suite avec les vidéos de la réserve pas encore vues, pendant que
 * la page TikTok cachée cherche les nouvelles en arrière-plan. Légende, miniature et vues sont gardées
 * pour s’afficher sans requête. Les recommandations de plus de 7 jours et au-delà de [MAX] sont oubliées.
 */
internal class Reserve(context:Context) : SQLiteOpenHelper(context.applicationContext,"reserve.db",null,1) {
    override fun onCreate(db:SQLiteDatabase) {
        db.execSQL("CREATE TABLE reco(id TEXT PRIMARY KEY, url TEXT NOT NULL, author TEXT NOT NULL, cover TEXT, text TEXT, views INTEGER, added INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX reco_added ON reco(added)")
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int) = Unit

    /** Enregistre des liens de vidéos reçus (avec ce que [Covers] sait d’elles). */
    @Synchronized fun add(urls:List<String>) {
        if (urls.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            urls.forEachIndexed { i, url ->
                val id = Links.id(url) ?: return@forEachIndexed
                val meta = Covers.get(id)
                db.insertWithOnConflict("reco", null, ContentValues().apply {
                    put("id", id); put("url", url); put("author", url.substringAfter("/@").substringBefore("/").lowercase())
                    put("cover", meta?.cover); put("text", meta?.text); meta?.views?.let { put("views", it) }
                    // L’ordre de TikTok est gardé : la première reçue a la date la plus récente.
                    put("added", now - i)
                }, SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.delete("reco", "added < ?", arrayOf((now - 7 * 86_400_000L).toString()))
            db.execSQL("DELETE FROM reco WHERE id NOT IN (SELECT id FROM reco ORDER BY added DESC LIMIT $MAX)")
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /** Jusqu’à [count] recommandations pas encore vues, les plus récentes d’abord ; leurs infos rejoignent [Covers]. */
    @Synchronized fun take(count:Int, skip:Set<String>, blocked:Set<String>):List<String> {
        val out = ArrayList<String>()
        readableDatabase.query("reco", arrayOf("id","url","author","cover","text","views"), null, null, null, null, "added DESC").use { c ->
            while (c.moveToNext() && out.size < count) {
                val id = c.getString(0)
                if (id in skip || c.getString(2) in blocked) continue
                Covers.put(id, c.getString(3), c.getString(4), if (c.isNull(5)) null else c.getLong(5))
                out += c.getString(1)
            }
        }
        return out
    }

    /** Recommandations encore à voir. */
    @Synchronized fun unseen(skip:Set<String>):Int = readableDatabase.query("reco", arrayOf("id"), null, null, null, null, null).use { c ->
        var n = 0
        while (c.moveToNext()) if (c.getString(0) !in skip) n++
        n
    }

    @Synchronized fun clear() { writableDatabase.delete("reco", null, null) }

    companion object {
        const val MAX = 1500

        /**
         * Réordonne [items] pour qu’un même profil ne revienne pas plus de 2 fois d’affilée, en tenant compte de la fin
         * du fil ([tail]). Ordre d’origine gardé autant que possible ; une vidéo repoussée passe dès que c’est permis.
         */
        fun diversify(tail:List<String>, items:List<String>, author:(String) -> String):List<String> {
            val out = ArrayList<String>()
            val rest = items.toMutableList()
            fun lastTwo():Pair<String?,String?> {
                val all = tail.takeLast(2) + out.takeLast(2)
                val a = all.getOrNull(all.size - 1)?.let(author)
                val b = all.getOrNull(all.size - 2)?.let(author)
                return a to b
            }
            while (rest.isNotEmpty()) {
                val (a, b) = lastTwo()
                val i = rest.indexOfFirst { !(a != null && a == b && author(it) == a) }
                // Il ne reste que ce profil : ses vidéos attendront le prochain lot plutôt que de s’enchaîner.
                if (i < 0) break
                out += rest.removeAt(i)
            }
            return out
        }
    }
}
