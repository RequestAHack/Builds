"""Prints the harness's raw 256x224 RGB565 pictures as base64 PNGs."""
import base64, glob, re, struct, zlib
ch = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
for f in sorted(glob.glob("shot_*.raw"), key=lambda n: [int(x) for x in re.findall(r"\d+", n)]):
    px = struct.unpack("<57344H", open(f, "rb").read())
    raw = b"".join(b"\0" + b"".join(bytes(((c >> 11) << 3, (c >> 5 & 63) << 2, (c & 31) << 3)) for c in px[y*256:y*256+256]) for y in range(224))
    png = b"\x89PNG\r\n\x1a\n" + ch(b"IHDR", struct.pack(">IIBBBBB", 256, 224, 8, 2, 0, 0, 0)) + ch(b"IDAT", zlib.compress(raw, 9)) + ch(b"IEND", b"")
    print("SHOT", f[5:-4], base64.b64encode(png).decode())
