const { open } = require("./lab.js");
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=/questpad/t.qst", "t.qst");
  await g.p.waitForTimeout(20000);
  const r = await g.p.evaluate(() => { const o = {}; const seen = new Set();
    for (const h of JSEvents.eventHandlers) { const t = String(h.handlerFunc); if (!seen.has(t)) { seen.add(t); o["h " + h.eventTypeString] = t.slice(0, 700); } }
    o.listener = String(JSEvents.eventHandlers[2].eventListenerFunc).slice(0, 500);
    for (const k of ["dynCall_iiii", "dynCall", "dynCall_vi", "getWasmTableEntry"]) try { o[k] = String((0, eval)(k)).slice(0, 300) + " own " + !!Object.getOwnPropertyDescriptor(window, k) + " " + JSON.stringify(Object.getOwnPropertyDescriptor(window, k) || 0); } catch (e) { o[k] = "" + e; }
    o.open = Object.values(ASM_CONSTS).map(String).filter(t => /createScriptProcessor/.test(t)).join(" ## ").slice(-1500);
    return o; });
  for (const k in r) console.log("LAB", k, "=", r[k]);
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
