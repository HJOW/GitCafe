# -*- coding: utf-8 -*-
"""GitCafe HTTP 서버를 원시 소켓으로 검증하는 테스트.

IntegrationProbe 가 띄운 테스트용 서버에 정상 요청과 비정상 요청을 직접 만들어 보내고,
항목마다 PASS 또는 FAIL 을 출력한다. 끝에 RAW_FAILS=실패수 를 출력한다.
curl 로는 만들 수 없는 요청(잘못된 요청 줄, 요청 밀수 시도, 파이프라인 등)과 한글 입력을 다룬다.

직접 실행하기보다 run-integration-tests.sh 로 실행한다.
사용법: python raw_http_test.py <포트> [slow]
  slow 를 붙이면 15초가 걸리는 keep-alive 대기 시간 검사도 한다.
"""
import socket, sys, time, threading, urllib.request, urllib.parse

PORT = int(sys.argv[1])
fails = 0


def check(name, ok, detail=''):
    global fails
    print(('PASS ' if ok else 'FAIL ') + name + ((' : ' + str(detail)) if detail != '' else ''))
    if not ok:
        fails += 1


def raw(data, timeout=5):
    s = socket.create_connection(('127.0.0.1', PORT))
    s.settimeout(timeout)
    buf = b''
    try:
        s.sendall(data)
    except OSError:
        buf += b'<<SENDFAIL>>'
    try:
        while True:
            d = s.recv(65536)
            if not d:
                break
            buf += d
    except socket.timeout:
        buf += b'<<TIMEOUT>>'
    except OSError:
        buf += b'<<RESET>>'
    s.close()
    return buf


def status(resp):
    try:
        return int(resp.split(b' ')[1])
    except Exception:
        return -1


def get(path):
    return urllib.request.urlopen('http://127.0.0.1:%d%s' % (PORT, path)).read().decode('utf-8')


H = b'Host: 127.0.0.1\r\n'
CLOSE = b'Connection: close\r\n'

# --- 한글 처리 ---
data = urllib.parse.urlencode([('name', '홍길동 & <b>'), ('tag', 'a'), ('tag', 'b')]).encode()
url = 'http://127.0.0.1:%d/form?q=%s&x=1' % (PORT, urllib.parse.quote('검색'))
body = urllib.request.urlopen(urllib.request.Request(url, data=data)).read().decode('utf-8').strip()
check('폼/쿼리 한글 UTF-8', body == 'form={name=[홍길동 & <b>], tag=[a, b]} q={q=[검색], x=[1]} one=홍길동 & <b>', body)
body = get('/repo/abcd/tree/src/' + urllib.parse.quote('한글 폴더') + '/a.txt')
check('경로 한글 디코딩', 'path=[src/한글 폴더/a.txt]' in body, body.strip())
r = raw(b'GET /repo/abcd/tree/' + '한글'.encode('utf-8') + b' HTTP/1.1\r\n' + H + CLOSE + b'\r\n')
check('인코딩 안 된 UTF-8 경로도 처리', 'path=[한글]' in r.decode('utf-8', 'replace'))
r = raw(b'GET /git/a.git/info/refs HTTP/1.1\r\n' + H + CLOSE + b'\r\n')
check('git 경로 오류는 텍스트', status(r) == 404 and b'text/plain' in r and r.decode('utf-8').endswith('저장소 없음'))
logs = get('/logs')
check('500 오류가 DB 로그에 기록', 'ERROR|ERROR|probeuser|127.0.0.1|요청 처리 중 오류: GET /boom|detail=true' in logs)

# --- 비정상 요청 ---
check('잘못된 요청 줄 -> 400', status(raw(b'GARBAGE\r\n\r\n')) == 400)
check('소문자 메소드 -> 400', status(raw(b'get / HTTP/1.1\r\n' + H + b'\r\n')) == 400)
check('HTTP/2.0 -> 505', status(raw(b'GET / HTTP/2.0\r\n' + H + b'\r\n')) == 505)
check('Host 없음(1.1) -> 400', status(raw(b'GET /repo/new HTTP/1.1\r\n\r\n')) == 400)
check('Host 없음(1.0) 허용 -> 200', status(raw(b'GET /repo/new HTTP/1.0\r\n\r\n')) == 200)
check('Host 에 이상한 문자 -> 400', status(raw(b'GET /repo/new HTTP/1.1\r\nHost: a<script>\r\n\r\n')) == 400)
check('Host 중복 -> 400', status(raw(b'GET /repo/new HTTP/1.1\r\nHost: a\r\nHost: b\r\n\r\n')) == 400)
check('.. 경로 -> 400', status(raw(b'GET /repo/../x HTTP/1.1\r\n' + H + b'\r\n')) == 400)
check('%2e%2e 경로 -> 400', status(raw(b'GET /repo/%2e%2e/x HTTP/1.1\r\n' + H + b'\r\n')) == 400)
check('잘못된 퍼센트 인코딩 -> 400', status(raw(b'GET /repo/%zz HTTP/1.1\r\n' + H + b'\r\n')) == 400)
check('잘못된 UTF-8 경로 -> 400', status(raw(b'GET /repo/%ff%fe HTTP/1.1\r\n' + H + b'\r\n')) == 400)
check('절대 주소 형식 요청 -> 200', status(raw(b'GET http://127.0.0.1/repo/new HTTP/1.1\r\n' + H + CLOSE + b'\r\n')) == 200)
check('CL + TE 동시 -> 400', status(raw(b'POST /echo HTTP/1.1\r\n' + H + b'Content-Length: 5\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n')) == 400)
check('CL 값 불일치 중복 -> 400', status(raw(b'POST /echo HTTP/1.1\r\n' + H + b'Content-Length: 5\r\nContent-Length: 6\r\n\r\nhello!')) == 400)
check('CL 음수 -> 400', status(raw(b'POST /echo HTTP/1.1\r\n' + H + b'Content-Length: -1\r\n\r\n')) == 400)
check('TE gzip -> 501', status(raw(b'POST /echo HTTP/1.1\r\n' + H + b'Transfer-Encoding: gzip\r\n\r\n')) == 501)
check('여러 줄 헤더 -> 400', status(raw(b'GET / HTTP/1.1\r\n' + H + b'X-A: 1\r\n  folded\r\n\r\n')) == 400)
check('콜론 없는 헤더 -> 400', status(raw(b'GET / HTTP/1.1\r\n' + H + b'BadHeader\r\n\r\n')) == 400)
check('헤더 이름에 공백 -> 400', status(raw(b'GET / HTTP/1.1\r\n' + H + b'Bad Name: 1\r\n\r\n')) == 400)
check('요청 줄 9KB -> 414', status(raw(b'GET /' + b'a' * 9000 + b' HTTP/1.1\r\n' + H + b'\r\n')) == 414)
check('헤더 한 줄 9KB -> 431', status(raw(b'GET / HTTP/1.1\r\n' + H + b'X-Big: ' + b'a' * 9000 + b'\r\n\r\n')) == 431)
many = b''.join(('X-%d: 1\r\n' % i).encode() for i in range(101))
check('헤더 101개 -> 431', status(raw(b'GET / HTTP/1.1\r\n' + H + many + b'\r\n')) == 431)
big = b''.join(('X-%d: ' % i).encode() + b'a' * 7000 + b'\r\n' for i in range(12))
check('헤더 합계 64KB 초과 -> 431', status(raw(b'GET / HTTP/1.1\r\n' + H + big + b'\r\n')) == 431)
r = raw(b'POST /echo HTTP/1.1\r\n' + H + b'Transfer-Encoding: chunked\r\n' + CLOSE + b'\r\nZZ\r\nhello\r\n0\r\n\r\n')
check('잘못된 chunk 크기 -> 400', status(r) == 400, r[:40])
r = raw(b'POST /echo HTTP/1.1\r\n' + H + b'Transfer-Encoding: chunked\r\n' + CLOSE + b'\r\n5\r\nhelloXX\r\n0\r\n\r\n')
check('chunk 끝 CRLF 누락 -> 400', status(r) == 400, r[:40])
r = raw(b'POST /echo HTTP/1.1\r\n' + H + b'Transfer-Encoding: chunked\r\n' + CLOSE + b'\r\n5;ext=1\r\nhello\r\n3\r\nabc\r\n0\r\nTrailer: x\r\n\r\n')
check('chunk 확장과 트레일러 허용', status(r) == 200 and b'len=8 ' in r, r[-60:])
check('앞에 빈 줄 2개 허용', status(raw(b'\r\n\r\nGET /repo/new HTTP/1.1\r\n' + H + CLOSE + b'\r\n')) == 200)
check('LF 만 쓰는 줄 끝 허용', status(raw(b'GET /repo/new HTTP/1.1\nHost: x\nConnection: close\n\n')) == 200)

# --- 연결 유지 / 파이프라인 ---
r = raw(b'GET /repo/new HTTP/1.1\r\n' + H + b'\r\n' + b'GET /repo/abcd HTTP/1.1\r\n' + H + b'\r\n'
        + b'GET /repo/wxyz HTTP/1.1\r\n' + H + CLOSE + b'\r\n')
check('파이프라인 3개 순서대로 응답', r.count(b'HTTP/1.1 200') == 3 and r.find(b'route=new') < r.find(b'id=abcd') < r.find(b'id=wxyz'))
r = raw(b'POST /noread HTTP/1.1\r\n' + H + b'Content-Length: 11\r\n\r\nhello world'
        + b'GET /repo/abcd HTTP/1.1\r\n' + H + CLOSE + b'\r\n')
check('안 읽은 본문을 버리고 다음 요청 처리', r.count(b'HTTP/1.1 200') == 2 and b'noread' in r and b'id=abcd' in r)
r = raw(b'POST /noread HTTP/1.1\r\n' + H + b'Transfer-Encoding: chunked\r\n\r\n5\r\nhello\r\n0\r\n\r\n'
        + b'GET /repo/abcd HTTP/1.1\r\n' + H + CLOSE + b'\r\n')
check('안 읽은 chunked 본문도 버리고 다음 요청 처리', r.count(b'HTTP/1.1 200') == 2 and b'id=abcd' in r)
r = raw(b'POST /noread HTTP/1.1\r\n' + H + b'Content-Length: 3000000\r\n\r\n' + b'x' * 3000000
        + b'GET /repo/abcd HTTP/1.1\r\n' + H + b'\r\n')
check('안 읽은 본문이 1MB 를 넘으면 연결 종료', r.count(b'HTTP/1.1 200') == 1 and b'id=abcd' not in r and b'<<TIMEOUT>>' not in r, r[-20:])
r = raw(b'GET /boom HTTP/1.1\r\n' + H + b'\r\n' + b'GET /repo/abcd HTTP/1.1\r\n' + H + b'\r\n')
check('500 뒤에는 연결 종료', status(r) == 500 and b'id=abcd' not in r and b'<<TIMEOUT>>' not in r)
r = raw(b'GET /repo/new HTTP/1.1\r\n' + H + CLOSE + b'\r\n')
check('Connection: close 요청 존중', b'Connection: close' in r)
r = raw(b'HEAD /repo/new HTTP/1.1\r\n' + H + CLOSE + b'\r\n')
check('HEAD 는 본문 없음', b'Content-Length: 10' in r and r.endswith(b'\r\n\r\n'), r[-30:])
r = raw(b'POST /noread HTTP/1.1\r\n' + H + b'Expect: 100-continue\r\nContent-Length: 50\r\n\r\n')
check('100-continue 대기 중 본문 없이 응답하면 Connection: close', status(r) == 200 and b'Connection: close' in r and b'100 Continue' not in r, r[:20])
s = socket.create_connection(('127.0.0.1', PORT))
s.sendall(b'POST /echo HTTP/1.1\r\n' + H + b'Content-Length: 100\r\n\r\nshort')
s.close()
time.sleep(0.3)
check('본문 도중 연결이 끊겨도 서버는 계속 동작', status(raw(b'GET /repo/new HTTP/1.1\r\n' + H + CLOSE + b'\r\n')) == 200)

# --- 동시 요청 ---
results = []


def worker():
    try:
        results.append(get('/repo/abcd').strip() == 'route=repo id=abcd')
    except Exception:
        results.append(False)


threads = [threading.Thread(target=worker) for _ in range(150)]
t0 = time.time()
for t in threads:
    t.start()
for t in threads:
    t.join()
check('동시 요청 150개', len(results) == 150 and all(results), '%d ok, %.2fs' % (sum(results), time.time() - t0))

# --- keep-alive 대기 시간 초과 (느린 테스트) ---
if len(sys.argv) > 2:
    s = socket.create_connection(('127.0.0.1', PORT))
    s.settimeout(25)
    s.sendall(b'GET /repo/new HTTP/1.1\r\n' + H + b'\r\n')
    s.recv(65536)
    t0 = time.time()
    try:
        closed = s.recv(10) == b''
    except socket.timeout:
        closed = False
    el = time.time() - t0
    check('유휴 keep-alive 연결은 약 15초 뒤 종료', closed and 13 < el < 18, '%.1fs' % el)

print('RAW_FAILS=%d' % fails)
