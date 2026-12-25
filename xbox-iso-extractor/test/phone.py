import hashlib, os, re, subprocess, sys, time, zipfile
os.makedirs("screens", exist_ok=True)
PKG = "com.requestahack.xisoextract"
def adb(*a): return subprocess.run(["adb", *a], capture_output=True).stdout
shots = 0
def shot(name):
    global shots; shots += 1
    open(f"screens/{shots:02d}-{name}.png", "wb").write(adb("exec-out", "screencap", "-p"))
def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    x = adb("exec-out", "cat", "/sdcard/ui.xml").decode("utf8", "replace")
    r = []
    for m in re.finditer(r"<node [^>]*>", x):
        g = lambda k: (re.search(k + r'="([^"]*)"', m[0]) or [0, ""])[1]
        b = list(map(int, re.findall(r"\d+", g("bounds"))))
        r.append((g("text") or g("content-desc"), b, g("enabled")))
    return r
def find(pat, wait=25):
    end = time.time() + wait
    while time.time() < end:
        for t, b, e in nodes():
            if re.search(pat, t): return t, b
        time.sleep(1)
    shot("missing"); print("not found:", pat, [n[0] for n in nodes() if n[0]]); print(adb("logcat", "-d", "-s", "AndroidRuntime:E").decode()[-3000:]); sys.exit(1)
def tap(pat, wait=25):
    t, b = find(pat, wait); adb("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2)); time.sleep(1.5); return t
def sha(p): return hashlib.sha256(open(p, "rb").read()).hexdigest()
def ok(c, s):
    print("ok  " if c else "BAD ", s)
    if not c: shot("bad"); sys.exit(1)

adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity"); find("^Choose ISO$"); shot("start")
tap("^Choose ISO$")
if not any(re.search(r"game\.iso", n[0]) for n in nodes()):
    tap("^Show roots$"); tap("^Downloads$")
shot("picker"); tap(r"^game\.iso")
find("^Test Game$"); find(r"^default\.xbe$"); shot("open"); ok(True, "opens the ISO")
tap(r"^Save \.xbe files"); tap("^SAVE$|^Save$"); find(r"^Saved 2 \.xbe files"); shot("zip")
adb("pull", "/sdcard/Download/Test Game xbe.zip", "/tmp/x.zip")
z = zipfile.ZipFile("/tmp/x.zip"); ok(z.testzip() is None and sorted(z.namelist()) == ["Data/Second.XBE", "default.xbe", "file list.txt"], z.namelist())
ok(b"5000\tdefault.xbe\n" in z.read("file list.txt") and b"3145728\tmedia.bin\n" in z.read("file list.txt"), "the list")
ok(hashlib.sha256(z.read("default.xbe")).hexdigest() == sha("/tmp/game.iso.xbe"), "default.xbe is the same")
tap("^Extract everything$")
if not any(re.search("USE THIS FOLDER", n[0], re.I) for n in nodes()): shot("tree")
tap("(?i)^create new folder$|New folder"); adb("shell", "input", "text", "out"); time.sleep(1); tap("^OK$"); tap("(?i)^use this folder$"); tap("(?i)^allow$")
find("^Extracted 4 files"); shot("all")
l = adb("shell", "find", "/sdcard/", "-type", "d", "-name", "Test\\ Game").decode(); print(l)
top = [p for p in l.splitlines() if p.endswith("/Test Game")][0]
adb("pull", top, "/tmp/all")
ok(sha("/tmp/all/default.xbe") == sha("/tmp/game.iso.xbe") and os.path.getsize("/tmp/all/media.bin") == 3 << 20, "everything extracted")
ok(sorted(os.listdir("/tmp/all")) == ["Data", "Empty", "default.xbe", "media.bin"], "folders too")
tap("Data$"); find(r"^Second\.XBE$"); find("^Disc / Data$"); shot("folder"); tap(r"^Second\.XBE$"); tap("^Save this file$"); tap("^SAVE$|^Save$"); find(r"^Saved Second\.XBE")
adb("shell", "input", "keyevent", "4"); find("^Extract everything$"); ok(True, "one file, and back")
def pull(n, to): adb("pull", "/sdcard/Download/" + n, to); return open(to, "rb").read()
def listing(f): return subprocess.run(["java", "-cp", "/tmp/t", "com.requestahack.xisoextract.XisoTest", "list", "x", f], capture_output=True).stdout.decode()
def seek(pat):
    for k in range(6):
        for t, b, e in nodes():
            if re.search(pat, t) and b[3] - b[1] > 8: return tap(pat)
        adb("shell", "input", "swipe", "160", "480", "160", "250"); time.sleep(1.2)
    tap(pat, 3)
def top():
    time.sleep(2)
    for k in range(3): adb('shell', 'input', 'swipe', '160', '200', '160', '600'); time.sleep(1)
def downloads():
    if not any(re.search(r"^(Downloads?|Files in Downloads?)$", n[0]) for n in nodes()): tap("^Show roots$"); tap("^Downloads$")
# a mod
seek(r"^Add a mod"); downloads(); seek(r"^mod\.zip"); top(); find("^Mod added: 1 file replaced"); find("^Save modded ISO .2 files"); shot("mod")
seek(r"^media\.bin$"); tap("^Replace this file$"); downloads(); seek(r"^small\.bin"); top(); find(r"^media\.bin will be small\.bin"); find("^Save modded ISO .3 files"); [0]; shot("changed")
adb("shell", "input", "swipe", "160", "200", "160", "560"); time.sleep(1.2); tap("^Save modded ISO"); tap("^SAVE$|^Save$"); top(); find(r"^Saved Test Game .modded.\.iso")
pull("Test Game (modded).iso", "/tmp/modded.iso"); l = listing("/tmp/modded.iso"); print(l)
ok("7\tdefault.xbe" in l and "4\tmedia.bin" in l and "3\tData/New/one.txt" in l and "5000\tData/Second.XBE" in l, "the modded ISO")
# never over the ISO that's open: Android's picker offers its name
ok(hashlib.sha256(pull("game.iso", "/tmp/g2.iso")).hexdigest() == sha("/tmp/game.iso"), "the original is as it was")
adb("shell", "am", "force-stop", PKG); adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity"); find("^Choose ISO$"); shot("start2")
tap("^Pack a folder into an ISO$"); shot("pack-pick")
if not any(n[0] == "Test Game" for n in nodes()):
    if any(n[0] == "out" for n in nodes()): tap("^out$")
if any(n[0] == "Test Game" for n in nodes()): tap("^Test Game$")
tap("(?i)^use this folder$"); tap("(?i)^allow$"); shot("pack-name"); tap("^SAVE$|^Save$"); find(r"^Saved Test Game\.iso"); shot("packed")
pull("Test Game.iso", "/tmp/packed.iso") if b"Test Game.iso" in adb("shell", "ls", "/sdcard/Download/") else adb("pull", adb("shell", "find", "/sdcard/", "-name", "Test\\ Game.iso").decode().splitlines()[0], "/tmp/packed.iso")
l = listing("/tmp/packed.iso"); print(l); ok("5000\tdefault.xbe" in l and "3145728\tmedia.bin" in l and "5000\tData/Second.XBE" in l, "a folder packed")
tap("^Choose ISO$"); downloads(); seek(r"^game\.iso"); find("^Test Game$")
time.sleep(8); ok(b"FATAL" not in adb("logcat", "-d", "-s", "AndroidRuntime:E") and adb("shell", "pidof", PKG).strip(), "no crash")
adb("shell", "settings", "put", "system", "user_rotation", "1"); adb("shell", "settings", "put", "system", "accelerometer_rotation", "0"); time.sleep(3); find("^Test Game$"); shot("landscape")
adb("shell", "input", "swipe", "300", "250", "300", "40"); time.sleep(1); find(r"^media\.bin$"); shot("landscape-list"); ok(True, "on its side")
