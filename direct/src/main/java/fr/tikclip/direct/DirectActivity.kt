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
    private val clips = mutableListOf(
        "https://www.tiktok.com/@zachking/video/6768504823336815877",
        "https://www.tiktok.com/@duolingo/video/7410485824925502751",
        "https://www.tiktok.com/@scout2015/video/6718335390845095173"
    )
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
        savedInstanceState?.getStringArrayList("clips")?.let { clips.clear(); clips.addAll(it) }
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
            number=item("Direct",1.5f).apply{setTextColor(mint)}
            item("+ Lien"){prompt()}
            item("Stats"){stats()}
            item("•••",.7f){options()}
        }
        viewport=FrameLayout(this).apply{setBackgroundColor(Color.BLACK)}
        texture=TextureView(this)
        viewport.addView(texture,FrameLayout.LayoutParams(-1,-1,Gravity.CENTER))
        viewport.addOnLayoutChangeListener { _,l,t,r,b,ol,ot,or,ob ->
            if(r-l!=or-ol || b-t!=ob-ot) fit()
        }
        root.addView(viewport,LinearLayout.LayoutParams(-1,0,1f))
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
                    open((index+clips.size+(if(e2.y<e1.y)1 else -1))%clips.size)
                }
                return true
            }
            var switched=false
        })
        viewport.setOnClickListener { if(ready)toggle() else open(index) }
        viewport.setOnTouchListener { _,e -> gestures.onTouchEvent(e) }
        setContentView(root)
    }

    override fun onSaveInstanceState(outState:Bundle) {
        outState.putStringArrayList("clips",ArrayList(clips))
        outState.putInt("index",index)
        super.onSaveInstanceState(outState)
    }
    override fun onStart(){super.onStart();open(index)}
    override fun onPause(){player?.pause();super.onPause()}
    override fun onStop(){stopClip();super.onStop()}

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
        val url=clips[i]
        val token=generation
        started=SystemClock.elapsedRealtime()
        currentId=Links.id(url).orEmpty()
        firstMs=-1;resolveMs=-1;width=0;height=0
        texture.alpha=0f
        number.text="Direct  ${i+1}/${clips.size}"
        status.text="Résolution du lien TikTok…"
        buttons.visibility=View.INVISIBLE
        record("open")
        resolver.execute {
            if(token!=generation)return@execute
            var clip:ClipSession?=null
            val result=try {
                val resolved=Links.resolveVideo(url)?.second
                if(resolved==null) "invalid_link" else {
                    clip=ClipSession(applicationContext)
                    if(token==generation) clip.resolve(resolved) else "cancelled"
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
        if(clips.size>50)clips.removeAt(clips.lastIndex)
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
        val choices=arrayOf(if(muted)"Activer le son" else "Couper le son","Recharger","Fil TikTok · WebView")
        AlertDialog.Builder(this).setTitle("TikClip Direct · 0.4.0-test").setItems(choices){_,i->
            when(i){
                0->{muted=!muted;player?.volume=if(muted)0f else 1f}
                1->open(index)
                2->startActivity(Intent(this,FeedActivity::class.java))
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
