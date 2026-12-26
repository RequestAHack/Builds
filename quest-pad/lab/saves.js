const { open, play } = require("./lab.js");
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=/questpad/t.qst", "t.qst");
  const list = () => g.p.evaluate(() => {
    const out = [], roots = []; const walkM = m => { roots.push(m.mountpoint + ":" + (m.type === IDBFS ? "IDBFS" : m.type === MEMFS ? "MEMFS" : "other")); m.mounts.forEach(walkM); }; walkM(FS.root.mount);
    const walk = d => { for (const n of FS.readdir(d)) { if (n === "." || n === "..") continue; const p = d + "/" + n, s = FS.stat(p); if (FS.isDir(s.mode)) { out.push(p + "/"); walk(p); } else out.push(p + ":" + s.size); } };
    for (const r of roots) if (/IDBFS/.test(r)) walk(r.split(":")[0]); return { roots, out, cwd: FS.cwd() }; });
  await play(g); await g.shot("play");
  // the game's own save: its menu by the escape key, or by dying; first see what is there already
  const l = await list(); console.log("LAB", JSON.stringify(l).slice(0, 2500));
  const head = await g.p.evaluate(() => { const o = {}; const walk = d => { for (const n of FS.readdir(d)) { if (n[0] === ".") continue; const p = d + "/" + n, s = FS.stat(p); if (FS.isDir(s.mode)) walk(p); else if (/sav/i.test(p)) { const b = FS.readFile(p); o[p] = [...b.subarray(0, 700)].map(x => x > 31 && x < 127 ? String.fromCharCode(x) : ".").join(""); } } }; for (const m of FS.root.mount.mounts) if (m.type === IDBFS) walk(m.mountpoint); return o; });
  for (const k in head) console.log("LAB head", k, head[k]);
  console.log("LAB cfg", await g.p.evaluate(() => { for (const m of FS.root.mount.mounts) if (m.type === IDBFS) for (const n of ["zc.cfg", "browser/zc.cfg"]) try { return FS.readFile(m.mountpoint + "/" + n, { encoding: "utf8" }).split("\n").filter(l => /sav|quest|dir|slot/i.test(l)).join(" | ").slice(0, 900); } catch {} return "none"; }));
  // several more of the same save, then a new start: how does the choosing screen show them?
  const sav = Object.keys(head).find(k => /\.sav$/.test(k));
  console.log("LAB using", sav);
  if (sav) {
    await g.p.evaluate(async p => { const b = FS.readFile(p); for (let i = 2; i < 9; i++) FS.writeFile(p.replace(/[^/]*$/, m => m.replace(/(\d*)\.sav$/, (x, n) => String(+(n || 0) + i).padStart(n.length, "0") + ".sav")), b); await new Promise(r => FS.syncfs(false, r)); }, sav);
    console.log("LAB", JSON.stringify((await list()).out).slice(0, 1500));
    await g.p.reload({ waitUntil: "domcontentloaded" }); await g.again(); await g.p.waitForTimeout(25000);
    await g.shot("title"); for (const k of ["ArrowDown", "Enter"]) { await g.key(k); await g.p.waitForTimeout(1500); await g.shot("a-" + k); }
    for (let i = 0; i < 3; i++) { await g.key("Enter"); await g.p.waitForTimeout(1500); await g.shot("enter"); }
    for (const k of ["ArrowRight", "ArrowRight", "ArrowDown", "ArrowDown", "ArrowDown"]) { await g.key(k); await g.p.waitForTimeout(700); await g.shot(k); }
  }
  const names = await g.p.evaluate(async () => { const w = new Uint8Array(await (await fetch("zplayer.wasm")).arrayBuffer()); const t = new TextDecoder("latin1").decode(w); const r = []; for (const m of t.matchAll(/[ -~]{0,60}(?:\.sav|save_folder|saves|savefile)[ -~]{0,80}/g)) { r.push(m[0]); if (r.length > 70) break; } return r; });
  for (const n of names) console.log("LAB str", n);
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
