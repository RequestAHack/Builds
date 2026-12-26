// Do starts come out the same when each thread has settled before the next begins? And which addresses does the page's own side keep?
const { open } = require("./lab.js");
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=/questpad/t.qst", "t.qst");
  await g.p.addInitScript(() => {
    let v = 0; try { v = +localStorage.labHold || 0; } catch {}
    window.__settle = v; window.__kept = [];
    const iv = setInterval(() => { // as soon as they are there
      let A; try { A = ASM_CONSTS; } catch { return; }
      clearInterval(iv);
      for (const k in A) { const f = A[k]; if (/onaudioprocess|dynCall|addEventListener/.test(String(f))) A[k] = (...a) => { __kept.push(k + ":" + a.join()); return f(...a); }; }
    }, 1);
  });
  for (const hold of [40, 40, 40, 40, 40, 15, 15, 15]) {
    await g.p.evaluate(h => { localStorage.labHold = h; }, hold);
    await g.p.reload({ waitUntil: "domcontentloaded" }); await g.again();
    let t = [];
    for (let i = 0; i < 300; i++) { await g.p.waitForTimeout(100); t = await g.p.evaluate(() => { try { return Object.keys(PThread.pthreads); } catch { return []; } }).catch(() => []); if (t.length >= 8) break; }
    await g.p.waitForTimeout(6000);
    console.log("LAB", hold, JSON.stringify(t));
    const k = await g.p.evaluate(() => ({ kept: __kept, ev: JSEvents.eventHandlers.map(h => h.eventTypeString + "/" + (h.target?.id || h.target?.nodeName || "win") + "/" + h.userData + "/" + h.callbackfunc), em: Emval.count_emval_handles?.() ?? 0, handles: emval_handles.length, runs: (window.questpadRuns || []).map(r => r[3]) }));
    for (const x in k) console.log("LAB  ", x, JSON.stringify(k[x]).slice(0, 1500));
  }
  const src = await g.p.evaluate(() => Object.entries(ASM_CONSTS).filter(([k, f]) => /audio/i.test(f)).length);
  console.log("LAB audio consts", src);
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
