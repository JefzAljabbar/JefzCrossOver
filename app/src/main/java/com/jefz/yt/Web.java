package com.jefz.yt;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.*;

import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Jalur data lewat WebView:
 *  - mesin data: WebView tersembunyi di origin youtube.com; semua panggilan InnerTube (search, browse, next, saran) di-fetch
 *    dari DALAM halaman itu, jadi memakai cookie/login WebView dan jaringan Chromium.
 *  - pemutar: satu WebView m.youtube.com; video diputar oleh elemen &lt;video&gt; YouTube sendiri, kontrolnya native (WebPlayer).
 */
public final class Web {
    private Web() { }

    static final Handler ui = new Handler(Looper.getMainLooper());
    private static Context app;
    private static WebView data;
    private static volatile boolean ready;
    private static final Map<Integer, Object[]> pend = new ConcurrentHashMap<>();
    private static final AtomicInteger seq = new AtomicInteger();

    static final String DESK = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
    private static final String[] AD_HOSTS = {"doubleclick.net", "googleadservices.com", "googlesyndication.com", "adservice.google.com"};
    private static final String[] AD_PATHS = {"/pagead/", "/api/stats/ads", "/ptracking", "/get_midroll_info"};

    /** Versi klien WEB dinamis (beberapa hari lalu) supaya tidak kadaluarsa. */
    static String clientVersion() {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.US);
        return "2." + f.format(new Date(System.currentTimeMillis() - 4L * 86400_000L)) + ".00.00";
    }

    public static void init(Context c) {
        if (app != null) return;
        app = c.getApplicationContext();
        ui.post(Web::mkData);
    }

    // ================= mesin data =================
    private static final String DJS =
            "window.jzF=function(id,u,b){var go=function(h){var hd={'X-Goog-AuthUser':'0','X-Origin':location.origin};" +
            "if(b)hd['Content-Type']='application/json';if(h)hd.Authorization=h;" +
            "fetch(u,{method:b?'POST':'GET',credentials:'include',headers:hd,body:b||undefined})" +
            ".then(function(r){return r.text().then(function(t){JZ.done(id,r.status,t)})})" +
            ".catch(function(e){JZ.done(id,0,String(e))})};" +
            "window.jzG=function(id,u){fetch(u,{credentials:'include'}).then(function(r){return r.text().then(function(t){JZ.done(id,r.status,t)})}).catch(function(e){JZ.done(id,0,String(e))})};" +
            "var m=document.cookie.match(/SAPISID=([^;]+)/);" +
            "if(!m||!window.crypto||!crypto.subtle)return go(null);var t=Math.floor(Date.now()/1000);" +
            "crypto.subtle.digest('SHA-1',new TextEncoder().encode(t+' '+m[1]+' '+location.origin)).then(function(x){" +
            "var s='';new Uint8Array(x).forEach(function(c){s+=('0'+c.toString(16)).slice(-2)});go('SAPISIDHASH '+t+'_'+s)},function(){go(null)})};";

    @SuppressLint("SetJavaScriptEnabled")
    private static void mkData() {
        data = new WebView(app);
        WebSettings s = data.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setBlockNetworkImage(true);
        s.setUserAgentString(DESK);
        CookieManager.getInstance().setAcceptCookie(true);
        data.addJavascriptInterface(new DataBridge(), "JZ");
        data.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String url) {
                v.evaluateJavascript(DJS, null);
                ready = true;
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) { ready = false; ui.postDelayed(() -> data.loadUrl("https://www.youtube.com/robots.txt"), 3000); }
            }
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                ready = false; try { v.destroy(); } catch (Throwable ignored) { }
                ui.post(Web::mkData); return true;
            }
        });
        data.loadUrl("https://www.youtube.com/robots.txt");
    }

    static final class DataBridge {
        @JavascriptInterface public void done(int id, int status, String text) {
            Object[] o = pend.remove(id);
            if (o == null) return;
            String[] r = (String[]) o[1]; r[0] = String.valueOf(status); r[1] = text;
            ((CountDownLatch) o[0]).countDown();
        }
    }

    /** Fetch dari dalam halaman youtube.com. body == null: GET. Dipanggil dari thread latar. */
    static String fetch(String url, String body) throws Exception { return fetch(url, body, false); }

    /** GET polos (tanpa header khusus, tanpa preflight CORS) dari dalam halaman youtube.com, memakai cookie sesi. */
    static String fetchPlain(String url) throws Exception { return fetch(url, null, true); }

    static String fetch(String url, String body, boolean plain) throws Exception {
        long end = System.currentTimeMillis() + 15000;
        while (!ready && System.currentTimeMillis() < end) Thread.sleep(50);
        if (!ready) throw new IOException("WebView belum siap");
        final int id = seq.incrementAndGet();
        CountDownLatch l = new CountDownLatch(1);
        String[] r = new String[2];
        pend.put(id, new Object[]{l, r});
        final String js = plain ? "window.jzG&&jzG(" + id + "," + JSONObject.quote(url) + ")"
                : "window.jzF&&jzF(" + id + "," + JSONObject.quote(url) + "," + (body == null ? "null" : JSONObject.quote(body)) + ")";
        ui.post(() -> data.evaluateJavascript(js, null));
        if (!l.await(25, TimeUnit.SECONDS)) { pend.remove(id); throw new IOException("Timeout"); }
        int st = Integer.parseInt(r[0]);
        if (st < 200 || st >= 300) throw new IOException("HTTP " + st + (st == 0 ? " " + r[1] : ""));
        return r[1];
    }

    private static WebView hv;

    /** Muat halaman youtube.com di WebView tersembunyi (sesi login) dan ambil ytInitialData: persis isi yang ditampilkan YouTube untuk akun. */
    @SuppressLint("SetJavaScriptEnabled")
    static String pageData(String url, long timeoutMs) throws Exception { return pageData(url, timeoutMs, false); }

    static boolean isLoaded(String vid) { return vid != null && vid.equals(curVid); }

    @SuppressLint("SetJavaScriptEnabled")
    static String pageData(String url, long timeoutMs, final boolean mobile) throws Exception {
        final CountDownLatch l = new CountDownLatch(1);
        final String[] res = new String[1];
        ui.post(() -> {
            try { if (hv != null) hv.destroy(); } catch (Throwable ignored) { }
            hv = new WebView(app);
            WebSettings s = hv.getSettings();
            s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setBlockNetworkImage(true);
            s.setUserAgentString(mobile ? s.getUserAgentString().replace("; wv", "").replace(" Version/4.0", "") : DESK);
            CookieManager.getInstance().setAcceptCookie(true);
            final int[] tries = {0};
            final Runnable[] poll = new Runnable[1];
            poll[0] = () -> {
                if (hv == null || l.getCount() == 0) return;
                hv.evaluateJavascript("(function(){return window.ytInitialData?JSON.stringify(window.ytInitialData):''})()", r -> {
                    String t = "";
                    try { Object o = new org.json.JSONTokener(r == null ? "\"\"" : r).nextValue(); t = o instanceof String ? (String) o : ""; } catch (Throwable ignored) { }
                    if (t.length() > 200) { res[0] = t; l.countDown(); }
                    else if (tries[0]++ < 40) ui.postDelayed(poll[0], 400);
                });
            };
            hv.setWebViewClient(new WebViewClient() {
                @Override public void onPageFinished(WebView v, String u) { ui.post(poll[0]); }
            });
            hv.loadUrl(url);
        });
        boolean ok = l.await(timeoutMs, TimeUnit.MILLISECONDS);
        ui.post(() -> { try { if (hv != null) { hv.stopLoading(); hv.destroy(); } } catch (Throwable ignored) { } hv = null; });
        if (!ok || res[0] == null) throw new IOException("Halaman belum termuat");
        return res[0];
    }

    static String post(String endpoint, String body) throws Exception {
        return fetch("/youtubei/v1/" + endpoint + "?prettyPrint=false", body);
    }

    // ================= pemutar =================
    /** Skrip halaman: hanya &lt;video&gt; yang terlihat, memenuhi WebView; status dilaporkan ke native tiap 400 ms. */
    /** Ambil frame video ke kanvas 16x9 tiap 250 ms (hanya bila native memintanya) dan kirim sebagai angka RGB. */
    private static final String FRJS =
            "setInterval(function(){try{if(!(window.JP&&JP.fm&&JP.fm()))return;var v=V();if(!v||v.readyState<2||!v.videoWidth)return;" +
            "var c=jz.fc||(jz.fc=document.createElement('canvas'));c.width=16;c.height=9;" +
            "var x=c.getContext('2d',{willReadFrequently:true});x.drawImage(v,0,0,16,9);" +
            "var d=x.getImageData(0,0,16,9).data,o=new Array(144);" +
            "for(var i=0,j=0;i<d.length;i+=4,j++)o[j]=(d[i]<<16)|(d[i+1]<<8)|d[i+2];" +
            "JP.fr(o.join(','))}catch(e){}},250);";

    private static final String PJS =
            "(function(){if(window.jz)return;if(/[?&]jzh=1/.test(location.search))window.__JZ_HOLD=1;var jz=window.jz={vid:'',wq:0,qt:0,want:!window.__JZ_HOLD,hold:window.__JZ_HOLD?1:0};" +
            "var HP=HTMLMediaElement.prototype,op=HP.pause;jz.rp=function(v){jz.selfT=Date.now();op.call(v)};jz.clr=function(){jz.ext=0;clearTimeout(jz.pt)};" +
            "var jq=location.search.match(/[?&]jzq=(\\d+)/);if(jq){jz.lo=1;jz.wq=+jq[1];jz.t0=Date.now();jz.ln=0;jz.nl=/[?&]jzn=1/.test(location.search)?1:0;var jl=location.search.match(/[?&]jzl=(\\d+)/);jz.lm=jl?+jl[1]:240}" +
            "HP.pause=function(){if(jz.want!==false)return;op.call(this)};" +
            "var AK=['adPlacements','playerAds','adSlots','adBreakHeartbeatParams','adBreakParams'];" +
            "function pr(o){try{if(window.jz&&jz.ab===0)return o;if(o&&typeof o==='object'){for(var i=0;i<AK.length;i++)if(AK[i] in o)delete o[AK[i]];if(o.playerResponse)pr(o.playerResponse);if(o.response&&o.response.playerResponse)pr(o.response.playerResponse)}}catch(e){}return o}" +
            "var _pr;try{Object.defineProperty(window,'ytInitialPlayerResponse',{configurable:true,get:function(){return _pr},set:function(x){_pr=pr(x)}})}catch(e){}" +
            "var oJP=JSON.parse;JSON.parse=function(){var r=oJP.apply(this,arguments);if(r&&typeof r==='object')pr(r);return r};" +
            "var oF=window.fetch;window.fetch=function(){var a=arguments,u=String(a[0]&&a[0].url||a[0]);var q=oF.apply(this,a);if(u.indexOf('/youtubei/v1/player')<0&&u.indexOf('/youtubei/v1/next')<0)return q;return q.then(function(r){return r.clone().text().then(function(t){try{return new Response(JSON.stringify(pr(JSON.parse(t))),{status:r.status,statusText:r.statusText,headers:r.headers})}catch(e){return r}})})};" +
            "var opl=HP.play;HP.play=function(){if(jz.ext){return Promise.reject(new DOMException('blocked','NotAllowedError'))}if(jz.hold){try{this.muted=true}catch(e){}return Promise.reject(new DOMException('blocked','NotAllowedError'))}return opl.apply(this,arguments)};" +
            "try{Object.defineProperty(document,'hidden',{configurable:true,get:function(){return false}});" +
            "Object.defineProperty(document,'visibilityState',{configurable:true,get:function(){return 'visible'}});" +
            "document.addEventListener('visibilitychange',function(e){e.stopImmediatePropagation()},true);document.hasFocus=function(){return true};window.addEventListener('blur',function(e){e.stopImmediatePropagation()},true)}catch(e){}" +
            "var S=document.createElement('style');S.textContent='html,body{background:#000!important;overflow:hidden!important}" +
            "body *{visibility:hidden!important}video.jz-k{visibility:visible!important;position:fixed!important;left:0!important;top:0!important;" +
            "width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;object-fit:contain!important;" +
            "z-index:2147483647!important;background:#000!important;transform:none!important;margin:0!important}';" +
            "(document.head||document.documentElement).appendChild(S);" +
            "var L={highres:4320,hd2880:2880,hd2160:2160,hd1440:1440,hd1080:1080,hd720:720,large:480,medium:360,small:240,tiny:144};" +
            "function P(){return document.getElementById('movie_player')||document.querySelector('.html5-video-player')}" +
            "function V(){return document.querySelector('video.video-stream')||document.querySelector('video')}" +
            "function qs(){var p=P(),a=[];try{a=p.getAvailableQualityLevels()}catch(e){}var o=[];for(var i=0;i<a.length;i++)if(L[a[i]])o.push(L[a[i]]);return o}" +
            "function setQ(h){var p=P();if(!p)return;try{if(!h){p.setPlaybackQualityRange('auto','auto');p.setPlaybackQuality('auto');return}" +
            "var a=p.getAvailableQualityLevels(),best=null;for(var i=0;i<a.length;i++){var x=L[a[i]];if(x&&x<=h&&(!best||x>L[best]))best=a[i]}" +
            "if(!best||p.getPlaybackQuality()===best)return;p.setPlaybackQualityRange(best,best);p.setPlaybackQuality(best)}catch(e){}}" +
            "function setQA(){var p=P();if(!p)return;try{var a=p.getAvailableQualityLevels(),mn=null,mx=null;for(var i=0;i<a.length;i++){var x=L[a[i]];if(!x)continue;if(!mx||x>L[mx])mx=a[i];if(x>=480&&(!mn||x<L[mn]))mn=a[i]}if(mn&&mx)p.setPlaybackQualityRange(mn,mx)}catch(e){}}" +
            "function lowQ(a){var b=null,i,x;for(i=0;i<a.length;i++){x=L[a[i]];if(x&&x>=(jz.lm||240)&&(!b||x<L[b]))b=a[i]}if(!b)for(i=0;i<a.length;i++){x=L[a[i]];if(x&&(!b||x>L[b]))b=a[i]}return b}" +
            "jz.qa=function(){jz.wq=-1;jz.qt=0;jz.qn=0;setQA()};" +
            // Jeda dari halaman sudah diblokir; jadi video yang terjeda saat want=true berarti diambil sistem (fokus audio / headset lepas): terima.
            "document.addEventListener('pause',function(e){var v=e.target;if(!v||v.tagName!=='VIDEO'||jz.want===false||jz.hold||v.ended||v.seeking||v.readyState<2||Date.now()-(jz.selfT||0)<1500)return;" +
            "clearTimeout(jz.pt);jz.pt=setTimeout(function(){if(V()!==v||!v.paused||jz.want===false||jz.hold||jz.swp||v.ended||v.readyState<2)return;if(Date.now()-(jz.nav||0)<2000&&window.JP&&JP.ok()){jz.play();return}jz.want=false;jz.ext=1},1400)},true);" +
            "document.addEventListener('playing',function(){clearTimeout(jz.pt);if(jz.ext){jz.ext=0;jz.want=true}},true);" +
            // Halaman siaga harus bisu sejak awal, supaya tidak merebut fokus audio dari video yang sedang diputar.
            "['play','loadstart','volumechange'].forEach(function(n){document.addEventListener(n,function(e){var v=e.target;if(!jz.hold||!v||v.tagName!=='VIDEO')return;if(!v.muted)v.muted=true;if(n==='play')jz.rp(v)},true)});" +
            "jz.play=function(){jz.clr();jz.want=true;var v=V();if(v){var r=v.play();if(r&&r.catch)r.catch(function(){})}};" +
            "jz.pause=function(){jz.clr();jz.want=false;var v=V();if(v)jz.rp(v)};" +
            "jz.standby=function(){jz.clr();jz.hold=1;jz.want=false;var v=V();if(v){v.muted=true;jz.rp(v);try{v.currentTime=0}catch(e){}}};" +
            "jz.rel=function(){jz.clr();jz.hold=0;jz.want=true;jz.t0=Date.now();var v=V();if(v){v.loop=false;v.muted=false}jz.play()};" +
            "jz.sw=function(id,t,h){var p=P();if(!p||!p.loadVideoById)return false;jz.clr();jz.vid=id;jz.hold=0;jz.want=true;jz.lo=1;jz.nl=1;jz.wq=h;jz.t0=Date.now();jz.ln=0;jz.lm=240;jz.qt=0;jz.qn=0;jz.swp=1;jz.swt=Date.now();jz.swS=t||0;" +
            "try{history.replaceState(history.state,'','/watch?v='+id)}catch(e){}" +
            "var v0=V();if(v0){var f0=function(){jz.swp=0;v0.removeEventListener('emptied',f0)};v0.addEventListener('emptied',f0)}" +
            "try{p.loadVideoById({videoId:id,startSeconds:t||0})}catch(e){return false}return true};" +
            "jz.go=function(){jz.clr();jz.hold=0;jz.want=true;var v=V();if(v){v.loop=true;v.muted=false}jz.play()};" +
            "jz.seek=function(t){var v=V();if(v)v.currentTime=t};" +
            "jz.rate=function(r){var v=V();if(v)v.playbackRate=r;jz.sp=r};" +
            "jz.fit=function(m){jz.fitm=m;var v=V();if(v)v.style.setProperty('object-fit',m,'important')};" +
            "jz.q=function(h){jz.lo=0;jz.wq=h;jz.qt=0;jz.qn=0;setQ(h)};" +
            "var ended=false;" +
            "setInterval(function(){var v=V();if(!v)return;" +
            "if(jz.hold){v.muted=true;v.loop=true;if(!v.paused)jz.rp(v)}" +
            "var m=(location.href.match(/[?&]v=([\\w-]{11})/)||[])[1];" +
            "if(jz.vid&&m&&m!==jz.vid){if(!v.paused)jz.rp(v);return}" +
            "if(jz.swp){var vd=null;try{vd=P().getVideoData()}catch(e){}if((vd&&vd.video_id===jz.vid)||(Date.now()-jz.swt>2500&&v.readyState>=3&&v.currentTime<jz.swS+4))jz.swp=0;else return}" +
            "if(!v.classList.contains('jz-k'))v.classList.add('jz-k');" +
            "if(jz.fitm&&v.style.getPropertyValue('object-fit')!==jz.fitm)v.style.setProperty('object-fit',jz.fitm,'important');" +
            "var pr=['transform','contain','filter','perspective','backdrop-filter','clip-path'];" +
            "for(var e=v.parentElement;e;e=e.parentElement){if(!e.__jz){e.__jz=1;for(var i=0;i<pr.length;i++)e.style.setProperty(pr[i],'none','important');e.style.setProperty('will-change','auto','important')}}" +
            "var p=P(),ad=!!(p&&jz.ab!==0&&p.classList.contains('ad-showing'));" +
            "if(ad){v.muted=true;try{if(isFinite(v.duration)&&v.duration>0&&v.currentTime<v.duration-0.5)v.currentTime=v.duration}catch(e){}" +
            "var b=document.querySelector('.ytp-skip-ad-button,.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-ad-skip-button-container button');if(b)b.click()}" +
            "else{if(v.muted&&!jz.hold){try{if(p&&p.unMute)p.unMute()}catch(e){}v.muted=false}" +
            "if(v.volume<1){v.volume=1;try{if(p&&p.setVolume)p.setVolume(100)}catch(e){}}}" +
            "if(ad){jz.mu=1;jz.adT=Date.now()}else jz.lc=v.currentTime;" +
            "if(jz.sp&&!ad&&v.playbackRate!==jz.sp)v.playbackRate=jz.sp;" +
            "if(jz.lo&&!ad){var p2=P(),a2=[];try{a2=p2.getAvailableQualityLevels()}catch(e){}" +
            "var lq=a2.length?lowQ(a2):null,bb=v.buffered.length?v.buffered.end(v.buffered.length-1)-v.currentTime:0,go=false;" +
            "if(jz.lo===1){if(!lq){if(Date.now()-jz.t0>12000)go=true}" +
            "else if(jz.wq&&L[lq]>=jz.wq)jz.lo=0;" +
            "else{if(!jz.nl&&p2.getPlaybackQuality()!==lq&&jz.ln<3&&Date.now()-(jz.ls||0)>1500){jz.ls=Date.now();jz.ln++;try{p2.setPlaybackQualityRange(lq,lq);p2.setPlaybackQuality(lq)}catch(e){}}" +
            "if(v.readyState>=3&&!v.paused&&v.currentTime>0.5&&(bb>=5||Date.now()-jz.t0>9000))go=true}}" +
            "if(go){jz.lo=0;setQ(jz.wq);jz.qt=Date.now();jz.qn=5}}" +
            "if(jz.wq&&!jz.lo&&!ad&&jz.qn<6&&(!v.paused||jz.hold)&&v.readyState>=2&&Date.now()-jz.qt>3000){jz.qt=Date.now();jz.qn++;if(jz.wq===-1)setQA();else setQ(jz.wq)}" +
            "var bf=v.buffered.length?v.buffered.end(v.buffered.length-1):0;" +
            "var e2=v.ended&&!ad&&Date.now()-(jz.adT||0)>2500;" +
            "window.JP&&JP.st(JSON.stringify({p:!v.paused,c:ad?(jz.lc||0):v.currentTime,d:(ad||!isFinite(v.duration))?0:v.duration,b:bf,e:e2,r:v.playbackRate," +
            "t:document.title,i:(location.href.match(/[?&]v=([\\w-]{11})/)||[])[1]||'',rs:v.readyState,w:v.videoWidth,h:v.videoHeight,s:(v.readyState<3&&!v.paused)||ad,x:jz.ext?1:0,q:qs()}))}," + "400);" + FRJS + "})();";

    private static HostView pl;
    private static String eqJs;

    static String script() {
        if (eqJs == null) {
            try (java.io.InputStream in = app.getAssets().open("eq.js")) {
                java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                byte[] b = new byte[8192]; int n;
                while ((n = in.read(b)) > 0) o.write(b, 0, n);
                eqJs = o.toString("UTF-8");
            } catch (Exception e) { eqJs = ""; }
        }
        return PJS + "\n" + eqJs;
    }

    /** Semua WebView yang memutar (utama, siaga, Shorts), supaya setelan J'EQ sampai ke semuanya. */
    static final java.util.Set<WebView> views = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    static void evalAll(final String code) {
        ui.post(() -> {
            for (WebView v : new java.util.ArrayList<>(views)) try { v.evaluateJavascript(code, null); } catch (Throwable ignored) { }
        });
    }

    static void evalEach(final String code, final android.webkit.ValueCallback<String> cb) {
        ui.post(() -> {
            for (WebView v : new java.util.ArrayList<>(views)) try { v.evaluateJavascript(code, cb); } catch (Throwable ignored) { }
        });
    }

    static void eval(final String code) {
        ui.post(() -> { if (pl != null) pl.evaluateJavascript(code, null); });
    }
    private static String curVid = "";
    static boolean docStart;
    /** WebView pemutar sedang di halaman watch yang sudah hidup: video berikutnya cukup diganti di halaman itu (jauh lebih cepat dari memuat ulang). */
    private static boolean pageWatch;

    /** WebView yang tidak ikut "disembunyikan" saat app ke latar, supaya YouTube tidak berhenti. */
    public static final class HostView extends WebView {
        HostView(Context c) { super(c); }
        @Override public boolean dispatchTouchEvent(MotionEvent e) { return false; }   // jangan telan sentuhan: gestur/klik induk (pemutar, mini) yang menangani
        @Override protected void onWindowVisibilityChanged(int v) { if (v != View.GONE) super.onWindowVisibilityChanged(View.VISIBLE); }
    }

    /** Jembatan status dari halaman. Pemutar aktif (adopted) meneruskan ke WebPlayer; WebView siaga hanya mencatat sudah siap. */
    /** Penerima frame video kecil (16x9) untuk latar ambient live di halaman pemutar. */
    interface FrameCb { void on(int[] px); }
    static volatile FrameCb frameCb;

    /** true selama ada layar aplikasi yang tampil. */
    static volatile boolean front;
    /** Boleh menyambung otomatis? Tidak saat telepon; di latar hanya bila diizinkan dan tidak ada audio lain. */
    static boolean mayResume(boolean background) {
        android.media.AudioManager am = (android.media.AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        if (am == null || am.getMode() != android.media.AudioManager.MODE_NORMAL) return false;
        return front || (background && !am.isMusicActive());
    }

    static final class StBridge {
        final String id; volatile boolean adopted, ready;
        StBridge(String id, boolean adopted) { this.id = id; this.adopted = adopted; }
        /** Halaman bertanya: perlu kirim frame? (hanya untuk pemutar aktif saat halaman pemutar tampil) */
        @JavascriptInterface public boolean fm() { return adopted && frameCb != null && Ambient.live; }
        @JavascriptInterface public boolean ok() { return mayResume(false); }
        @JavascriptInterface public void fr(String s) {
            final FrameCb cb = frameCb;
            if (!adopted || cb == null) return;
            try {
                String[] t = s.split(",");
                final int[] px = new int[t.length];
                for (int i = 0; i < t.length; i++) px[i] = Integer.parseInt(t[i]);
                ui.post(() -> { FrameCb c2 = frameCb; if (c2 != null) c2.on(px); });
            } catch (Throwable ignored) { }
        }
        @JavascriptInterface public void st(String json) {
            if (adopted) { final String j = json; ui.post(() -> WebPlayer.get(app).onState(j)); return; }
            try { JSONObject j = new JSONObject(json); if (!ready && j.optInt("rs") >= 3 && j.optDouble("d", 0) > 0) ready = true; } catch (Throwable ignored) { }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    public static HostView player(Context c) {
        if (pl != null) return pl;
        pl = mk(c, null);
        return pl;
    }

    /** Buat WebView pemutar. poolId != null: WebView siaga untuk video itu (senyap, jeda, sudah buffer) yang nanti dipakai lewat adopt(). */
    @SuppressLint("SetJavaScriptEnabled")
    static HostView mk(Context c, final String poolId) {
        Context a = c.getApplicationContext();
        final HostView w = new HostView(a);
        w.setBackgroundColor(Color.BLACK);
        w.setOverScrollMode(View.OVER_SCROLL_NEVER);
        w.setOnTouchListener((v, e) -> true);   // sentuhan ditangani lapisan kontrol native, bukan halaman
        w.setFocusable(false); w.setFocusableInTouchMode(false);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setUserAgentString(s.getUserAgentString().replace("; wv", "").replace(" Version/4.0", ""));
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
        final StBridge br = new StBridge(poolId == null ? "" : poolId, poolId == null);
        w.setTag(br);
        views.add(w);
        w.addJavascriptInterface(br, "JP");
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addDocumentStartJavaScript(w, script(), new HashSet<>(Arrays.asList("https://m.youtube.com", "https://www.youtube.com")));
                docStart = true;
            }
        } catch (Throwable ignored) { }
        w.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String h = r.getUrl().getHost();
                return h == null || !(h.endsWith("youtube.com") || h.endsWith("google.com"));
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return Eq.adblock && isAd(r.getUrl()) ? new WebResourceResponse("text/plain", "utf-8", 204, "No Content", new HashMap<>(), new ByteArrayInputStream(new byte[0])) : null;
            }
            @Override public void onPageStarted(WebView v, String url, Bitmap f) { if (!docStart) v.evaluateJavascript(script(), null); }
            @Override public void onPageFinished(WebView v, String url) {
                v.evaluateJavascript(script(), null);
                v.evaluateJavascript(Eq.syncJs(app), null);
                v.evaluateJavascript("window.jz&&(jz.vid=" + JSONObject.quote(br.adopted ? curVid : br.id) + ")", null);
                if (v == pl) pageWatch = url != null && url.contains("/watch");
                CookieManager.getInstance().flush();
            }
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                if (v == pl) { pageWatch = false; pl = null; curVid = ""; if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v); v.destroy(); WebPlayer.get(app).onCrash(); } else VideoPool.dropView(v);
                return true;
            }
        });
        w.setWebChromeClient(new WebChromeClient() {
            @Override public Bitmap getDefaultVideoPoster() { return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888); }
        });
        return w;
    }

    /** Jadikan WebView siaga (video sudah dimuat & buffer) sebagai pemutar aktif; pemutar lama dibuang. */
    static void adopt(HostView w, String vid) {
        HostView o = pl;
        pl = w; curVid = vid;
        Object t = w.getTag();
        if (t instanceof StBridge) { ((StBridge) t).adopted = true; pageWatch = ((StBridge) t).ready; }
        if (o != null && o != w) {
            try {
                if (o.getParent() instanceof ViewGroup) ((ViewGroup) o.getParent()).removeView(o);
                o.stopLoading(); o.destroy();
            } catch (Throwable ignored) { }
        }
    }

    static boolean isAd(Uri u) {
        String h = u.getHost();
        if (h == null) return false;
        for (String a : AD_HOSTS) if (h.equals(a) || h.endsWith("." + a)) return true;
        String p = u.getPath();
        if (p == null || !h.endsWith("youtube.com")) return false;
        for (String x : AD_PATHS) if (p.contains(x)) return true;
        return false;
    }

    /** Muat video (di thread utama). */
    static void loadVideo(Context c, final String vid, long startMs, int quality) {
        player(c);
        curVid = vid;
        String t = startMs > 1500 ? "&t=" + (startMs / 1000) + "s" : "";
        final String url = "https://m.youtube.com/watch?v=" + vid + t + "&jzn=1&jzq=" + Math.max(0, quality);
        if (pageWatch) {   // halaman sudah hidup: ganti video lewat pemutar YouTube di halaman yang sama
            pl.evaluateJavascript("window.jz?jz.sw(" + JSONObject.quote(vid) + "," + (startMs > 1500 ? startMs / 1000 : 0) + "," + Math.max(0, quality) + "):false", r -> {
                if (!"true".equals(r) && vid.equals(curVid) && pl != null) { pageWatch = false; pl.loadUrl(url); }   // pemutar halaman tak bisa mengganti video: langsung muat biasa
            });
            ui.postDelayed(() -> {   // cadangan: bila video baru tak kunjung siap, muat ulang halaman seperti biasa
                if (vid.equals(curVid) && pl != null && !WebPlayer.get(app).ready()) { pageWatch = false; pl.loadUrl(url); }
            }, 3500);
        } else pl.loadUrl(url);
    }

    static void js(final String code) {
        ui.post(() -> { if (pl != null) pl.evaluateJavascript("window.jz&&" + code, null); });
    }

    static void stop() {
        ui.post(() -> { pageWatch = false; if (pl != null) { pl.evaluateJavascript("window.jz&&jz.pause()", null); pl.loadUrl("about:blank"); } curVid = ""; });
    }

    /** Setelah WebView dipindah induk, Chromium bisa menjeda video sesaat: bangunkan & putar lagi segera (bukan menunggu 2 detik). */
    static void revive() {
        final String k = "window.jz&&(jz.nav=Date.now())&&jz.want&&!jz.hold&&(function(){var v=document.querySelector('video.video-stream')||document.querySelector('video');if(v&&v.paused)jz.play()})()";
        for (int t : new int[]{0, 50, 150, 350, 700, 1200}) ui.postDelayed(() -> {
            if (pl == null) return;
            try { pl.onResume(); pl.resumeTimers(); } catch (Throwable ignored) { }
            pl.evaluateJavascript(k, null);
        }, t);
    }

    /** Pasang WebView pemutar ke wadah (lepas dari induk lama). */
    public static void attach(ViewGroup box) {
        HostView w = player(box.getContext());
        w.setAlpha(1f); w.setScaleX(1f); w.setScaleY(1f);
        if (w.getParent() == box && w.getLayoutParams() != null && w.getLayoutParams().width == -1) return;
        if (w.getParent() instanceof ViewGroup) ((ViewGroup) w.getParent()).removeView(w);
        box.addView(w, 0, new ViewGroup.LayoutParams(-1, -1));
        revive();
    }

    /** Parkir 1x1 piksel di layar utama supaya tetap "menempel" ke window saat jadi mini player / di latar. */
    public static void park(ViewGroup root) {
        if (pl == null || WebPlayer.get(root.getContext()).idle()) return;
        if (pl.getParent() == root) return;
        if (pl.getParent() instanceof ViewGroup) ((ViewGroup) pl.getParent()).removeView(pl);
        pl.setScaleX(1f); pl.setScaleY(1f);
        root.addView(pl, new ViewGroup.LayoutParams(1, 1));
        pl.setAlpha(0.01f);
        revive();
    }

    /** Mini player: WebView tetap berukuran penuh (viewport sama dgn pemutar) lalu diperkecil secara visual ke kotak mini. */
    public static void attachMini(FrameLayout box, int fullW, int boxW) {
        HostView w = player(box.getContext());
        int fh = fullW * 9 / 16;
        w.setAlpha(1f);
        ViewGroup.LayoutParams lp = w.getLayoutParams();
        if (w.getParent() != box || lp == null || lp.width != fullW || lp.height != fh) {
            if (w.getParent() instanceof ViewGroup) ((ViewGroup) w.getParent()).removeView(w);
            box.addView(w, 0, new FrameLayout.LayoutParams(fullW, fh));
            revive();
        }
        w.setPivotX(0f); w.setPivotY(0f);
        float s = boxW / (float) fullW;
        w.setScaleX(s); w.setScaleY(s);
    }

    /** true bila WebView pemutar tidak dipegang layar yang masih hidup (pemegangnya sedang ditutup). */
    static boolean loose() {
        if (pl == null) return false;
        if (!(pl.getParent() instanceof android.view.View)) return true;
        android.content.Context c = ((android.view.View) pl.getParent()).getContext();
        while (!(c instanceof android.app.Activity) && c instanceof android.content.ContextWrapper)
            c = ((android.content.ContextWrapper) c).getBaseContext();
        return c instanceof android.app.Activity && ((android.app.Activity) c).isFinishing();
    }

    public static void unpark() { if (pl != null) pl.setAlpha(1f); }
}
