"""Loads the core like RetroArch does and plays a quest.
Usage: test_core.py core.so quest.qst system_dir save_dir out.png [frames]"""
import base64, ctypes as C, os, struct, sys, zlib
core, quest, sysd, saved, out = sys.argv[1:6]
N = int(sys.argv[6]) if len(sys.argv) > 6 else 900
L = C.CDLL(os.path.abspath(core))
class Var(C.Structure): _fields_ = [("key", C.c_char_p), ("value", C.c_char_p)]
class Msg(C.Structure): _fields_ = [("msg", C.c_char_p), ("frames", C.c_uint)]
class Game(C.Structure): _fields_ = [("path", C.c_char_p), ("data", C.c_void_p), ("size", C.c_size_t), ("meta", C.c_char_p)]
opts, keep = {}, [sysd.encode(), saved.encode()]
frame = [0]; last = [None]; shades = [0]; audio = [0]
def env(cmd, data):
    cmd &= 0xffff
    if cmd in (9, 31):
        C.cast(data, C.POINTER(C.c_char_p))[0] = keep[0 if cmd == 9 else 1]; return True
    if cmd == 6:
        print("ON-SCREEN MESSAGE:", C.cast(data, C.POINTER(Msg))[0].msg.decode(), flush=True); return True
    if cmd == 10: return True
    if cmd == 16:
        a = C.cast(data, C.POINTER(Var)); i = 0
        while a[i].key:
            opts[a[i].key] = a[i].value.split(b";", 1)[1].strip().split(b"|")[0]; i += 1
        return True
    if cmd == 15:
        v = C.cast(data, C.POINTER(Var)); val = opts.get(v[0].key)
        if val is None: return False
        v[0].value = val; return True
    if cmd == 17:
        C.cast(data, C.POINTER(C.c_bool))[0] = False; return True
    return False
def video(d, w, h, pitch):
    if d:
        b = C.string_at(d, pitch * h)
        last[0] = (w, h, b"".join(b[y*pitch:y*pitch+w*2] for y in range(h)))
def state(port, dev, idx, i):
    t = frame[0]
    return 1 if (i == 3 and t % 90 in range(5, 10)) or (i == 7 and t % 200 > 170) else 0
ENV = C.CFUNCTYPE(C.c_bool, C.c_uint, C.c_void_p)(env)
VID = C.CFUNCTYPE(None, C.c_void_p, C.c_uint, C.c_uint, C.c_size_t)(video)
AUD = C.CFUNCTYPE(None, C.c_int16, C.c_int16)(lambda a, b: None)
def batch(d, n):
    if any(C.string_at(d, n * 4)): audio[0] += 1
    return n
AUB = C.CFUNCTYPE(C.c_size_t, C.c_void_p, C.c_size_t)(batch)
POL = C.CFUNCTYPE(None)(lambda: None)
STA = C.CFUNCTYPE(C.c_int16, C.c_uint, C.c_uint, C.c_uint, C.c_uint)(state)
L.retro_set_environment(ENV); L.retro_set_video_refresh(VID); L.retro_set_audio_sample(AUD)
L.retro_set_audio_sample_batch(AUB); L.retro_set_input_poll(POL); L.retro_set_input_state(STA)
L.retro_init()
L.retro_load_game.restype = C.c_bool
ok = L.retro_load_game(C.byref(Game(quest.encode(), None, 0, None)))
print("LOAD RESULT:", ok, flush=True)
if not ok: os._exit(1)
seen = set()
def png():
    w, h, p = last[0]
    px = struct.unpack(f"<{w*h}H", p)
    raw = b"".join(b"\0" + b"".join(bytes(((c >> 11) << 3, (c >> 5 & 63) << 2, (c & 31) << 3)) for c in px[y*w:y*w+w]) for y in range(h))
    ch = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    return b"\x89PNG\r\n\x1a\n" + ch(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + ch(b"IDAT", zlib.compress(raw, 9)) + ch(b"IEND", b"")
for frame[0] in range(N):
    L.retro_run()
    if last[0]: seen.add(hash(last[0][2]))
    if frame[0] in (N // 3, 2 * N // 3, N - 1):
        d = png(); print("SHOT", frame[0], base64.b64encode(d).decode(), flush=True)
        open(out, "wb").write(d)
print("FRAMES", N, "different pictures", len(seen), "frames with sound", audio[0], flush=True)
os._exit(0 if len(seen) > 5 else 2)
