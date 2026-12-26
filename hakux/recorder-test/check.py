"""python3 check.py <folder of the videos> <log>: whether each is a whole video, seven seconds
long without its pause, with the flash and the beep together."""
import array, cmath, glob, json, math, os, re, subprocess, sys

folder, log = sys.argv[1], open(sys.argv[2], errors='replace').read()
bad = []


def out(*cmd):
    return subprocess.run(cmd, check=True, capture_output=True).stdout


def hum(pcm):
    """The game's quiet 400 Hz: (time, how much of it is missing, how far it has moved in ms) wherever it isn't steady."""
    k, r, was = 480, [], None                   # 10 ms: four of its waves
    for i in range(24000, len(pcm) - 24000, k):
        c = sum(pcm[i + j] * cmath.exp(-2j * math.pi * 400 * (i + j) / 48000) for j in range(k)) * 2 / k
        turn = cmath.phase(c / was) / (2 * math.pi) * 2.5 if was and abs(c) > 300 else 0
        if abs(c) < 1200 or abs(turn) > 0.1:
            r.append((round(i / 48000, 2), round(1 - abs(c) / 1500, 2), round(turn, 2)))
        was = c if abs(c) > 300 else was
    return r


def silent(pcm):
    """When (s) the hum is gone: 5 ms, two of its waves, without a peak. A mere shift isn't that."""
    k = 240
    return [round(i / 48000, 3) for i in range(24000, len(pcm) - 24000, k) if max(map(abs, pcm[i:i + k])) < 750]


def starts(times, on):
    r, was = [], True
    for t, x in zip(times, on):
        if x and not was:
            r.append(t)
        was = x
    return r


names = re.findall(r'RECTEST *: (\w+): saved true', log)
if 'live: live over, saved true' not in log or 'nobody: live over, saved false' not in log or 'secret' in log:
    bad.append('the live streams')
if not re.search(r'again: states \[.*LIVE, AGAIN, LIVE\]', log):
    bad.append('a lost connection not made again')
files = {re.sub(r' \d{4}-.*', '', os.path.basename(f)): f for f in glob.glob(folder + '/**/*.mp4', recursive=True)}
print('recorded:', names)
if glob.glob(folder + '/**/.pending*', recursive=True) or "couldn't be joined" in log:
    bad.append('pieces left over')
if 'FAILED' in log or 'DONE' not in log or 'none: saved false' not in log:
    bad.append('the run itself')
if len(names) < 13 or set(names) - set(files):
    bad.append(f'videos missing: {set(names) - set(files)}')
files.update({os.path.basename(f)[:-4]: f for f in glob.glob('live*.flv') + glob.glob('again*.flv')})
for n, f in sorted(files.items()):
    live = n.startswith(('live', 'again'))     # a stream: the pause is in it, in still pictures
    info = json.loads(out('ffprobe', '-v', 'error', '-count_frames', '-show_streams', '-show_format', '-of', 'json', f))
    v = next(s for s in info['streams'] if s['codec_type'] == 'video')
    a = next((s for s in info['streams'] if s['codec_type'] == 'audio'), None)
    length = float(info['format']['duration'])
    frames = int(v['nb_read_frames'])
    line = f"{n}: {v['codec_name']} {v.get('profile')} {v['width']}x{v['height']}, {frames} frames, {length:.2f} s, sound {a and a['codec_name']}"
    pts = [float(x) for x in out('ffprobe', '-v', 'error', '-select_streams', 'v', '-show_entries', 'frame=pts_time', '-of', 'csv=p=0', f).decode().replace(',', ' ').split()]
    w = out('ffmpeg', '-v', 'error', '-i', f, '-map', '0:v', '-fps_mode', 'passthrough', '-vf', 'scale=16:16', '-pix_fmt', 'gray', '-f', 'rawvideo', '-')
    flash = starts(pts, [sum(w[i * 256:i * 256 + 256]) > 200 * 256 for i in range(len(w) // 256)])
    if n.startswith('rewind'):                  # each picture's grey is its number (standin.c): none missing, none again, none late
        mean = [sum(w[i * 256:i * 256 + 256]) / 256 for i in range(len(w) // 256)]
        no = [None if m > 150 else round((m - 30) / 5) for m in mean]
        steps = [(round(pts[i + 1], 3), (no[i + 1] - no[i] + 8) % 16 - 8) for i in range(len(no) - 1) if None not in (no[i], no[i + 1])]
        usual = 1 if n == 'rewind_60' else 2
        odd = [s for s in steps if s[1] != usual]
        gaps = [round((y - x) * 1000) for x, y in zip(pts, pts[1:])]
        line += f"; pictures not in step {odd}, longest wait {max(gaps)} ms"
        # the joins are at 3.4 and 5.55 s; elsewhere the emulator itself may stall
        near = lambda t: min(abs(t - 3.45), abs(t - 5.62)) < 0.4
        if any(s < 0 or near(t) and s > (3 if usual == 1 else 5) for t, s in odd) or len(odd) > 25:   # at 30 the stand-in is up to a picture behind
            bad.append(f'{n}: its pictures jump')
        if any(near(y) and y - x > 0.06 for x, y in zip(pts, pts[1:])):
            bad.append(f'{n}: it hitches')
    if not (0.7 < length < 20 if live else 6.4 < length < 8.2):
        bad.append(f'{n}: {length} s long')
    if pts != sorted(pts) or max(y - x for x, y in zip(pts, pts[1:])) > 0.5:
        bad.append(f'{n}: times out of order, or a gap')
    if a:
        pcm = array.array('h', out('ffmpeg', '-v', 'error', '-i', f, '-map', '0:a', '-ac', '1', '-ar', '48000', '-f', 's16le', '-'))
        k = 240
        at = float(a['start_time'])
        beep = starts([at + i / 48000 for i in range(0, len(pcm), k)], [max(map(abs, pcm[i:i + k])) > 3000 for i in range(0, len(pcm), k)])
        beep = [b for i, b in enumerate(beep) if not i or b - beep[i - 1] > 0.2]  # not one's own echo as it ends
        off = [min((b - x for b in beep), key=abs) for x in flash if x < length - 0.15] if beep else []  # not one whose beep the end cuts off
        if n.startswith('voice'):
            off = off[1:]      # said as the microphone opened, before its noise was known
        line += f"; beeps after flashes by {[round(x * 1000) for x in off]} ms"
        # the game flashes and beeps each second of its own time: so must the video, over the menu's pause too
        if not live and n != 'live' and not n.startswith('voice') and len(beep) > 1:
            flash, beep = [[t for t in x if t > 0.2] for x in (flash, beep)]  # not one it began in
            apart = [max(abs(b - a - 1) for a, b in zip(x, x[1:])) for x in (flash, beep)]
            line += f"; over the pause {apart[0] * 1000:.0f} ms off in the picture, {apart[1] * 1000:.0f} in the sound"
            if apart[0] > 0.05 or apart[1] > 0.011:
                bad.append(f'{n}: the pause shows')
        if n not in ('mute',) and not n.startswith('voice'):
            h = hum(pcm)
            line += f"; hum not steady at {h}"
            if n.startswith('rewind') and silent(pcm):
                bad.append(f'{n}: its sound has a hole at {silent(pcm)}')
        if n == 'mute':
            if beep:
                bad.append('mute: not silent')
        elif len(off) < (3 if live else 5) or max(map(abs, off)) > 0.09:
            bad.append(f'{n}: picture and sound apart')
    else:
        bad.append(f'{n}: no sound')
    print(line)
print('\n'.join('BAD ' + b for b in bad) or 'all good')
sys.exit(bool(bad))
