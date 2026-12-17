package fr.tikclip.feed

import android.app.Activity
import android.app.AlertDialog
import android.widget.Toast
import fr.tikclip.AppUpdates
import fr.tikclip.AvailableUpdate
import fr.tikclip.UpdateFailure
import java.io.File
import java.util.concurrent.Executors

internal class Updates(private val activity: Activity, private val notify: (Boolean) -> Unit) {
    private val source = AppUpdates(activity.applicationContext)
    private val io = Executors.newSingleThreadExecutor()
    private var busy = false
    private var requested = false
    private var ready: File? = null
    private var candidate: AvailableUpdate? = null
    val version get() = source.versionName

    private fun toast(text: String) = Toast.makeText(activity,text,Toast.LENGTH_LONG).show()
    private fun display() {
        val update = candidate ?: return
        val file = ready
        AlertDialog.Builder(activity).setTitle("TikClip ${update.versionName}")
            .setMessage(if (file == null) "Télécharger depuis tikclip.deloffre.fr ?"
                else "L’APK est vérifié. Confirme son installation dans Android.")
            .setNegativeButton("Plus tard",null)
            .setPositiveButton(if (file == null) "Télécharger" else "Installer") { _,_ ->
                if (file != null) install(file) else download(update)
            }.show()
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
        val dialog = AlertDialog.Builder(activity).setTitle("TikClip ${update.versionName}")
            .setMessage("Téléchargement…").setCancelable(false)
            .setNegativeButton("Masquer",null).show()
        io.execute {
            val result = runCatching {
                source.download(update) { n -> activity.runOnUiThread {
                    if (dialog.isShowing) dialog.setMessage(if (n < 100) "Téléchargement · $n %" else "Vérification…")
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
