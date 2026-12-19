package fr.tikclip.direct

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import fr.tikclip.Settings
import fr.tikclip.ui.Glyph
import fr.tikclip.ui.Kit
import fr.tikclip.ui.LikeEffect

/**
 * Connexion au compte TikTok dans la page officielle tiktok.com/login.
 * TikClip ne voit jamais le mot de passe : il garde seulement les cookies de session une fois connecté.
 */
class LoginActivity : Activity() {
    private val kit by lazy { Kit(this) }
    private lateinit var web: WebView
    private var done = false
    private val watch = object : Runnable {
        override fun run() {
            check()
            if (!done && !isFinishing) web.postDelayed(this, 1000)
        }
    }

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Settings.themed(base))

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LikeEffect.force = Settings(this).animations
        val body = kit.page("Compte TikTok", "Connexion sur tiktok.com")
        // La page web prend tout l’espace : on retire les marges du contenu défilant.
        val scroll = body.parent as View
        val root = scroll.parent as LinearLayout
        val index = root.indexOfChild(scroll)
        root.removeView(scroll)
        val frame = FrameLayout(this)
        root.addView(frame, index, LinearLayout.LayoutParams(-1, 0, 1f))
        CookieManager.getInstance().setAcceptCookie(true)
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            // Page de connexion « ordinateur » : la plus complète (e-mail, téléphone, pseudo + mot de passe).
            settings.userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, r: WebResourceRequest): Boolean {
                    val host = r.url.host.orEmpty()
                    // Reste sur TikTok : les liens externes et les ouvertures d’app sont bloqués.
                    return !(r.url.scheme == "https" && (host == "tiktok.com" || host.endsWith(".tiktok.com") || host.endsWith(".tiktokv.com")))
                }
                override fun onPageFinished(view: WebView, url: String) { this@LoginActivity.progress.visibility = View.GONE; check() }
            }
        }
        frame.addView(web, FrameLayout.LayoutParams(-1, -1))
        progress = ProgressBar(this).apply { isIndeterminate = true }
        frame.addView(progress, FrameLayout.LayoutParams(kit.dp(40), kit.dp(40), Gravity.CENTER))
        root.addView(kit.label("Connecte-toi avec ton e-mail, ton téléphone ou ton pseudo. La connexion Google ou Apple ne fonctionne pas dans cette page. TikClip ne voit pas ton mot de passe.",
            12, kit.muted).apply { setPadding(kit.dp(16), kit.dp(8), kit.dp(16), kit.dp(8)); setBackgroundColor(kit.surface) }, index + 1)
        web.loadUrl("https://www.tiktok.com/login/phone-or-email/email")
        web.postDelayed(watch, 1000)
    }

    private lateinit var progress: ProgressBar

    private fun check() {
        if (done) return
        val cookies = TikTokAccount.cookies()
        if (!TikTokAccount.signedIn(cookies)) return
        done = true
        CookieManager.getInstance().flush()
        TikTokAccount.save(this, cookies!!)
        setResult(RESULT_OK)
        kit.actionBanner("Compte TikTok connecté", "Session enregistrée sur ce téléphone", "OK", Glyph.CHECK, { finish() }, lifetime = 1600)
        web.postDelayed({ if (!isFinishing) finish() }, 1700)
    }

    override fun onBackPressed() {
        if (::web.isInitialized && web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        if (::web.isInitialized) { web.removeCallbacks(watch); web.destroy() }
        super.onDestroy()
    }

}
