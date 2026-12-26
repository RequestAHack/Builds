// What is the same from one start of the engine to the next?
const { open, play } = require("./lab.js");
const look = () => {
  const o = {}, ev = (0, eval), t = (n, e) => { try { o[n] = String(ev(e)).slice(0, 1500); } catch (x) { o[n] = "!! " + x; } };
  o.threads = JSON.stringify(Object.keys(PThread.pthreads)); o.unused = PThread.unusedWorkers.length;
  t("names", "JSON.stringify([Asyncify.callStackNameToId,Asyncify.callstackFuncToId&&Asyncify.callstackFuncToId.size,Asyncify.callStackId])");
  t("gl", "JSON.stringify({t:GL.textures.length,b:GL.buffers.length,p:GL.programs.length,f:GL.framebuffers.length,s:GL.shaders.length,c:GL.contexts.length,vao:GL.vaos&&GL.vaos.length,counter:GL.counter})");
  t("table", "wasmTable.length"); t("streams", "FS.streams.map((s,i)=>s?i+':'+s.path+'@'+s.position:'').filter(Boolean)"); t("mem", "wasmMemory.buffer.byteLength"); t("sp", "stackSave()+' '+Asyncify.currData+' '+Asyncify.state");
  t("sbrk", "typeof _sbrk=='undefined'?(wasmExports.sbrk?wasmExports.sbrk(0):'none'):_sbrk(0)");
  t("sdl", "JSON.stringify(Object.keys(Module.SDL2||{}))+Object.keys(Module.SDL2?.audio||{})");
  return o;
};
(async () => {
  const f = document => 0;
  const g = await open("https://web.zquestclassic.com/play/?open=/questpad/t.qst", "t.qst");
  for (let n = 0; n < 5; n++) {
    if (n) { await g.p.reload({ waitUntil: "domcontentloaded" }); await g.again(); }
    for (let i = 0; i < 90; i++) { await g.p.waitForTimeout(500); if (await g.p.evaluate(() => { try { return Asyncify.currData && Object.keys(PThread.pthreads).length > 1; } catch { return false; } }).catch(() => 0)) break; }
    const say = async w => { const r = await g.p.evaluate(look); for (const k in r) console.log("LAB", n, w, k, r[k]); };
    await g.p.waitForTimeout(4000); await say("early");
    await play(g); await say("play");
    if (!n) await g.shot("play");
    const r = await g.p.evaluate(async () => {
      questpadLab.pause(true); await new Promise(r => setTimeout(r, 0)).catch(() => 0);
      const s = await questpadLab.takeState(); questpadLab.pause(false);
      return { head: { ...s.head, pages: s.head.pages.length }, runs: window.questpadRuns };
    }).catch(e => String(e));
    console.log("LAB", n, "state", JSON.stringify(r));
    if (!n) {
      const names = await g.p.evaluate(() => { const f = document.createElement("iframe"); document.body.append(f); const had = new Set(Object.getOwnPropertyNames(f.contentWindow)); f.remove(); const o = {}; for (const k of Object.getOwnPropertyNames(window)) if (!had.has(k)) { let v; try { v = window[k]; } catch { continue; } if (typeof v !== "function") o[k] = v === null ? "null" : typeof v === "object" ? (v.constructor?.name || "") + ":" + (v.length ?? v.size ?? Object.keys(v).length) : typeof v + ":" + String(v).slice(0, 24); } return JSON.stringify(o); });
      for (let i = 0; i < names.length; i += 900) console.log("LAB globals", names.slice(i, i + 900));
      const src = await g.p.evaluate(() => { const o = {}; for (const k of ["spawnThread", "invokeEntryPoint", "establishStackSpace", "_emscripten_sleep", "safeSetTimeout", "getStackLimits"]) try { o[k] = String((0, eval)(k)).slice(0, 800); } catch (e) { o[k] = "" + e; } for (const k of ["handleSleep", "allocateData", "getCallStackId", "setDataRewindFunc", "getDataRewindFunc", "getDataRewindFuncName", "instrumentWasmExports", "doRewind", "maybeStopUnwind"]) o["A." + k] = String(Asyncify[k]).slice(0, 700); for (const k of ["loadWasmModuleToWorker", "getNewWorker", "allocateUnusedWorker", "returnWorkerToPool"]) o["P." + k] = String(PThread[k]).slice(0, 900); return o; });
      for (const k in src) console.log("LAB src", k, src[k].replace(/\s+/g, " "));
      console.log("LAB scripts", await g.p.evaluate(() => [...document.scripts].map(s => s.src).filter(Boolean).join(" ")));
    }
  }
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
