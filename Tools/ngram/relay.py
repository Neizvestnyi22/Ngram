"""Between two emulators: gives numbers to messages and passes each one on to the other phone. Listens on this computer only."""
import json, socketserver, threading, time
lock = threading.Lock(); phones = {}; log = []; songs = {}; number = [950000]

class Phone(socketserver.StreamRequestHandler):
    def handle(self):
        me = None
        for raw in self.rfile:
            try: one = json.loads(raw)
            except ValueError: break
            with lock:
                kind = one.get('kind')
                if kind == 'hello':
                    me = one['me']; phones[me] = self.wfile; print('hello', me, flush=True)
                    continue
                if kind in ('send', 'sing') and not one.get('id'):
                    number[0] += 1; one['id'] = number[0]
                if kind == 'sing': songs[me] = one
                one['by'] = me; one['date'] = int(time.time())
                print(time.strftime('%H:%M:%S'), me, kind, one.get('id'), (one.get('text') or '')[:60].replace('\n', ' '), flush=True)
                if 'ask' in one: self.say(self.wfile, dict(answer=one['ask'], id=one.get('id')))
                for who, there in phones.items():
                    if who != me: self.say(there, one)
    def say(self, there, one):
        try: there.write((json.dumps(one) + '\n').encode())
        except OSError: pass

class Server(socketserver.ThreadingTCPServer):
    allow_reuse_address = True; daemon_threads = True
Server(('127.0.0.1', 8765), Phone).serve_forever()
