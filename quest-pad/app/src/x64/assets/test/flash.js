// For the test on a virtual phone, in its build only: white and a 1 kHz beep for the first
// tenth of each second of the game's own time.
const d = document.createElement("div");
d.style.cssText = "position:fixed;inset:0;z-index:2147483647;background:#111";
document.documentElement.append(d);
(function frame() {
  d.style.background = page.gameTime() % 1000 < 100 ? "#fff" : "#111";
  requestAnimationFrame(frame);
})();
let at = null; // the game's time the next sample is for, by counting them
let main = null; // one of the two outputs beeps, the other is silent
page.sound(e => {
  if (e.target !== (main = main || e.target)) {
    for (let c = 0; c < e.outputBuffer.numberOfChannels; c++) e.outputBuffer.getChannelData(c).fill(0);
    return;
  }
  const b = e.outputBuffer, now = page.gameTime();
  if (at === null || Math.abs(now - at) > 200) { console.log("questpad: beep clock put right by " + (now - at)); at = now; }
  else at += (now - at) / 32; // the callbacks come unevenly: the mean of them
  for (let i = 0; i < b.length; i++) {
    const t = at + i * 1000 / b.sampleRate, v = t % 1000 < 100 ? 0.5 * Math.sin(t * 2 * Math.PI) : 0;
    for (let c = 0; c < b.numberOfChannels; c++) b.getChannelData(c)[i] = v;
  }
  at += b.length * 1000 / b.sampleRate;
});
console.log("questpad: flashing");
