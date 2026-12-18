package fr.tikclip.direct

import android.app.Activity
import android.app.AlertDialog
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
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.*

@UnstableApi
class DirectActivity : Activity() {
    private val clips = mutableListOf<String>()
    private val prefs by lazy { getSharedPreferences("public-feed",MODE_PRIVATE) }
    private var accounts = emptyList<String>()
    private var personal = false
    private var sources = emptyList<String>()
    private var loading = false
    private var advance = false
    private var active = false
    private var feedId = 0
    private var failures = 0
    private lateinit var selector:TextView
    private lateinit var menu:TextView
    private val updates by lazy { fr.tikclip.feed.Updates(this){ menu.text=if(it)"MAJ" else "•••" } }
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
    private lateinit var play: TextView
    private lateinit var buttons: LinearLayout
    private var started = 0L
    private var resolveMs = -1L
    private var firstMs = -1L
    private var width = 0
    private var height = 0
    private var currentId = ""
    private var ready = false
    private var muted = true
    private val mint = Color.rgb(77,244,218)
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

    private fun LinearLayout.item(title:String,weight:Float=1f,accent:Boolean=false,action:(()->Unit)?=null) =
        TextView(context).also { t ->
            t.text=title
            t.gravity=Gravity.CENTER
            t.textSize=14f
            t.setTextColor(if(accent) Color.BLACK else Color.WHITE)
            t.setTypeface(null,android.graphics.Typeface.BOLD)
            if(action!=null) {
                t.background=GradientDrawable().apply {
                    cornerRadius=dp(14).toFloat()
                    setColor(if(accent) mint else 0xff22252f.toInt())
                }
                t.setOnClickListener { action() }
            }
            addView(t,LinearLayout.LayoutParams(0,dp(46),weight).apply{setMargins(dp(3),0,dp(3),0)})
        }

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        accounts=PublicFeed.accounts(prefs.getString("accounts","").orEmpty())
        personal=accounts.isNotEmpty() && prefs.getBoolean("personal",false)
        sources=PublicFeed.sources(if(personal) accounts else emptyList())
        savedInstanceState?.getStringArrayList("clips")?.let { clips.addAll(it) }
        savedInstanceState?.getStringArrayList("sources")?.let { sources=it }
        index=savedInstanceState?.getInt("index") ?: 0
        if(savedInstanceState==null && intent.action==Intent.ACTION_SEND) add(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
        window.setDecorFitsSystemWindows(false)
        val root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setBackgroundColor(0xff0c0e14.toInt())
            setOnApplyWindowInsetsListener { v,i ->
                val bars=i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom)
                WindowInsets.CONSUMED
            }
        }
        fun bar()=LinearLayout(this).apply{
            setPadding(dp(6),0,dp(6),0)
            gravity=Gravity.CENTER
            root.addView(this,-1,dp(56))
        }
        bar().apply {
            selector=item(if(personal)"Mes comptes" else "Découvrir",1.45f,true){chooseFeed()}
            item("+ Lien"){prompt()}
            item("Stats"){stats()}
            menu=item("•••",.7f){options()}
        }
        viewport=FrameLayout(this).apply{setBackgroundColor(Color.BLACK)}
        texture=TextureView(this)
        viewport.addView(texture,FrameLayout.LayoutParams(-1,-1,Gravity.CENTER))
        viewport.addOnLayoutChangeListener { _,l,t,r,b,ol,ot,or,ob ->
            if(r-l!=or-ol || b-t!=ob-ot) fit()
        }
        root.addView(viewport,LinearLayout.LayoutParams(-1,0,1f))
        number=TextView(this).apply {
            gravity=Gravity.CENTER
            setTextColor(mint)
            maxLines=1
        }
        root.addView(number,-1,dp(26))
        status=TextView(this).apply {
            gravity=Gravity.CENTER
            setTextColor(0xffced4e2.toInt())
            textSize=13f
            setOnClickListener { open(index) }
        }
        root.addView(status,-1,dp(44))
        buttons=bar().apply {
            item("−33 ms",1.2f){step(-33)}
            play=item("Pause",1.2f,true){toggle()}
            item("+33 ms",1.2f){step(33)}
            item("PNG"){capture()}
        }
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
        updates.check(false)
    }

    override fun onSaveInstanceState(outState:Bundle) {
        outState.putStringArrayList("clips",ArrayList(clips))
        outState.putStringArrayList("sources",ArrayList(sources))
        outState.putInt("index",index)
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
        AlertDialog.Builder(this).setTitle("Fil TikTok").setItems(arrayOf(
            "Découvrir · vidéos publiques","Mes comptes · ${accounts.size}","Modifier mes comptes","Actualiser le fil"
        )){_,n->
            when(n){
                0->reset(false)
                1->if(accounts.isEmpty())editAccounts() else reset(true)
                2->editAccounts()
                3->reset(personal)
            }
        }.show()
    }

    private fun editAccounts(){
        val input=EditText(this).apply {
            hint="@nom, @autre ou lien de profil"
            setText(accounts.joinToString("\n"){"@$it"})
            maxLines=7
        }
        val dialog=AlertDialog.Builder(this).setTitle("Mes comptes")
            .setMessage("Jusqu’à 50 profils publics, séparés par des virgules ou des retours à la ligne. Liste enregistrée sur ce téléphone.")
            .setView(input).setPositiveButton("Enregistrer",null).setNegativeButton("Annuler",null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val names=try { PublicFeed.accounts(input.text.toString()) }
                catch(_:IllegalArgumentException){ input.error="Vérifie les pseudos et la limite de 50 comptes";return@setOnClickListener }
            accounts=names
            prefs.edit().putString("accounts",names.joinToString(",")).apply()
            dialog.dismiss()
            reset(names.isNotEmpty())
        }
    }

    private fun reset(mine:Boolean){
        personal=mine
        prefs.edit().putBoolean("personal",mine).apply()
        selector.text=if(mine)"Mes comptes" else "Découvrir"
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
            if(sources.isEmpty())sources=PublicFeed.sources(if(personal)accounts else emptyList())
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
                        play.text="Revoir"
                    }
                }
            }
            override fun onIsPlayingChanged(isPlaying:Boolean){
                if(player!==p)return
                if(isPlaying)window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            override fun onPlayWhenReadyChanged(playWhenReady:Boolean,reason:Int){
                if(player===p) play.text=if(playWhenReady)"Pause" else "Lire"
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
        val input=EditText(this).apply{hint="https://www.tiktok.com/@…/video/…"}
        AlertDialog.Builder(this).setTitle("Vidéo TikTok publique").setView(input)
            .setPositiveButton("Lire"){_,_->if(add(input.text.toString()))open(0) else toast("Lien TikTok HTTPS requis")}
            .setNegativeButton("Annuler",null).show()
    }
    private fun options(){
        val choices=arrayOf(if(muted)"Activer le son" else "Couper le son","Actualiser le fil","Fil TikTok · WebView","Mises à jour","Modifier mes comptes")
        AlertDialog.Builder(this).setTitle("TikClip · ${updates.version}").setItems(choices){_,i->
            when(i){
                0->{muted=!muted;player?.volume=if(muted)0f else 1f}
                1->reset(personal)
                2->startActivity(Intent(this,FeedActivity::class.java))
                3->updates.check(true)
                4->editAccounts()
            }
        }.show()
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
        AlertDialog.Builder(this).setTitle("Flux direct · ExoPlayer")
            .setMessage("Résolution du lien · $resolveMs ms\nPremière image · $firstMs ms\nOctets réseau · ${session?.received?.get()?:0}\nOctets relus en mémoire · ${session?.fromMemory?.get()?:0}\nImages rendues · ${player?.videoDecoderCounters?.renderedOutputBufferCount?:0}\n\n−1 indique une mesure absente.")
            .setPositiveButton("Exporter CSV"){_,_->startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{
                type="text/csv"
                addCategory(Intent.CATEGORY_OPENABLE)
                putExtra(Intent.EXTRA_TITLE,"TikClip-Direct-${System.currentTimeMillis()}.csv")
            },12)}
            .setNegativeButton("Fermer",null).show()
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
