package fr.tikclip.direct

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import fr.tikclip.Settings
import fr.tikclip.ui.FollowEffect
import fr.tikclip.ui.Glyph
import fr.tikclip.ui.GlyphDrawable
import fr.tikclip.ui.Kit
import fr.tikclip.ui.LikeEffect
import java.text.Normalizer

/**
 * Page « Abonnements » : tous les comptes suivis avec leur photo, comme l’onglet Abonnements de DigTube.
 * Tri Récents ou A → Z, filtre instantané au-delà de 8 comptes, « Abonné ✓ » pour se désabonner après confirmation.
 * Toucher un compte ouvre ses vidéos dans le lecteur.
 */
class SubscriptionsActivity : Activity() {
    private val kit by lazy { Kit(this) }
    private val channels by lazy { Channels(this) }
    private val search by lazy { ChannelSearch(this, kit, channels, { emptyList() }, { render() }, ::watch) }
    private lateinit var body: LinearLayout
    private lateinit var list: LinearLayout
    private var byName = false
    private var filter = ""
    private val completing = HashSet<String>()

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Settings.themed(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LikeEffect.force = Settings(this).animations
        byName = savedInstanceState?.getBoolean("by_name") ?: false
        val find = FrameLayout(this).apply {
            background = kit.ripple(kit.gradient(), Kit.PILL)
            contentDescription = "Chercher une chaîne"
            isFocusable = true
            addView(kit.icon(Glyph.SEARCH, Color.WHITE), FrameLayout.LayoutParams(kit.dp(20), kit.dp(20), Gravity.CENTER))
            setOnClickListener { search.show() }
            layoutParams = LinearLayout.LayoutParams(kit.dp(44), kit.dp(44))
        }
        body = kit.page("Abonnements", "", find)
        list = kit.column()
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("by_name", byName)
        super.onSaveInstanceState(outState)
    }

    private fun watch(name: String) {
        setResult(RESULT_OK, Intent().putExtra(EXTRA_CHANNEL, name))
        finish()
    }

    private fun key(text: String) = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")

    private fun render() {
        val all = channels.all()
        (window.decorView.findViewWithTag<android.widget.TextView>("subtitle"))?.text = when (all.size) {
            0 -> "Aucun compte suivi"
            1 -> "1 compte suivi sur ${Channels.LIMIT}"
            else -> "${all.size} comptes suivis sur ${Channels.LIMIT}"
        }
        body.removeAllViews()
        if (all.isEmpty()) { empty(); return }
        val chips = kit.row().apply { setPadding(0, kit.dp(4), 0, kit.dp(8)) }
        chips.addView(chip("Récents", !byName) { byName = false; render() })
        chips.addView(chip("A → Z", byName) { byName = true; render() })
        body.addView(chips)
        if (all.size > 8) {
            body.addView(kit.clearable(kit.input("Filtrer mes comptes", filter).apply {
                setCompoundDrawablesRelativeWithIntrinsicBounds(GlyphDrawable(Glyph.SEARCH, kit.muted, kit.dp(20)), null, null, null)
                compoundDrawablePadding = kit.dp(10)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        filter = s?.toString().orEmpty(); fill(all)
                    }
                    override fun afterTextChanged(s: Editable?) = Unit
                })
            }), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = kit.dp(8) })
        }
        body.addView(list, LinearLayout.LayoutParams(-1, -2))
        fill(all)
        // Photos manquantes (comptes ajoutés à la main ou depuis une ancienne version) : lues en arrière-plan.
        all.filter { it.avatar == null && completing.add(it.name) }.take(12).forEach { channel ->
            search.complete(channel.name) { fill(channels.all()) }
        }
    }

    private fun fill(all: List<Channel>) {
        list.removeAllViews()
        val wanted = key(filter.trim().removePrefix("@"))
        val shown = all.filter { wanted.isEmpty() || wanted in key(it.name) || wanted in key(it.title.orEmpty()) }
            .let { if (byName) it.sortedBy { c -> key(c.title ?: c.name) } else it }
        if (shown.isEmpty()) list.addView(kit.label("Aucun compte pour « ${filter.trim()} ».", 14, kit.muted).apply {
            gravity = Gravity.CENTER; setPadding(0, kit.dp(24), 0, kit.dp(24))
        }, LinearLayout.LayoutParams(-1, -2))
        shown.forEachIndexed { index, channel -> list.addView(row(channel, index)) }
    }

    private fun row(channel: Channel, index: Int): View {
        val row = kit.row().apply {
            setPadding(kit.dp(10), kit.dp(10), kit.dp(10), kit.dp(10))
            background = kit.ripple(kit.rounded(kit.card, 18), 18)
            elevation = if (kit.night) 0f else kit.dp(1).toFloat()
            isFocusable = true
            contentDescription = "Profil de @${channel.name}"
            setOnClickListener {
                startActivityForResult(Intent(this@SubscriptionsActivity, ProfileActivity::class.java)
                    .putExtra(ProfileActivity.EXTRA_NAME, channel.name), PROFILE)
            }
        }
        row.addView(search.avatar(channel.name, channel.avatar, 52), LinearLayout.LayoutParams(kit.dp(52), kit.dp(52)))
        val names = kit.column().apply { setPadding(kit.dp(12), 0, kit.dp(8), 0) }
        names.addView(kit.label(channel.title ?: "@${channel.name}", 16, kit.ink, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        names.addView(kit.label(listOfNotNull(if (channel.title != null) "@${channel.name}" else null,
            channel.followers?.let { "${ChannelSearch.compact(it)} abonnés" }).ifEmpty { listOf("Compte TikTok public") }.joinToString(" · "),
            13, kit.muted).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        row.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(kit.button("Abonné ✓") {}.apply {
            minHeight = kit.dp(40)
            setPadding(kit.dp(14), 0, kit.dp(14), 0)
            contentDescription = "Ne plus suivre @${channel.name}"
            setOnClickListener {
                kit.sheet(Glyph.CLOSE, "Ne plus suivre @${channel.name} ?", "Ses vidéos ne seront plus dans « Mes comptes ».", "Ne plus suivre") {
                    FollowEffect.play(this, false, kit.effectColors(), kit.muted)
                    channels.unfollow(channel.name)
                    row.animate().alpha(0f).translationX(row.width.toFloat()).setDuration(260).withEndAction { render() }.start()
                    kit.actionBanner("Abonnement retiré", "@${channel.name}", "Annuler", Glyph.BACK, {
                        channels.follow(channel.name, Profile(channel.name, channel.title, channel.avatar, channel.followers, emptyList()))
                        render()
                    })
                    true
                }
            }
        })
        row.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = kit.dp(8) }
        // Arrivée en cascade, comme les listes de DigTube.
        if (LikeEffect.animate() && index < 12) {
            row.alpha = 0f
            row.translationY = kit.dp(12).toFloat()
            row.animate().alpha(1f).translationY(0f).setStartDelay(index * 35L).setDuration(220).start()
        }
        return row
    }

    private fun chip(text: String, selected: Boolean, action: () -> Unit) = kit.label(text, 14, if (selected) kit.ground else kit.ink, true).apply {
        gravity = Gravity.CENTER
        minHeight = kit.dp(36)
        setPadding(kit.dp(16), 0, kit.dp(16), 0)
        background = kit.ripple(kit.rounded(if (selected) kit.ink else kit.surface, 12), 12)
        isFocusable = true
        isSelected = selected
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = kit.dp(8) }
        setOnClickListener { if (!selected) action() }
    }

    private fun empty() {
        val box = kit.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(kit.dp(24), kit.dp(48), kit.dp(24), kit.dp(24))
        }
        box.addView(kit.badge(Glyph.HEART, 72), LinearLayout.LayoutParams(kit.dp(72), kit.dp(72)))
        box.addView(kit.label("Aucun abonnement pour l’instant", 18, kit.ink, true).apply {
            gravity = Gravity.CENTER; setPadding(0, kit.dp(16), 0, kit.dp(6))
        })
        box.addView(kit.label("Cherche un compte avec la loupe, ou touche le « + » sous la photo d’un créateur pendant une vidéo.",
            14, kit.muted).apply { gravity = Gravity.CENTER })
        box.addView(kit.button("Chercher une chaîne", true) { search.show() },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = kit.dp(20) })
        body.addView(box, LinearLayout.LayoutParams(-1, -2))
        box.background = ColorDrawable(Color.TRANSPARENT)
    }

    /** Vidéo touchée sur un profil : on la transmet au lecteur. */
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PROFILE) return
        if (resultCode == RESULT_OK && data != null) { setResult(RESULT_OK, data); finish() } else render()
    }

    companion object {
        private const val PROFILE = 41
        const val EXTRA_CHANNEL = "channel"
    }
}
