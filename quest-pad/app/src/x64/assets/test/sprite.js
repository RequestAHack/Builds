// The virtual phone's test only: gives the player of Panoply of Calatia the Sprite, which follows the mouse.
page; setInterval(() => {
  const m = Module.wasmMemory.buffer, u = new Uint8Array(m), w = new Uint32Array(m), p = w[2760548 >> 2], at = p && w[(p + 272) >> 2];
  if (at && w[(p + 276) >> 2] - at === 32 && !(u[at + 19] & 16)) { u[at + 19] |= 16; console.log("questpad: has the Sprite"); }
}, 1000);
