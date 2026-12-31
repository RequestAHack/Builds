// What the site's list of quests holds, small enough to read.
const zlib = require("zlib");
(async () => {
  const u = "https://data.zquestclassic.com/", h = { origin: "https://example.com" };
  const r = await fetch(u + "manifest.json", { headers: h }), t = await r.text(), m = Object.values(JSON.parse(t));
  console.log("LAB", t.length, m.length, JSON.stringify([...r.headers]));
  const q = m.filter(q => q.type === "quests" && ["auto", true].includes(q.approval)), n = {}, add = (k, v) => { n[k] = n[k] || {}; n[k][v] = (n[k][v] || 0) + 1; };
  for (const x of q) { add("genre", x.genre); add("version", x.zcVersion); add("images", x.images.length); add("qst", x.releases[0].resources.filter(r => /\.qst$/i.test(r)).length); add("rated", !!x.rating); add("keys", Object.keys(x).join()); }
  console.log("LAB", q.length, JSON.stringify(n).slice(0, 3500));
  const cut = o => JSON.parse(JSON.stringify(o, (k, v) => typeof v === "string" && v.length > 1500 ? v.slice(0, 1500) : v));
  const score = x => x.rating ? x.rating.score : 0, some = [...q].sort((a, b) => score(b) - score(a)).slice(0, 40).concat(q.filter(x => /panoply/i.test(x.name)), q.filter(x => !x.images.length).slice(0, 4), q.filter(x => x.releases[0].resources.filter(r => /\.qst$/i.test(r)).length > 1).slice(0, 4));
  console.log("DATA", zlib.gzipSync(JSON.stringify(some.map(cut))).toString("base64"));
  for (const x of some.slice(0, 14)) for (const i of x.images.slice(0, 2)) { const g = await fetch(u + x.id + "/" + i), b = Buffer.from(await g.arrayBuffer()); if (b.length < 90000) console.log("IMG", x.id + "/" + i.replace(/ /g, "%20"), g.headers.get("content-type"), b.toString("base64")); else console.log("LAB big", x.id, i, b.length, g.status); }
})();
