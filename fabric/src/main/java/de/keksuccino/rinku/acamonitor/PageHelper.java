package de.keksuccino.rinku.acamonitor;

import net.dimaskama.mcef.api.MCEFBrowser;

/**
 * ACAmonitor enlarges the video of a streaming page only during the first 20 seconds, so a page whose ad runs longer ends up
 * black. This script stays in the page: it enlarges the next video once the current one stops, keeps the volume, and answers
 * the CHZZK dialog that waits for "watch in normal quality".
 */
public final class PageHelper {

    private static final String SCRIPT = """
            if(window.__rinkuPage)return;window.__rinkuPage=true;
            var seen=new WeakMap(),loud=new WeakSet(),stalled=0;
            var FULL={position:'fixed',top:'0',left:'0',width:'100vw',height:'100vh','max-width':'none','max-height':'none','object-fit':'contain',background:'#000','z-index':'2147483647',display:'block',visibility:'visible',opacity:'1'};
            function moving(v){var t=v.currentTime,p=seen.get(v);seen.set(v,t);return p!==undefined&&t!==p&&!v.paused&&!v.ended&&v.readyState>=2;}
            function usable(v){return (v.currentSrc||'').indexOf('data:')!==0&&v.videoWidth>=200&&v.videoHeight>=100;}
            function sound(v){if(loud.has(v)||window.__rinkuVolume===undefined)return;loud.add(v);v.volume=window.__rinkuVolume;v.muted=false;}
            function enlarge(v,old){
            var k;
            if(old){delete old.dataset.acamonitor;for(k in FULL)old.style.removeProperty(k);}
            v.dataset.acamonitor='1';
            for(var el=v;el!==document.body&&el.parentElement;el=el.parentElement){
            var p=el.parentElement,c=p.children;
            for(var i=0;i<c.length;i++)if(c[i]!==el&&!/^(SCRIPT|STYLE|LINK)$/.test(c[i].tagName))c[i].style.setProperty('display','none','important');
            if(p.style.display==='none')p.style.removeProperty('display');
            ['transform','filter','perspective'].forEach(function(n){p.style.setProperty(n,'none','important');});
            p.style.setProperty('overflow','visible','important');}
            for(k in FULL)v.style.setProperty(k,FULL[k],'important');}
            function dialog(){
            if(location.hostname!=='chzzk.naver.com')return;
            var b=document.querySelectorAll('button');
            for(var i=0;i<b.length;i++){var t=b[i].textContent.replace(/\\s/g,'');
            if(t==='설치없이일반화질시청'||t==='확인'&&/고화질라이브를감상할수없습니다/.test((b[i].closest('[role=dialog],[role=alertdialog]')||b[i].parentElement.parentElement).textContent.replace(/\\s/g,''))){b[i].click();return;}}}
            setInterval(function(){try{
            dialog();
            var old=document.querySelector('video[data-acamonitor="1"]'),best=null,area=0,all=document.querySelectorAll('video'),oldMoving=false;
            for(var i=0;i<all.length;i++){var v=all[i],m=moving(v),a=v.videoWidth*v.videoHeight;if(v===old)oldMoving=m;else if(m&&usable(v)&&a>area){best=v;area=a;}}
            if(oldMoving){stalled=0;sound(old);var d=document.getElementById('__acamonitorDiag');if(d)d.remove();return;}
            if(best&&(!old||++stalled>=2)){enlarge(best,old);sound(best);stalled=0;}
            }catch(e){}},1000);
            """;

    private PageHelper() {}

    public static void install(MCEFBrowser browser, int volumePercent) {
        run(browser, volume(volumePercent) + SCRIPT);
    }

    public static void rememberVolume(MCEFBrowser browser, int volumePercent) {
        run(browser, volume(volumePercent));
    }

    private static String volume(int percent) {
        return "window.__rinkuVolume=" + Math.max(0, Math.min(100, percent)) / 100.0 + ";";
    }

    static void run(MCEFBrowser browser, String script) {
        browser.getCefBrowser().executeJavaScript("(function(){" + script + "})();", "", 0);
    }
}
