// The mouse moved by the app, without a click: does the Sprite of Panoply of Calatia go there?
const { open, play } = require("./lab.js"), online = process.env.ONLINE;
(async () => {
  const U = "https://web.zquestclassic.com/play/?open=" + online, g = await open(U, "t.qst"), wait = ms => g.p.waitForTimeout(ms);
  await g.say({ t: "quest", name: "" }); await play(g);
  for (let i = 0; i < 14; i++) await g.key(i % 3 ? "KeyZ" : "Enter", 150); for (let i = 0; i < 24; i++) { await g.key("KeyZ", 100); await wait(1800); } for (let i = 0; i < 12; i++) { await g.key("ArrowUp", 900); await wait(900); }
  await g.shot("play");
  console.log("LAB canvas", JSON.stringify(await g.p.evaluate(() => { const c = document.querySelector("canvas"), r = c.getBoundingClientRect(); return [c.width, c.height, r.left, r.top, r.width, r.height, devicePixelRatio, innerWidth, innerHeight]; })));
  // gives the player the Sprite (item 156): the items are bits, their place is in the game's data
  console.log("LAB items", JSON.stringify(await g.p.evaluate(() => {
    const u = new Uint8Array(Module.wasmMemory.buffer), w = new Uint32Array(Module.wasmMemory.buffer), p = w[2760548 >> 2], at = w[(p + 272) >> 2], n = w[(p + 276) >> 2] - at, had = [];
    for (let i = 0; i < n * 8; i++) if (u[at + (i >> 3)] >> (i & 7) & 1) had.push(i);
    u[at + (156 >> 3)] |= 1 << (156 & 7);
    return [n, had];
  })));
  await wait(500); await g.shot("sprite-before-any-move");
  const c = await g.p.evaluate(() => { const r = document.querySelector("canvas").getBoundingClientRect(); return [r.left, r.top, r.width, r.height]; });
  for (const [x, y, w] of [[0.25, 0.4, "left"], [0.5, 0.6, "middle"], [0.8, 0.9, "right-low"]]) { await g.say({ t: "mouse", x: c[0] + x * c[2], y: c[1] + y * c[3] }); await wait(500); await g.shot("to-" + w); }
  for (let i = 0; i < 20; i++) { await g.say({ t: "mouse", dx: -16, dy: -8 }); await wait(15); } await wait(400); await g.shot("dragged-320-left-160-up");
  await g.say({ t: "mouse", dx: 9000, dy: 9000 }); await wait(400); await g.shot("held-at-the-corner"); await g.say({ t: "mouse", dx: -100, dy: -150 }); await wait(400); await g.shot("back-at-once");
  await g.key("ArrowUp", 700); await g.shot("walked");
  await g.p.mouse.click(c[0] + 320, c[1] + 300); await wait(1500); await g.shot("a-real-click");
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
