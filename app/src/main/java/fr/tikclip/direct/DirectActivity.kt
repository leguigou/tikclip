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
import fr.tikclip.feed.storePng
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
    private val accounts get() = channels.names()
    private val search by lazy { ChannelSearch(this,kit,channels,{ clips.map(::author).distinct() },{ followState() },::showChannel) }
    private var personal = false
    // Compte ouvert depuis la recherche (« Voir les vidéos ») : le fil ne lit que ses vidéos.
    private var channel:String? = null
    private var sources = emptyList<String>()
    private var loading = false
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
    private lateinit var steps: List<View>
    private lateinit var followIcon: ImageView
    private lateinit var followCircle: FrameLayout
    private lateinit var followCaption: TextView
    private var started = 0L
    private var resolveMs = -1L
    private var firstMs = -1L
    private var width = 0
    private var height = 0
    private var currentId = ""
    private var ready = false
    private var muted = true
    private val kit by lazy { Kit(this) }
    private val log by lazy { File(filesDir,"direct-v1.csv") }

    companion object {
        private val discovery = Executors.newFixedThreadPool(3)
        private val resolver = Executors.newSingleThreadExecutor()
        private val output = Executors.newSingleThreadExecutor()
        private val cleanup = Executors.newSingleThreadExecutor()
    }

    private fun dp(value:Int) = (value*resources.displayMetrics.density).roundToInt()
    private fun toast(text:String) = Toast.makeText(this,text,Toast.LENGTH_SHORT).show()
    private fun elapsed() = SystemClock.elapsedRealtime()-started

    private val white = Color.WHITE
    private fun author(url:String) = url.substringAfter("/@","").substringBefore("/")
    private fun feedLabel() = channel?.let { "@$it" } ?: if(personal) "Mes comptes" else "Découvrir"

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
        val text=overlayText(12,true).apply { this.text=caption; gravity=Gravity.CENTER; importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        val holder=kit.column().apply { gravity=Gravity.CENTER_HORIZONTAL }
        holder.addView(circle,LinearLayout.LayoutParams(dp(48),dp(48)))
        holder.addView(text,LinearLayout.LayoutParams(-2,-2).apply{topMargin=dp(3)})
        addView(holder,LinearLayout.LayoutParams(-2,-2).apply{topMargin=dp(14)})
        return Triple(circle,icon,text)
    }

    private fun menuState(update:Boolean){
        updateDot.visibility=if(update)View.VISIBLE else View.GONE
        menu.contentDescription=if(update)"Menu · mise à jour disponible" else "Menu"
    }

    /** Pause : grande icône Lecture au centre et boutons ±33 ms dans la colonne de droite. */
    private fun playState(text:String){
        val paused=text!="Pause"
        pauseBadge.setImageDrawable(fr.tikclip.ui.GlyphDrawable(if(text=="Revoir")Glyph.REFRESH else Glyph.PLAY,white))
        pauseBadge.contentDescription=text
        pauseBadge.visibility=if(paused && ready)View.VISIBLE else View.GONE
        steps.forEach { it.visibility=if(paused)View.VISIBLE else View.GONE }
    }

    /** Bouton Suivre du créateur de la vidéo en cours (coche quand il est dans « Mes comptes »). */
    private fun followState(){
        if(!::followIcon.isInitialized)return
        val name=clips.getOrNull(index)?.let(::author).orEmpty()
        val on=name.isNotEmpty() && channels.isFollowed(name)
        followIcon.setImageDrawable(fr.tikclip.ui.GlyphDrawable(if(on)Glyph.CHECK else Glyph.PLUS,white))
        followCircle.background=kit.ripple(if(on)kit.gradient() else GradientDrawable().apply{shape=GradientDrawable.OVAL;setColor(0x55000000)},Kit.PILL)
        followCaption.text=if(on)"Abonné" else "Suivre"
        followCircle.contentDescription=if(on)"Ne plus suivre @$name" else "Suivre @$name"
    }

    private fun toggleFollow(){
        val name=clips.getOrNull(index)?.let(::author)?.takeIf{it.isNotEmpty()}?:return
        if(channels.isFollowed(name)){
            kit.sheet(Glyph.CLOSE,"Ne plus suivre @$name ?","Ses vidéos ne seront plus dans « Mes comptes ».","Ne plus suivre"){
                channels.unfollow(name); followState(); true
            }
        } else if(!channels.follow(name)) toast("Limite de ${Channels.LIMIT} comptes atteinte")
        else {
            followState()
            followCircle.animate().scaleX(1.15f).scaleY(1.15f).setDuration(110).withEndAction {
                followCircle.animate().scaleX(1f).scaleY(1f).setDuration(180).start() }.start()
            toast("@$name ajouté à Mes comptes")
            search.complete(name)
        }
    }

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        channels.migrate(prefs)
        personal=accounts.isNotEmpty() && prefs.getBoolean("personal",false)
        sources=PublicFeed.sources(if(personal) accounts else emptyList())
        savedInstanceState?.getStringArrayList("clips")?.let { clips.addAll(it) }
        savedInstanceState?.getStringArrayList("sources")?.let { sources=it }
        channel=savedInstanceState?.getString("channel")
        index=savedInstanceState?.getInt("index") ?: 0
        if(savedInstanceState==null && intent.action==Intent.ACTION_SEND) add(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
        window.setDecorFitsSystemWindows(false)
        // Vidéo plein écran, commandes posées dessus comme les Shorts de DigTube.
        val root=FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        viewport=FrameLayout(this).apply{setBackgroundColor(Color.BLACK)}
        texture=TextureView(this)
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
        headerButton(overlayButton(Glyph.SEARCH,"Chercher une chaîne"){search.show()})
        headerButton(overlayButton(Glyph.LINK,"Ouvrir un lien TikTok"){prompt()})
        headerButton(overlayButton(Glyph.LIST,"Statistiques"){stats()})
        menu=overlayButton(Glyph.MORE,"Menu"){options()}
        updateDot=View(this).apply {
            background=GradientDrawable().apply{shape=GradientDrawable.OVAL;setColor(kit.accentEnd);setStroke(dp(2),white)}
            visibility=View.GONE
        }
        menu.addView(updateDot,FrameLayout.LayoutParams(dp(12),dp(12),Gravity.TOP or Gravity.END).apply{setMargins(0,dp(4),dp(4),0)})
        headerButton(menu)
        chrome.addView(header,FrameLayout.LayoutParams(-1,-2,Gravity.TOP))
        buttons=kit.column().apply { gravity=Gravity.CENTER_HORIZONTAL }
        steps=listOf(
            buttons.railAction(Glyph.SKIP_BACK,"−33 ms","Reculer de 33 ms"){step(-33)}.first.parent as View,
            buttons.railAction(Glyph.SKIP_NEXT,"+33 ms","Avancer de 33 ms"){step(33)}.first.parent as View)
        buttons.railAction(Glyph.PLUS,"Suivre","Suivre"){toggleFollow()}.let { (circle,icon,caption) ->
            followCircle=circle; followIcon=icon; followCaption=caption
        }
        buttons.railAction(Glyph.CAMERA,"PNG","Enregistrer l’image en PNG"){capture()}
        chrome.addView(buttons,FrameLayout.LayoutParams(dp(72),-2,Gravity.END or Gravity.BOTTOM).apply{bottomMargin=dp(20)})
        val info=kit.column().apply { setPadding(dp(16),0,0,dp(20)) }
        number=overlayText(16,true).apply { maxLines=1; ellipsize=android.text.TextUtils.TruncateAt.END }
        info.addView(number)
        status=overlayText(13).apply {
            alpha=.85f
            setPadding(0,dp(4),0,0)
            setOnClickListener { open(index) }
        }
        info.addView(status)
        chrome.addView(info,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply{marginEnd=dp(80)})
        steps.forEach { it.visibility=View.GONE }
        val gestures=GestureDetector(this,object:GestureDetector.SimpleOnGestureListener(){
            override fun onDown(e:MotionEvent):Boolean { switched=false; return true }
            override fun onSingleTapUp(e:MotionEvent):Boolean {viewport.performClick();return true}
            override fun onScroll(e1:MotionEvent?,e2:MotionEvent,distanceX:Float,distanceY:Float):Boolean {
                if(e1!=null && !switched && abs(e2.y-e1.y)>dp(70)){
                    switched=true
                    when {
                        e2.y<e1.y && index<clips.lastIndex -> open(index+1)
                        e2.y<e1.y && (loading || sources.isNotEmpty()) -> {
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
        super.onSaveInstanceState(outState)
    }
    override fun onStart(){super.onStart();active=true;open(index)}
    override fun onResume(){super.onResume();updates.resume()}
    override fun onDestroy(){updates.close();super.onDestroy()}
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
            Triple(Glyph.SPARK,"Découvrir · vidéos publiques"){reset(false)},
            Triple(Glyph.HEART,"Mes comptes · ${accounts.size}"){if(accounts.isEmpty())editAccounts() else reset(true)},
            Triple(Glyph.SEARCH,"Chercher une chaîne"){search.show()},
            Triple(Glyph.EDIT,"Modifier mes comptes"){editAccounts()},
            Triple(Glyph.REFRESH,"Actualiser le fil"){refresh()}
        ))
    }

    private fun editAccounts(){
        val input=kit.input("@nom, @autre ou lien de profil",accounts.joinToString("\n"){"@$it"},7)
        kit.sheet(Glyph.EDIT,"Mes comptes",
            "Jusqu’à 50 profils publics, séparés par des virgules ou des retours à la ligne. Liste enregistrée sur ce téléphone.",
            "Enregistrer",extra=input){
            val names=try { PublicFeed.accounts(input.text.toString()) }
                catch(_:IllegalArgumentException){ input.error="Vérifie les pseudos et la limite de 50 comptes";return@sheet false }
            channels.replace(names)
            names.filter { name -> channels.all().first { it.name==name }.title==null }.take(10).forEach(search::complete)
            reset(names.isNotEmpty())
            true
        }
    }

    private fun refresh()=channel?.let(::showChannel) ?: reset(personal)

    /** Fil d’un seul compte, ouvert depuis la recherche. Découvrir ou Mes comptes le referment. */
    private fun showChannel(name:String){
        channel=name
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
        personal=mine
        channel=null
        prefs.edit().putBoolean("personal",mine).apply()
        selector.text=feedLabel()
        feedId++
        loading=false
        failures=0
        discardWarm()
        clips.clear()
        sources=PublicFeed.sources(if(mine) accounts else emptyList())
        open(0)
    }

    private fun label(){
        number.text=if(clips.isEmpty()) "" else
            clips[index].substringAfter("/@","TikTok").substringBefore("/").let { "@$it  ·  ${index+1}/${clips.size}" }
        followState()
    }

    private fun more(){
        if(loading || !active || sources.isEmpty())return
        loading=true
        val id=feedId
        val batch=sources.take(3)
        val results=mutableMapOf<String,List<String>>()
        for(name in batch) discovery.execute {
            val links=try { PublicFeed.fetch(name) } catch(_:Exception){emptyList()}
            runOnUiThread {
                if(id!=feedId || !active)return@runOnUiThread
                results[name]=links
                if(results.size!=batch.size)return@runOnUiThread
                loading=false
                sources=sources.drop(batch.size)
                val old=clips.size
                val pages=batch.map { results.getValue(it) }
                if(!personal && "" in results){
                    val authors=results.getValue("").map { it.substringAfter("/@").substringBefore("/") }
                    sources=(authors.filterNot { it in batch }+sources).distinct()
                }
                val seen=clips.mapNotNull { Links.id(it) }.toMutableSet()
                for(row in 0 until pages.maxOf{it.size}){
                    for(list in pages){
                        val url=list.getOrNull(row)?:continue
                        if(seen.add(url.substringAfterLast('/')))clips.add(url)
                    }
                }
                val missing=batch.filter { results.getValue(it).isEmpty() }
                if(personal && missing.isNotEmpty()) toast("Aucune vidéo accessible · "+missing.joinToString { "@$it" })
                if(old==clips.size){
                    if(sources.isNotEmpty() && ++failures<3){more();return@runOnUiThread}
                    advance=false
                    failures=0
                    if(clips.isEmpty())status.text="Aucune vidéo accessible · Toucher pour réessayer"
                    else toast("Aucune nouvelle vidéo accessible")
                }else{
                    failures=0
                    label()
                    if(old==0 || advance)open(old) else if(ready)preload()
                }
            }
        }
    }

    private fun preload(){
        val next=clips.getOrNull(index+1)?:return
        val token=generation
        resolver.execute {
            if(token!=generation || warm?.first==next)return@execute
            warm?.second?.release()
            warm=null
            val clip=runCatching { ClipSession(applicationContext) }.getOrNull()?:return@execute
            if(runCatching{clip.resolve(next)}.getOrNull()=="ok" && token==generation) warm=next to clip
            else clip.release()
        }
    }

    private fun stopClip(){
        generation++
        if(started>0) record("leave")
        started=0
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
        label()
        if(clips.isEmpty()){
            buttons.visibility=View.INVISIBLE
            texture.alpha=0f
            status.text="Chargement des vidéos publiques…"
            if(sources.isEmpty())sources=channel?.let(::listOf) ?: PublicFeed.sources(if(personal)accounts else emptyList())
            more()
            return
        }
        if(clips.size-i<=5)more()
        val url=clips[i]
        val token=generation
        started=SystemClock.elapsedRealtime()
        currentId=Links.id(url).orEmpty()
        firstMs=-1;resolveMs=-1;width=0;height=0
        texture.alpha=0f
        status.text="Résolution du lien TikTok…"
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
                    "ok"
                } else {
                    cached?.second?.release()
                    val resolved=Links.resolveVideo(url)?.second
                    if(resolved==null) "invalid_link" else {
                        clip=ClipSession(applicationContext)
                        if(token==generation) clip.resolve(resolved) else "cancelled"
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
                    status.text="Lecture native · lien résolu en $resolveMs ms"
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
        p.addListener(object:Player.Listener {
            override fun onVideoSizeChanged(size:VideoSize) {
                if(player!==p)return
                width=size.width;height=size.height;fit()
            }
            override fun onRenderedFirstFrame(){
                if(player!==p || ready)return
                firstMs=elapsed()
                ready=true
                texture.alpha=1f
                buttons.visibility=View.VISIBLE
                status.text="${width} × $height   ·   Première image $firstMs ms"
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
        buttons.visibility=View.INVISIBLE
        status.text="Échec · $reason\nToucher pour réessayer ou balayer"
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

    private fun step(delta:Int){
        val p=player?:return
        if(!ready || !p.isCurrentMediaItemSeekable){toast("Déplacement indisponible");return}
        p.pause()
        val target=(p.currentPosition+delta).coerceIn(0L,max(0L,p.duration-1))
        p.seekTo(target)
        status.text="Position demandée · $target ms"
        record("seek_$delta")
    }

    private fun capture(){
        if(!ready || !texture.isAvailable || width<=0 || height<=0)return
        player?.pause()
        val scale=min(1.0,sqrt(4_000_000.0/(width.toDouble()*height)))
        val image=texture.getBitmap((width*scale).roundToInt(),(height*scale).roundToInt())?:return
        val name="TikClip_Direct_${System.currentTimeMillis()}.png"
        record("png")
        output.execute {
            val result=storePng(image,name)
            runOnUiThread {toast(if(result)"PNG dans Pictures/TikClip" else "Échec PNG")}
        }
    }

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
        kit.options("TikClip · ${updates.version}",listOf(
            Triple(if(muted)Glyph.SOUND else Glyph.MUTED,if(muted)"Activer le son" else "Couper le son"){muted=!muted;player?.volume=if(muted)0f else 1f},
            Triple(Glyph.REFRESH,"Actualiser le fil"){refresh()},
            Triple(Glyph.EXTERNAL,"Fil TikTok · WebView"){startActivity(Intent(this,FeedActivity::class.java))},
            Triple(Glyph.DOWNLOAD,"Mises à jour"){updates.check(true)},
            Triple(Glyph.EDIT,"Modifier mes comptes"){editAccounts()}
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
    private fun stats(){
        record("inspect")
        kit.sheet(Glyph.LIST,"Flux direct · ExoPlayer",
            "Résolution du lien · $resolveMs ms\nPremière image · $firstMs ms\nOctets réseau · ${session?.received?.get()?:0}\nOctets relus en mémoire · ${session?.fromMemory?.get()?:0}\nImages rendues · ${player?.videoDecoderCounters?.renderedOutputBufferCount?:0}\n\n−1 indique une mesure absente.",
            "Exporter CSV","Fermer"){
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{
                type="text/csv"
                addCategory(Intent.CATEGORY_OPENABLE)
                putExtra(Intent.EXTRA_TITLE,"TikClip-Direct-${System.currentTimeMillis()}.csv")
            },12)
            true
        }
    }
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode!=12 || resultCode!=RESULT_OK)return
        val uri=data?.data?:return
        output.execute {
            val ok=runCatching{checkNotNull(contentResolver.openOutputStream(uri,"wt")).use{out->log.inputStream().use{it.copyTo(out)}}}.isSuccess
            runOnUiThread{toast(if(ok)"CSV exporté" else "Export impossible")}
        }
    }
}
