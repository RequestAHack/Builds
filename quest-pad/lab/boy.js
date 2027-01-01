// "A Boy and His Cursor" by the app's own pointer: does a touch click there? And does a click leave another quest running?
const { open, play } = require("./lab.js");
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=quests/purezc/416", "t.qst"), wait = ms => g.p.waitForTimeout(ms);
  await g.say({ t: "quest", name: "" }); await wait(25000);
  for (const k of ["ArrowRight", "KeyZ", "KeyZ", "Enter"]) await g.key(k); await wait(2500); await g.key("Enter"); await wait(4000);
  for (let i = 0; i < 8; i++) { await g.key(i % 2 ? "Enter" : "KeyZ"); await wait(1500); } await g.shot("begun");
  const rect = () => g.p.evaluate(() => { const r = document.querySelector("canvas").getBoundingClientRect(); return [r.left, r.top, r.width, r.height]; });
  // a place in the room, 256 by 176
  const touch = async (x, y, ms = 40) => { const r = await rect(); await g.say({ t: "mouse", x: r[0] + (x + 32) / 320 * r[2], y: r[1] + (y + 64) / 240 * r[3] }); await g.say({ t: "button", down: true }); await wait(ms); await g.say({ t: "button", down: false }); await wait(600); };
  for (let i = 0; i < 9; i++) { await wait(20000); if (i % 2 === 0) await g.shot("talk-" + i); }
  await touch(88, 104); await g.shot("block-1"); await touch(88, 120); await g.shot("block-2"); await touch(88, 120, 5); await g.shot("block-again");
  await touch(64, 120); await g.shot("boy"); await touch(150, 110); await g.shot("sent");
  await g.key("ArrowRight", 2500); await wait(1500); await g.shot("walked"); await g.key("ArrowRight", 2000); await wait(1500); await g.shot("walked-on");
  await g.key("KeyW"); await wait(3000); await g.shot("R"); await g.key("KeyQ"); await wait(1500); await g.shot("L");
  await g.b.close();
  const h = await open("https://web.zquestclassic.com/play/?open=/questpad/t.qst", "t.qst"); await play(h); await h.shot("other"); await h.say({ t: "mouse", x: 320, y: 240 }); await h.say({ t: "button", down: true }); await h.p.waitForTimeout(200); await h.say({ t: "button", down: false }); await h.p.waitForTimeout(1500); await h.shot("other-clicked"); await h.key("ArrowDown", 600); await h.shot("other-goes-on");
  await h.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
