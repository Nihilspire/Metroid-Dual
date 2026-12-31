"""A stand-in RetroAchievements server for tests/ra/jvm (never RA's own): HTTP on 127.0.0.1. Portrait of Ruin
Dual 0.30's.

python3 -I mockserver.py MOCKDIR WORKDIR PORTFILE
Answers POST /dorequest.php from MOCKDIR/<r>.json (achievementsets: achievementsets_<m>.json, none: 404
"Unknown game"); "@A@" in a reply is the request's achievement id. Every request is logged to
WORKDIR/requests.log as one JSON line (r, the form, the User-Agent, what was answered). Switches, files in WORKDIR:
  offline       every request's connection dropped with no answer
  offline_sets  only achievementsets dropped
  badtoken      a token login answered "expired_token" (401)
  status503     every request answered 503
  imagesbad     (0.34) pictures answered 200 with a page that isn't a PNG
startsession answers with the softcore unlocks awarded so far, as RA's own does; awardachievement's
AchievementsRemaining is what is left of that achievement's own set (core or bonus), as RA's (rc_client raises a set's
completion only on 0).
0.34: GET /Badge/<name>.png and /Images/<name>.png answer a made-up 64 x 64 PNG (one colour from the name, never RA's
pictures), logged with "get": the path; offline drops them too.
The port it took is written to PORTFILE."""
import glob
import json
import os
import re
import struct
import sys
import threading
import zlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs

MOCK, WORK, PORTFILE = sys.argv[1], sys.argv[2], sys.argv[3]
LOCK = threading.Lock()
AWARDED = set()
SET_OF = {}   # achievement id: the ids of its set
for _p in glob.glob(os.path.join(MOCK, 'achievementsets_*.json')):
    for _s in json.load(open(_p, encoding='utf-8')).get('Sets', []):
        _ids = frozenset(a['ID'] for a in _s.get('Achievements', []))
        for _i in _ids:
            SET_OF[_i] = _ids


def log(entry):
    with LOCK, open(os.path.join(WORK, 'requests.log'), 'a', encoding='utf-8') as f:
        f.write(json.dumps(entry) + '\n')


def on(name):
    return os.path.exists(os.path.join(WORK, name))


def made_up_png(seed):
    """64 x 64, a colour from the name: stands in for a badge."""
    h = zlib.crc32(seed.encode())
    rgb = bytes(((h >> 16) & 255, (h >> 8) & 255, h & 255))
    raw = b''.join(b'\x00' + rgb * 64 for _ in range(64))
    chunk = lambda t, d: struct.pack('>I', len(d)) + t + d + struct.pack('>I', zlib.crc32(t + d) & 0xffffffff)
    return (b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', 64, 64, 8, 2, 0, 0, 0))
            + chunk(b'IDAT', zlib.compress(raw)) + chunk(b'IEND', b''))


class H(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'

    def log_message(self, *a):
        pass

    def do_GET(self):
        entry = {'get': self.path, 'ua': self.headers.get('User-Agent', '')}
        m = re.fullmatch(r'/(Badge|Images)/([A-Za-z0-9_-]+)\.png', self.path)
        if not m:
            entry['answer'] = 404
            log(entry)
            return self.answer(404, b'{"Success":false,"Error":"GET not used"}')
        if on('offline'):
            entry['answer'] = 'dropped'
            log(entry)
            self.close_connection = True
            return
        entry['answer'] = 200
        log(entry)
        if on('imagesbad'):
            return self.answer(200, b'<html>' + b'not a picture ' * 8 + b'</html>', 'text/html')
        self.answer(200, made_up_png(self.path), 'image/png')

    def do_POST(self):
        n = int(self.headers.get('Content-Length') or 0)
        body = self.rfile.read(n).decode('utf-8', 'replace')
        form = {k: v[0] for k, v in parse_qs(body, keep_blank_values=True).items()}
        r = form.get('r', '')
        entry = {'path': self.path, 'r': r, 'form': form, 'ua': self.headers.get('User-Agent', ''),
                 'ctype': self.headers.get('Content-Type', '')}
        if self.path != '/dorequest.php':
            entry['answer'] = 404
            log(entry)
            return self.answer(404, b'{"Success":false,"Error":"no such page"}')
        if on('offline') or (r == 'achievementsets' and on('offline_sets')):
            entry['answer'] = 'dropped'
            log(entry)
            self.close_connection = True
            return
        if on('status503'):
            entry['answer'] = 503
            log(entry)
            return self.answer(503, b'<html>Service Unavailable</html>')
        status = 200
        if r == 'login2' and 't' in form and on('badtoken'):
            status, text = 401, ('{"Success":false,"Error":"The access token has expired. Please log in again.",'
                                 '"Code":"expired_token","Status":401}')
        elif r == 'startsession':
            with LOCK:
                ids = sorted(AWARDED)
            text = json.dumps({'Success': True, 'Unlocks': [{'ID': i, 'When': 1767268800} for i in ids],
                               'HardcoreUnlocks': [], 'ServerNow': 1767268800})
        else:
            if r == 'awardachievement':
                with LOCK:
                    AWARDED.add(int(form.get('a', '0')))
            name = 'achievementsets_%s.json' % form.get('m', '') if r == 'achievementsets' else r + '.json'
            p = os.path.join(MOCK, os.path.basename(name))
            if os.path.exists(p):
                text = open(p, encoding='utf-8').read().replace('@A@', form.get('a', '0'))
                if r == 'awardachievement':
                    a = int(form.get('a', '0'))
                    d = json.loads(text)
                    with LOCK:
                        d['AchievementsRemaining'] = len(SET_OF.get(a, frozenset()) - AWARDED)
                    text = json.dumps(d)
            else:
                status, text = 404, '{"Success":false,"Error":"Unknown game","Code":"not_found","Status":404}'
        entry['answer'] = status
        log(entry)
        self.answer(status, text.encode('utf-8'))

    def answer(self, status, data, ctype='application/json'):
        self.send_response(status)
        self.send_header('Content-Type', ctype)
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        self.wfile.write(data)


srv = ThreadingHTTPServer(('127.0.0.1', 0), H)
with open(PORTFILE, 'w') as f:
    f.write(str(srv.server_address[1]))
srv.serve_forever()
