const { open, play } = require("./lab.js");
const step = async (g, name, f, arg) => { const t = Date.now(); const r = await g.p.evaluate(f, arg).catch(e => "FAILED " + String(e).slice(0, 200)); console.log("LAB", name, Date.now() - t + "ms", JSON.stringify(r)); return r; };
const pause = (g, on) => g.p.evaluate(o => questpadLab.pause(o), on);
const save = (g, slot) => step(g, "save " + slot, async slot => {
  const s = await questpadLab.takeState(); (window.st ||= {})[slot] = s; return [s.head.pages.length * 65536 / 1e6 + " MB", s.head.size, s.head.textures, s.head.threads, s.head.sp, s.head.sleep, String(s.head.places)];
}, slot);
const load = (g, slot) => step(g, "load " + slot, async slot => { await questpadLab.putState(st[slot]); return "ok textures " + GL.textures.length; }, slot);
(async () => {
  const url = "https://web.zquestclassic.com/play/?open=" + (process.env.Q || "/questpad/t.qst");
  let g = await open(url, "t.qst");
  setInterval(() => g.p.evaluate(() => 1).then(() => 0), 60000).unref();
  await play(g);
  console.log("LAB clock calls by worker", await g.p.evaluate(async () => { const a = Array.from(questpadLab.gate.slice(64, 82)); await new Promise(r => setTimeout(r, 1000)); return String(Array.from(questpadLab.gate.slice(64, 82)).map((v, i) => v - a[i])); }));
  console.log("LAB threads", await g.p.evaluate(() => String(questpadLab.threadBlocks())));
  await pause(g, true); await g.p.waitForTimeout(300); await save(g, 1); await pause(g, false); await g.shot("saved1");
  await g.key("ArrowRight", 1500); await g.p.waitForTimeout(500); await g.shot("moved");
  await pause(g, true); await g.p.waitForTimeout(300); await save(g, 2); await load(g, 1); await pause(g, false); await g.p.waitForTimeout(700); await g.shot("loaded1");
  await g.key("ArrowDown", 700); await g.shot("walks-on");
  await pause(g, true); await g.p.waitForTimeout(300); await load(g, 2); await pause(g, false); await g.p.waitForTimeout(700); await g.shot("loaded2");
  let good = 0;
  for (let i = 0; i < 40; i++) {
    await g.key(["ArrowLeft", "ArrowUp", "ArrowRight", "ArrowDown", "Enter"][i % 5], 200 + i * 7);
    await pause(g, true); await g.p.waitForTimeout(60);
    const r = await Promise.race([new Promise(r => setTimeout(r, 12000, "HUNG")), g.p.evaluate(async s => { try { await questpadLab.putState(st[s]); return "ok"; } catch (e) { return String(e); } }, 1 + i % 2)]);
    if (r === "HUNG") { console.log("LAB hung in round", i); process.exit(1); }
    if (r !== "ok") console.log("LAB stress", i, r); else good++;
    console.log("LAB round", i, r);
    await pause(g, false); await g.p.waitForTimeout(250);
  }
  console.log("LAB stress loads that worked:", good, "of 40");
  await g.shot("after-40-loads"); await g.key("ArrowLeft", 800); await g.shot("and-walks");
  // kept on disk, then a new start of the engine
  await step(g, "store", async () => {
    const { head, data } = st[1];
    const z = await new Response(new Blob([data]).stream().pipeThrough(new CompressionStream("gzip"))).blob();
    const c = await caches.open("questpad-states");
    await c.put("/questpad/state/1", new Response(z, { headers: { head: JSON.stringify(head) } })); return z.size / 1e6 + " MB kept";
  });
  await g.p.reload({ waitUntil: "domcontentloaded" });
  await g.again(); await play(g); await g.shot("new-start");
  await pause(g, true); await g.p.waitForTimeout(300);
  await step(g, "load kept", async () => {
    const r = await (await caches.open("questpad-states")).match("/questpad/state/1");
    const head = JSON.parse(r.headers.get("head"));
    const data = new Uint8Array(await new Response((await r.blob()).stream().pipeThrough(new DecompressionStream("gzip"))).arrayBuffer());
    await questpadLab.putState({ head, data }); return "ok now " + GL.textures.length + " then " + head.textures;
  });
  await pause(g, false); await g.p.waitForTimeout(1000); await g.shot("kept-loaded"); await g.key("ArrowRight", 900); await g.shot("kept-walks");
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
