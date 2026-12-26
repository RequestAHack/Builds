// The fixed way to Panoply's counters over several starts, and an untouched spot for the code's own note.
const { open, play } = require("./lab.js");
(async () => {
  const U = "https://web.zquestclassic.com/play/?open=quests/purezc/618";
  const g = await open(U, ""); let ways = null;
  for (let n = 0; n < 4; n++) {
    if (n) { await g.p.goto(U + (n === 2 ? "&new=1" : ""), { waitUntil: "domcontentloaded" }); await g.again(); await g.p.evaluate(v => { localStorage.labSettle = v; }, n % 2 ? 0 : 40); }
    await g.say({ t: "quest", name: "" });
    if (n === 1 || n === 3) await g.p.waitForTimeout(25000); else await play(g);
    for (let i = 0; i < 14; i++) await g.key(i % 3 ? "KeyZ" : "Enter", 150);
    await g.p.waitForTimeout(6000); await g.shot("start" + n);
    const r = await g.p.evaluate(() => { const b = wasmMemory.buffer, w = new Uint16Array(b), u = new Uint32Array(b), out = [];
      for (let p = 0; p < w.length - 400; p++) if (w[p + 25] === 100 && w[p + 28] === 0 && w[p] >= 16 && w[p] <= 640 && w[p + 22] === 1 && w[p + 29] === 1 && w[p + 30] === 1) out.push(p * 2);
      const at = out[0], ptr = []; for (let i = 0; i < 30000000 / 4; i++) if (at && u[i] <= at && at - u[i] < 60000) ptr.push((i * 4) + "+" + (at + 56 - u[i]));
      const f = x => { try { return (0, eval)(x)(); } catch { try { return (0, eval)("Module." + x)(); } catch { return null; } } };
      return { out, ptr, sp: stackSave(), end: f("_emscripten_stack_get_end"), base: f("_emscripten_stack_get_base") }; });
    console.log("LAB start", n, JSON.stringify(r).slice(0, 1500));
    ways = ways ? ways.filter(x => r.ptr.includes(x)) : r.ptr; console.log("LAB still", ways.join(" "));
    console.log("LAB zeros below the stack", await g.p.evaluate(() => { const u = new Uint32Array(wasmMemory.buffer), l = []; let from = -1; for (let i = 23500000 >> 2; i < 29095600 >> 2; i++) { if (!u[i]) { if (from < 0) from = i; } else { if (from >= 0 && i - from > 20000) l.push(from * 4 + "-" + i * 4); from = -1; } } return l.join(" "); }));
  }
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
