// A Boy and His Cursor: what F6 brings, and what Continue and Save do there.
const { open } = require("./lab.js");
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=quests/purezc/416", "t.qst"), wait = ms => g.p.waitForTimeout(ms);
  await g.say({ t: "quest", name: "" }); await wait(25000);
  for (const k of ["ArrowRight", "KeyZ", "KeyZ", "Enter"]) await g.key(k); await wait(2500); await g.key("Enter"); await wait(4000);
  for (let i = 0; i < 8; i++) { await g.key(i % 2 ? "Enter" : "KeyZ"); await wait(1500); }
  const rect = () => g.p.evaluate(() => { const r = document.querySelector("canvas").getBoundingClientRect(); return [r.left, r.top, r.width, r.height]; });
  const touch = async (x, y) => { const r = await rect(); await g.say({ t: "mouse", x: r[0] + (x + 32) / 320 * r[2], y: r[1] + (y + 64) / 240 * r[3] }); await g.say({ t: "button", down: true }); await wait(60); await g.say({ t: "button", down: false }); await wait(700); };
  await wait(170000); await touch(88, 104); await g.key("ArrowRight", 2500); await wait(1500); await g.key("ArrowRight", 2000); await wait(9000); await g.shot("second");
  await touch(40, 56); await touch(104, 88); await wait(1000); await g.shot("broken"); await g.key("ArrowLeft", 1500); await wait(1500); await g.shot("fallen");
  const f6 = async n => { await g.key("F6", 300); await wait(1500); await g.shot(n + "-f6"); };
  await f6("a"); await g.key("Enter", 120); await wait(2500); await g.shot("a-enter"); await g.key("Enter", 120); await wait(5000); await g.shot("a-enter2"); await g.key("ArrowRight", 300); await g.shot("a-walks");
  await f6("b"); await g.key("KeyZ", 120); await wait(2500); await g.shot("b-A"); await g.key("ArrowDown", 120); await wait(600); await g.shot("b-down"); await g.key("Enter", 120); await wait(6000); await g.shot("b-chosen");
  console.log("LAB saves", await g.p.evaluate(() => FS.readdir("/local/saves").join(" ")));
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
