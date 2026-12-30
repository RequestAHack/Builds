// The virtual phone's test only: gives the player of Panoply of Calatia a full inventory, and says where the picture is.
page; setInterval(() => {
  const m = Module.wasmMemory.buffer, u = new Uint8Array(m), w = new Uint32Array(m), p = w[2760548 >> 2], at = p && w[(p + 272) >> 2];
  const r = Module.canvas.getBoundingClientRect(), d = devicePixelRatio, now = [r.left, r.top, r.width, r.height].map(v => (v * d).toFixed(1)).join(" ");
  if (now !== window.questpadWas) console.log("questpad: canvas " + (window.questpadWas = now));
  if (!at || w[(p + 276) >> 2] - at !== 32 || u[at + 6] & 64) return;
  for (const i of [54, 91, 97, 123, 131, 132, 133, 143, 158, 167, 169, 190, 10, 8, 24, 138, 12, 88]) u[at + (i >> 3)] |= 1 << (i & 7);
  console.log("questpad: has the items");
}, 1000);
