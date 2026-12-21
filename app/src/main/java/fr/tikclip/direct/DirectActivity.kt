package fr.tikclip.direct

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.*
import android.widget.*
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import fr.tikclip.feed.FeedActivity
import fr.tikclip.feed.Links
import fr.tikclip.feed.storePngUri
import fr.tikclip.ui.Glyph
import fr.tikclip.ui.Kit
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.*

@UnstableApi
class DirectActivity : Activity() {
    private val clips = mutableListOf<String>()
    private val prefs by lazy { getSharedPreferences("public-feed",MODE_PRIVATE) }
    private val channels by lazy { Channels(this) }
    private val likes by lazy { Likes(this) }
    private val profiles by lazy { Profiles(this) }
    /** Vidéos de toutes les chaînes suivies, en base (grille et fil Mes comptes). */
    private val library by lazy { Library(this,channels) }
    private var libraryUrls=emptyList<String>()
    /** Toutes les vidéos du compte ouvert ont été chargées. */
    private var channelEnd=false
    private val history by lazy { History(this) }
    /** Recommandations « Pour toi » du compte connecté (page TikTok cachée). */
    private var forYou:ForYou?=null
    /** Fil d’un hashtag (« #nom ») ou des vidéos similaires à une vidéo (« ~lien »), lu par une page TikTok cachée. */
    private var topic:String?=null
    private var topicFeed:ForYou?=null
    /** Profils similaires (« &lien ») : vidéo de départ actuelle, relancée sur un profil découvert quand la liste s’épuise. */
    private var profileSeed:String?=null
    private var reseeds=0
    /** Goûts (j’aime, vidéos vues jusqu’au bout, hashtags) mélangés à « Pour toi ». */
    private val mixer by lazy { Mixer(this) }
    private var mixCount=0
    /** Recommandations déjà reçues, en base : le fil « Pour toi » démarre tout de suite avec celles pas encore vues. */
    private val reserve by lazy { Reserve(this) }
    /** Recherche de nouvelles recommandations en cours (page TikTok cachée), en parallèle de la lecture. */
    private var harvesting=false
    private var completedId=""
    private lateinit var caption:TextView
    /** Roue de chargement au centre : recherche du fil, résolution du lien, attente de la première image. */
    private lateinit var spinner:android.widget.ProgressBar
    private var failed=false
    /** Début de l’attente de la vidéo : la roue n’apparaît qu’après [SPINNER_DELAY_MS], pas lors d’un enchaînement rapide. */
    private var waitSince=0L
    /** Miniature de la vidéo affichée pendant son chargement, à la place d’un écran noir. */
    private lateinit var poster:ImageView
    /** Ligne technique (résolution, temps de chargement) seulement si le réglage est activé. */
    private fun tech(text:String){ status.text=if(settings.techInfo) text else "" }
    /** Liste noire : profils masqués avec le pouce vers le bas. */
    private val blocked by lazy { Blocked(this) }
    private lateinit var dislike:Triple<FrameLayout,ImageView,TextView>
    private var rejecting=false
    private fun allowed(url:String)=!blocked.isBlocked(author(url))
    private var tagTapped=false
    private fun connected()=TikTokAccount.connected(this)
    /** Fil Découvrir : recommandations du compte s’il est connecté, sinon vidéos publiques. */
    private fun feedSources(mine:Boolean)=if(mine) PublicFeed.sources(accounts) else if(connected()) listOf("") else PublicFeed.sources(emptyList())
    /** Les vidéos déjà vues sont écartées de Découvrir / Pour toi et de Mes comptes (réglage). */
    private fun hideSeen()=settings.hideSeen && channel==null && !liked
    // Fil « Mes j’aime » : les vidéos aimées, sans chargement de suite.
    private var liked = false
    private lateinit var heart:Triple<FrameLayout,ImageView,TextView>
    private val accounts get() = channels.names()
    private val search by lazy { ChannelSearch(this,kit,channels,{ clips.map(::author).distinct() },{ followState() },::showChannel){ q -> playTopic(if(q.startsWith("#")) q.lowercase(java.util.Locale.ROOT) else "?$q") } }
    private var personal = false
    // Compte ouvert depuis la recherche (« Voir les vidéos ») : le fil ne lit que ses vidéos.
    private var channel:String? = null
    private var sources = emptyList<String>()
    private var loading = false
        set(value) { field=value; grid?.sync() }
    /** Grille des miniatures du fil (bouton 4 carrés). */
    private var grid:FeedGrid?=null
    private var advance = false
    private var active = false
    private var feedId = 0
    private var failures = 0
    private lateinit var selector:TextView
    private lateinit var menu:FrameLayout
    private lateinit var updateDot:View
    private val updates by lazy { fr.tikclip.feed.Updates(this){ menuState(it) } }
    // Access only on the serial resolver thread.
    private var warm:Pair<String,ClipSession>? = null
    private var index = 0
    @Volatile private var generation = 0
    private var session: ClipSession? = null
    private var player: ExoPlayer? = null
    private lateinit var texture: TextureView
    private lateinit var viewport: FrameLayout
    private lateinit var status: TextView
    private lateinit var number: TextView
    private lateinit var pauseBadge: ImageView
    private lateinit var buttons: LinearLayout
    private lateinit var avatarHolder: FrameLayout
    private lateinit var frameBar: LinearLayout
    private lateinit var pngButton: View
    private lateinit var saveRing: fr.tikclip.ui.ProgressRing
    /** Vidéos en cours d’enregistrement (identifiant → avancement en %, -1 si inconnu). */
    private val saving = java.util.concurrent.ConcurrentHashMap<String,Int>()
    private var framer: FrameStepper? = null
    private lateinit var timeline: ScrubBar
    private var resumeAfterScrub = false
    /** Avance de la barre de progression, quatre fois par seconde. */
    private val ticker = object:Runnable {
        override fun run(){
            val p=player
            timeline.update(if(p!=null && ready) p.currentPosition/1000.0 else 0.0, if(p!=null && ready && p.duration>0) p.duration/1000.0 else 0.0)
            val wait=!ready && !failed && (loading || clips.isNotEmpty()) && SystemClock.elapsedRealtime()-waitSince>SPINNER_DELAY_MS
            if((spinner.visibility==View.VISIBLE)!=wait) spinner.visibility=if(wait) View.VISIBLE else View.GONE
            // Vidéo regardée jusqu’au bout (ou presque) : elle nourrit le mélange de « Pour toi ».
            if(p!=null && ready && p.duration>3000 && p.currentPosition>=p.duration*85/100 && currentId.isNotEmpty() && completedId!=currentId){
                completedId=currentId
                clips.getOrNull(index)?.let { mixer.seed(it,Covers.get(currentId)?.text,1) }
            }
            if(active) viewport.postDelayed(this,250)
        }
    }
    private val settings by lazy { fr.tikclip.Settings(this) }
    private var started = 0L
    private var resolveMs = -1L
    private var firstMs = -1L
    private var width = 0
    private var height = 0
    private var currentId = ""
    private var ready = false
    private var muted = true
    private var themeAtStart = ""
    private val kit by lazy { Kit(this) }
    private val log by lazy { File(filesDir,"direct-v1.csv") }

    companion object {
        private val discovery = Executors.newFixedThreadPool(3)
        private val resolver = Executors.newSingleThreadExecutor()
        private val output = Executors.newSingleThreadExecutor()
        private val cleanup = Executors.newSingleThreadExecutor()
        /** Téléchargement d’avance de la vidéo suivante (séparé de la résolution des liens). */
        private val prefetcher = Executors.newSingleThreadExecutor()
        private val posters = Executors.newFixedThreadPool(2)
        /** Enregistrement des vidéos (une à la fois, sans gêner la lecture). */
        private val downloads = Executors.newSingleThreadExecutor()
        private const val SPINNER_DELAY_MS = 900L
    }

    private fun dp(value:Int) = (value*resources.displayMetrics.density).roundToInt()
    private fun toast(text:String) = Toast.makeText(this,text,Toast.LENGTH_SHORT).show()
    private fun elapsed() = SystemClock.elapsedRealtime()-started

    private val white = Color.WHITE
    private fun author(url:String) = url.substringAfter("/@","").substringBefore("/")
    private fun feedLabel() = if(liked) "Mes j’aime" else channel?.let { "@$it" } ?: topic?.let { if(it.startsWith("#")) it else if(it.startsWith("?")) "« ${it.drop(1)} »" else if(it.startsWith("&")) "Profils similaires" else "Vidéos similaires" } ?: if(personal) "Mes comptes" else if(connected()) "Pour toi" else "Découvrir"

    /** Texte posé sur la vidéo : blanc avec une ombre douce pour rester lisible sur une image claire. */
    private fun overlayText(size:Int,bold:Boolean=false) = kit.label("",size,white,bold).apply {
        setShadowLayer(dp(4).toFloat(),0f,dp(1).toFloat(),0x99000000.toInt())
    }

    /** Bouton rond posé sur la vidéo, comme dans les Shorts de DigTube : icône blanche sur voile sombre. */
    private fun overlayButton(glyph:Glyph,name:String,action:()->Unit) = FrameLayout(this).apply {
        background=kit.ripple(GradientDrawable().apply{shape=GradientDrawable.OVAL;setColor(0x55000000)},Kit.PILL)
        contentDescription=name
        isFocusable=true
        addView(kit.icon(glyph,white),FrameLayout.LayoutParams(dp(22),dp(22),Gravity.CENTER))
        setOnClickListener { action() }
    }

    /** Action de la colonne de droite : rond de 48 dp et légende dessous. */
    private fun LinearLayout.railAction(glyph:Glyph,caption:String,name:String,action:()->Unit):Triple<FrameLayout,ImageView,TextView> {
        val icon=kit.icon(glyph,white)
        val circle=overlayButton(glyph,name,action).apply { removeAllViews(); addView(icon,FrameLayout.LayoutParams(dp(26),dp(26),Gravity.CENTER)) }
        // Pas de légende sous l’icône : elle reste dans le texte lu par TalkBack (contentDescription).
        val text=overlayText(12,true).apply { this.text=caption; gravity=Gravity.CENTER; importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO; visibility=View.GONE }
        val holder=kit.column().apply { gravity=Gravity.CENTER_HORIZONTAL }
        holder.addView(circle,LinearLayout.LayoutParams(dp(48),dp(48)))
        holder.addView(text,LinearLayout.LayoutParams(-2,-2))
        addView(holder,LinearLayout.LayoutParams(-2,-2).apply{topMargin=dp(14)})
        return Triple(circle,icon,text)
    }

    private fun menuState(update:Boolean){
        updateDot.visibility=if(update)View.VISIBLE else View.GONE
        menu.contentDescription=if(update)"Menu · mise à jour disponible" else "Menu"
    }

    /** Pause : grande icône Lecture au centre et barre image par image en haut, comme DigTube. */
    private fun playState(text:String){
        val paused=text!="Pause"
        pauseBadge.setImageDrawable(fr.tikclip.ui.GlyphDrawable(if(text=="Revoir")Glyph.REFRESH else Glyph.PLAY,white))
        pauseBadge.contentDescription=text
        pauseBadge.visibility=if(paused && ready)View.VISIBLE else View.GONE
        showFrameBar(paused && ready)
    }

    private fun showFrameBar(show:Boolean){
        if(show==(frameBar.visibility==View.VISIBLE))return
        frameBar.animate().cancel()
        if(show){
            frameBar.visibility=View.VISIBLE
            frameBar.alpha=0f; frameBar.translationY=-dp(10).toFloat()
            frameBar.animate().alpha(1f).translationY(0f).setDuration(180).start()
        } else frameBar.animate().alpha(0f).setDuration(120).withEndAction{frameBar.visibility=View.GONE}.start()
    }

    private fun paused()=ready && player?.playWhenReady==false

    /**
     * Barre « image par image », visible à la pause comme dans DigTube : image précédente, capture, image suivante.
     * Une flèche maintenue avance ou recule en continu ; une pastille en dégradé s’allume derrière l’icône touchée.
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun frameTools():LinearLayout {
        val bar=kit.row().apply {
            background=kit.rounded(0x99000000.toInt(),Kit.PILL)
            setPadding(dp(4),dp(2),dp(4),dp(2))
            visibility=View.GONE
        }
        fun tool(glyph:Glyph,text:String,direction:Int,action:(View)->Unit)=FrameLayout(this).apply {
            contentDescription=text
            isFocusable=true
            val glow=View(context).apply {
                background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(kit.fillStart,kit.fillEnd)).apply{shape=GradientDrawable.OVAL}
                alpha=0f
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            addView(glow,FrameLayout.LayoutParams(dp(40),dp(40),Gravity.CENTER))
            addView(kit.icon(glyph,white),FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER))
            var tracking=false
            var held=false
            val repeat=object:Runnable{
                override fun run(){
                    val f=framer
                    if(!tracking || !isShown || f==null || !paused())return
                    if(f.idle){ held=true; f.step(direction) }
                    postDelayed(this,if(held)100L else 40L)
                }
            }
            fun stop(){
                if(!tracking)return
                tracking=false
                removeCallbacks(repeat)
                if(held)framer?.endGesture()
                glow.animate().alpha(0f).setStartDelay(100).setDuration(160).start()
            }
            setOnClickListener { action(this) }
            setOnTouchListener { _,event ->
                when(event.actionMasked){
                    MotionEvent.ACTION_DOWN -> {
                        tracking=true; held=false
                        if(direction!=0)postDelayed(repeat,350)
                        glow.animate().cancel()
                        glow.scaleX=.7f; glow.scaleY=.7f
                        glow.animate().setStartDelay(0).alpha(1f).scaleX(1f).scaleY(1f).setDuration(90).start()
                    }
                    MotionEvent.ACTION_MOVE -> if(event.x<0 || event.y<0 || event.x>=width || event.y>=height) stop()
                    MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> stop()
                    MotionEvent.ACTION_UP -> { val tap=tracking && !held; stop(); if(tap)performClick() }
                }
                true
            }
        }
        bar.addView(tool(Glyph.CHEVRON_LEFT,"Image précédente",-1){step(-1)},LinearLayout.LayoutParams(dp(48),dp(48)))
        bar.addView(tool(Glyph.CAMERA,"Capturer cette image",0){capture(it)},LinearLayout.LayoutParams(dp(48),dp(48)))
        bar.addView(tool(Glyph.CHEVRON,"Image suivante",1){step(1)},LinearLayout.LayoutParams(dp(48),dp(48)))
        return bar
    }

    /**
     * Photo du créateur dans la colonne de droite avec la pastille « + » dessous tant que le compte n’est pas suivi,
     * comme les Shorts de DigTube. Toucher la photo ouvre les vidéos du compte.
     */
    /** Profils similaires : un compte que l’on vient de suivre disparaît de la suite du fil. */
    private fun dropFollowed(){
        if(topic?.startsWith("&")!=true || clips.size<=index+1)return
        val before=clips.size
        val ahead=clips.subList(index+1,clips.size)
        ahead.removeAll{ channels.isFollowed(author(it)) }
        if(clips.size!=before){ discardWarm(); label(); preload() }
    }

    private fun followState(){
        if(!::avatarHolder.isInitialized)return
        dropFollowed()
        avatarHolder.removeAllViews()
        val name=clips.getOrNull(index)?.let(::author).orEmpty()
        avatarHolder.visibility=if(name.isEmpty())View.INVISIBLE else View.VISIBLE
        if(::dislike.isInitialized) dislike.first.parent.let { (it as View).visibility=
            if(name.isEmpty() || channels.isFollowed(name) || channel!=null || liked) View.GONE else View.VISIBLE }
        if(name.isEmpty())return
        val ring=FrameLayout(this).apply {
            background=GradientDrawable().apply{shape=GradientDrawable.OVAL;setColor(white)}
            setPadding(dp(2),dp(2),dp(2),dp(2))
            contentDescription="Profil de @$name"
            isFocusable=true
            setOnClickListener { openProfile(name) }
            // Appui long : la photo en grand, à enregistrer.
            setOnLongClickListener { AvatarViewer.show(this@DirectActivity,kit,name,channels.all().firstOrNull{it.name==name}?.avatar ?: profiles.account(name)?.avatar); true }
        }
        val known=channels.all().firstOrNull{it.name==name}
        fun paint(url:String?){
            ring.removeAllViews()
            ring.addView(search.avatar(name,url,44),FrameLayout.LayoutParams(-1,-1))
        }
        paint(known?.avatar)
        if(known?.avatar==null && settings.avatars) search.profile(name){ p -> if(author(clips.getOrNull(index).orEmpty())==name && p.avatar!=null) paint(p.avatar) }
        avatarHolder.addView(ring,FrameLayout.LayoutParams(dp(48),dp(48),Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        if(known==null) avatarHolder.addView(followBadge(name),FrameLayout.LayoutParams(dp(22),dp(22),Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
    }

    /** Pastille « + » : le « + » tourne en gonflant, devient une coche puis s’efface, avec la gerbe de DigTube. */
    private fun followBadge(name:String):FrameLayout {
        val badge=FrameLayout(this).apply {
            addView(View(context).apply{background=GradientDrawable().apply{shape=GradientDrawable.OVAL;setColor(0xFFF0306B.toInt());setStroke(dp(2),white)}},
                FrameLayout.LayoutParams(dp(22),dp(22),Gravity.CENTER))
            isFocusable=true
            contentDescription="Suivre @$name"
        }
        val glyph=ImageView(this).apply{setImageDrawable(fr.tikclip.ui.GlyphDrawable(Glyph.PLUS,white,dp(14)))}
        badge.addView(glyph,FrameLayout.LayoutParams(dp(14),dp(14),Gravity.CENTER))
        badge.setOnClickListener {
            if(channels.isFollowed(name))return@setOnClickListener
            channels.follow(name,null)
            badge.isClickable=false
            fr.tikclip.ui.FollowEffect.play(badge,true,kit.effectColors(),kit.muted)
            search.complete(name)
            var swapped=false
            fr.tikclip.ui.LikeEffect.runFrames(if(fr.tikclip.ui.LikeEffect.animate())1100 else 1,{ t ->
                when {
                    t<.3f -> { val k=t/.3f; badge.rotation=90f*k; badge.scaleX=1f+.35f*k; badge.scaleY=badge.scaleX }
                    t<.6f -> {
                        if(!swapped){ swapped=true; glyph.setImageDrawable(fr.tikclip.ui.GlyphDrawable(Glyph.CHECK,white,dp(14))) }
                        val k=(t-.3f)/.3f
                        badge.rotation=90f*(1f-k); badge.scaleX=1.35f-.35f*k; badge.scaleY=badge.scaleX
                    }
                    t<.8f -> Unit
                    else -> { val k=(t-.8f)/.2f; badge.alpha=1f-k; badge.scaleX=1f-.6f*k; badge.scaleY=badge.scaleX }
                }
            }) {
                if(isDestroyed)return@runFrames
                followState()
                kit.actionBanner("Abonnement ajouté","@$name","Annuler",Glyph.BACK,{
                    channels.unfollow(name); followState()
                },bottom=88,end=84)
            }
        }
        return badge
    }

    override fun attachBaseContext(base:android.content.Context)=super.attachBaseContext(fr.tikclip.Settings.themed(base))

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        themeAtStart=settings.theme
        muted=settings.startMuted
        fr.tikclip.ui.LikeEffect.force=settings.animations
        channels.migrate(prefs)
        TikTokAccount.load(this)
        // Miniatures ramenées sous la limite choisie dans Paramètres › Stockage.
        if(savedInstanceState==null) cleanup.execute { fr.tikclip.Storage.trimCovers(applicationContext) }
        // Mise à jour des chaînes suivies au démarrage (chacune au plus toutes les 20 minutes).
        if(accounts.isNotEmpty()) library.refresh { grid?.let{ libraryUrls=library.clips().map{it.url}; it.sync() } }
        personal=accounts.isNotEmpty() && prefs.getBoolean("personal",false)
        sources=feedSources(personal)
        savedInstanceState?.getStringArrayList("clips")?.let { saved -> clips.addAll(saved.filter(::allowed)) }
        savedInstanceState?.getStringArrayList("sources")?.let { sources=it }
        channel=savedInstanceState?.getString("channel")
        liked=savedInstanceState?.getBoolean("liked") ?: false
        index=(savedInstanceState?.getInt("index") ?: 0).coerceIn(0,(clips.size-1).coerceAtLeast(0))
        if(savedInstanceState==null && intent.action==Intent.ACTION_SEND) add(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
        window.setDecorFitsSystemWindows(false)
        // Vidéo plein écran, commandes posées dessus comme les Shorts de DigTube.
        val root=FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        viewport=FrameLayout(this).apply{setBackgroundColor(Color.BLACK)}
        texture=TextureView(this)
        poster=ImageView(this).apply { scaleType=ImageView.ScaleType.FIT_CENTER; importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        viewport.addView(poster,FrameLayout.LayoutParams(-1,-1,Gravity.CENTER))
        viewport.addView(texture,FrameLayout.LayoutParams(-1,-1,Gravity.CENTER))
        viewport.addOnLayoutChangeListener { _,l,t,r,b,ol,ot,or,ob ->
            if(r-l!=or-ol || b-t!=ob-ot) fit()
        }
        root.addView(viewport,FrameLayout.LayoutParams(-1,-1))
        // Voiles dégradés en haut et en bas : les commandes restent lisibles sans masquer la vidéo.
        root.addView(View(this).apply{background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(0x99000000.toInt(),0))},
            FrameLayout.LayoutParams(-1,dp(150),Gravity.TOP))
        root.addView(View(this).apply{background=GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,intArrayOf(0xB3000000.toInt(),0))},
            FrameLayout.LayoutParams(-1,dp(240),Gravity.BOTTOM))
        pauseBadge=ImageView(this).apply {
            alpha=.9f
            visibility=View.GONE
            setOnClickListener { toggle() }
        }
        root.addView(pauseBadge,FrameLayout.LayoutParams(dp(76),dp(76),Gravity.CENTER))
        spinner=android.widget.ProgressBar(this).apply {
            isIndeterminate=true
            indeterminateTintList=android.content.res.ColorStateList.valueOf(white)
            background=GradientDrawable().apply{shape=GradientDrawable.OVAL;setColor(0x55000000)}
            setPadding(dp(12),dp(12),dp(12),dp(12))
            contentDescription="Chargement"
            visibility=View.GONE
        }
        root.addView(spinner,FrameLayout.LayoutParams(dp(64),dp(64),Gravity.CENTER))
        val chrome=FrameLayout(this).apply {
            setOnApplyWindowInsetsListener { v,i ->
                val bars=i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom)
                WindowInsets.CONSUMED
            }
        }
        root.addView(chrome,FrameLayout.LayoutParams(-1,-1))
        val header=kit.row().apply { setPadding(dp(12),dp(8),dp(8),0) }
        selector=kit.pill(feedLabel(),Glyph.SPARK,Kit.Tone.PRIMARY){chooseFeed()}.apply { setPadding(dp(14),0,dp(16),0) }
        header.addView(selector,LinearLayout.LayoutParams(-2,dp(40)).apply{marginEnd=dp(8)})
        header.addView(View(this),LinearLayout.LayoutParams(0,1,1f))
        fun headerButton(view:View)=header.addView(view,LinearLayout.LayoutParams(dp(44),dp(44)).apply{marginStart=dp(4)})
        headerButton(overlayButton(Glyph.GRID,"Toutes les vidéos en miniatures"){showGrid()})
        headerButton(overlayButton(Glyph.SEARCH,"Chercher une chaîne ou des vidéos"){search.show()})
        headerButton(overlayButton(Glyph.CHANNELS,"Mes abonnements"){openSubscriptions()})
        menu=overlayButton(Glyph.MORE,"Menu"){options()}
        updateDot=View(this).apply {
            background=GradientDrawable().apply{shape=GradientDrawable.OVAL;setColor(kit.accentEnd);setStroke(dp(2),white)}
            visibility=View.GONE
        }
        menu.addView(updateDot,FrameLayout.LayoutParams(dp(12),dp(12),Gravity.TOP or Gravity.END).apply{setMargins(0,dp(4),dp(4),0)})
        headerButton(menu)
        chrome.addView(header,FrameLayout.LayoutParams(-1,-2,Gravity.TOP))
        buttons=kit.column().apply { gravity=Gravity.CENTER_HORIZONTAL }
        // Photo du créateur avec la pastille « + », comme DigTube et TikTok.
        avatarHolder=FrameLayout(this).apply { clipChildren=false; clipToPadding=false }
        buttons.addView(avatarHolder,LinearLayout.LayoutParams(dp(48),dp(62)).apply{topMargin=dp(14)})
        // Cœur J’aime : la vidéo rejoint « Mes j’aime » pour la revoir plus tard.
        heart=buttons.railAction(Glyph.HEART,"J’aime","J’aime"){toggleLike()}
        heart.first.setOnLongClickListener { openLikes(); true }
        // Pouce vers le bas : masque le profil (seulement pour un compte que l’on ne suit pas).
        dislike=buttons.railAction(Glyph.DISLIKE,"Pas intéressé","Pas intéressé : masquer ce profil"){blockCurrent()}
        pngButton=buttons.railAction(Glyph.CAMERA,"PNG","Enregistrer l’image en PNG"){capture(pngButton)}.first
        // Télécharger : la vidéo en MP4 dans la galerie (Movies/TikClip), avec un anneau d’avancement.
        val saveButton=buttons.railAction(Glyph.DOWNLOAD,"Télécharger","Télécharger la vidéo"){saveVideo()}.first
        saveRing=fr.tikclip.ui.ProgressRing(this,kit.accentEnd).apply { visibility=View.GONE }
        saveButton.addView(saveRing,FrameLayout.LayoutParams(-1,-1))
        chrome.addView(buttons,FrameLayout.LayoutParams(dp(72),-2,Gravity.END or Gravity.BOTTOM).apply{bottomMargin=dp(60)})
        val info=kit.column().apply { setPadding(dp(16),0,0,dp(20)) }
        number=overlayText(16,true).apply {
            maxLines=1; ellipsize=android.text.TextUtils.TruncateAt.END
            // Le pseudo ouvre le profil complet du créateur.
            isFocusable=true
            setOnClickListener { clips.getOrNull(index)?.let(::author)?.takeIf{it.isNotEmpty()}?.let(::openProfile) }
        }
        info.addView(number)
        // Légende de la vidéo : les #hashtags ouvrent le fil de ce hashtag ; un toucher sur le texte la déplie.
        caption=overlayText(14).apply {
            maxLines=2
            ellipsize=android.text.TextUtils.TruncateAt.END
            setPadding(0,dp(4),0,0)
            movementMethod=android.text.method.LinkMovementMethod.getInstance()
            highlightColor=Color.TRANSPARENT
            visibility=View.GONE
            setOnClickListener {
                if(tagTapped){ tagTapped=false; return@setOnClickListener }
                maxLines=if(maxLines==2) 10 else 2
            }
        }
        info.addView(caption)
        status=overlayText(13).apply {
            alpha=.85f
            setPadding(0,dp(4),0,0)
            setOnClickListener { open(index) }
        }
        info.addView(status)
        chrome.addView(info,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply{marginEnd=dp(80);bottomMargin=dp(36)})
        // Barre de progression comme DigTube : fine au repos avec le chrono, épaisse sous le doigt avec une bulle.
        timeline=ScrubBar(this,::dp,
            duration={ player?.takeIf{ready && it.duration>0}?.duration?.div(1000.0) ?: 0.0 },
            onScrub={ seconds -> player?.let { it.setSeekParameters(SeekParameters.CLOSEST_SYNC); it.seekTo((seconds*1000).toLong()) } },
            onCommit={ seconds -> player?.let {
                it.setSeekParameters(SeekParameters.EXACT)
                it.seekTo((seconds*1000).toLong())
                if(resumeAfterScrub) it.play()
                record("scrub")
            } },
            onDragging={ on -> player?.let {
                if(on){ resumeAfterScrub=it.playWhenReady && it.playbackState!=Player.STATE_ENDED; framer?.endGesture(); it.pause() }
            } }).apply { colors=intArrayOf(kit.fillStart,kit.accentEnd) }
        chrome.addView(timeline,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
        frameBar=frameTools()
        chrome.addView(frameBar,FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply{topMargin=dp(62)})
        val gestures=GestureDetector(this,object:GestureDetector.SimpleOnGestureListener(){
            override fun onDown(e:MotionEvent):Boolean { switched=false; framing=false; lastX=e.x; return true }
            override fun onSingleTapUp(e:MotionEvent):Boolean {
                // Double toucher sur la vidéo : J’aime, comme TikTok. Le premier toucher a mis en pause, le second relance.
                val now=SystemClock.uptimeMillis()
                if(ready && now-lastTap<320){ lastTap=0; toggle(); doubleTapLike(e.x,e.y); return true }
                lastTap=now
                viewport.performClick();return true
            }
            var lastTap=0L
            override fun onScroll(e1:MotionEvent?,e2:MotionEvent,distanceX:Float,distanceY:Float):Boolean {
                if(e1==null)return true
                // En pause, glisser horizontalement fait défiler les images, une image tous les 32 dp
                // (vers la gauche : images suivantes), comme dans DigTube.
                val dx=abs(e2.x-e1.x); val dy=abs(e2.y-e1.y)
                if(!switched && !framing && paused() && dx>=dp(24) && dx>2*dy) framing=true
                if(framing){
                    val delta=lastX-e2.x
                    if(abs(delta)>=dp(32)){
                        step(if(delta>0)1 else -1)
                        lastX=e2.x
                        viewport.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    return true
                }
                if(!switched && abs(e2.y-e1.y)>dp(70)){
                    switched=true
                    when {
                        e2.y<e1.y && index<clips.lastIndex -> open(index+1)
                        e2.y<e1.y && (loading || sources.isNotEmpty() || (channel!=null && !channelEnd)) -> {
                            advance=true
                            toast("Chargement de la suite…")
                            more()
                        }
                        e2.y<e1.y -> toast("Fin du fil · Actualise dans le menu")
                        index>0 -> open(index-1)
                        else -> toast("Début du fil")
                    }
                }
                return true
            }
            var switched=false
            var framing=false
            var lastX=0f
        })
        viewport.setOnClickListener { if(ready)toggle() else open(index) }
        viewport.setOnTouchListener { _,e -> gestures.onTouchEvent(e) }
        setContentView(root)
        // Icônes de la barre d’état en blanc : elles sont sur la vidéo.
        window.insetsController?.setSystemBarsAppearance(0,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        updates.check(false)
    }

    override fun onSaveInstanceState(outState:Bundle) {
        outState.putStringArrayList("clips",ArrayList(clips))
        outState.putStringArrayList("sources",ArrayList(sources))
        outState.putInt("index",index)
        outState.putString("channel",channel)
        outState.putBoolean("liked",liked)
        super.onSaveInstanceState(outState)
    }
    override fun onStart(){super.onStart();active=true;open(index);viewport.removeCallbacks(ticker);viewport.post(ticker)}
    override fun onResume(){super.onResume();updates.resume()}
    override fun onDestroy(){updates.close();forYou?.close();topicFeed?.close();super.onDestroy()}
    override fun onPause(){player?.pause();super.onPause()}
    override fun onStop(){
        active=false
        feedId++
        loading=false
        stopClip()
        discardWarm()
        super.onStop()
    }

    private fun discardWarm(){
        resolver.execute {
            warm?.second?.release()
            warm=null
        }
    }

    private fun chooseFeed(){
        kit.options("Fil TikTok",listOf(
            Triple(Glyph.SPARK,if(connected())"Pour toi · recommandations de ton compte" else "Découvrir · vidéos publiques"){reset(false)},
            Triple(Glyph.CHANNELS,"Mes comptes · ${accounts.size}"){if(accounts.isEmpty())editAccounts() else reset(true)},
            Triple(Glyph.HEART_FILLED,"Mes j’aime · ${likes.count()}"){showLikes(null)},
            Triple(Glyph.SEARCH,"Chercher une chaîne"){search.show()},
            Triple(Glyph.PLAY,"Chercher des vidéos"){search.show(startOnVideos=true)},
            Triple(Glyph.EDIT,"Modifier mes comptes"){editAccounts()},
            Triple(Glyph.REFRESH,"Actualiser le fil"){refresh()}
        ))
    }

    private fun editAccounts(){
        val input=kit.input("@nom, @autre ou lien de profil",accounts.joinToString("\n"){"@$it"},7)
        kit.sheet(Glyph.EDIT,"Mes comptes",
            "Profils publics, sans limite, séparés par des virgules ou des retours à la ligne. Liste enregistrée sur ce téléphone.",
            "Enregistrer",extra=input){
            val names=try { PublicFeed.accounts(input.text.toString()) }
                catch(_:IllegalArgumentException){ input.error="Vérifie les pseudos";return@sheet false }
            channels.replace(names)
            names.filter { name -> channels.all().first { it.name==name }.title==null }.take(10).forEach(search::complete)
            reset(names.isNotEmpty())
            true
        }
    }

    private fun refresh()=if(liked) showLikes(clips.getOrNull(index)) else channel?.let(::showChannel) ?: topic?.let(::playTopic) ?: reset(personal)

    /** Relit les vidéos aimées, en commençant par [start] si elle est donnée. */
    private fun showLikes(start:String?){
        val all=likes.all().map{it.url}
        if(all.isEmpty()){ openLikes(); return }
        liked=true
        channel=null
        leaveTopic()
        selector.text=feedLabel()
        feedId++
        loading=false
        failures=0
        discardWarm()
        clips.clear()
        clips.addAll(all)
        sources=emptyList()
        open(all.indexOf(start).coerceAtLeast(0))
    }

    private fun currentLikeId()=clips.getOrNull(index)?.let{ Links.id(it) ?: it.substringAfterLast('/').substringBefore('?') }.orEmpty()

    /** Cœur de la colonne : blanc vide, ou rose plein quand la vidéo est aimée. */
    /** Masque le créateur de la vidéo : ses vidéos sont retirées du fil et ne seront plus proposées. */
    private fun blockCurrent(){
        val url=clips.getOrNull(index)?:return
        val name=author(url)
        if(name.isEmpty() || channels.isFollowed(name))return
        if(rejecting)return
        blocked.block(name)
        mixer.forget(name)
        // Toutes ses vidéos quittent le fil, avant comme après : le retour en arrière ne les montre plus et le total baisse.
        val before=clips.subList(0,index).count{ author(it).equals(name,true) }
        clips.removeAll{ author(it).equals(name,true) && it!=url }
        index-=before
        label()
        kit.actionBanner("Profil masqué","@$name ne sera plus proposé","Annuler",Glyph.BACK,{
            blocked.unblock(name); followState()
        },bottom=88,end=84)
        // Effet de refus : pouce qui secoue la tête, photo barrée, vidéo qui s’éteint et glisse vers le bas.
        rejecting=true
        fr.tikclip.ui.RejectEffect.play(dislike.first,dislike.second,avatarHolder,texture){
            rejecting=false
            if(isDestroyed) return@play
            val at=clips.indexOf(url)
            if(at<0) return@play
            clips.removeAt(at)
            if(index!=at) { if(index>at) index--; label(); return@play }
            when {
                clips.isEmpty() -> open(0)
                at<=clips.lastIndex -> open(at)
                else -> { stopClip(); index=clips.lastIndex; advance=true; label(); status.text="Chargement des vidéos…"; more() }
            }
        }
    }

    private fun likeState(){
        if(!::heart.isInitialized)return
        val on=likes.isLiked(currentLikeId())
        heart.second.setImageDrawable(fr.tikclip.ui.GlyphDrawable(if(on)Glyph.HEART_FILLED else Glyph.HEART,if(on)0xFFF0306B.toInt() else white))
        heart.first.contentDescription=if(on)"Retirer le J’aime" else "J’aime"
    }

    private fun toggleLike(){
        val url=clips.getOrNull(index)?:return
        val id=currentLikeId()
        if(id.isEmpty())return
        val on=!likes.isLiked(id)
        if(on) like(url,id) else {
            likes.unlike(id)
            if(liked) toast("Retirée de Mes j’aime")
        }
        likeState()
        fr.tikclip.ui.LikeEffect.play(heart.first,on,kit.effectColors(),kit.muted)
    }

    private fun like(url:String,id:String){
        likes.like(id,url,author(url))
        mixer.seed(url,Covers.get(id)?.text,2)
        // Vignette pour la page « Mes j’aime » : l’image affichée à cet instant, réduite.
        if(ready && texture.width>0 && texture.alpha>0f){
            val w=270
            val h=(w*texture.height/texture.width.toFloat()).roundToInt().coerceIn(1,960)
            texture.getBitmap(w,h)?.let { bitmap -> output.execute { likes.saveThumb(id,bitmap); bitmap.recycle() } }
        }
    }

    /** Double toucher : grand cœur qui jaillit sous le doigt, puis J’aime (jamais de retrait par double toucher). */
    private fun doubleTapLike(x:Float,y:Float){
        val url=clips.getOrNull(index)?:return
        val id=currentLikeId()
        if(id.isEmpty())return
        val pop=ImageView(this).apply {
            setImageDrawable(fr.tikclip.ui.GlyphDrawable(Glyph.HEART_FILLED,0xFFF0306B.toInt()))
            val size=dp(96)
            translationX=x-size/2f; translationY=y-size/2f
            rotation=(-14..14).random().toFloat()
            scaleX=.3f; scaleY=.3f
            elevation=dp(8).toFloat()
        }
        viewport.addView(pop,FrameLayout.LayoutParams(dp(96),dp(96)))
        pop.animate().scaleX(1.15f).scaleY(1.15f).setDuration(180).setInterpolator(android.view.animation.OvershootInterpolator(3f)).withEndAction {
            pop.animate().translationYBy(-dp(60).toFloat()).alpha(0f).scaleX(.8f).scaleY(.8f).setStartDelay(260).setDuration(360)
                .withEndAction { viewport.removeView(pop) }.start()
        }.start()
        if(likes.isLiked(id)){ viewport.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); return }
        like(url,id)
        likeState()
        fr.tikclip.ui.LikeEffect.play(heart.first,true,kit.effectColors(),kit.muted)
    }

    /** Fil d’un seul compte, ouvert depuis la recherche. Découvrir ou Mes comptes le referment. */
    private fun showChannel(name:String){
        leaveTopic()
        channelEnd=false
        liked=false
        channel=name
        channelEnd=false
        selector.text=feedLabel()
        feedId++
        loading=false
        failures=0
        discardWarm()
        clips.clear()
        sources=listOf(name)
        open(0)
    }

    private fun reset(mine:Boolean){
        leaveTopic()
        personal=mine
        liked=false
        channel=null
        prefs.edit().putBoolean("personal",mine).apply()
        selector.text=feedLabel()
        feedId++
        loading=false
        failures=0
        discardWarm()
        clips.clear()
        sources=feedSources(mine)
        open(0)
        // Mes comptes : les nouveautés des chaînes arrivent en arrière-plan.
        if(mine) library.refresh { if(personal && channel==null && !liked && !loading && clips.size-index<=5) more() }
    }

    private fun label(){
        number.text=if(clips.isEmpty()) "" else
            clips[index].substringAfter("/@","TikTok").substringBefore("/").let { "@$it  ·  ${index+1}/${clips.size}" }
        showCaption(clips.getOrNull(index)?.let { Links.id(it) }?.let { id -> Covers.get(id)?.text ?: profiles.clip(id)?.text })
        followState()
        likeState()
        grid?.sync()
    }

    /** Légende avec ses #hashtags cliquables (fil du hashtag). */
    private fun showCaption(text:String?){
        val value=text?.trim().orEmpty().replace(Regex("""^TikTok video #\d+$"""),"")
        caption.visibility=if(value.isEmpty()) View.GONE else View.VISIBLE
        caption.maxLines=2
        val spans=android.text.SpannableString(value)
        Regex("""#(?=[\p{N}_]*\p{L})([\p{L}\p{N}_]{2,40})""").findAll(value).forEach { m ->
            val tag=m.groupValues[1]
            spans.setSpan(object:android.text.style.ClickableSpan(){
                override fun onClick(widget:View){ tagTapped=true; playTopic("#"+tag.lowercase(java.util.Locale.ROOT)) }
                override fun updateDrawState(ds:android.text.TextPaint){ ds.color=white; ds.isFakeBoldText=true; ds.isUnderlineText=false }
            },m.range.first,m.range.last+1,android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        caption.text=spans
    }

    /** Fil des vidéos d’un hashtag (« #nom ») ou similaires à une vidéo (« ~lien ») : page TikTok cachée, défilement infini. */
    private fun playTopic(value:String){
        leaveTopic()
        topic=value
        liked=false
        channel=null
        selector.text=feedLabel()
        feedId++
        loading=false
        failures=0
        discardWarm()
        clips.clear()
        sources=emptyList()
        open(0)
    }

    private fun leaveTopic(){
        topic=null
        profileSeed=null
        reseeds=0
        topicFeed?.close()
        topicFeed=null
    }

    private fun moreFromTopic(value:String){
        loading=true
        val id=feedId
        val host=window.decorView.findViewById<ViewGroup>(android.R.id.content)
        val feed=topicFeed ?: when(value.first()){
            '#' -> ForYou.tag(this,host,value.drop(1))
            '?' -> ForYou.search(this,host,value.drop(1))
            '&' -> ForYou.related(this,host,profileSeed ?: value.drop(1))
            else -> ForYou.related(this,host,value.drop(1))
        }.also{topicFeed=it}
        discovery.execute {
            val links=runCatching{feed.take(15,20000)}.getOrDefault(emptyList())
            runOnUiThread {
                if(id!=feedId || !active)return@runOnUiThread
                loading=false
                val seen=clips.mapNotNull { Links.id(it) }.toMutableSet()
                if(settings.hideSeen) seen.addAll(history.ids())
                val old=clips.size
                if(value.first()=='&'){
                    // Profils similaires : une seule vidéo par compte, jamais un compte déjà suivi.
                    val names=clips.mapTo(HashSet()){ author(it).lowercase() }
                    clips.addAll(links.filter { allowed(it) && !channels.isFollowed(author(it)) && author(it).isNotEmpty()
                        && names.add(author(it).lowercase()) && seen.add(it.substringAfterLast('/')) })
                } else clips.addAll(diversified(links.filter { allowed(it) && seen.add(it.substringAfterLast('/')) }))
                if(old==clips.size && value.first()=='&' && clips.isNotEmpty() && reseeds<6){
                    // Liste épuisée : on repart des vidéos similaires d’un profil découvert, pour continuer à en trouver d’autres.
                    reseeds++
                    profileSeed=clips.subList(maxOf(0,clips.size-8),clips.size).random()
                    topicFeed?.close(); topicFeed=null
                    more(); return@runOnUiThread
                }
                if(old==clips.size){
                    if(links.isNotEmpty() && ++failures<4){ more(); return@runOnUiThread }
                    advance=false
                    failures=0
                    val what=when(value.first()){ '#' -> value; '?' -> "« ${value.drop(1)} »"; '&' -> "les profils similaires"; else -> "les vidéos similaires" }
                    val text=if(links.isEmpty()) "Aucune vidéo reçue pour $what"+(if(connected()) "" else " · connecte ton compte TikTok dans les paramètres")
                        else "Tu as déjà vu toutes les vidéos reçues pour $what"
                    if(clips.isEmpty()) status.text="$text · Toucher pour réessayer" else toast(text)
                } else {
                    failures=0
                    if(value.first()=='&') reseeds=0
                    label()
                    if(old==0 || advance)open(old) else if(ready)preload()
                }
            }
        }
    }

    /** Vidéos proches de tes goûts (similaires à une vidéo aimée ou vue jusqu’au bout, ou d’un hashtag préféré). */
    private fun mixLinks(host:ViewGroup):List<String>{
        val source=mixer.next(blocked.names()) ?: return emptyList()
        val feed=when(source){
            is Mixer.Source.Related -> ForYou.related(this,host,source.url)
            is Mixer.Source.Tag -> ForYou.tag(this,host,source.name)
        }
        return try { feed.take(8,15000) } finally { feed.close() }
    }

    /** Grille des miniatures de toutes les chaînes suivies : la base tout de suite, puis les nouveautés. */
    private fun showGrid(){
        libraryUrls=library.clips().map{it.url}
        val g=grid ?: FeedGrid(this,kit,window.decorView.findViewById(android.R.id.content),{libraryUrls},
            { if(personal && channel==null && !liked) libraryUrls.indexOf(clips.getOrNull(index)) else -1 },
            {"Mes comptes"},{library.busy},
            { if(!library.busy) library.older { libraryUrls=library.clips().map{it.url}; grid?.sync() } },
            { i -> playLibrary(i) },{ id -> history.seen(id) },
            { if(accounts.isEmpty()) "suis des comptes avec la loupe" else "${accounts.size} compte${if(accounts.size>1)"s" else ""}" }).also{grid=it}
        player?.pause()
        g.show()
        library.refresh { libraryUrls=library.clips().map{it.url}; grid?.sync() }
    }

    /** Vidéo touchée dans la grille : le fil Mes comptes reprend à partir d’elle. */
    private fun playLibrary(i:Int){
        leaveTopic()
        personal=true
        liked=false
        channel=null
        prefs.edit().putBoolean("personal",true).apply()
        selector.text=feedLabel()
        feedId++
        loading=false
        failures=0
        discardWarm()
        clips.clear()
        clips.addAll(libraryUrls)
        sources=emptyList()
        open(i.coerceIn(0,(clips.size-1).coerceAtLeast(0)))
    }

    /** Fil Mes comptes depuis la base : 30 vidéos de plus à chaque fois, puis des pages plus anciennes. */
    private fun moreFromLibrary(){
        loading=true
        val id=feedId
        discovery.execute {
            val all=runCatching{library.clips().map{it.url}}.getOrDefault(emptyList())
            runOnUiThread {
                if(id!=feedId || !active)return@runOnUiThread
                val have=clips.toHashSet()
                val skip=if(hideSeen()) history.ids() else emptySet()
                val fresh=all.filter{it !in have && it.substringAfterLast('/') !in skip}.take(30)
                if(fresh.isNotEmpty()){
                    loading=false
                    val old=clips.size
                    clips.addAll(fresh)
                    label()
                    if(old==0 || advance)open(old) else if(ready)preload()
                    return@runOnUiThread
                }
                library.older { more ->
                    if(id!=feedId || !active)return@older
                    loading=false
                    if(more){ more(); return@older }
                    advance=false
                    if(library.busy) return@older
                    val text=if(accounts.isEmpty()) "Aucun compte suivi · cherche-en avec la loupe" else if(hideSeen()) "Tu as déjà vu toutes les vidéos de tes comptes" else "Aucune vidéo accessible"
                    if(clips.isEmpty()) status.text=text else toast(text)
                }
            }
        }
    }

    @Deprecated("Retour : ferme d’abord la grille")
    override fun onBackPressed(){
        if(grid?.showing==true) grid?.hide() else super.onBackPressed()
    }

    private fun more(){
        if(loading || !active)return
        channel?.let { moreFromProfile(it); return }
        topic?.let { moreFromTopic(it); return }
        if(personal && !liked){ moreFromLibrary(); return }
        if(!personal && !liked && connected()){ moreForYou(); return }
        if(sources.isEmpty())return
        loading=true
        val id=feedId
        val batch=sources.take(3)
        val results=mutableMapOf<String,List<String>>()
        for(name in batch) discovery.execute {
            val links=try {
                if(name.isEmpty() && !personal && connected()){
                    // Recommandations du compte ; repli sur le fil public si TikTok n’envoie rien.
                    val host=window.decorView.findViewById<ViewGroup>(android.R.id.content)
                    val fy=forYou ?: ForYou(this,host).also{forYou=it}
                    // Une fois sur trois, des vidéos proches de tes goûts sont glissées dans « Pour toi » (sauf pause TikTok).
                    val mix=if(settings.mixTastes && mixCount++%3==0 && Gate.open()) discovery.submit<List<String>>{ runCatching{mixLinks(host)}.getOrDefault(emptyList()) } else null
                    val main=fy.take(15,15000)
                    val extra=runCatching{mix?.get(20,java.util.concurrent.TimeUnit.SECONDS)}.getOrNull().orEmpty()
                    val merged=ArrayList<String>()
                    val rest=extra.iterator()
                    main.forEachIndexed { i,url -> merged+=url; if(i%2==1 && rest.hasNext()) merged+=rest.next() }
                    rest.forEach { merged+=it }
                    merged.ifEmpty { PublicFeed.fetch(name) }
                } else PublicFeed.fetch(name)
            } catch(_:Exception){emptyList()}
            runOnUiThread {
                if(id!=feedId || !active)return@runOnUiThread
                results[name]=links
                if(results.size!=batch.size)return@runOnUiThread
                loading=false
                sources=sources.drop(batch.size)
                val old=clips.size
                val pages=batch.map { results.getValue(it) }
                if(!personal && "" in results && connected()) sources=listOf("")
                else if(!personal && "" in results){
                    val authors=results.getValue("").map { it.substringAfter("/@").substringBefore("/") }
                    sources=(authors.filterNot { it in batch }+sources).distinct()
                }
                val seen=clips.mapNotNull { Links.id(it) }.toMutableSet()
                if(hideSeen()) seen.addAll(history.ids())
                val picked=ArrayList<String>()
                for(row in 0 until pages.maxOf{it.size}){
                    for(list in pages){
                        val url=list.getOrNull(row)?:continue
                        if(allowed(url) && seen.add(url.substringAfterLast('/')))picked.add(url)
                    }
                }
                clips.addAll(if(personal) picked else diversified(picked))
                val missing=batch.filter { results.getValue(it).isEmpty() }
                if(personal && missing.isNotEmpty()) toast("Aucune vidéo accessible · "+missing.joinToString { "@$it" })
                if(old==clips.size){
                    if(sources.isNotEmpty() && ++failures<3){more();return@runOnUiThread}
                    advance=false
                    failures=0
                    val all=if(hideSeen())"Tu as déjà vu toutes les vidéos disponibles" else "Aucune vidéo accessible"
                    if(clips.isEmpty())status.text="$all · Toucher pour réessayer"
                    else toast(if(hideSeen())"Tu as déjà vu toutes les vidéos disponibles" else "Aucune nouvelle vidéo accessible")
                }else{
                    failures=0
                    label()
                    if(old==0 || advance)open(old) else if(ready)preload()
                }
            }
        }
    }

    /** Pas plus de 2 vidéos d’affilée du même profil, en tenant compte de la fin du fil. */
    private fun diversified(urls:List<String>)=Reserve.diversify(clips.drop(index).ifEmpty{clips.takeLast(2)}.takeLast(2),urls,::author)

    /** Ajoute des vidéos au fil (filtrées : profils masqués, déjà vues, déjà présentes), variées, puis lit ou prépare. */
    private fun appendClips(urls:List<String>):Int{
        val seen=clips.mapNotNull { Links.id(it) }.toMutableSet()
        if(hideSeen()) seen.addAll(history.ids())
        val fresh=diversified(urls.filter { allowed(it) && Links.id(it)?.let(seen::add)==true })
        if(fresh.isEmpty())return 0
        val old=clips.size
        clips.addAll(fresh)
        label()
        if(old==0 || advance)open(old) else if(ready)preload()
        return fresh.size
    }

    /**
     * « Pour toi » rapide : d’abord les recommandations déjà en base et pas encore vues (complétées au besoin par
     * des vidéos non vues de tes comptes), aussitôt lues ; pendant ce temps la page TikTok cachée cherche les
     * nouvelles en arrière-plan, qui rejoignent la base et la suite du fil.
     */
    private fun moreForYou(){
        loading=true
        val id=feedId
        discovery.execute {
            val skip=HashSet<String>().apply { clips.mapNotNullTo(this){ Links.id(it) }; if(hideSeen()) addAll(history.ids()) }
            val stored=runCatching{ reserve.take(12,skip,blocked.names()) }.getOrDefault(emptyList())
            // Réserve presque vide (premier lancement) : quelques vidéos non vues de tes comptes pour démarrer sans attendre.
            val filler=if(stored.size>=6) emptyList() else runCatching{
                library.clips().filter{ it.id !in skip && !blocked.isBlocked(it.author) }.take(40).shuffled().take(8-stored.size).map{it.url}
            }.getOrDefault(emptyList())
            val left=runCatching{ reserve.unseen(skip) }.getOrDefault(0)-stored.size
            runOnUiThread {
                if(id!=feedId || !active)return@runOnUiThread
                loading=false
                val added=appendClips(stored+filler)
                // Réserve qui baisse : on cherche de nouvelles recommandations sans bloquer la lecture.
                if(left<30) harvest(id)
                if(added==0 && clips.isEmpty()) status.text="Chargement de tes recommandations…"
            }
        }
    }

    /** Nouvelles recommandations en arrière-plan (« Pour toi » + mélange de tes goûts), enregistrées puis ajoutées au fil. */
    private fun harvest(id:Int){
        if(harvesting)return
        harvesting=true
        val host=window.decorView.findViewById<ViewGroup>(android.R.id.content)
        val fy=forYou ?: ForYou(this,host).also{forYou=it}
        discovery.execute {
            // Une fois sur trois, des vidéos proches de tes goûts (sauf pause TikTok).
            val mix=if(settings.mixTastes && mixCount++%3==0 && Gate.open()) discovery.submit<List<String>>{ runCatching{mixLinks(host)}.getOrDefault(emptyList()) } else null
            val main=runCatching{ fy.take(20,15000) }.getOrDefault(emptyList())
            val extra=runCatching{mix?.get(20,java.util.concurrent.TimeUnit.SECONDS)}.getOrNull().orEmpty()
            val merged=ArrayList<String>()
            val rest=extra.iterator()
            main.forEachIndexed { i,url -> merged+=url; if(i%2==1 && rest.hasNext()) merged+=rest.next() }
            rest.forEach { merged+=it }
            runCatching{ reserve.add(merged) }
            val fallback=if(merged.isEmpty()) runCatching{ PublicFeed.fetch("") }.getOrDefault(emptyList()) else emptyList()
            runOnUiThread {
                harvesting=false
                if(id!=feedId || !active)return@runOnUiThread
                val need=clips.isEmpty() || clips.size-index<=8 || advance
                val added=if(need) appendClips(merged+fallback) else 0
                if(added==0 && clips.isEmpty()){
                    advance=false
                    status.text=(if(hideSeen())"Tu as déjà vu toutes les vidéos disponibles" else "Aucune vidéo accessible")+" · Toucher pour réessayer"
                }
            }
        }
    }

    /**
     * Fil d’un compte : ses vidéos enregistrées (profiles.db), puis les pages suivantes lues sur TikTok
     * au fur et à mesure qu’on descend, jusqu’à la plus ancienne. Repli sur la page publique du compte si besoin.
     */
    private fun moreFromProfile(name:String){
        if(channelEnd)return
        loading=true
        val id=feedId
        val have=clips.toSet()
        discovery.execute {
            val fresh=runCatching {
                fun unseen()=profiles.clips(name).map{it.url}.filter{it !in have}
                var next=unseen()
                var account=profiles.account(name)
                if(next.isEmpty() && account?.secUid==null){
                    val read=Profiles.fetchAccount(this,name,true)
                    profiles.saveAccount(if(read.secUid==null && account?.secUid!=null) read.copy(secUid=account.secUid) else read)
                    account=profiles.account(name)
                }
                if(next.isEmpty() && account?.secUid!=null && !account.complete){
                    var cursor=account.cursor
                    var page:ClipPage
                    var tries=0
                    do {
                        page=Profiles.fetchClips(this,account,cursor,true)
                        profiles.saveClips(page.items)
                        cursor=page.cursor
                        next=unseen()
                    } while(next.isEmpty() && page.more && ++tries<6)
                    profiles.progress(name,cursor,!page.more)
                }
                if(next.isEmpty() && account?.secUid==null) PublicFeed.fetch(name).filter{it !in have} to true
                else next to (profiles.account(name)?.complete==true)
            }.getOrElse { (runCatching{PublicFeed.fetch(name)}.getOrDefault(emptyList()).filter{it !in have}) to true }
            runOnUiThread {
                if(id!=feedId || !active)return@runOnUiThread
                loading=false
                val (urls,done)=fresh
                val old=clips.size
                clips.addAll(urls.filter{it !in clips})
                if(done || old==clips.size) channelEnd=old==clips.size || done
                if(old==clips.size){
                    advance=false
                    if(clips.isEmpty())status.text="Aucune vidéo accessible pour @$name · Toucher pour réessayer"
                    else if(index>=clips.lastIndex) toast("Fin des vidéos de @$name")
                }else{
                    label()
                    if(old==0 || advance)open(old) else if(ready)preload()
                }
            }
        }
    }

    private fun preload(){
        if(!settings.preload)return
        val next=clips.getOrNull(index+1)?:return
        val token=generation
        val current=session
        resolver.execute {
            if(token!=generation || warm?.first==next)return@execute
            warm?.second?.release()
            warm=null
            val clip=runCatching { ClipSession(applicationContext) }.getOrNull()?:return@execute
            if(runCatching{clip.resolve(next)}.getOrNull()=="ok" && token==generation){
                warm=next to clip
                clip.text().takeIf{it.isNotBlank()}?.let { Covers.put(Links.id(next).orEmpty(),null,it,null) }
                // Vidéo suivante téléchargée d’avance en mémoire : elle démarre sans attente au balayage.
                prefetcher.execute {
                    // D’abord la vidéo en cours (jusqu’à 4 s) : le téléchargement d’avance ne lui prend pas le débit.
                    var waited=0
                    while(waited<4000 && current!=null && current.cached()==null && token==generation){ Thread.sleep(200); waited+=200 }
                    if(token==generation) runCatching { clip.prefetch() }
                }
                Links.id(next)?.let { id -> posters.execute { runCatching { posterBitmap(id) } } }
            }
            else clip.release()
        }
    }

    /** Miniature de la vidéo [id] (fichier en cache, sinon téléchargée et gardée), ou null. Hors du fil principal. */
    private fun posterBitmap(id:String):android.graphics.Bitmap?{
        val file=File(File(cacheDir,"covers").apply{mkdirs()},"$id.jpg")
        if(file.isFile) return runCatching{android.graphics.BitmapFactory.decodeFile(file.path)}.getOrNull()
        val cover=Covers.get(id)?.cover ?: profiles.clip(id)?.cover ?: return null
        val conn=java.net.URL(cover).openConnection() as java.net.HttpURLConnection
        return try {
            conn.connectTimeout=4000; conn.readTimeout=6000
            val raw=conn.inputStream.use{ android.graphics.BitmapFactory.decodeStream(it) } ?: return null
            val w=360
            val scaled=android.graphics.Bitmap.createScaledBitmap(raw,w,(w*raw.height/raw.width.toFloat()).roundToInt().coerceAtLeast(1),true)
            file.outputStream().use{ scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG,82,it) }
            scaled
        } finally { conn.disconnect() }
    }

    /** Affiche la miniature pendant le chargement (au lieu d’un écran noir) dès qu’elle est disponible. */
    private fun showPoster(id:String){
        poster.setImageDrawable(null)
        if(id.isEmpty())return
        posters.execute {
            val bitmap=runCatching{posterBitmap(id)}.getOrNull()?:return@execute
            runOnUiThread { if(currentId==id && !ready) poster.setImageBitmap(bitmap) }
        }
    }

    private fun stopClip(){
        generation++
        if(started>0) record("leave")
        started=0
        framer?.close()
        framer=null
        val old=player
        player=null
        old?.release()
        val previous=session
        session=null
        if(previous!=null) cleanup.execute{previous.release()}
        ready=false
        pauseBadge.visibility=View.GONE
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun open(i:Int){
        stopClip()
        index=i
        advance=false
        failed=false
        waitSince=SystemClock.elapsedRealtime()
        label()
        if(clips.isEmpty()){
            buttons.visibility=View.INVISIBLE
            texture.alpha=0f
            status.text=when { topic!=null -> "Recherche des vidéos sur TikTok…"; connected() && !personal && channel==null -> "Chargement de tes recommandations…"; else -> "Chargement des vidéos…" }
            channelEnd=false
            if(liked){ status.text="Aucune vidéo aimée · Touche le cœur d’une vidéo"; return }
            if(sources.isEmpty())sources=channel?.let(::listOf) ?: feedSources(personal)
            more()
            return
        }
        if(clips.size-i<=5)more()
        val url=clips[i]
        val token=generation
        started=SystemClock.elapsedRealtime()
        currentId=Links.id(url).orEmpty()
        showPoster(currentId)
        showSaving()
        firstMs=-1;resolveMs=-1;width=0;height=0
        texture.alpha=0f
        tech("Résolution du lien TikTok…")
        buttons.visibility=View.INVISIBLE
        record("open")
        resolver.execute {
            if(token!=generation)return@execute
            var clip:ClipSession?=null
            val result=try {
                val cached=warm
                warm=null
                if(cached?.first==url){
                    clip=cached.second
                    cached.second.claimed=true
                    "ok"
                } else {
                    cached?.second?.release()
                    val resolved=Links.resolveVideo(url)?.second
                    if(resolved==null) "invalid_link" else {
                        clip=ClipSession(applicationContext)
                        (if(token==generation) clip.resolve(resolved) else "cancelled").also { r ->
                            if(r=="ok") clip.text().takeIf{it.isNotBlank()}?.let { Covers.put(Links.id(url).orEmpty(),null,it,null) }
                        }
                    }
                }
            }catch(e:Exception){
                android.util.Log.w("DirectTest",e.javaClass.simpleName)
                "runtime_error"
            }
            runOnUiThread {
                val opened=clip
                if(token!=generation || isDestroyed){
                    if(opened!=null) cleanup.execute{opened.release()}
                    return@runOnUiThread
                }
                resolveMs=elapsed()
                session=opened
                if(result!="ok" || opened==null) fail(result)
                else {
                    record("resolved")
                    if(caption.visibility!=View.VISIBLE) Covers.get(currentId)?.text?.let(::showCaption)
                    tech("Lecture native · lien résolu en $resolveMs ms")
                    startPlayer(opened)
                }
            }
        }
    }

    private fun startPlayer(clip: ClipSession) {
        val p=ExoPlayer.Builder(this).build()
        player=p
        p.setVideoTextureView(texture)
        p.volume=if(muted)0f else 1f
        // Long or partially loaded videos must not repeatedly fetch the same media.
        p.repeatMode=Player.REPEAT_MODE_OFF
        p.setSeekParameters(SeekParameters.EXACT)
        framer=FrameStepper(p){ ms -> if(player===p) tech("Image · ${"%,d".format(java.util.Locale.FRENCH,ms)} ms") }
        p.addListener(object:Player.Listener {
            override fun onVideoSizeChanged(size:VideoSize) {
                if(player!==p)return
                width=size.width;height=size.height;fit()
            }
            override fun onRenderedFirstFrame(){
                if(player!==p || ready)return
                firstMs=elapsed()
                ready=true
                history.mark(currentId)
                texture.alpha=1f
                poster.setImageDrawable(null)
                buttons.visibility=View.VISIBLE
                tech("${width} × $height   ·   Première image $firstMs ms")
                record("frame")
                preload()
                texture.postDelayed({if(player===p)record("sample")},2500)
            }
            override fun onPlaybackStateChanged(state:Int){
                if(player===p && state==Player.STATE_ENDED){
                    record("end")
                    if(clip.cached()!=null && p.playWhenReady) {
                        p.seekTo(0)
                        p.play()
                    } else {
                        p.pause()
                        playState("Revoir")
                    }
                }
            }
            override fun onIsPlayingChanged(isPlaying:Boolean){
                if(player!==p)return
                if(isPlaying)window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            override fun onPlayWhenReadyChanged(playWhenReady:Boolean,reason:Int){
                if(player===p) playState(if(playWhenReady)"Pause" else "Lire")
            }
            override fun onPlayerError(error:PlaybackException){
                if(player!==p)return
                val cause=generateSequence<Throwable>(error){it.cause}.mapNotNull{it.message}
                    .firstOrNull{it.matches(Regex("http_[0-9]{3}|range_unavailable|not_video|stream_error|incomplete"))}
                fail(cause?:error.errorCodeName)
            }
        })
        val factory=ProgressiveMediaSource.Factory(DataSource.Factory{DirectSource(clip)})
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(0))
        p.setMediaSource(factory.createMediaSource(MediaItem.fromUri("direct://clip/video.mp4")))
        p.prepare();p.play()
    }

    private fun fit(){
        if(width<=0 || height<=0 || viewport.width==0 || viewport.height==0)return
        val scale=min(viewport.width.toFloat()/width,viewport.height.toFloat()/height)
        texture.layoutParams=FrameLayout.LayoutParams((width*scale).roundToInt(),(height*scale).roundToInt(),Gravity.CENTER)
    }

    private fun fail(reason:String){
        ready=false
        failed=true
        buttons.visibility=View.INVISIBLE
        val why=when(reason){
            "http_403","http_410" -> "TikTok a refusé la vidéo"
            "http_404","unavailable" -> "Vidéo indisponible"
            "invalid_link" -> "Lien invalide"
            "runtime_error","stream_error","incomplete" -> "Lecture interrompue"
            else -> if(reason.startsWith("http_")) "Erreur TikTok" else "Lecture impossible"
        }
        status.text="$why"+(if(settings.techInfo) " · $reason" else "")+"\nToucher pour réessayer ou balayer"
        record("error_$reason")
    }

    private fun toggle(){
        val p=player?:return
        if(!ready)return
        if(p.playbackState==Player.STATE_ENDED){
            p.seekTo(0)
            p.play()
        } else if(p.playWhenReady)p.pause() else p.play()
        record(if(p.playWhenReady)"resume" else "pause")
    }

    /** Image par image : [frames] images en avant (positif) ou en arrière (négatif). */
    private fun step(frames:Int){
        val p=player?:return
        val f=framer?:return
        if(!ready || !p.isCurrentMediaItemSeekable){toast("Déplacement indisponible");return}
        f.step(frames)
        record("frame_$frames")
    }

    /**
     * Capture PNG avec les effets de DigTube : le bouton s’enfonce comme un déclencheur avec un éclair, un flash
     * blanc couvre la vidéo, puis une popin montre la miniature avec Voir et Partager.
     */
    private fun capture(button:View?=null){
        if(!ready || !texture.isAvailable || width<=0 || height<=0)return
        player?.pause()
        button?.let(fr.tikclip.ui.CameraEffect::shutter)
        val scale=min(1.0,sqrt(4_000_000.0/(width.toDouble()*height)))
        val image=texture.getBitmap((width*scale).roundToInt(),(height*scale).roundToInt())?:return
        fr.tikclip.ui.CameraEffect.flash(viewport)
        val preview=if(settings.capturePreview) android.graphics.Bitmap.createScaledBitmap(image,
            max(1,image.width*dp(64)/max(1,image.height)),dp(64),true) else null
        val name="TikClip_Direct_${System.currentTimeMillis()}.png"
        record("png")
        output.execute {
            val uri=storePngUri(image,name)
            runOnUiThread {
                if(isDestroyed)return@runOnUiThread
                when {
                    uri==null -> toast("Échec PNG")
                    preview!=null -> kit.captureBanner(preview,uri,bottom=88,end=84)
                    else -> toast("PNG dans Pictures/TikClip")
                }
            }
        }
    }

    /**
     * Télécharge la vidéo affichée en MP4 dans Movies/TikClip. Reprend la copie en mémoire si elle est complète,
     * sinon la télécharge à part (la lecture continue). Une popin propose ensuite Voir et Partager.
     */
    private fun saveVideo(){
        val url=clips.getOrNull(index)?:return
        val id=Links.id(url)?:return
        if(saving.containsKey(id)){ toast("Téléchargement en cours…"); return }
        saving[id]=0
        showSaving()
        record("download")
        val memory=session?.takeIf{id==currentId}?.cached()
        val name="TikClip_${author(url).ifEmpty{"video"}}_$id.mp4"
        var last=-2
        downloads.execute {
            val uri=runCatching {
                VideoSaver.save(applicationContext,url,memory,name){ percent ->
                    if(percent!=last){ last=percent; saving[id]=percent; runOnUiThread{ if(currentId==id) showSaving() } }
                }
            }.onFailure { android.util.Log.w("DirectTest","download ${it.message}") }.getOrNull()
            val preview=if(uri!=null && settings.capturePreview) runCatching{posterBitmap(id)}.getOrNull()
                ?.let{ android.graphics.Bitmap.createScaledBitmap(it,max(1,it.width*dp(64)/max(1,it.height)),dp(64),true) } else null
            runOnUiThread {
                saving.remove(id)
                if(isDestroyed)return@runOnUiThread
                showSaving()
                when {
                    uri==null -> toast("Échec du téléchargement de la vidéo")
                    preview!=null -> kit.captureBanner(preview,uri,VideoSaver.FOLDER,bottom=88,end=84,
                        title="Vidéo enregistrée",mime="video/mp4",what="la vidéo")
                    else -> toast("Vidéo dans ${VideoSaver.FOLDER}")
                }
            }
        }
    }

    /** Anneau du bouton Télécharger : visible seulement si la vidéo affichée est en cours d’enregistrement. */
    private fun showSaving(){
        val value=saving[currentId]
        saveRing.visibility=if(value==null) View.GONE else View.VISIBLE
        if(value!=null) saveRing.value=value
    }

    private fun openSubscriptions()=startActivityForResult(Intent(this,SubscriptionsActivity::class.java),20)
    /** Profil complet du créateur (photo, compteurs, toutes ses vidéos). */
    private fun openProfile(name:String)=startActivityForResult(Intent(this,ProfileActivity::class.java)
        .putExtra(ProfileActivity.EXTRA_NAME,name).putExtra(ProfileActivity.EXTRA_CURRENT,clips.getOrNull(index)),23)

    /** Vidéos choisies sur une page profil : le fil lit ce compte à partir de la vidéo touchée. */
    private fun playProfile(data:Intent):Boolean{
        val name=data.getStringExtra(ProfileActivity.EXTRA_NAME)?:return false
        val urls=data.getStringArrayListExtra(ProfileActivity.EXTRA_URLS)?.takeIf{it.isNotEmpty()}?:return false
        leaveTopic()
        liked=false
        channel=name
        selector.text=feedLabel()
        feedId++
        loading=false
        failures=0
        discardWarm()
        clips.clear()
        clips.addAll(urls)
        channelEnd=false
        sources=emptyList()
        open(urls.indexOf(data.getStringExtra(ProfileActivity.EXTRA_START)).coerceAtLeast(0))
        return true
    }

    private fun openLikes()=startActivityForResult(Intent(this,LikesActivity::class.java),22)
    private fun openSettings()=startActivityForResult(Intent(this,fr.tikclip.SettingsActivity::class.java),21)

    private fun add(text:String):Boolean{
        val link=Links.extract(text).firstOrNull()?:return false
        clips.remove(link)
        clips.add(0,link)
        if(clips.size>1500)clips.removeAt(clips.lastIndex)
        index=0
        return true
    }
    private fun prompt(){
        val input=kit.input("https://www.tiktok.com/@…/video/…")
        kit.sheet(Glyph.LINK,"Vidéo TikTok publique","","Lire",extra=input){
            if(add(input.text.toString()))open(0) else toast("Lien TikTok HTTPS requis")
            true
        }
    }
    private fun options(){
        // Suivre / ne plus suivre le créateur de la vidéo en un toucher, avec « Annuler » dans le bandeau.
        val name=clips.getOrNull(index)?.let(::author).orEmpty()
        val follow=if(name.isEmpty()) null else if(channels.isFollowed(name))
            Triple(Glyph.CLOSE,"Ne plus suivre @$name"){
                val known=channels.all().firstOrNull{it.name==name}
                channels.unfollow(name); followState()
                kit.actionBanner("Abonnement retiré","@$name","Annuler",Glyph.BACK,{
                    channels.follow(name,known?.let{Profile(it.name,it.title,it.avatar,it.followers,emptyList())}); followState()
                },bottom=88,end=84)
            }
        else Triple(Glyph.PLUS,"Suivre @$name"){
            channels.follow(name,null)
            run { search.complete(name); followState()
                kit.actionBanner("Abonnement ajouté","@$name","Annuler",Glyph.BACK,{ channels.unfollow(name); followState() },bottom=88,end=84) }
        }
        val url=clips.getOrNull(index)
        val similar=url?.let { Triple(Glyph.SPARK,"Vidéos similaires"){ playTopic("~$it") } }
        // Profils similaires : des comptes proches que tu ne suis pas encore, une vidéo chacun, pour en découvrir d’autres.
        val profilesLike=url?.let { Triple(Glyph.CHANNELS,"Profils similaires"){ playTopic("&$it") } }
        val tags=Mixer.tags(url?.let{Links.id(it)}?.let{Covers.get(it)?.text}).take(2).map { tag -> Triple(Glyph.SEARCH,"Vidéos #$tag"){ playTopic("#$tag") } }
        kit.options("TikClip · ${updates.version}",listOfNotNull(follow,similar,profilesLike)+tags+listOf(
            Triple(if(muted)Glyph.SOUND else Glyph.MUTED,if(muted)"Activer le son" else "Couper le son"){muted=!muted;player?.volume=if(muted)0f else 1f},
            Triple(Glyph.GRID,"Toutes les vidéos en miniatures"){showGrid()},
            Triple(Glyph.LINK,"Ouvrir un lien TikTok"){prompt()},
            Triple(Glyph.HEART_FILLED,"Mes j’aime"){openLikes()},
            Triple(Glyph.CHANNELS,"Mes abonnements"){openSubscriptions()},
            Triple(Glyph.REFRESH,"Actualiser le fil"){refresh()},
            Triple(Glyph.EXTERNAL,"Fil TikTok · WebView"){startActivity(Intent(this,FeedActivity::class.java))},
            Triple(Glyph.DOWNLOAD,"Mises à jour"){updates.check(true)},
            Triple(Glyph.SETTINGS,"Paramètres"){openSettings()}
        ))
    }
    private fun record(event:String){
        val row=listOf(System.currentTimeMillis(),currentId,event,elapsed(),resolveMs,firstMs,
            session?.received?.get()?:0,session?.fromMemory?.get()?:0,player?.currentPosition?:0,player?.videoDecoderCounters?.renderedOutputBufferCount?:0,width,height).joinToString(",")
        output.execute {
            runCatching {
                if(log.length()>2_000_000)log.renameTo(File(filesDir,"direct-previous.csv"))
                if(log.length()==0L)log.writeText("epoch_ms,video,event,elapsed_ms,resolve_ms,first_ms,network_bytes,memory_bytes,position_ms,frames,width,height\n")
                log.appendText(row+"\n")
            }.onFailure{android.util.Log.w("DirectTest","CSV indisponible")}
        }
    }
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==20){
            followState()
            // Vidéo touchée sur un profil ouvert depuis Abonnements : on la lit, avec toutes celles du compte.
            if(resultCode==RESULT_OK && data!=null && playProfile(data)) return
            data?.getStringExtra(SubscriptionsActivity.EXTRA_CHANNEL)?.takeIf{resultCode==RESULT_OK}?.let(::showChannel)
            return
        }
        if(requestCode==23){
            followState()
            if(resultCode==RESULT_OK && data!=null) playProfile(data)
            return
        }
        if(requestCode==22){
            likeState()
            val url=data?.getStringExtra(LikesActivity.EXTRA_URL)?.takeIf{resultCode==RESULT_OK}
            if(url!=null) showLikes(url)
            else if(liked){ val kept=likes.all().map{it.url}.toSet(); if(clips.any{it !in kept}) showLikes(clips.getOrNull(index)) }
            return
        }
        if(requestCode==21){
            if(data?.getBooleanExtra(fr.tikclip.SettingsActivity.EXTRA_CHECK_UPDATE,false)==true) updates.check(true)
            data?.getStringExtra(fr.tikclip.SettingsActivity.EXTRA_LIKE_URL)?.let { url ->
                if(settings.theme==themeAtStart){ showLikes(url); return } else { liked=true; clips.clear(); clips.addAll(likes.all().map{it.url}); index=clips.indexOf(url).coerceAtLeast(0) }
            }
            TikTokAccount.load(this)
            if(settings.theme!=themeAtStart){recreate();return}
            // Connexion ou déconnexion : Découvrir devient « Pour toi » (ou l’inverse).
            if(!personal && channel==null && !liked && selector.text!=feedLabel()) reset(false)
            fr.tikclip.ui.LikeEffect.force=settings.animations
            followState()
            return
        }
        if(requestCode!=12 || resultCode!=RESULT_OK)return
        val uri=data?.data?:return
        output.execute {
            val ok=runCatching{checkNotNull(contentResolver.openOutputStream(uri,"wt")).use{out->log.inputStream().use{it.copyTo(out)}}}.isSuccess
            runOnUiThread{toast(if(ok)"CSV exporté" else "Export impossible")}
        }
    }
}
