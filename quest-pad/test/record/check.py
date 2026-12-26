"""python3 check.py <videos>: of recordings made while the game flashes white and beeps for the first tenth of
each second of its own time: do both come together, and is a pause (cut out of a video, standing still in a
stream) one that nobody sees or hears? After hakuX Cheats' test of the same."""
import array, json, os, subprocess, sys

bad = []


def out(*cmd):
    return subprocess.run(cmd, check=True, capture_output=True).stdout


def starts(times, on):
    r, was = [], True
    for t, x in zip(times, on):
        if x and not was:
            r.append(t)
        was = x
    return r


for f in sys.argv[1:]:
    n = os.path.basename(f)
    live = n.endswith('.flv')
    try:
        info = json.loads(out('ffprobe', '-v', 'error', '-count_frames', '-show_streams', '-show_format', '-of', 'json', f))
        v = next(s for s in info['streams'] if s['codec_type'] == 'video')
        a = next(s for s in info['streams'] if s['codec_type'] == 'audio')
    except (subprocess.CalledProcessError, StopIteration, KeyError):
        bad.append(f'{n}: not a whole video')
        continue
    length = float(info['format']['duration'])
    pts = [float(x) for x in out('ffprobe', '-v', 'error', '-select_streams', 'v', '-show_entries', 'frame=pts_time', '-of', 'csv=p=0', f).decode().replace(',', ' ').split()]
    w = out('ffmpeg', '-v', 'error', '-i', f, '-map', '0:v', '-fps_mode', 'passthrough', '-vf', 'scale=16:16', '-pix_fmt', 'gray', '-f', 'rawvideo', '-')
    flash = starts(pts, [sum(w[i * 256:i * 256 + 256]) > 130 * 256 for i in range(len(w) // 256)])
    pcm = array.array('h', out('ffmpeg', '-v', 'error', '-i', f, '-map', '0:a', '-ac', '1', '-ar', '48000', '-f', 's16le', '-'))
    k = 240
    at = float(a['start_time'])
    beep = starts([at + i / 48000 for i in range(0, len(pcm), k)], [max(map(abs, pcm[i:i + k])) > 3000 for i in range(0, len(pcm), k)])
    beep = [t for i, t in enumerate(beep) if i == 0 or t - beep[i - 1] > 0.3]
    off = [min((b - x for b in beep), key=abs) for x in flash if x < length - 0.15] if beep else []
    print(f"CHECK {n}: {v['codec_name']} {v.get('profile')} {v['width']}x{v['height']}, {len(pts)} frames, {length:.2f} s, longest frame "
          f"{max(y - x for x, y in zip(pts, pts[1:])) * 1000:.0f} ms, sound {a['codec_name']} {a['sample_rate']}")
    print(f"CHECK   beeps after flashes by {[round(x * 1000) for x in off]} ms")
    print(f"CHECK   seconds between flashes {[round(y - x, 3) for x, y in zip(flash, flash[1:])]}")
    print(f"CHECK   seconds between beeps {[round(y - x, 3) for x, y in zip(beep, beep[1:])]}")
    if off:
        print(f"CHECK   in the middle {sorted(off)[len(off) // 2] * 1000:.0f} ms")
    if pts != sorted(pts):
        bad.append(f'{n}: times out of order ' + str([(x, y) for x, y in zip(pts, pts[1:]) if y < x][:5]))
    if len(off) < 3 or max(map(abs, off)) > 0.09:
        bad.append(f'{n}: picture and sound apart')
    if not live and any(abs(y - x - 1) > 0.03 for x, y in zip(beep[1:], beep[2:])):
        bad.append(f'{n}: a pause is heard')
    if not live and any(abs(y - x - max(1, round(y - x))) > 0.1 for x, y in zip(flash[1:], flash[2:])):
        bad.append(f'{n}: a pause is seen')
print('CHECK ' + ('; '.join('BAD ' + b for b in bad) or 'all good'))
