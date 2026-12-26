const { open, play } = require("./lab.js");
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=/questpad/t.qst", "t.qst");
  await play(g);
  const info = () => g.p.evaluate(() => JSON.stringify({ sounds: questpadLab.sounds().map(s => s.state), sdl: Object.entries((window.Module || {}).SDL2?.audio || {}).map(([k, v]) => k + ":" + (v && v.constructor.name)) }));
  console.log("LAB before", await info());
  const op = (o, slot) => g.p.evaluate(async ([o, slot]) => {
    const t = Date.now(); const said = new Promise(r => document.addEventListener("questpad-app", function f(e) { const m = JSON.parse(e.detail); if (m.t === "state") { document.removeEventListener("questpad-app", f); r(m); } }));
    questpadLab.stateOp({ op: o, slot }); return JSON.stringify(await said) + " " + (Date.now() - t) + " ms";
  }, [o, slot]);
  const pause = on => g.p.evaluate(o => questpadLab.pause(o), on);
  // as the app's menus do it: one closes, the next opens
  const menu = async (o, slot) => { await pause(true); await g.p.waitForTimeout(400); await pause(false); await g.p.waitForTimeout(150); await pause(true); await g.p.waitForTimeout(300); const r = await op(o, slot); await pause(false); return r; };
  console.log("LAB normal phone, save:", await menu("save", 1));
  await g.p.evaluate(() => { AudioContext.prototype.suspend = function () { return new Promise(() => {}); }; });
  console.log("LAB sound won't stop, save:", await menu("save", 2), await info());
  await g.shot("saved"); await g.key("ArrowRight", 1200); await g.shot("moved");
  console.log("LAB sound won't stop, load:", await menu("load", 2)); await g.p.waitForTimeout(600); await g.shot("loaded");
  let good = 0;
  for (let i = 0; i < 40; i++) {
    await g.key(["ArrowLeft", "ArrowUp", "ArrowRight", "ArrowDown", "Enter"][i % 5], 200 + i * 7);
    if (i % 8 === 3) await menu("save", 2);
    const r = await Promise.race([menu("load", 1 + i % 2), new Promise(r => setTimeout(r, 15000, "HUNG"))]);
    if (/error|HUNG/.test(r)) { console.log("LAB round", i, r); if (r === "HUNG") process.exit(1); } else good++;
  }
  console.log("LAB loads that worked with the sound running:", good, "of 40", await info());
  await g.shot("after-40"); await g.key("ArrowLeft", 800); await g.shot("walks");
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
