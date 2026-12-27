// How long a save and a load take from the tap on, and whether what comes back is right.
const { open, play } = require("./lab.js"), online = process.env.ONLINE;
(async () => {
  const U = "https://web.zquestclassic.com/play/?open=" + (online || "/questpad/t.qst");
  const g = await open(U, "t.qst"); let last = null; const wait = ms => g.p.waitForTimeout(ms);
  await g.p.exposeFunction("labApp", x => { last = x; });
  const listen = () => g.p.evaluate(() => { if (window.__l) return; window.__l = 1; document.addEventListener("questpad-app", e => { const m = JSON.parse(e.detail); if (m.t === "state") { m.took = performance.now() - window.__t; labApp(m); } }); });
  const right = () => g.p.evaluate(() => { const L = questpadLab, gl = GLctx; let bad = 0, n = 0, zero = 0; return L.own(() => {
    const was = gl.getParameter(gl.FRAMEBUFFER_BINDING), tex = gl.getParameter(gl.TEXTURE_BINDING_2D), f = gl.createFramebuffer(); gl.bindFramebuffer(gl.FRAMEBUFFER, f);
    for (const t of GL.textures) { const k = t && L.known.get(t), z = t && L.sizes.get(t); if (!k || !z) continue; if (!k.ver) { zero++; continue; } n++; gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, t, 0); const b = new Uint8Array(z[0] * z[1] * 4); if (b.length) gl.readPixels(0, 0, z[0], z[1], gl.RGBA, gl.UNSIGNED_BYTE, b); if (b.some((v, i) => v !== k.bytes[i])) bad++; }
    gl.deleteFramebuffer(f); gl.bindFramebuffer(gl.FRAMEBUFFER, was); gl.bindTexture(gl.TEXTURE_2D, tex); return bad + " wrong of " + n + ", " + zero + " may have changed"; }); });
  const op = async (op, slot, ahead = 900) => { last = null; await g.say({ t: "pause", on: true }); if (ahead) { await g.say({ t: "state", op: "ready", save: op === "save" }); await wait(ahead); }
    await g.p.evaluate(m => { window.__t = performance.now(); document.dispatchEvent(new CustomEvent("questpad", { detail: m })); }, JSON.stringify({ t: "state", op, slot }));
    const end = Date.now() + 60000; while (!last && Date.now() < end) await wait(20); const r = last || { error: "HUNG" };
    console.log("LAB", op, slot, ahead ? "menu" : "at once", r.error || "ok"); const pics = op === "load" ? await right() : ""; if (pics) console.log("LAB pictures", pics);
    if (r.error === "HUNG") throw new Error("hung"); await g.say({ t: "pause", on: false }); await wait(700); };
  const moves = async (k, w) => { const s = () => g.p.locator("#canvas").screenshot(); const a = await s(); await g.key(k, 700); const b = await s(); console.log("LAB", w, a.equals(b) ? "STANDS STILL" : "moves"); };
  await listen(); await play(g); if (online) for (let i = 0; i < 40; i++) await g.key(i % 3 ? "KeyZ" : "Enter", 150);
  await op("save", 1, 0); await moves("ArrowRight", "after the first save"); await g.shot("one"); await op("save", 1); await g.key("ArrowLeft", 900); await op("save", 2); await g.key("ArrowUp", 700); await op("save", 3); await wait(6000);
  for (let i = 0; i < 9; i++) { await op("load", i % 3 + 1); if (i > 5) await g.shot("load" + (i % 3 + 1)); await moves(i % 2 ? "ArrowLeft" : "ArrowRight", "load " + i); }
  for (let n = 0; n < 3; n++) {
    await g.p.goto(U, { waitUntil: "domcontentloaded" }); await g.again(); if (online) await g.say({ t: "quest", name: "" }); await listen(); await wait(28000);
    await op("load", n + 1, n === 1 ? 0 : 1200); await g.shot("new-start" + (n + 1)); await moves("ArrowRight", "new start");
    for (let i = 0; i < 6; i++) { await op("load", i % 2 ? n + 1 : (n + 1) % 3 + 1); await moves(i % 2 ? "ArrowLeft" : "ArrowRight", "then"); } await op("save", 4); await g.key("ArrowRight", 500); await op("load", 4); await g.shot("end" + n);
  }
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
