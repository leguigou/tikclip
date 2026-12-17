package fr.tikclip.feed

// Player events are polled from the host document. No Android bridge is exposed.
fun playerPage(id: String) = """
<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
<style>*{margin:0;border:0}body{background:#08090d}iframe{position:fixed;inset:0;width:100%;height:100%}</style>
<iframe id="clip" allow="autoplay; encrypted-media" title="TikTok"></iframe>
<script>
const clip=document.getElementById('clip'), originTT='https://www.tiktok.com';
window.clipId="$id"; window.state=-2;
window.sendPlayer=function(type){
  clip.contentWindow.postMessage({'x-tiktok-player':true,type:type},originTT);
};
window.addEventListener('message',function(e){
  if(e.origin!==originTT || e.source!==clip.contentWindow || !e.data) return;
  const m=e.data;
  if(m.type==='onPlayerReady'){state=-1;sendPlayer('mute');sendPlayer('play')}
  if(m.type==='onStateChange')state=Number(m.value);
  if(m.type==='onError'||m.type==='onPlayerError')state=-3;
});
clip.src=originTT+'/player/v1/$id?autoplay=1&muted=1&loop=1&rel=0&controls=1';
</script>
""".trimIndent()

// Ne transmet à Android que l’état et le numéro local de la vidéo visible.
const val FOR_YOU = "https://www.tiktok.com/foryou"
fun feedScript(action: String): String {
    require(action in setOf("poll","play","pause"))
    return """
    (function(){
      if (location.origin !== "https://www.tiktok.com") return -2;
      if (!["/","/foryou","/foryou/"].includes(location.pathname) &&
          !/^\/@[^/]+\/video\/\d+/.test(location.pathname)) return -2;
      const v = Array.from(document.querySelectorAll("video")).find(function(el){
        const r = el.getBoundingClientRect();
        return r.width > innerWidth * .4 && r.top < innerHeight*.5 && r.bottom > innerHeight*.5;
      });
      if (!v || !v.currentSrc) return -2;
      const old = window.__tikclipPlayback;
      if (!old || old.el !== v || old.src !== v.currentSrc) {
        window.__tikclipPlayback = {el:v, src:v.currentSrc, n:old ? old.n+1 : 1};
      }
      if ("$action" === "pause") v.pause();
      if ("$action" === "play") v.play().catch(function(){});
      return window.__tikclipPlayback.n*10 + (v.paused ? 2 : v.readyState >= 2 ? 1 : 3);
    })()
    """.trimIndent()
}
