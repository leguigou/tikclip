package fr.tikclip.direct

import android.app.Activity
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import fr.tikclip.feed.storePngUri
import fr.tikclip.ui.Glyph
import fr.tikclip.ui.Kit
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Photo de profil en grand, en popin sur fond sombre, avec un bouton rond disquette pour l’enregistrer
 * dans Pictures/TikClip (comme les captures) et un bouton pour fermer. Toucher autour ferme la popin.
 */
internal object AvatarViewer {
    private val io = Executors.newSingleThreadExecutor()

    fun show(activity:Activity, kit:Kit, name:String, url:String?) {
        if (url == null) { Toast.makeText(activity, "Pas de photo de profil pour @$name", Toast.LENGTH_SHORT).show(); return }
        val dialog = Dialog(activity)
        val root = FrameLayout(activity).apply {
            setBackgroundColor(0xE6000000.toInt())
            setOnClickListener { dialog.dismiss() }
        }
        val column = kit.column().apply { gravity = Gravity.CENTER_HORIZONTAL; isClickable = true }
        val size = (minOf(activity.resources.displayMetrics.widthPixels, activity.resources.displayMetrics.heightPixels) * .86f).toInt()
        val frame = FrameLayout(activity).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF1C1C24.toInt()) }
            clipToOutline = true
        }
        val image = ImageView(activity).apply { scaleType = ImageView.ScaleType.CENTER_CROP; contentDescription = "Photo de profil de @$name" }
        frame.addView(image, FrameLayout.LayoutParams(-1, -1))
        val spinner = ProgressBar(activity).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.WHITE) }
        frame.addView(spinner, FrameLayout.LayoutParams(kit.dp(44), kit.dp(44), Gravity.CENTER))
        column.addView(frame, LinearLayout.LayoutParams(size, size))
        column.addView(kit.label("@$name", 18, Color.WHITE, true).apply { gravity = Gravity.CENTER; setPadding(0, kit.dp(16), 0, kit.dp(20)) })

        var bitmap:Bitmap? = null
        val buttons = kit.row().apply { gravity = Gravity.CENTER }
        fun round(glyph:Glyph, label:String, action:() -> Unit) = FrameLayout(activity).apply {
            background = kit.ripple(GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33FFFFFF) }, Kit.PILL)
            contentDescription = label
            isFocusable = true
            addView(kit.icon(glyph, Color.WHITE), FrameLayout.LayoutParams(kit.dp(26), kit.dp(26), Gravity.CENTER))
            setOnClickListener { action() }
        }
        val save = round(Glyph.SAVE, "Enregistrer la photo") {
            val shown = bitmap ?: return@round
            io.execute {
                val uri = activity.storePngUri(shown.copy(Bitmap.Config.ARGB_8888, false), "TikClip-@$name-${System.currentTimeMillis()}.png")
                activity.runOnUiThread {
                    if (activity.isDestroyed) return@runOnUiThread
                    if (uri == null) Toast.makeText(activity, "Enregistrement impossible", Toast.LENGTH_SHORT).show()
                    else {
                        dialog.dismiss()
                        kit.captureBanner(Bitmap.createScaledBitmap(shown, 160, 160, true), uri)
                    }
                }
            }
        }.apply { alpha = .4f; isEnabled = false }
        buttons.addView(save, LinearLayout.LayoutParams(kit.dp(60), kit.dp(60)).apply { marginEnd = kit.dp(28) })
        buttons.addView(round(Glyph.CLOSE, "Fermer") { dialog.dismiss() }, LinearLayout.LayoutParams(kit.dp(60), kit.dp(60)))
        column.addView(buttons)
        root.addView(column, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        }
        frame.scaleX = .85f; frame.scaleY = .85f; frame.alpha = 0f
        dialog.show()
        frame.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220).start()

        // Photo en pleine définition (avatarLarger de TikTok), téléchargée une fois.
        io.execute {
            val loaded = runCatching {
                val conn = URL(url).openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 6000; conn.readTimeout = 10000
                    conn.inputStream.use { BitmapFactory.decodeStream(it) }
                } finally { conn.disconnect() }
            }.getOrNull()
            activity.runOnUiThread {
                if (!dialog.isShowing) return@runOnUiThread
                spinner.visibility = View.GONE
                if (loaded == null) { Toast.makeText(activity, "Photo indisponible", Toast.LENGTH_SHORT).show(); return@runOnUiThread }
                bitmap = loaded
                image.setImageBitmap(loaded)
                save.isEnabled = true
                save.animate().alpha(1f).setDuration(150).start()
            }
        }
    }
}
