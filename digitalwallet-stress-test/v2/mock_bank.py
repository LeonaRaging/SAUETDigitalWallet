# Ngân hàng giả cho I4. POST /charge, POST /payout -> 200, hoặc 503 theo tỉ lệ lỗi.
# Đổi hành vi khi đang chạy:  curl -X POST 'localhost:9090/admin?fail=0.5&delay_ms=2000'
# Về bình thường:              curl -X POST 'localhost:9090/admin?fail=0&delay_ms=0'
import json, random, time
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler
from urllib.parse import urlparse, parse_qs

state = {'fail': 0.0, 'delay_ms': 0}

class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        url = urlparse(self.path)
        self.rfile.read(int(self.headers.get('Content-Length') or 0))
        if url.path == '/admin':
            q = parse_qs(url.query)
            if 'fail' in q: state['fail'] = float(q['fail'][0])
            if 'delay_ms' in q: state['delay_ms'] = int(q['delay_ms'][0])
            return self.reply(200, state)
        if url.path in ('/charge', '/payout'):
            time.sleep(state['delay_ms'] / 1000)
            if random.random() < state['fail']:
                return self.reply(503, {'ok': False})
            return self.reply(200, {'ok': True})
        self.reply(404, {})

    def reply(self, code, body):
        data = json.dumps(body).encode()
        self.send_response(code)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, *args):   # không in log mỗi request
        pass

ThreadingHTTPServer(('0.0.0.0', 9090), Handler).serve_forever()

