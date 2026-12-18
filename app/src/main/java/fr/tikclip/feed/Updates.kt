package fr.tikclip.feed

import android.app.Activity
import android.widget.Toast
import fr.tikclip.AppUpdates
import fr.tikclip.AvailableUpdate
import fr.tikclip.UpdateFailure
import fr.tikclip.ui.Glyph
import fr.tikclip.ui.Kit
import java.io.File
import java.util.concurrent.Executors

internal class Updates(private val activity: Activity, private val notify: (Boolean) -> Unit) {
    private val source = AppUpdates(activity.applicationContext)
    private val io = Executors.newSingleThreadExecutor()
    private val kit by lazy { Kit(activity) }
    private var busy = false
    private var requested = false
    private var ready: File? = null
    private var candidate: AvailableUpdate? = null
    val version get() = source.versionName

    private fun toast(text: String) = Toast.makeText(activity,text,Toast.LENGTH_LONG).show()
    private fun display() {
        val update = candidate ?: return
        val file = ready
        kit.sheet(Glyph.DOWNLOAD, "TikClip ${update.versionName}",
            if (file == null) "Télécharger depuis tikclip.deloffre.fr ?"
                else "L’APK est vérifié. Confirme son installation dans Android.",
            if (file == null) "Télécharger" else "Installer", "Plus tard") {
            if (file != null) install(file) else download(update)
            true
        }
    }

    private fun install(file: File) {
        runCatching { source.openInstaller(activity,file) }
            .onSuccess { if (!it) toast("Autorise TikClip comme source d’installation puis reviens ici.") }
            .onFailure { ready = null; toast("Impossible d’ouvrir l’installateur Android.") }
    }

    fun resume() {
        if (source.consumePermissionReturn()) {
            if (ready != null) display() else check(true)
        }
    }

    fun check(manual: Boolean) {
        if (manual) requested = true
        if (busy) return
        busy = true
        if (manual) toast("Vérification de la version…")
        io.execute {
            val result = runCatching {
                val newest = source.check()
                val saved = newest?.let { source.restoreDownloaded() }
                newest to saved?.takeIf { it.first == newest }?.second
            }
            activity.runOnUiThread {
                if (activity.isDestroyed || activity.isFinishing) return@runOnUiThread
                busy = false
                result.onSuccess { (update,file) ->
                    candidate = update
                    ready = file
                    notify(update != null)
                    if (requested) {
                        if (update == null) toast("TikClip $version est à jour.") else display()
                    }
                }.onFailure { if (requested) toast("Dépôt inaccessible. Réessaie plus tard.") }
                requested = false
            }
        }
    }

    private fun download(update: AvailableUpdate) {
        if (busy) return
        busy = true
        val sheet = kit.sheet(Glyph.DOWNLOAD, "TikClip ${update.versionName}", "Téléchargement…", null, "Masquer")
        val dialog = sheet.dialog.apply { setCancelable(false) }
        io.execute {
            val result = runCatching {
                source.download(update) { n -> activity.runOnUiThread {
                    if (dialog.isShowing) sheet.message.text = if (n < 100) "Téléchargement · $n %" else "Vérification…"
                } }
            }
            activity.runOnUiThread {
                if (activity.isDestroyed || activity.isFinishing) return@runOnUiThread
                busy = false
                val visible = dialog.isShowing
                dialog.dismiss()
                result.onSuccess {
                    ready = it
                    if (visible || requested) display() else toast("Mise à jour prête dans le menu.")
                }.onFailure { toast((it as? UpdateFailure)?.message ?: "Échec du téléchargement.") }
                requested = false
            }
        }
    }
    fun close() { io.shutdownNow() }
}
