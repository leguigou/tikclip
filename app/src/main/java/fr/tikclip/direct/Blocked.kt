package fr.tikclip.direct

import android.content.Context

/**
 * Liste noire : profils qui n’intéressent pas (pouce vers le bas sur la vidéo).
 * Leurs vidéos ne sont plus proposées dans Pour toi / Découvrir, les hashtags et les vidéos similaires.
 * Enregistrée sur le téléphone seulement ; gérée dans Paramètres › Profils masqués.
 */
internal class Blocked(context:Context) {
    private val prefs = context.applicationContext.getSharedPreferences("blocked", Context.MODE_PRIVATE)

    data class Entry(val name:String, val added:Long)

    fun all():List<Entry> = prefs.all.mapNotNull { (name, added) -> (added as? Long)?.let { Entry(name, it) } }.sortedByDescending { it.added }

    fun names():Set<String> = prefs.all.keys.toSet()

    fun isBlocked(name:String) = prefs.contains(name.lowercase())

    fun block(name:String) { if (name.isNotEmpty()) prefs.edit().putLong(name.lowercase(), System.currentTimeMillis()).apply() }

    fun unblock(name:String) = prefs.edit().remove(name.lowercase()).apply()

    fun count() = prefs.all.size
}
