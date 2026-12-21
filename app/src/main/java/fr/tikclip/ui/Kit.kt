package fr.tikclip.ui

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import fr.tikclip.R
import kotlin.math.roundToInt

/**
 * Habillage commun de TikClip, repris de DigTube : fond clair ou « nuit violette », boutons pilules avec dégradé
 * violet → rose pour l’action principale, feuilles du bas arrondies avec pastille d’icône.
 * Tailles de texte (sp) : 12, 13, 14, 16, 18, 20. Arrondis (dp) : 6, 12, 18, 24 et [PILL].
 */
internal class Kit(private val activity: Activity) {
    val night = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val ground = activity.getColor(R.color.ground)
    val surface = activity.getColor(R.color.surface)
    val card = activity.getColor(R.color.card)
    val ink = activity.getColor(R.color.ink)
    val muted = activity.getColor(R.color.muted)
    val accent = activity.getColor(R.color.accent)
    val accentEnd = activity.getColor(R.color.accent_end)
    val fillStart = activity.getColor(R.color.fill_start)
    val fillEnd = activity.getColor(R.color.fill_end)
    val onAccent = activity.getColor(R.color.on_accent)
    val accentSurface = activity.getColor(R.color.accent_surface)
    val line = activity.getColor(R.color.line)

    fun dp(value: Int) = (value * activity.resources.displayMetrics.density).roundToInt()
    fun column() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    fun row() = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    fun label(value: String, size: Int, color: Int, bold: Boolean = false) = TextView(activity).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        // En sombre, les cartes se détachent du fond par un fin liseré plutôt que par une ombre.
        if (color == card && night) setStroke(dp(1), line)
    }

    fun gradient(radius: Int = PILL) = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(fillStart, fillEnd))
        .apply { cornerRadius = dp(radius).toFloat() }

    fun ripple(base: android.graphics.drawable.Drawable, radius: Int) =
        RippleDrawable(ColorStateList.valueOf(0x33ffffff), base, rounded(-1, radius))

    fun icon(glyph: Glyph, color: Int) = ImageView(activity).apply {
        setImageDrawable(GlyphDrawable(glyph, color))
        scaleType = ImageView.ScaleType.FIT_XY
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Pastille ronde en dégradé portant une icône blanche (en-tête des feuilles). */
    fun badge(glyph: Glyph, size: Int = 44) = FrameLayout(activity).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(fillStart, fillEnd)).apply { shape = GradientDrawable.OVAL }
        addView(icon(glyph, Color.WHITE), FrameLayout.LayoutParams(dp(size / 2), dp(size / 2), Gravity.CENTER))
    }

    enum class Tone { PRIMARY, ACCENT, PLAIN }

    /**
     * Bouton pilule de barre d’outils : dégradé pour l’action principale ([Tone.PRIMARY]), fond doux sinon.
     * Le texte peut être vide (icône seule). [update] change le libellé et l’icône sans changer le style.
     */
    fun pill(text: String, glyph: Glyph?, tone: Tone = Tone.PLAIN, action: (() -> Unit)? = null) =
        object : TextView(activity) {
            override fun setEnabled(enabled: Boolean) {
                super.setEnabled(enabled)
                alpha = if (enabled) 1f else .35f
            }
        }.apply {
            tag = tone
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10), 0, dp(10), 0)
            compoundDrawablePadding = dp(6)
            if (action != null) {
                background = ripple(if (tone == Tone.PRIMARY) gradient() else rounded(surface, PILL), PILL)
                isFocusable = true
                setOnClickListener { action() }
            }
            update(this, text, glyph)
        }

    fun update(view: TextView, text: String, glyph: Glyph?) {
        val color = when (view.tag) { Tone.PRIMARY -> onAccent; Tone.ACCENT -> accent; else -> ink }
        view.text = text
        view.setTextColor(color)
        view.setCompoundDrawablesRelativeWithIntrinsicBounds(glyph?.let { GlyphDrawable(it, color, dp(18)) }, null, null, null)
        view.compoundDrawablePadding = if (text.isEmpty()) 0 else dp(6)
    }

    /** Bouton de feuille : dégradé pour l’action principale, teinte douce sinon. */
    fun button(value: String, primary: Boolean = false, action: () -> Unit) = TextView(activity).apply {
        text = value
        textSize = 14f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        minHeight = dp(46)
        minWidth = dp(48)
        setPadding(dp(20), 0, dp(20), 0)
        setTextColor(if (primary) onAccent else ink)
        background = ripple(if (primary) gradient() else rounded(surface, PILL), PILL)
        isFocusable = true
        setOnClickListener { action() }
    }

    fun input(hintText: String, value: String = "", lines: Int = 1) = EditText(activity).apply {
        hint = hintText
        setText(value)
        if (lines <= 1) setSingleLine(true) else { minLines = 2; maxLines = lines }
        setTextColor(ink)
        setHintTextColor(muted)
        textSize = 16f
        minHeight = dp(52)
        background = fieldBackground(12)
        setPadding(dp(16), dp(14), dp(16), dp(14))
    }

    /**
     * Champ de recherche avec une croix à droite pour effacer la saisie (visible dès qu’il y a du texte).
     * Renvoie le cadre à ajouter à la place du champ.
     */
    fun clearable(field: EditText): FrameLayout {
        val clear = FrameLayout(activity).apply {
            background = RippleDrawable(ColorStateList.valueOf(0x263446a3),
                GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(line) }, null)
            contentDescription = "Effacer la recherche"
            isFocusable = true
            addView(icon(Glyph.CLOSE, ink), FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
            visibility = if (field.text.isNullOrEmpty()) View.GONE else View.VISIBLE
            setOnClickListener {
                field.setText("")
                field.requestFocus()
                animate().cancel(); rotation = 0f
                animate().rotation(90f).setDuration(160).start()
            }
        }
        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                clear.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
        field.setPaddingRelative(field.paddingStart, field.paddingTop, dp(48), field.paddingBottom)
        return FrameLayout(activity).apply {
            addView(field, FrameLayout.LayoutParams(-1, -2))
            addView(clear, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(12) })
        }
    }

    /** Fond de champ : liseré discret, liseré violet quand le champ a le focus. */
    private fun fieldBackground(radius: Int) = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
            setColor(surface); cornerRadius = dp(radius).toFloat(); setStroke(dp(2), accent)
        })
        addState(intArrayOf(), GradientDrawable().apply {
            setColor(surface); cornerRadius = dp(radius).toFloat(); setStroke(dp(1), line)
        })
    }

    /** Feuille ouverte : la fenêtre et son texte, que l’appelant peut modifier (progression…). */
    class Sheet(val dialog: Dialog, val message: TextView)

    /**
     * Feuille de confirmation au style DigTube : carte arrondie en bas d’écran, pastille d’icône, titre, texte,
     * vue facultative ([extra], ex. un champ) et boutons pilules. [onConfirm] renvoie false pour garder la feuille
     * ouverte (saisie à corriger). [confirm] null : simple message avec le bouton [cancel].
     */
    fun sheet(glyph: Glyph, title: String, message: String, confirm: String?, cancel: String = "Annuler",
              extra: View? = null, onCancel: () -> Unit = {}, onConfirm: () -> Boolean = { true }): Sheet {
        val dialog = Dialog(activity)
        val shell = column().apply { setPadding(dp(8), 0, dp(8), dp(12)) }
        val box = column().apply {
            background = rounded(card, 24)
            setPadding(dp(20), dp(20), dp(20), dp(16))
            elevation = dp(6).toFloat()
        }
        val head = row()
        head.addView(badge(glyph), LinearLayout.LayoutParams(dp(44), dp(44)))
        head.addView(label(title, 18, ink, true).apply {
            setPadding(dp(14), 0, 0, 0)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            isAccessibilityHeading = true
        }, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(head)
        val text = label(message, 16, muted).apply {
            setLineSpacing(0f, 1.15f)
            setPadding(0, dp(12), 0, 0)
            visibility = if (message.isBlank()) View.GONE else View.VISIBLE
        }
        box.addView(text)
        extra?.let { box.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) }) }
        val actions = row().apply { gravity = Gravity.END; setPadding(0, dp(18), 0, 0) }
        actions.addView(button(cancel) { dialog.dismiss(); onCancel() })
        if (confirm != null) actions.addView(button(confirm, true) { if (onConfirm()) dialog.dismiss() },
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(10) })
        box.addView(actions, LinearLayout.LayoutParams(-1, -2))
        shell.addView(box)
        dialog.setContentView(shell)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(-1, -2)
            setGravity(Gravity.BOTTOM)
            if (extra != null) setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        }
        motion(dialog, shell)
        extra?.requestFocus()
        return Sheet(dialog, text)
    }

    /** Menu en feuille du bas : titre, bouton fermer, une ligne par choix avec son icône violette. */
    fun options(title: String, items: List<Triple<Glyph, String, () -> Unit>>) {
        val dialog = Dialog(activity)
        val shell = column().apply { setPadding(dp(8), 0, dp(8), dp(12)) }
        val box = column().apply {
            background = rounded(card, 24)
            setPadding(dp(12), dp(12), dp(12), dp(8))
            elevation = dp(6).toFloat()
        }
        box.addView(row().apply {
            addView(label(title, 18, ink, true).apply {
                setPadding(dp(12), dp(5), 0, dp(9))
                isAccessibilityHeading = true
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(FrameLayout(activity).apply {
                background = RippleDrawable(ColorStateList.valueOf(0x263446a3),
                    GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(surface) }, null)
                contentDescription = "Fermer"
                isFocusable = true
                addView(icon(Glyph.CLOSE, ink), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
                setOnClickListener { dialog.dismiss() }
            }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(4); bottomMargin = dp(4) })
        }, LinearLayout.LayoutParams(-1, -2))
        val list = column()
        items.forEach { (glyph, name, action) ->
            list.addView(row().apply {
                minimumHeight = dp(52)
                background = RippleDrawable(ColorStateList.valueOf(0x263446a3), null, rounded(-1, 12))
                setPadding(dp(12), dp(4), dp(12), dp(4))
                isFocusable = true
                setOnClickListener { dialog.dismiss(); action() }
                addView(icon(glyph, accent), LinearLayout.LayoutParams(dp(23), dp(23)))
                addView(label(name, 16, ink).apply { setPadding(dp(16), 0, 0, 0) })
            }, LinearLayout.LayoutParams(-1, -2))
        }
        val maxHeight = (activity.resources.displayMetrics.heightPixels * .63f).toInt()
        box.addView(ScrollView(activity).apply { addView(list) },
            LinearLayout.LayoutParams(-1, minOf(dp(56) * items.size, maxHeight)))
        shell.addView(box)
        dialog.setContentView(shell)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(-1, -2)
            setGravity(Gravity.BOTTOM)
        }
        motion(dialog, shell)
    }

    /** Assombrit l’arrière-plan, fait monter la feuille et permet de la fermer en la tirant vers le bas. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun motion(dialog: Dialog, root: View) {
        dialog.window?.apply {
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(.55f)
            attributes = attributes.apply { windowAnimations = R.style.SheetMotion }
        }
        var startY = 0f
        var dragging = false
        root.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { startY = event.rawY; dragging = true; view.animate().cancel(); true }
                MotionEvent.ACTION_MOVE -> {
                    if (dragging) view.translationY = (event.rawY - startY).coerceAtLeast(0f)
                    dragging
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!dragging) return@setOnTouchListener false
                    dragging = false
                    val pulled = view.translationY
                    if (event.actionMasked == MotionEvent.ACTION_UP && pulled > view.height * .25f) {
                        view.animate().translationY(view.height.toFloat()).setDuration(160)
                            .withEndAction { runCatching { dialog.dismiss() } }.start()
                    } else if (pulled > 0f) {
                        view.animate().translationY(0f).setDuration(260)
                            .setInterpolator(android.view.animation.OvershootInterpolator(1.6f)).start()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun content() = activity.findViewById<FrameLayout>(android.R.id.content)

    /** Bouton rond à icône violette des bandeaux (Voir, Partager). */
    private fun roundAction(glyph: Glyph, description: String, action: () -> Unit) = FrameLayout(activity).apply {
        background = RippleDrawable(ColorStateList.valueOf(0x33ffffff),
            GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (night) 0x33FFFFFF else 0x14000000) }, null)
        contentDescription = description
        isFocusable = true
        addView(icon(glyph, accent), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        setOnClickListener { action() }
    }

    /** Bandeau du bas : entre en glissant, part seul après [lifetime] ms ou en le tirant vers le bas. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun showBanner(banner: LinearLayout, tagName: String, bottom: Int, lifetime: Long, end: Int = 12): () -> Unit {
        val root = content() ?: return {}
        root.findViewWithTag<View>(tagName)?.let(root::removeView)
        banner.tag = tagName
        banner.gravity = Gravity.CENTER_VERTICAL
        banner.background = rounded(if (night) 0xFF202028.toInt() else 0xFFFFFFFF.toInt(), 18)
        banner.elevation = dp(10).toFloat()
        banner.setPadding(dp(8), dp(8), dp(8), dp(8))
        banner.isClickable = true
        val dismiss = {
            banner.animate().translationY(dp(140).toFloat()).alpha(0f).setDuration(200).withEndAction { root.removeView(banner) }.start()
            Unit
        }
        var downY = 0f
        banner.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> downY = event.rawY
                MotionEvent.ACTION_MOVE -> banner.translationY = (event.rawY - downY).coerceAtLeast(0f)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    if (banner.translationY > dp(30)) dismiss() else banner.animate().translationY(0f).setDuration(150).start()
            }
            true
        }
        val insets = root.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.systemBars())?.bottom ?: 0
        root.addView(banner, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(end), dp(bottom) + insets) })
        banner.translationY = dp(140).toFloat()
        banner.animate().translationY(0f).setDuration(260).setInterpolator(android.view.animation.OvershootInterpolator(1.1f)).start()
        banner.postDelayed({ if (banner.isAttachedToWindow) dismiss() }, lifetime)
        return dismiss
    }

    /**
     * Popin de capture, comme DigTube : miniature de l’image enregistrée, dossier, boutons Voir et Partager.
     * La miniature apparaît avec un petit zoom.
     */
    fun captureBanner(preview: android.graphics.Bitmap, uri: android.net.Uri, folder: String = "Pictures/TikClip", bottom: Int = 24, end: Int = 12,
                      title: String = "Capture enregistrée", mime: String = "image/png", what: String = "l’image") {
        val banner = row()
        val thumb = ImageView(activity).apply {
            setImageBitmap(preview)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(surface, 12)
            clipToOutline = true
            contentDescription = "Aperçu de l’image enregistrée"
        }
        val ratio = preview.width.toFloat() / maxOf(1, preview.height)
        banner.addView(thumb, LinearLayout.LayoutParams((dp(64) * ratio).roundToInt().coerceIn(dp(40), dp(100)), dp(64)))
        val copy = column().apply { setPadding(dp(12), 0, dp(4), 0) }
        copy.addView(label(title, 14, ink, true))
        copy.addView(label(folder, 12, muted).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE })
        banner.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        lateinit var dismiss: () -> Unit
        banner.addView(roundAction(if (mime.startsWith("video")) Glyph.PLAY else Glyph.IMAGE, "Voir $what") {
            dismiss()
            runCatching { activity.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(uri, mime)
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                .onFailure { android.widget.Toast.makeText(activity, "Aucune appli pour ouvrir $what.", android.widget.Toast.LENGTH_SHORT).show() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(8) })
        banner.addView(roundAction(Glyph.SHARE, "Partager $what") {
            dismiss()
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType(mime)
                .putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { activity.startActivity(android.content.Intent.createChooser(send, "Partager $what")) }
        }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(4) })
        dismiss = showBanner(banner, "capture-banner", bottom, 5000, end)
        if (LikeEffect.animate()) {
            thumb.scaleX = .4f; thumb.scaleY = .4f; thumb.alpha = 0f
            thumb.animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(120).setDuration(320)
                .setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
        }
    }

    /** Bandeau avec une action (ex. « Annuler » après un abonnement). */
    fun actionBanner(message: String, detail: String, actionLabel: String, glyph: Glyph, action: () -> Unit,
                     bottom: Int = 24, lifetime: Long = 5000, end: Int = 12) {
        val banner = row()
        banner.addView(badge(glyph, 40), LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(4) })
        val copy = column().apply { setPadding(dp(12), 0, dp(4), 0) }
        copy.addView(label(message, 14, ink, true))
        copy.addView(label(detail, 12, muted).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        banner.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        lateinit var dismiss: () -> Unit
        banner.addView(label(actionLabel, 14, accent, true).apply {
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = ripple(ColorDrawable(Color.TRANSPARENT), 12)
            isFocusable = true
            setOnClickListener { dismiss(); action() }
        })
        dismiss = showBanner(banner, "action-banner", bottom, lifetime, end)
    }

    /** Palette des effets (confettis, étincelles) : celle de DigTube. */
    fun effectColors() = intArrayOf(accent, accentEnd, 0xFFF0306B.toInt(), 0xFFFFC94D.toInt(), if (night) 0xFF93C5FD.toInt() else accent)

    /**
     * Page plein écran au style DigTube : bouton retour, titre, sous-titre facultatif et contenu défilant.
     * Renvoie la colonne où ajouter le contenu.
     */
    fun page(title: String, subtitle: String? = null, trailing: View? = null, back: (() -> Unit)? = null): LinearLayout {
        val root = column().apply {
            setBackgroundColor(ground)
            setOnApplyWindowInsetsListener { v, i ->
                val bars = i.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout()
                    or android.view.WindowInsets.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                android.view.WindowInsets.CONSUMED
            }
        }
        val head = row().apply { setPadding(dp(4), dp(6), dp(12), dp(6)) }
        head.addView(FrameLayout(activity).apply {
            background = ripple(ColorDrawable(Color.TRANSPARENT), 12)
            contentDescription = "Retour"
            isFocusable = true
            addView(icon(Glyph.BACK, ink), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            setOnClickListener { back?.invoke() ?: activity.finish() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        val titles = column().apply { setPadding(dp(4), 0, 0, 0) }
        titles.addView(label(title, 20, ink, true).apply {
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            isAccessibilityHeading = true
        })
        subtitle?.let { titles.addView(label(it, 13, muted).apply { tag = "subtitle" }) }
        head.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        trailing?.let { head.addView(it) }
        root.addView(head)
        val body = column().apply { setPadding(dp(16), dp(4), dp(16), dp(24)) }
        root.addView(ScrollView(activity).apply { isFillViewport = true; addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        activity.window.setDecorFitsSystemWindows(false)
        activity.setContentView(root)
        return body
    }

    companion object {
        /** Arrondi « gélule » : Android le ramène à la moitié du plus petit côté. */
        const val PILL = 999
    }
}
