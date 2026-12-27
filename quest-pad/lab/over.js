// How the engine shows that its inventory is open, and what F6 does from there.
const { open, play } = require("./lab.js"), online = process.env.ONLINE;
(async () => {
  const U = "https://web.zquestclassic.com/play/?open=" + (online || "/questpad/t.qst"), g = await open(U, "t.qst"), wait = ms => g.p.waitForTimeout(ms);
  if (online) await g.say({ t: "quest", name: "" }); await play(g);
  if (online) { for (let i = 0; i < 14; i++) await g.key(i % 3 ? "KeyZ" : "Enter", 150); for (let i = 0; i < 24; i++) { await g.key("KeyZ", 100); await wait(1800); } for (let i = 0; i < 24; i++) { await g.key("ArrowUp", 900); await wait(900); } for (let i = 0; i < 12; i++) { await g.key("KeyZ", 120); await wait(900); } }
  await g.shot("play");
  const both = async (a, b, gap, hold) => { await g.say({ t: "key", code: a, down: true }); await wait(gap); await g.say({ t: "key", code: b, down: true }); await wait(hold); await g.say({ t: "key", code: b, down: false }); await g.say({ t: "key", code: a, down: false }); };
  await both("Space", "ArrowUp", 0, 300); await wait(1500); await g.shot("playing-both"); await g.key("Space", 150); await wait(1500);
  for (const [a, b, gap, hold, w] of [["Space", "ArrowUp", 0, 100, "together"], ["Space", "ArrowUp", 400, 2500, "select-first-held"], ["ArrowUp", "Space", 400, 2500, "up-first-held"]]) {
    await g.key("Enter", 120); await wait(2500); await g.shot(w + "-menu"); await both(a, b, gap, hold); await wait(3000); await g.shot(w + "-over"); await g.key("Enter", 120); await wait(6000); await g.shot(w + "-continued"); }
  await g.key("Enter", 120); await wait(2500); await both("Space", "ArrowUp", 0, 100); await wait(3000); await g.key("ArrowDown", 100); await wait(400); await g.shot("down"); await g.key("Enter", 100); await wait(6000); await g.shot("saved");
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
