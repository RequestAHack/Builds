// The site's quests (data.zquestclassic.com, as web.zquestclassic.com lists them), to look through on a phone.
"use strict";
const DATA = "https://data.zquestclassic.com/", $ = id => document.getElementById(id);
const make = (tag, cls, ...inside) => { const e = document.createElement(tag); if (cls) e.className = cls; e.append(...inside); return e; };
const svg = (box, d) => { const s = document.createElementNS("http://www.w3.org/2000/svg", "svg"), p = document.createElementNS(s.namespaceURI, "path"); s.setAttribute("viewBox", box); s.setAttribute("aria-hidden", "true"); p.setAttribute("d", d); s.append(p); return s; };
const kept = { get: k => { try { return JSON.parse(localStorage.getItem(k)); } catch { return null; } }, set: (k, v) => { try { localStorage.setItem(k, JSON.stringify(v)); } catch { /* full */ } } };
const PLAYED = "Played", ALL = "All", KEPT = "Downloaded", app = window.QuestPad;
let quests = [], kind = ALL, sort = kept.get("sort") || "rating", scrolled = 0;

const votes = q => (q.rating?.distribution || []).reduce((a, b) => a + b, 0);
const score = q => votes(q) ? q.rating.score : -1;
const byName = (a, b) => a.name.localeCompare(b.name);
const authors = q => (q.authors || []).map(a => a.name).join(", ");
const picture = (q, i) => (q.kept ? "kept/" : DATA) + q.id + "/" + i.split("/").map(encodeURIComponent).join("/");
const size = n => n < 1e6 ? Math.max(1, Math.round(n / 1e3)) + " KB" : (n / 1e6).toFixed(n < 1e7 ? 1 : 0) + " MB";
const day = s => Date.parse(s) || 0;
const plain = s => s.toLowerCase().normalize("NFD").replace(/[^\p{L}\p{N} ]/gu, "");

// Five hearts, each 14 wide, filled as far as the score goes.
const HEART = [0, 1, 2, 3, 4].map(i => `M${i * 14 + 2} 0h3v1h1v1h1v-1h1v-1h3v1h1v1h1v4h-1v1h-1v1h-1v1h-1v1h-1v1h-1v1h-1v-1h-1v-1h-1v-1h-1v-1h-1v-1h-1v-1h-1v-4h1v-1h1z`).join("");
const DOWN = "M7 1h2v7h1V7h2v2h-1v1h-1v1H9v1H7v-1H6v-1H5V9H4V7h2v1h1zM2 13h12v2H2z";
function rated(q) {
  const n = votes(q);
  if (!n) return make("span", "rated", "Not rated yet");
  const s = q.rating.score, back = svg("0 0 70 12", HEART), front = svg("0 0 70 12", HEART), full = make("span", "full", front), h = make("span", "hearts", back, full);
  back.style.fill = "var(--spent)"; front.style.fill = "var(--heart)"; full.style.width = s / 5 * 100 + "%";
  const e = make("span", "rated", h, `${s.toFixed(1)} (${n})`);
  e.setAttribute("aria-label", `Rated ${s.toFixed(1)} of 5 in ${n} ${n === 1 ? "review" : "reviews"}`);
  return e;
}
function shot(q) {
  const s = make("span", "shot"), bare = () => { s.classList.add("bare"); s.textContent = q.name.replace(/^the /i, "")[0]; };
  if (!q.images?.length) { bare(); return s; }
  const i = make("img"); i.loading = "lazy"; i.decoding = "async"; i.alt = ""; i.onerror = bare; i.src = picture(q, q.images[0]); s.append(i);
  return s;
}
function tile(q) {
  const s = shot(q);
  if (q.kept) { const k = make("span", "has", svg("0 0 16 16", DOWN)); k.setAttribute("role", "img"); k.setAttribute("aria-label", "Downloaded"); s.append(k); }
  const t = make("button", "tile", s, make("span", "name", q.name), make("span", "by", authors(q)), rated(q));
  t.onclick = () => { location.hash = q.id; };
  return t;
}

function show() {
  const words = plain($("search").value).split(" ").filter(Boolean), played = kept.get("played") || [];
  const l = quests.filter(q => (kind === ALL || (kind === PLAYED ? played.includes(q.id) : kind === KEPT ? q.kept : q.genre === kind)) && words.every(w => q.find.includes(w)));
  if (kind === PLAYED) l.sort((a, b) => played.indexOf(a.id) - played.indexOf(b.id));
  else l.sort({ name: byName, votes: (a, b) => votes(b) - votes(a) || byName(a, b), new: (a, b) => b.added - a.added || byName(a, b) }[sort] || ((a, b) => score(b) - score(a) || votes(b) - votes(a) || byName(a, b)));
  $("sort").parentElement.hidden = kind === PLAYED;
  $("count").textContent = l.length === 1 ? "1 quest" : l.length + " quests";
  $("list").replaceChildren(...l.map(q => q.tile ||= tile(q)));
  $("none").hidden = l.length > 0;
  if (!l.length) {
    const clear = make("button", "plain", "Show all quests"); clear.onclick = () => { $("search").value = ""; kind = ALL; kinds(); show(); };
    $("none").replaceChildren(make("h2", "", "No quests found"), make("p", "", "Try fewer letters, or another kind of quest."), clear);
  }
}
function kinds() {
  const n = {};
  for (const q of quests) if (q.genre) n[q.genre] = (n[q.genre] || 0) + 1;
  const all = [ALL, ...(quests.some(q => q.kept) ? [KEPT] : []), ...(kept.get("played")?.length ? [PLAYED] : []), ...Object.keys(n).filter(k => k !== "Other").sort((a, b) => n[b] - n[a]), ...(n.Other ? ["Other"] : [])];
  $("kinds").replaceChildren(...all.map(k => {
    const b = make("button", "", k); b.setAttribute("aria-pressed", k === kind);
    b.onclick = () => { kind = k; for (const x of $("kinds").children) x.setAttribute("aria-pressed", x === b); show(); scrollTo(0, 0); };
    return b;
  }));
}

// Descriptions come from other sites: only plain formatting and web links are let through.
const GOOD = new Set("a b blockquote br code del details div em hr i li ol p pre s span strong sub summary sup u ul".split(" ")), GONE = "button,embed,form,iframe,input,math,noscript,object,script,select,style,svg,template,textarea,img,link,meta";
function text(html) {
  const doc = new DOMParser().parseFromString(html, "text/html");
  for (const s of [...doc.querySelectorAll("div.bbc_spoiler")].reverse()) {
    const c = s.querySelector(":scope > .bbc_spoiler_wrapper > .bbc_spoiler_content");
    if (c) s.replaceWith(make("details", "", make("summary", "", s.querySelector(":scope > .spoiler_title")?.textContent.trim() || "Spoiler"), ...c.childNodes));
  }
  for (const e of doc.body.querySelectorAll(GONE)) e.remove();
  for (const e of [...doc.body.querySelectorAll("*")].reverse()) {
    if (!GOOD.has(e.localName)) { e.replaceWith(...e.childNodes); continue; }
    const href = e.localName === "a" ? (e.getAttribute("href") || "").trim() : "";
    for (const a of [...e.attributes]) e.removeAttribute(a.name);
    if (/^https?:/i.test(href)) e.setAttribute("href", href);
  }
  const out = make("div", "text", ...doc.body.childNodes);
  for (const b of [...out.querySelectorAll("br")]) { // no more than one empty line, none at the ends
    let n = 0, p = b; while ((p = p.previousSibling) && (p.localName === "br" || p.nodeType === 3 && !p.data.trim())) if (p.localName === "br") n++;
    if (n > 1 || !p && b.parentNode === out) b.remove();
  }
  return out;
}

// Keeping a quest on the phone: one row that says how far it is.
function saving(q) {
  const row = make("div", "saving"), say = make("p"), id = q.id;
  say.setAttribute("role", "status");
  const press = (t, f) => { const b = make("button", "plain", t); b.onclick = f; return b; };
  const begin = entry => { const { find, added, tile, kept, newer, keptBytes, ...plainOne } = entry; app.download(JSON.stringify(plainOne)); draw(); };
  function draw() {
    if (!row.parentNode && row.drawn) return;
    row.drawn = true;
    const p = JSON.parse(app.progress(id) || "null");
    if (p?.error) { say.textContent = p.error; row.replaceChildren(say, press("Try again", () => begin(q.newer || q)), press("Cancel", () => { app.cancel(id); draw(); })); return; }
    if (p) {
      say.textContent = p.of ? `Downloading file ${Math.min(p.done + 1, p.of)} of ${p.of} (${size(p.bytes)})` : "Waiting to download";
      if (!row.busy) { row.busy = make("progress"); row.replaceChildren(say, row.busy, press("Cancel", () => { app.cancel(id); row.busy = null; draw(); })); }
      row.busy.max = p.of || 1; row.busy.value = p.done;
      setTimeout(() => { if (row.isConnected) draw(); }, 400);
      return;
    }
    if (row.busy) { // it has just ended
      row.busy = null;
      const now = JSON.parse(app.kept())[id];
      if (now) { settle(q, now); where(true); return; }
    }
    if (q.kept) {
      say.textContent = `Downloaded (${size(q.keptBytes)}). ` + (app.engineKept() ? "It plays without internet." : "Play any quest once with internet on, so the game engine is saved too.");
      const gone = press("Remove download", () => {
        if (!gone.sure) { gone.sure = true; gone.textContent = "Tap again to remove"; return; }
        app.remove(id); if (q.newer) Object.assign(q, q.newer); q.kept = false; q.newer = q.tile = null; kinds(); where(true);
      });
      row.replaceChildren(say, ...(q.newer ? [press("Download the newer version", () => begin(q.newer))] : []), gone);
    } else row.replaceChildren(press("Download for offline play", () => begin(q)));
  }
  row.draw = draw; draw();
  return row;
}
/** A quest that is on the phone is shown as it is there; newer: the site has another version by now. */
function settle(q, own) {
  const site = q.newer || (q.kept ? null : { ...q });
  Object.assign(q, own, { kept: true, tile: null });
  q.newer = site && (site.dateUpdated !== own.dateUpdated || site.releases[0].name !== own.releases[0].name) ? site : null;
  q.find = plain(q.name + " " + authors(q)); q.added = day(q.dateAdded);
  if (quests.length) kinds();
}

function one(q) {
  const page = $("quest"), told = make("div", "told"), parts = [];
  const back = make("button", "back", svg("0 0 16 16", "M7 2h2v2H8v1H7v1H6v1h8v2H6v1h1v1h1v1h1v2H7v-1H6v-1H5v-1H4v-1H3V9H2V7h1V6h1V5h1V4h1V3h1z")); back.setAttribute("aria-label", "Back to the list");
  back.onclick = () => history.length > 1 ? history.back() : (location.hash = "");
  if (q.images?.length) {
    const s = make("div", "shots"), at = make("div", "at");
    q.images.forEach((f, i) => { const p = make("img"); if (i > 1) p.loading = "lazy"; p.alt = `Screenshot ${i + 1} of ${q.images.length}`; p.src = picture(q, f); s.append(p); at.append(make("i", i ? "" : "on")); });
    s.onscroll = () => { const n = Math.round(s.scrollLeft / (s.clientWidth + 8)); [...at.children].forEach((d, i) => d.classList.toggle("on", i === n)); };
    parts.push(make("div", "pics", s, ...(q.images.length > 1 ? [at] : [])));
  } else told.classList.add("bare");
  told.append(make("h1", "", q.name), make("span", "by", authors(q)), rated(q), ...(app?.download ? [saving(q)] : []));
  const facts = make("dl"), fact = (k, v) => { if (v) facts.append(make("dt", "", k), make("dd", "", v)); };
  fact("Kind", q.genre); fact("Made for", q.zcVersion && "Zelda Classic " + q.zcVersion); fact("Added", q.dateAdded); fact("Updated", q.dateUpdated);
  if (q.projectUrl && /^https?:/.test(q.projectUrl)) { const a = make("a", "", q.projectUrl.includes("purezc.net") ? "View on PureZC" : "View its page"); a.href = q.projectUrl; fact("Reviews", a); }
  told.append(facts);
  const has = h => h && h.replace(/<[^>]*>|&nbsp;/g, "").trim();
  for (const [t, h] of [["About", q.descriptionHtml || q.informationHtml], ["Story", q.storyHtml]]) if (has(h)) told.append(make("h2", "", t), text(h));
  for (const [t, h] of [["More information", q.descriptionHtml && q.informationHtml], ["Tips and cheats", q.tipsAndCheatsHtml], ["Credits", q.creditsHtml]]) if (has(h)) told.append(make("details", "", make("summary", "", t), text(h)));
  const r = q.releases[0], files = r.resources.filter(f => /\.qst$/i.test(f)), plays = make("div", files.length > 1 ? "plays many" : "plays");
  if (files.length > 1) plays.append(make("p", "", "This quest comes in " + files.length + " versions."));
  for (const f of files) {
    const b = make("button", files.length > 1 ? "play one" : "play", files.length > 1 ? "Play " + f.split("/").pop().replace(/\.qst$/i, "").replace(/_/g, " ") : "Play");
    b.onclick = () => { kept.set("played", [q.id, ...(kept.get("played") || []).filter(i => i !== q.id)].slice(0, 60)); kinds(); window.QuestPad?.play(files.length > 1 ? `${q.id}/${r.name}/${f}` : q.id, q.name); };
    plays.append(b);
  }
  parts.push(told, make("div", "go", back, plays));
  page.replaceChildren(...parts);
}
function where(same) {
  const q = quests.find(q => q.id === decodeURIComponent(location.hash.slice(1)));
  const at = scrollY;
  if (q) { if (!$("browse").hidden) scrolled = scrollY; one(q); } else { if (kind === KEPT && !quests.some(q => q.kept)) { kind = ALL; kinds(); } show(); }
  $("browse").hidden = !!q; $("quest").hidden = !q;
  if (!q) $("quest").replaceChildren();
  scrollTo(0, q ? same === true ? at : 0 : scrolled);
}

async function load() {
  $("none").hidden = true; $("count").textContent = "Loading quests";
  $("list").replaceChildren(...Array.from({ length: 12 }, () => make("div", "wait", make("div", "shot"), make("div", "line"))));
  const get = async o => { const r = await fetch(DATA + "manifest.json", o); if (!r.ok) throw new Error(r.status); return r.json(); };
  const own = JSON.parse(app?.kept?.() || "{}");
  let all;
  try { all = await get().catch(() => get({ cache: "force-cache" })); } catch (e) {
    console.error("browse: " + e);
    if (Object.keys(own).length) all = {};
  }
  if (!all) {
    const again = make("button", "plain", "Try again"); again.onclick = load;
    $("list").replaceChildren(); $("count").textContent = "";
    $("none").replaceChildren(make("h2", "", "The quest list didn't load"), make("p", "", "Check your internet connection, then try again. Quests you added yourself are on the first screen."), again);
    $("none").hidden = false; return;
  }
  quests = Object.values(all).filter(q => q.type === "quests" && (q.approval === true || q.approval === "auto") && q.releases?.[0]?.resources?.some(f => /\.qst$/i.test(f)));
  quests.length || (kind = KEPT);
  for (const [id, o] of Object.entries(own)) { let q = quests.find(q => q.id === id); if (q) settle(q, o); else quests.push(Object.assign(o, { kept: true })); }
  for (const q of quests) { q.find = plain(q.name + " " + authors(q)); q.added = day(q.dateAdded); }
  kinds(); show(); where();
  console.log("browse: " + quests.length + " quests");
}
$("sort").value = sort;
$("sort").onchange = () => { sort = $("sort").value; kept.set("sort", sort); show(); scrollTo(0, 0); };
let typing; $("search").oninput = () => { clearTimeout(typing); typing = setTimeout(() => { show(); scrollTo(0, 0); }, 120); };
$("search").onkeydown = e => { if (e.key === "Enter") e.target.blur(); };
addEventListener("hashchange", () => where());
load();
