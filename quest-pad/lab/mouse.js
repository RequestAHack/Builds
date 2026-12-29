// The mouse moved by the app, without a click: does the Sprite of Panoply of Calatia go there?
const { open, play } = require("./lab.js"), online = process.env.ONLINE;
(async () => {
  const U = "https://web.zquestclassic.com/play/?open=" + online, g = await open(U, "t.qst"), wait = ms => g.p.waitForTimeout(ms);
  await g.say({ t: "quest", name: "" }); await play(g);
  for (let i = 0; i < 14; i++) await g.key(i % 3 ? "KeyZ" : "Enter", 150); for (let i = 0; i < 24; i++) { await g.key("KeyZ", 100); await wait(1800); } for (let i = 0; i < 12; i++) { await g.key("ArrowUp", 900); await wait(900); }
  await g.shot("play");
  console.log("LAB canvas", JSON.stringify(await g.p.evaluate(() => { const c = document.querySelector("canvas"), r = c.getBoundingClientRect(); return [c.width, c.height, r.left, r.top, r.width, r.height, devicePixelRatio, innerWidth, innerHeight]; })));
  console.log("LAB near", JSON.stringify(await g.p.evaluate(() => {
    const u = new Uint8Array(Module.wasmMemory.buffer), w = new Uint32Array(Module.wasmMemory.buffer), p = w[2760548 >> 2], out = [];
    for (let i = 0; i < 1800; i++) if (u[p + i]) out.push(i + ":" + u[p + i]);
    return out.join(" ");
  })).slice(0, 6000));
  const runs = await g.p.evaluate(() => {
    const u = new Uint8Array(Module.wasmMemory.buffer), w = new Uint32Array(Module.wasmMemory.buffer), out = [];
    for (let i = 0; i < u.length;) { let j = i, n = 0; while (j < u.length && u[j] < 2) { n += u[j]; j++; } if (j - i >= 250 && n >= 6 && n < 90) { // where its ones are, and who points about there
        const ones = []; for (let k = i; k < j && ones.length < 60; k++) if (u[k]) ones.push(k - i); if (ones[ones.length - 1] - ones[0] < 300) out.push([i, j - i, ones]); } i = j + 1; }
    return out.slice(0, 60);
  });
  for (const r of runs) console.log("LAB run", JSON.stringify(r));
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
