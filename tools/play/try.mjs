// Runs the Google Play edition on an emulator, looks at what Android 15 and 16 change, and takes pictures.
// It never writes to the server: the person's "nothing is sent" state (me.off) is set before the first use.
import { execFileSync } from "node:child_process";
import { appendFileSync, mkdirSync, writeFileSync } from "node:fs";
const [apk, dir] = process.argv.slice(2), P = "tj.namozkhon.app";
mkdirSync(dir, { recursive: true });
const adb = (...a) => execFileSync("adb", a, { maxBuffer: 1 << 28, timeout: a[0] === "install" ? 240000 : 40000 });
const sh = (c) => adb("shell", c).toString().trim();
const wait = (s) => new Promise((r) => setTimeout(r, s * 1000));
const LOG = []; const say = (...a) => { const l = a.map((x) => (typeof x === "string" ? x : JSON.stringify(x))).join(" "); LOG.push(l); console.log(l); appendFileSync(`${dir}/log.txt`, new Date().toISOString().slice(11, 19) + " " + l + "\n"); };
const shot = (n) => writeFileSync(`${dir}/${n}.png`, adb("exec-out", "screencap", "-p"));
const start = () => sh(`am start -W -n ${P}/tj.namoztraker.app.MainActivity`);
let ws, id = 0; const wait4 = new Map();
async function join() {
  try { ws && ws.close(); } catch { }
  for (let i = 0; i < 40; i++) {
    try {
      const pid = sh(`pidof ${P}`); adb("forward", "tcp:9333", `localabstract:webview_devtools_remote_${pid}`);
      const t = (await (await fetch("http://127.0.0.1:9333/json")).json()).find((x) => x.type === "page");
      ws = new WebSocket(t.webSocketDebuggerUrl); await new Promise((ok, no) => { ws.onopen = ok; ws.onerror = no; });
      ws.onmessage = (m) => { const j = JSON.parse(m.data); if (j.id && wait4.has(j.id)) { wait4.get(j.id)(j); wait4.delete(j.id); } else if (j.method === "Runtime.exceptionThrown") say("PAGE ERROR", j.params.exceptionDetails.exception?.description?.slice(0, 400) || j.params.exceptionDetails.text); };
      cdp("Runtime.enable"); return;
    } catch { await wait(1); }
  }
  throw new Error("no page");
}
const cdp = (method, params = {}) => new Promise((ok) => { const n = ++id; wait4.set(n, ok); ws.send(JSON.stringify({ id: n, method, params })); setTimeout(() => ok({}), 15000); });
const js = async (e) => { const r = await cdp("Runtime.evaluate", { expression: e, returnByValue: true, awaitPromise: true, userGesture: true }); return r.result?.exceptionDetails ? "ERR " + r.result.exceptionDetails.exception?.description?.slice(0, 200) : r.result?.result?.value; };
const step = async (n, f) => { say("—", n); try { await Promise.race([f(), wait(240).then(() => { throw new Error("too long"); })]); } catch (e) { say("STEP FAILED", n, String(e).slice(0, 400)); }
  try { appendFileSync(`${dir}/logcat.txt`, `\n=== ${n}\n` + sh("logcat -d -v time")); sh("logcat -c"); } catch { say("the emulator does not answer"); process.exit(0); } };
const go = async (h) => { await js(`location.hash='${h}'`); await wait(2); say("at", h, "->", await js("location.hash+' '+[...document.querySelectorAll('section')].filter(x=>!x.hidden).map(x=>x.id).join()")); };

// The emulator draws without a graphics card and dies on long living backgrounds, so they stand still here.
sh("settings put global animator_duration_scale 0"); sh("settings put global transition_animation_scale 0"); sh("settings put global window_animation_scale 0");
sh("wm size 720x1600"); sh("wm density 280"); await wait(45);
// The emulator itself (not the program) falls over on graphics shaders, so the page draws without them here.
sh("echo '_ --disable-webgl --disable-webgl2 --disable-gpu-rasterization --disable-accelerated-2d-canvas' > /data/local/tmp/webview-command-line"); sh("chmod 644 /data/local/tmp/webview-command-line");
sh("settings put system screen_off_timeout 1800000"); sh("svc power stayon true");
say("android", sh("getprop ro.build.version.sdk"), "webview", sh("dumpsys package com.google.android.webview | grep versionName | head -1"));
adb("install", "-r", "-g", apk); sh("logcat -c");
await step("first start", async () => {
  start(); await wait(4); await join();
  await js(`localStorage.setItem('nt.me',JSON.stringify({name:'',mail:'',ok:2,off:1,first:0,last:0}))`);
  await js("location.reload()"); await wait(12); await join(); say("still", await js("matchMedia('(prefers-reduced-motion: reduce)').matches")); shot("02-today");
  say("edition", await js("[NT.store(),NT.versionCode(),NT.exactReady(),NT.overlayReady(),NT.blockReady()].join()"));
  say("cards", await js("['exAsk','ovAsk','meSheet','updBox'].map(i=>i+' '+!document.getElementById(i).hidden).join()"));
  say("page", await js("[innerWidth,innerHeight,devicePixelRatio,getComputedStyle(document.documentElement).paddingTop,getComputedStyle(document.documentElement).paddingBottom].join()"), "screen", sh("wm size"));
});
await step("keyboard", async () => {
  await go("prefs");
  await js("(()=>{const e=document.getElementById('meName');for(let x=e;x;x=x.parentElement)if(x.tagName==='DETAILS')x.open=true;e.scrollIntoView({block:'center'})})()"); await wait(1);
  const [x, y, r] = (await js("(()=>{const b=document.getElementById('meName').getBoundingClientRect();return[b.x+b.width/2,b.y+b.height/2,devicePixelRatio].join()})()")).split(",").map(Number);
  const top = +(sh("dumpsys window | grep -m1 -o 'statusBars.*frame=\\[0,0\\]\\[[0-9]*,[0-9]*\\]' | grep -o '[0-9]*\\]$' | tr -d ']'") || 0);
  const h0 = await js("innerHeight"); sh(`input tap ${Math.round(x * r)} ${Math.round(y * r + top)}`); await wait(3); shot("10-keyboard");
  say("keyboard: page height", h0, "->", await js("innerHeight"), "| field visible", await js("(()=>{const b=document.getElementById('meName').getBoundingClientRect();return b.top>=0&&b.bottom<=innerHeight})()"), "| focused", await js("document.activeElement.id"), "| status bar", top);
  sh("input keyevent KEYCODE_BACK"); await wait(2); say("keyboard closed: page height", await js("innerHeight"));
});
await step("back", async () => {
  await js("document.activeElement.blur();location.hash='quran'"); await wait(1); await js("location.hash='more'"); await wait(1); await js("location.hash='stats'"); await wait(1);
  sh("input keyevent KEYCODE_BACK"); await wait(1); say("back goes to", await js("location.hash"), "| app in front", /namozkhon/.test(sh("dumpsys activity activities | grep -m1 topResumedActivity")));
});
await step("adhan without permissions", async () => {
  await js("NT.schedule(JSON.stringify([{t:Date.now()+15000,title:'Азон · Пешин',text:'Вақти намози Пешин',iq:Date.now()+600000,k:'dhuhr',n:'Пешин',az:true}]))"); sh("input keyevent KEYCODE_HOME"); await wait(3);
  say("alarm", sh(`dumpsys alarm | grep -A3 '${P}' | grep -m3 -E 'window|exact|type=' `)); await wait(27); shot("11-inexact"); start(); await wait(2);
});
await step("adhan with permissions", async () => {
  sh(`appops set ${P} SYSTEM_ALERT_WINDOW allow`); sh(`appops set ${P} SCHEDULE_EXACT_ALARM allow`); await wait(2);
  await join(); say("now", await js("[NT.exactReady(),NT.overlayReady()].join()")); await js("dispatchEvent(new Event('focus'))"); await wait(1); say("cards", await js("['exAsk','ovAsk'].map(i=>i+' '+!document.getElementById(i).hidden).join()"));
  await js("NT.setOverlay(true);NT.schedule(JSON.stringify([{t:Date.now()+15000,title:'Азон · Пешин',text:'Вақти намози Пешин',iq:Date.now()+600000,k:'dhuhr',n:'Пешин',az:true}]))"); sh("input keyevent KEYCODE_HOME"); await wait(24); shot("12-adhan");
  say("service", sh(`dumpsys activity services ${P} | grep -E 'ServiceRecord|isForeground|types=' | head -8`).replace(/\s+/g, " "));
  sh("cmd statusbar expand-notifications"); await wait(2); shot("13-notifications"); sh("cmd statusbar collapse"); await wait(1);
});
await step("sleep screen", async () => {
  start(); await wait(3); await join(); await js("NT.setBlock(JSON.stringify({slp:true,sf:'00:00',st:'23:59'}))"); await wait(3); shot("14-sleep");
  const [w, h] = sh("wm size").match(/(\d+)x(\d+)/).slice(1).map(Number); writeFileSync(`${dir}/size.txt`, w + " " + h);
  say("overlay windows", sh("dumpsys window windows | grep -c 'APPLICATION_OVERLAY'"));
  const n = () => sh("dumpsys window windows | grep -cE 'ty=APPLICATION_OVERLAY' || true"); say("windows over others", n());
  sh(`input tap 360 1361`); await wait(3); shot("15-after-sleep"); say("after 'turn off for tonight'", n());
  await js("NT.setBlock('{}')"); await wait(1); await js("NT.setBlock(JSON.stringify({slp:true,sf:'00:00',st:'23:58'}))"); await wait(3); say("on again", n()); await js("NT.setBlock('{}')"); await wait(3); say("turned off in the settings", n());
  await join(); await js("NT.previewSleep()"); await wait(3); shot("16-sleep-preview"); sh("input keyevent KEYCODE_BACK"); await wait(1);
});
await step("reciter in the background", async () => {
  await js("NT.stopAdhan&&NT.stopAdhan()"); sh("input keyevent KEYCODE_HOME"); await wait(50); start(); await wait(2);
  await join(); await js("location.hash='sura'"); await wait(3); shot("17-sura");
  say("player buttons", await js("[...document.querySelectorAll('#v-sura button')].slice(0,14).map(b=>b.id+'|'+(b.getAttribute('aria-label')||b.textContent).trim().slice(0,24)).join('; ')"));
  await js("(()=>{const b=[...document.querySelectorAll('#v-sura button')].find(b=>/Гӯш кардан/.test((b.getAttribute('aria-label')||'')+b.textContent));if(b)b.click()})()"); await wait(12); shot("18-player");
  sh("input keyevent KEYCODE_HOME"); await wait(6); say("media", sh("dumpsys media_session | grep -E 'package=|state=PlaybackState|description=' | head -4").replace(/\s+/g, " "));
  say("services", sh(`dumpsys activity services ${P} | grep -E 'ServiceRecord|isForeground' | head -8`).replace(/\s+/g, " ")); shot("19-home");
});
await step("zikr", async () => {
  start(); await wait(2); await join(); await js("location.hash='more'"); await wait(1); await js("document.getElementById('zkTile').click()"); await wait(3);
  say("files", await js("Promise.all(['ar-ast.ogg','i-ast.ogg','ar-hav.ogg','zar.webp','sang.webp'].map(f=>fetch('zikr/'+f).then(r=>f+' '+r.status+' '+r.headers.get('content-type')))).then(x=>x.join(', '))"));
  say("voice opens", await js("fetch('zikr/ar-ast.ogg').then(r=>r.arrayBuffer()).then(b=>new OfflineAudioContext(1,48000,48000).decodeAudioData(b)).then(b=>b.duration)"), "pictures", await js("[...document.querySelectorAll('#zkSt img')].map(i=>i.naturalWidth).join()"));
  await js("document.getElementById('zkGo').click()"); await wait(11); shot("21-zikr"); say("count after 11 s", await js("document.getElementById('zkN').textContent"), "| screen kept on", sh("dumpsys window | grep -c 'KEEP_SCREEN_ON' || true"));
  sh("input keyevent KEYCODE_BACK"); await wait(1); say("back closes it", await js("document.getElementById('zkSheet').hidden"), "| app in front", /namozkhon/.test(sh("dumpsys activity activities | grep -m1 topResumedActivity")));
});
await step("a page the phone stopped", async () => {
  adb("root"); await wait(4); start(); await wait(2); await join(); await js("location.hash='more'"); await wait(1);
  const app = sh(`pidof ${P}`), r = sh("ps -A -o PID,NAME | grep sandboxed_process | awk '{print $1}' | tail -1"); sh(`kill -9 ${r}`); await wait(9);
  say("page process", r, "killed; program", app, "->", sh(`pidof ${P}`)); await join(); await wait(2); shot("20-after-kill"); say("page lives", await js("document.readyState+' '+!!window.NT")); 
});
await step("tour", async () => { start(); await wait(2); await join(); });
for (const [n, h] of [["03-quran", "quran"], ["04-more", "more"], ["05-privacy", "priv"], ["06-prefs", "prefs"], ["07-qiroat", "qiroat"], ["08-qori", "qori"], ["09-comp", "comp"]])
  await step(n, async () => { await go(h); shot(n); });
import("node:fs").then(({ readFileSync }) => {
  const lc = readFileSync(`${dir}/logcat.txt`, "utf8");
  say("crashes", (lc.match(/FATAL EXCEPTION[\s\S]{0,600}/g) || []).join("\n") || "none");
  say("refused", [...new Set(lc.split("\n").filter((l) => /ForegroundServiceStartNotAllowed|Background started FGS: Disallowed|SecurityException|BAL_BLOCK|ANR in/i.test(l) && /namo/.test(l)).map((l) => l.slice(19, 280)))].slice(0, 12).join("\n") || "none");
  process.exit(0);
});
