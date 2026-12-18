package fr.tikclip.feed

import android.app.*
import android.content.*
import android.graphics.*
import fr.tikclip.ui.Glyph
import fr.tikclip.ui.Kit
import android.os.*
import android.view.*
import android.webkit.*
import android.widget.*
import java.util.concurrent.Executors
import kotlin.math.*

class FeedActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("feed", MODE_PRIVATE) }
    private val ids by lazy {
        prefs.getString("ids", null)?.split(",")?.toMutableList()
            ?: mutableListOf(
                "6768504823336815877", "7410485824925502751", "6718335390845095173",
                "7436887138219724074", "6849705579070508294", "7428708145884859690",
                "7441617896528203051", "7471291688854490410", "7470231646059679022",
                "7354111341830950187"
            )
    }
    private val stats by lazy { Metrics(filesDir) }
    private val kit by lazy { Kit(this) }
    private lateinit var root: LinearLayout
    private lateinit var web: WebView
    private lateinit var still: ImageView
    private lateinit var info: TextView
    private lateinit var menu: TextView
    private lateinit var png: TextView
    private var live = true
    private var currentClip = 0
    private var hasUpdate = false
    private val updates by lazy { Updates(this) { found ->
        hasUpdate = found
        kit.update(menu, if (found) "MAJ" else "", if (found) Glyph.DOWNLOAD else Glyph.MORE)
    } }
    private lateinit var pause: TextView
    private lateinit var previous: TextView
    private lateinit var next: TextView
    private val frames = ArrayDeque<Pair<Long,Bitmap>>()
    private lateinit var timeline: LinearLayout
    private lateinit var position: TextView
    private lateinit var controls: LinearLayout
    private var sought: Bitmap? = null
    private var seeking = false
    private var selected = -1
    private var index = 0
    private var generation = 0
    private var active = false
    private var copying = false
    private var playing = false
    private var lastState = -9
    private var lastLog = 0L
    private var pendingPause = false
    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()
    private fun toast(s: String) = Toast.makeText(this,s,Toast.LENGTH_SHORT).show()
    private fun row() = LinearLayout(this).apply {
        gravity = Gravity.CENTER
        setPadding(dp(8),0,dp(8),0)
        root.addView(this, -1, dp(60))
    }
    // Boutons pilules au style DigTube : dégradé violet → rose pour l’action principale.
    private fun LinearLayout.label(title: String, glyph: Glyph?, weight: Float, tone: Kit.Tone = Kit.Tone.PLAIN,
                                   click: (() -> Unit)? = null) = kit.pill(title, glyph, tone, click).also { t ->
        addView(t, LinearLayout.LayoutParams(0,dp(46),weight).apply { setMargins(dp(3),0,dp(3),0) })
    }
    private fun pauseState(text: String) = kit.update(pause, text, if (text == "Pause") Glyph.PAUSE else Glyph.PLAY)

    override fun attachBaseContext(base: Context) = super.attachBaseContext(fr.tikclip.Settings.themed(base))

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(kit.ground)
            setOnApplyWindowInsetsListener { v,i ->
                val bars = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom)
                WindowInsets.CONSUMED
            }
        }
        window.setDecorFitsSystemWindows(false)
        setContentView(root)
        // Le lecteur reste sur fond noir, dans une carte arrondie comme les vidéos de DigTube.
        val viewport = FrameLayout(this).apply {
            background = kit.rounded(Color.BLACK, 18)
            clipToOutline = true
        }
        root.addView(viewport,LinearLayout.LayoutParams(-1,0,1f).apply { setMargins(dp(8),0,dp(8),0) })
        web = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mediaPlaybackRequiresUserGesture = false
            webViewClient = object: WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, r: WebResourceRequest) =
                    r.url.scheme != "https" || (r.isForMainFrame &&
                        (!live || r.url.host != "www.tiktok.com"))
                override fun onPageStarted(view: WebView, url: String, icon: Bitmap?) {
                    if (live) {
                        playing = false
                        generation++
                        frames.clear()
                        currentClip = 0
                        resumeFrames()
                    }
                }
            }
        }
        viewport.addView(web,-1,-1)
        still = ImageView(this).apply {
            setBackgroundColor(Color.BLACK)
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
        }
        viewport.addView(still,-1,-1)
        info = kit.label("", 13, kit.muted).apply {
            gravity = Gravity.CENTER
            setOnClickListener { if (selected < 0) open(if (live) -1 else index) }
        }
        root.addView(info,-1,dp(32))
        timeline = row().apply {
            label("33 ms",Glyph.SKIP_BACK,1f,Kit.Tone.ACCENT) { seek(-33) }.contentDescription = "Reculer de 33 ms"
            position = label("Vidéo",null,1.3f)
            label("33 ms",Glyph.SKIP_NEXT,1f,Kit.Tone.ACCENT) { seek(33) }.contentDescription = "Avancer de 33 ms"
        }
        controls = row().apply {
            previous = label("−1",Glyph.CHEVRON_LEFT,1f) { step(-1) }
            pause = label("Pause",Glyph.PAUSE,1.8f,Kit.Tone.PRIMARY) { toggle() }
            next = label("+1",Glyph.CHEVRON,1f) { step(1) }
            png = label("PNG",Glyph.CAMERA,1.35f,Kit.Tone.ACCENT) { save() }
            menu = label("",Glyph.MORE,1f) { options() }
            menu.contentDescription = "Menu et mises à jour"
        }
        open(-1)
        if (packageName == "fr.tikclip") updates.check(false)
        if (saved == null && intent.action == Intent.ACTION_SEND)
            addLinks(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
    }

    private fun options() {
        val version = if (hasUpdate) "Mise à jour disponible" else "Mises à jour"
        kit.options("TikClip  ${updates.version}", listOf(
            Triple(Glyph.SPARK, "Pour toi · TikTok") { open(-1) },
            Triple(Glyph.LINK, "Ouvrir un lien TikTok") { prompt() },
            Triple(Glyph.LIST, "Sélection de vidéos") { open(prefs.getInt("index",0).coerceIn(ids.indices)) },
            Triple(Glyph.HISTORY, "Performances et CSV") { metrics() },
            if (packageName == "fr.tikclip") Triple(Glyph.DOWNLOAD, version) { updates.check(true) }
            else Triple(Glyph.BACK, "Retour au flux direct") { finish() }
        ))
    }

    private var down = 0f
    private var tracking = false
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (seeking) return true
        if (live || selected >= 0) return super.dispatchTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            down = e.y
            tracking = down > (web.parent as View).top && down < (web.parent as View).bottom
        }
        if (tracking && e.actionMasked == MotionEvent.ACTION_UP && abs(down-e.y) > dp(64)) {
            val cancel = MotionEvent.obtain(e)
            cancel.action = MotionEvent.ACTION_CANCEL
            super.dispatchTouchEvent(cancel)
            cancel.recycle()
            open((index + (if (down > e.y) 1 else -1) + ids.size) % ids.size)
            return true
        }
        return super.dispatchTouchEvent(e)
    }

    private fun open(i: Int) {
        if (stats.video.isNotEmpty()) stats.log("leave")
        generation++
        live = i < 0
        currentClip = 0
        if (!live) {
            index = i
            prefs.edit().putInt("index",i).apply()
        }
        stats.reset(if (live) "feed" else ids[i])
        lastLog = 0
        lastState = -9
        playing = false
        frames.clear()
        resumeFrames()
        info.visibility = View.VISIBLE
        info.text = "Chargement TikTok…   ↑   Vidéo suivante"
        web.stopLoading()
        if (live) web.loadUrl(FOR_YOU) else web.loadDataWithBaseURL("https://tikclip.invalid/",playerPage(ids[i]),"text/html","UTF-8",null)
    }

    private fun poll() {
        if (!active) return
        if (selected >= 0) { ui.postDelayed(::poll, 250); return }
        val token = generation
        web.evaluateJavascript(if (live) feedScript("poll") else "window.clipId === '${ids[index]}' ? window.state : -2") { value ->
            if (!active || generation != token || selected >= 0) return@evaluateJavascript
            val result = value?.toIntOrNull() ?: -2
            val state = if (live && result >= 10) result % 10 else result
            if (live && result >= 10 && result / 10 != currentClip) {
                if (currentClip != 0) {
                    stats.log("leave")
                    stats.reset("feed_${result/10}")
                    lastLog = 0
                }
                generation++
                currentClip = result / 10
                lastState = -9
                frames.clear()
                pendingPause = false
            }
            playing = state == 1
            if (state != lastState) {
                lastState = state
                if (playing && stats.first == null) stats.first = stats.elapsed()
                stats.log("state_$state")
            }
            val unavailable = state == -3 || (state == -2 && stats.elapsed() > 12000)
            info.visibility = if (unavailable) View.VISIBLE else View.GONE
            if (unavailable) info.text = "Vidéo non détectée · Toucher pour réessayer"
            if (stats.elapsed() - lastLog > 5000) {
                stats.log("sample")
                lastLog = stats.elapsed()
            }
        }
        ui.postDelayed(::poll, 250)
    }

    private fun tick() {
        if (!active) return
        if (playing && selected < 0 && !copying && !pendingPause) capture()
        ui.postDelayed(::tick, 50)
    }

    private fun capture(afterSeek: ((Bitmap?) -> Unit)? = null) {
        if (web.width <= 0 || web.height <= 0) { pendingPause = false; afterSeek?.invoke(null); return }
        val point = IntArray(2)
        web.getLocationInWindow(point)
        val rect = Rect(point[0],point[1],point[0]+web.width,point[1]+web.height)
        val scale = min(1.0, sqrt(320000.0 / (web.width * web.height)))
        val w = max(1,(web.width*scale).toInt())
        val h = max(1,(web.height*scale).toInt())
        val limit = min(60, 32*1024*1024 / (4*w*h))
        val reused = if (afterSeek == null && frames.size >= limit) frames.removeFirst().second else null
        val bitmap = reused?.takeIf { it.width == w && it.height == h }
            ?: Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val token = generation
        val start = SystemClock.elapsedRealtime()
        copying = true
        fun finish(result: Int) {
            copying = false
            if (token != generation || !active) return
            if (result == PixelCopy.SUCCESS) {
                stats.count++
                stats.total += SystemClock.elapsedRealtime()-start
                if (afterSeek == null) frames.addLast(start to bitmap)
            } else stats.failures++
            if (afterSeek != null) {
                afterSeek(bitmap.takeIf { result == PixelCopy.SUCCESS })
                return
            }
            if (pendingPause) {
                pendingPause = false
                if (frames.isEmpty()) toast("Capture impossible") else showFrame(frames.lastIndex)
            }
        }
        try { PixelCopy.request(window,rect,bitmap,::finish,ui) }
        catch (_: IllegalArgumentException) { finish(PixelCopy.ERROR_SOURCE_INVALID) }
    }

    private fun command(name: String) = web.evaluateJavascript(if (live) feedScript(name) else "window.sendPlayer && sendPlayer('$name')",null)
    private fun toggle() {
        if (selected >= 0) {
            if (sought != null) frames.clear()
            resumeFrames()
            command("play")
            stats.log("resume")
        } else if (!pendingPause) {
            if (lastState == 2 && frames.isEmpty()) { command("play"); return }
            if (lastState < 0 || (stats.first == null && !playing)) {
                command("play")
                toast("Lance d’abord la vidéo TikTok")
                return
            }
            pendingPause = true
            command("pause")
            stats.log("pause")
            if (!copying) capture()
        }
    }

    private fun resumeFrames() {
        selected = -1
        sought = null
        setSeeking(false)
        timeline.visibility = View.GONE
        position.text = "Vidéo"
        pendingPause = false
        still.setImageDrawable(null)
        still.visibility = View.GONE
        pauseState("Pause")
        info.visibility = View.GONE
        previous.visibility = View.GONE
        next.visibility = View.GONE
        png.visibility = View.GONE
        previous.isEnabled = false
        next.isEnabled = false
        previous.alpha = .35f
        next.alpha = .35f
    }

    private fun setSeeking(value: Boolean) {
        seeking = value
        for (bar in listOf(timeline, controls)) {
            for (i in 0 until bar.childCount) bar.getChildAt(i).isEnabled = !value
            bar.alpha = if (value) .55f else 1f
        }
    }

    private fun seek(delta: Int) {
        if (!live || selected < 0 || seeking || copying || !active) return
        val token = ++generation
        val clip = currentClip
        val started = SystemClock.elapsedRealtime()
        fun valid() = active && generation == token && seeking && currentClip == clip
        fun finish(image: Bitmap?, ms: Long = -1) {
            if (!valid()) return
            setSeeking(false)
            val elapsed = SystemClock.elapsedRealtime() - started
            stats.log("seek_${delta}_${ms}_${elapsed}")
            if (image == null) {
                position.text = "Réessayer"
                showFrame(selected)
                toast("Position indisponible. Capture précédente conservée.")
            } else {
                sought = image
                position.text = "$ms ms"
                showFrame(frames.size)
            }
        }
        fun checkPosition(target: Long) {
            if (!valid()) return
            web.evaluateJavascript(feedScript("position", clip)) { raw ->
                if (!valid()) return@evaluateJavascript
                val ms = raw?.toLongOrNull() ?: -2
                when {
                    ms == -2L -> finish(null)
                    ms >= 0 && abs(ms - target) <= 2 -> {
                        // Laisser le compositeur afficher la nouvelle position avant PixelCopy.
                        web.postOnAnimation {
                            web.postOnAnimation { if (valid()) capture { finish(it, ms) } }
                        }
                    }
                    else -> ui.postDelayed({ checkPosition(target) }, 50)
                }
            }
        }
        setSeeking(true)
        still.visibility = View.INVISIBLE
        position.text = "…"
        stats.log("seek_request_$delta")
        ui.postDelayed({ if (valid()) finish(null) }, 4000)
        web.evaluateJavascript(feedScript("seek", clip, delta)) { raw ->
            if (!valid()) return@evaluateJavascript
            val target = raw?.toLongOrNull()
            if (target == null || target < 0) finish(null) else checkPosition(target)
        }
    }

    private fun step(delta: Int) = showFrame(selected + delta)
    private fun frame(i: Int) = if (i == frames.size) checkNotNull(sought) else frames[i].second
    private fun showFrame(i: Int) {
        selected = i
        timeline.visibility = if (live) View.VISIBLE else View.GONE
        still.setImageBitmap(frame(i))
        still.visibility = View.VISIBLE
        pauseState("Lire")
        info.visibility = View.VISIBLE
        previous.visibility = View.VISIBLE
        next.visibility = View.VISIBLE
        png.visibility = View.VISIBLE
        previous.isEnabled = i > 0
        next.isEnabled = i < frames.lastIndex || (i == frames.lastIndex && sought != null)
        previous.alpha = if (previous.isEnabled) 1f else .35f
        next.alpha = if (next.isEnabled) 1f else .35f
        info.text = if (i == frames.size) "Position du lecteur" else "Image ${i+1} / ${frames.size}    ·    ${frames[i].first-frames.last().first} ms"
    }

    private fun save() {
        if (selected < 0) { toast("Appuie sur Pause puis choisis une image"); return }
        val copy = frame(selected).copy(Bitmap.Config.ARGB_8888,false)
        val name = "TikClip_${stats.video}_${System.currentTimeMillis()}.png"
        stats.log("png_request")
        // Mêmes effets que DigTube : déclencheur, flash blanc, puis miniature en popin.
        fr.tikclip.ui.CameraEffect.shutter(png)
        fr.tikclip.ui.CameraEffect.flash(still)
        val preview = if (fr.tikclip.Settings(this).capturePreview)
            Bitmap.createScaledBitmap(copy, max(1, copy.width * dp(64) / max(1, copy.height)), dp(64), true) else null
        worker.execute {
            val uri = storePngUri(copy,name)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                when {
                    uri == null -> toast("Échec de l’enregistrement")
                    preview != null -> kit.captureBanner(preview, uri, bottom = 136)
                    else -> toast("PNG dans Pictures/TikClip")
                }
            }
        }
    }

    private fun prompt() {
        val input = kit.input("https://www.tiktok.com/…", lines = 5)
        kit.sheet(Glyph.LINK, "Ajouter des liens TikTok", "", "Ajouter", extra = input) {
            addLinks(input.text.toString())
            true
        }
    }

    private fun addLinks(text: String) {
        val links = Links.extract(text)
        if (links.isEmpty()) { toast("Lien TikTok HTTPS requis"); return }
        worker.execute {
            val found = links.mapNotNull { runCatching { Links.resolve(it) }.getOrNull() }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (found.isEmpty()) { toast("Aucune vidéo trouvée"); return@runOnUiThread }
                val updated = (found + ids).distinct().take(100)
                ids.clear()
                ids.addAll(updated)
                prefs.edit().putString("ids",ids.joinToString(",")).apply()
                open(0)
                if (found.size != links.size) toast("${found.size} liens reconnus sur ${links.size}")
            }
        }
    }

    private fun metrics() {
        stats.log("inspect")
        kit.sheet(Glyph.HISTORY, "Performances · TikClip",
            stats.summary() + "\nTampon : ${frames.size} images\n\nLes copies correspondent à l’écran du lecteur, à une cadence cible de 20/s.",
            "Exporter CSV", "Fermer") {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                type = "text/csv"
                addCategory(Intent.CATEGORY_OPENABLE)
                putExtra(Intent.EXTRA_TITLE,"TikClip-${System.currentTimeMillis()}.csv")
            },10)
            true
        }
    }

    override fun onActivityResult(requestCode: Int,resultCode: Int,data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode != 10 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        stats.export { file ->
            val ok = runCatching {
                checkNotNull(contentResolver.openOutputStream(uri,"wt")).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                }
            }.isSuccess
            runOnUiThread { toast(if (ok) "CSV exporté" else "Échec de l’export") }
        }
    }

    override fun onResume() {
        super.onResume()
        active = true
        web.onResume()
        updates.resume()
        poll()
        tick()
    }
    override fun onPause() {
        if (seeking) {
            setSeeking(false)
            position.text = "Vidéo"
            showFrame(selected)
        }
        active = false
        playing = false
        pendingPause = false
        ui.removeCallbacksAndMessages(null)
        copying = false
        generation++
        command("pause")
        web.onPause()
        stats.log("background")
        super.onPause()
    }
    override fun onDestroy() {
        (web.parent as ViewGroup).removeView(web)
        updates.close()
        web.destroy()
        worker.shutdownNow()
        super.onDestroy()
    }
}
