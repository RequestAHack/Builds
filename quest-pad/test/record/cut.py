"""A live server that is lost after six seconds of a stream and is there again two later: again1.flv, again2.flv."""
import socket, subprocess, sys, threading, time


def server(name):
    return subprocess.Popen(['ffmpeg', '-v', 'error', '-y', '-listen', '1', '-i', 'rtmp://127.0.0.1:1946/app/testkey123', '-c', 'copy',
                             '-flush_packets', '1', name], stdin=subprocess.DEVNULL)


def pump(a, b):
    try:
        while d := a.recv(65536):
            b.sendall(d)
    except OSError:
        pass
    for s in (a, b):
        try:
            s.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass


def listen():
    s = socket.socket()
    s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    s.bind(('0.0.0.0', 1936))
    s.listen(1)
    return s


for name, seconds in ('again1.flv', 6), ('again2.flv', 60):
    p = server(name)
    time.sleep(1)
    l = listen()
    c, _ = l.accept()
    l.close()
    s = socket.create_connection(('127.0.0.1', 1946))
    threading.Thread(target=pump, args=(s, c), daemon=True).start()
    t = threading.Thread(target=pump, args=(c, s), daemon=True)
    t.start()
    t.join(seconds)
    for x in (c, s):
        try:
            x.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass
    p.wait(20)
    time.sleep(1)
