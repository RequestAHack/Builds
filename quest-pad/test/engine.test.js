const assert = require("assert"), { handle, runCheats } = require("../app/src/main/assets/ext/engine.js");
const memory = new WebAssembly.Memory({ initial: 512, maximum: 1024, shared: true }); // 32 MB
const dv = () => new DataView(memory.buffer);
handle({ op: "memory", memory });
const R = 0x123450, fbits = f => { const d = new DataView(new ArrayBuffer(4)); d.setFloat32(0, f); return d.getUint32(0); };
for (let i = 0; i < 5e6; i++) dv().setUint8(1024 + i * 5, i * 7);
for (const [item, set, vals] of [
  [3, v => dv().setUint8(R, v), [25, 30, 12]], [4, v => dv().setUint16(R, v, true), [250, 333, 77]],
  [5, v => dv().setInt32(R, v, true), [25, 30, 12]]]) {
  set(vals[0]);
  let r = handle({ op: "start", item, be: false });
  assert.equal(r.search[3], memory.buffer.byteLength * 8 / [1, 2, 4, 8, 16, 32][item]);
  r = handle({ op: "run", how: 0, value: vals[0] }); assert(r.search[3] >= 1);
  set(vals[1]); r = handle({ op: "run", how: 3, value: 0 });
  set(vals[2]); r = handle({ op: "run", how: 1, value: 0 });
  assert.deepEqual([r.search[3], r.page[1], r.page[4]], [1, R, vals[2]], "item " + item);
}
// unknown value, 8 bit: the first pass keeps far too many for a list
let r = handle({ op: "start", item: 3, be: false }); r = handle({ op: "run", how: 5, value: 0 });
assert.equal(r.search[3], memory.buffer.byteLength);
dv().setUint8(R, 99); r = handle({ op: "run", how: 6, value: 0 }); assert.deepEqual([r.search[3], r.page[1], r.page[3], r.page[4]], [1, R, 99, 99]);
dv().setUint8(R, 104); r = handle({ op: "run", how: 7, value: 5 }); assert.equal(r.search[3], 1);
r = handle({ op: "delete", unit: r.page[0] }); assert.equal(r.search[3], 0);
// float, big endian, bits
dv().setFloat32(R, 3.5, true); handle({ op: "start", item: 6, be: false }); r = handle({ op: "run", how: 0, value: fbits(3.5) | 0 });
dv().setFloat32(R, 2.25, true); r = handle({ op: "run", how: 1, value: 0 }); assert.deepEqual([r.search[3], r.page[1], r.page[4]], [1, R, fbits(2.25)]);
dv().setUint32(R, 0x01020304); handle({ op: "start", item: 5, be: true }); r = handle({ op: "run", how: 0, value: 0x01020304 }); assert.equal(r.page[1], R);
dv().setUint8(R, 0); handle({ op: "start", item: 0, be: false }); dv().setUint8(R, 4); r = handle({ op: "run", how: 6, value: 0 });
assert.deepEqual([r.search[3], r.page[1], r.page[2]], [1, R, 4]);
// cheats: set, add with repeat, a condition, a pointer, 4-bit
const cheat = o => { const w = Array(22).fill(0); Object.assign(w, { 0: 4, 1: 1, 3: 255, 6: 1, 7: 1 }, o); return w; };
const T = 0x200000; new Uint8Array(memory.buffer).fill(0, T, T + 1024); dv().setUint32(T, 0x300000, true); dv().setUint16(0x300010, 7, true); dv().setUint16(T + 100, 5, true); dv().setUint8(T + 300, 0xab);
handle({ op: "cheats", words: [
  cheat({ 4: R, 5: 999 }), cheat({ 1: 4, 4: R, 5: 1 }), cheat({ 4: T + 100, 5: 1 }), cheat({ 1: 2, 4: T + 200, 5: 3, 6: 4, 8: 1 }),
  cheat({ 4: T, 5: 55, 16: 1, 17: 0x10 }), cheat({ 0: 2, 3: 0xf0, 4: T + 300, 5: 3 }), cheat({ 1: 0, 4: T + 100, 5: 9 })].flat() });
runCheats(); handle({ op: "cheats", words: [] });
const g = a => dv().getUint16(a, true);
assert.deepEqual([g(R), g(T + 100), g(T + 200), g(T + 202), g(T + 206), g(0x300010), dv().getUint8(T + 300)], [999, 5, 3, 4, 6, 55, 0x3b]);
assert.deepEqual(handle({ op: "peek", at: memory.buffer.byteLength - 1, length: 2 }).bytes.length, 2);
handle({ op: "poke", at: T, bytes: [1, 2] }); assert.equal(g(T), 0x0201);
// memory that grew is searched too
memory.grow(16); r = handle({ op: "start", item: 5, be: false }); assert.equal(r.size, memory.buffer.byteLength);
console.log("engine: all passed");
