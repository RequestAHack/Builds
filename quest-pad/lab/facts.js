const { open, play } = require("./lab.js");
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=/questpad/t.qst", "t.qst");
  await g.p.addInitScript(() => {
    const P = WebGLRenderingContext.prototype, m = new Map(), t = P.texImage2D; window.__texSum = {};
    P.texImage2D = function (...a) { const x = this.getParameter(this.TEXTURE_BINDING_2D); if (x) { const w = a.length > 6 ? a[3] : 0, h = a.length > 6 ? a[4] : 0; m.set(x, w + "x" + h + "/" + a[2] + "/" + a[6] + "/" + a[7]); __texSum = {}; for (const v of m.values()) __texSum[v] = (__texSum[v] || 0) + 1; } return t.apply(this, a); };
  });
  await g.p.reload({ waitUntil: "domcontentloaded" }); await g.again();
  await play(g);
  const r = await g.p.evaluate(() => {
    const o = {}, t = (n, e) => { try { o[n] = String((0, eval)(e)).replace(/\s+/g, " ").slice(0, 2600); } catch (x) { o[n] = "!! " + x; } };
    t("now", "_emscripten_get_now"); t("clock", "typeof _clock_time_get=='undefined'?Object.keys(wasmImports).filter(k=>/clock|time|now/i.test(k)):_clock_time_get"); t("date", "typeof _emscripten_date_now=='undefined'?0:_emscripten_date_now");
    t("imports", "Object.keys(wasmImports).filter(k=>/clock|time|now|rand/i.test(k))");
    t("audio", "Object.entries(ASM_CONSTS).filter(([k,f])=>/audio/i.test(f)).map(([k,f])=>k+' '+f).join(' ## ')");
    t("getsrc", "GL.getNewId+' '+_glGenTextures+' '+(typeof _glGenFramebuffers=='undefined'?'':_glGenFramebuffers)"); t("gl", "GLctx.constructor.name+' '+GL.currentContext.version+' '+JSON.stringify(GL.currentContext.attributes||{})");
    const gl = GLctx, had = gl.getParameter(gl.TEXTURE_BINDING_2D), hf = gl.getParameter(gl.FRAMEBUFFER_BINDING);
    let att = 0, un = 0; for (const f of GL.framebuffers) if (f) { gl.bindFramebuffer(gl.FRAMEBUFFER, f); const x = gl.getFramebufferAttachmentParameter(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE); x === gl.TEXTURE ? att++ : un++; }
    gl.bindFramebuffer(gl.FRAMEBUFFER, hf); o.fbo = att + " with a texture, " + un + " without; bound " + (hf && hf.name) + " tex " + (had && had.name);
    o.sizes = JSON.stringify(Object.entries(window.__tex || {}).slice(0, 12)); o.total = JSON.stringify(window.__texSum);
    const files = []; const walk = d => { for (const n of FS.readdir(d)) { if (n[0] === "." || /^\/(proc|dev)/.test(d)) continue; const p = (d === "/" ? "" : d) + "/" + n; let s; try { s = FS.stat(p); } catch { continue; } if (FS.isDir(s.mode)) { if (files.length < 90) walk(p); } else files.push(p + ":" + s.size); } }; try { walk("/"); } catch (e) { files.push("" + e); } o.files = files.join(" ").slice(0, 3000);
    o.origin = performance.timeOrigin; return o;
  });
  for (const k in r) console.log("LAB", k, "=", r[k]);
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
