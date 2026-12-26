const { firefox } = require("playwright"), fs = require("fs");
const src = fs.readFileSync("../quest-pad/app/src/main/assets/ext/bridge.js", "utf8");
const page_fn = src.slice(src.indexOf('script.textContent = "(" + ') + 27, src.lastIndexOf(' + ")();";'));
exports.open = async (url, quest) => {
  const b = await firefox.launch({ headless: false, firefoxUserPrefs: { "webgl.force-enabled": true, "media.autoplay.default": 0, "media.autoplay.blocking_policy": 0 } });
  const c = await b.newContext({ viewport: { width: 640, height: 520 }, serviceWorkers: "block" });
  const p = await c.newPage();
  p.on("console", m => { const t = m.text(); if (/questpad|LAB|abort|rror|assert/i.test(t)) console.log("  page:", t.slice(0, 1800)); });
  p.on("pageerror", e => console.log("  pageerror:", String(e).slice(0, 300)));
  await p.addInitScript(() => { window.__questpadTest = true; try { if (localStorage.labSettle) window.__questpadSettle = +localStorage.labSettle; } catch {} });
  await p.addInitScript("(" + page_fn + ")();");
  await p.goto(url, { waitUntil: "domcontentloaded" });
  const say = m => p.evaluate(d => document.dispatchEvent(new CustomEvent("questpad", { detail: d })), JSON.stringify(m));
  const again = async () => {
    await say({ t: "worker", code: fs.readFileSync("../quest-pad/app/src/main/assets/ext/engine.js", "utf8") });
    await say({ t: "bar", show: false });
    const q = fs.readFileSync("test.qst").toString("base64");
    for (let i = 0; i < q.length; i += 524288) await say({ t: "chunk", data: q.slice(i, i + 524288) });
    await say({ t: "quest", name: quest });
  };
  await again();
  const key = async (code, ms = 120) => { await say({ t: "key", code, down: true }); await p.waitForTimeout(ms); await say({ t: "key", code, down: false }); await p.waitForTimeout(250); };
  let n = 0;
  const shot = async name => { const j = await p.locator("#canvas").screenshot({ type: "jpeg", quality: 60 }); console.log("SHOT", ++n + "-" + name, j.toString("base64")); };
  return { b, p, say, key, shot, again };
};
exports.play = async g => {
  await g.p.waitForTimeout(25000);
  await g.key("ArrowRight"); await g.key("KeyZ"); await g.key("KeyZ"); await g.key("Enter"); await g.p.waitForTimeout(2500);
  await g.key("Enter"); await g.p.waitForTimeout(5000); await g.key("ArrowDown", 300); await g.p.waitForTimeout(5000);
};
if (require.main === module) (async () => {
  const g = await exports.open("https://web.zquestclassic.com/play/?open=/questpad/t.qst", "t.qst");
  await exports.play(g); await g.shot("play");
  const r = await g.p.evaluate(() => {
    const o = {}, ev = (0, eval), t = (n, e) => { try { o[n] = String(ev(e)).slice(0, 900); } catch (x) { o[n] = "!! " + x; } };
    t("handleSleep", "Asyncify.handleSleep"); t("asy", "JSON.stringify({s:Asyncify.state,c:Asyncify.currData,k:Object.keys(Asyncify)})");
    t("names", "JSON.stringify([Asyncify.callStackNameToId,Asyncify.callstackFuncToId&&Asyncify.callstackFuncToId.size,Asyncify.callStackIdToName])");
    t("sleep", "typeof _emscripten_sleep=='undefined'?0:_emscripten_sleep"); t("safeST", "safeSetTimeout");
    t("save", "stackSave"); t("rest", "stackRestore"); t("est", "establishStackSpace"); t("sp", "stackSave()");
    t("threads", "Object.keys(PThread.pthreads)+' run '+PThread.runningWorkers.length+' unused '+PThread.unusedWorkers.length");
    t("gl", "JSON.stringify({t:GL.textures.length,b:GL.buffers.length,p:GL.programs.length,f:GL.framebuffers.length,s:GL.shaders.length})");
    t("table", "wasmTable.length"); t("streams", "FS.streams.map((s,i)=>s?i+':'+s.path:'').filter(Boolean)"); t("mem", "wasmMemory.buffer.byteLength");
    t("sdl", "Object.keys(Module.SDL2||{})+' '+Object.keys(Module.SDL2?.audio||{})"); t("mainloop", "typeof MainLoop=='undefined'?0:JSON.stringify([typeof MainLoop.func,MainLoop.timingMode])");
    return o;
  });
  for (const k in r) console.log("LAB", k, "=", r[k]);
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
