// The mouse moved by the app, without a click: does the Sprite of Panoply of Calatia go there?
const { open, play } = require("./lab.js"), online = process.env.ONLINE;
(async () => {
  const U = "https://web.zquestclassic.com/play/?open=" + online, g = await open(U, "t.qst"), wait = ms => g.p.waitForTimeout(ms);
  await g.say({ t: "quest", name: "" }); await play(g);
  for (let i = 0; i < 14; i++) await g.key(i % 3 ? "KeyZ" : "Enter", 150); for (let i = 0; i < 24; i++) { await g.key("KeyZ", 100); await wait(1800); } for (let i = 0; i < 12; i++) { await g.key("ArrowUp", 900); await wait(900); }
  await g.shot("play");
  console.log("LAB canvas", JSON.stringify(await g.p.evaluate(() => { const c = document.querySelector("canvas"), r = c.getBoundingClientRect(); return [c.width, c.height, r.left, r.top, r.width, r.height, devicePixelRatio, innerWidth, innerHeight]; })));
  // runs of 0 and 1 in the game's data: the items the player has
  console.log("LAB runs", JSON.stringify(await g.p.evaluate(() => {
    const u = new Uint8Array(Module.wasmMemory.buffer), p = new Uint32Array(Module.wasmMemory.buffer)[2760548 >> 2], out = [];
    for (let i = 0; i < 6000;) { let j = i, ones = []; while (j < 6000 && u[p + j] < 2) { if (u[p + j]) ones.push(j); j++; } if (j - i >= 200) out.push([i, j - i, ones.slice(0, 40)]); i = j + 1; }
    return [p, out, Array.from(u.subarray(p, p + 64))];
  })));
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
