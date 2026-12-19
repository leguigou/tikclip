package fr.tikclip.direct

import java.util.concurrent.ConcurrentHashMap

/** Miniature, texte et vues d’une vidéo, notés au passage quand TikTok les fournit avec la liste des vidéos. */
internal data class VideoMeta(val cover:String?, val text:String?, val views:Long?)

/** Mémoire des miniatures du fil (par identifiant de vidéo), pour la grille des vidéos. */
internal object Covers {
    private val known = ConcurrentHashMap<String,VideoMeta>()

    fun put(id:String, cover:String?, text:String?, views:Long?) {
        if (id.isEmpty() || (cover == null && text == null)) return
        val old = known[id]
        known[id] = VideoMeta(cover ?: old?.cover, text?.ifEmpty { null } ?: old?.text, views ?: old?.views)
    }

    fun get(id:String):VideoMeta? = known[id]
}
