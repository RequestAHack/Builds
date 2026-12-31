// The site's quests (data.zquestclassic.com, as web.zquestclassic.com lists them), to look through on a phone.
"use strict";
const DATA = "https://data.zquestclassic.com/", $ = id => document.getElementById(id);
const make = (tag, cls, ...inside) => { const e = document.createElement(tag); if (cls) e.className = cls; e.append(...inside); return e; };
const svg = (box, d) => { const s = document.createElementNS("http://www.w3.org/2000/svg", "svg"), p = document.createElementNS(s.namespaceURI, "path"); s.setAttribute("viewBox", box); s.setAttribute("aria-hidden", "true"); p.setAttribute("d", d); s.append(p); return s; };
const kept = { get: k => { try { return JSON.parse(localStorage.getItem(k)); } catch { return null; } }, set: (k, v) => { try { localStorage.setItem(k, JSON.stringify(v)); } catch { /* full */ } } };
const PLAYED = "Played", ALL = "All";
let quests = [], kind = ALL, sort = kept.get("sort") || "rating", scrolled = 0;

const votes = q => (q.rating?.distribution || []).reduce((a, b) => a + b, 0);
const score = q => votes(q) ? q.rating.score : -1;
const byName = (a, b) => a.name.localeCompare(b.name);
const authors = q => (q.authors || []).map(a => a.name).join(", ");
const picture = (q, i) => DATA + q.id + "/" + i.split("/").map(encodeURIComponent).join("/");
const day = s => Date.parse(s) || 0;
const plain = s => s.toLowerCase().normalize("NFD").replace(/[^\p{L}\p{N} ]/gu, "");

// Five hearts, each 14 wide, filled as far as the score goes.
const HEART = [0, 1, 2, 3, 4].map(i => `M${i * 14 + 2} 0h3v1h1v1h1v-1h1v-1h3v1h1v1h1v4h-1v1h-1v1h-1v1h-1v1h-1v1h-1v1h-1v-1h-1v-1h-1v-1h-1v-1h-1v-1h-1v-1h-1v-4h1v-1h1z`).join("");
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
  const t = make("button", "tile", shot(q), make("span", "name", q.name), make("span", "by", authors(q)), rated(q));
  t.onclick = () => { location.hash = q.id; };
  return t;
}

function show() {
  const words = plain($("search").value).split(" ").filter(Boolean), played = kept.get("played") || [];
  const l = quests.filter(q => (kind === ALL || (kind === PLAYED ? played.includes(q.id) : q.genre === kind)) && words.every(w => q.find.includes(w)));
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
  const all = [ALL, ...(kept.get("played")?.length ? [PLAYED] : []), ...Object.keys(n).filter(k => k !== "Other").sort((a, b) => n[b] - n[a]), ...(n.Other ? ["Other"] : [])];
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
  told.append(make("h1", "", q.name), make("span", "by", authors(q)), rated(q));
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
function where() {
  const q = quests.find(q => q.id === decodeURIComponent(location.hash.slice(1)));
  if (q) { if (!$("browse").hidden) scrolled = scrollY; one(q); } else if (kind === PLAYED) show();
  $("browse").hidden = !!q; $("quest").hidden = !q;
  if (!q) $("quest").replaceChildren();
  scrollTo(0, q ? 0 : scrolled);
}

async function load() {
  $("none").hidden = true; $("count").textContent = "Loading quests";
  $("list").replaceChildren(...Array.from({ length: 12 }, () => make("div", "wait", make("div", "shot"), make("div", "line"))));
  const get = async o => { const r = await fetch(DATA + "manifest.json", o); if (!r.ok) throw new Error(r.status); return r.json(); };
  let all;
  try { all = await get().catch(() => get({ cache: "force-cache" })); } catch (e) {
    console.error("browse: " + e);
    const again = make("button", "plain", "Try again"); again.onclick = load;
    $("list").replaceChildren(); $("count").textContent = "";
    $("none").replaceChildren(make("h2", "", "The quest list didn't load"), make("p", "", "Check your internet connection, then try again. Quests you added yourself are on the first screen."), again);
    $("none").hidden = false; return;
  }
  quests = Object.values(all).filter(q => q.type === "quests" && (q.approval === true || q.approval === "auto") && q.releases?.[0]?.resources?.some(f => /\.qst$/i.test(f)));
  for (const q of quests) { q.find = plain(q.name + " " + authors(q)); q.added = day(q.dateAdded); }
  kinds(); show(); where();
  console.log("browse: " + quests.length + " quests");
}
$("sort").value = sort;
$("sort").onchange = () => { sort = $("sort").value; kept.set("sort", sort); show(); scrollTo(0, 0); };
let typing; $("search").oninput = () => { clearTimeout(typing); typing = setTimeout(() => { show(); scrollTo(0, 0); }, 120); };
$("search").onkeydown = e => { if (e.key === "Enter") e.target.blur(); };
addEventListener("hashchange", where);
load();
