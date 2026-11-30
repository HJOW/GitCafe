# -*- coding: utf-8 -*-
"""GitCafe 웹 화면 시나리오 테스트.

WebProbe 가 띄운 실제 웹 화면에 브라우저처럼 요청을 보내 초기설정, 로그인, 화면 기능을 검사한다.
항목마다 PASS 또는 FAIL 을 출력하고, 끝에 WEB_FAILS=실패수 를 출력한다.

- 쿠키와 CSRF 토큰은 Client 객체가 브라우저처럼 관리한다.
- 접속자 IP 기준 차단을 검사하기 위해 127.0.0.1 외에 127.0.0.2, 127.0.0.3 에서도 접속한다.
- DB 확인과 설정 변경은 WebProbe 의 시험용 주소(/__probe/...)를 쓴다.

직접 실행하기보다 run-web-tests.sh 로 실행한다.
사용법: python web_test.py <포트> <GitCafe 데이터 디렉토리(.gitcafe)>
"""
import html, http.client, os, re, shutil, subprocess, sys, urllib.parse

PORT = int(sys.argv[1])
GITCAFE_DIR = sys.argv[2]
fails = 0

MASTER_ID = 'Admin_1'
MASTER_PW = 'master-pass-1'


def check(name, ok, detail=''):
    global fails
    print(('PASS ' if ok else 'FAIL ') + name + ((' : ' + str(detail)) if detail != '' else ''))
    if not ok:
        fails += 1


class Resp:
    """응답 하나. status, headers(http.client.HTTPMessage), body(str)."""

    def __init__(self, status, headers, body):
        self.status = status
        self.headers = headers
        self.body = body

    @property
    def location(self):
        return self.headers.get('Location')

    def header(self, name):
        return self.headers.get(name)

    def set_cookies(self):
        return self.headers.get_all('Set-Cookie') or []


class Client:
    """쿠키와 CSRF 토큰을 기억하는 간단한 브라우저 흉내. 리다이렉트는 따라가지 않는다."""

    def __init__(self, source_ip='127.0.0.1'):
        self.source_ip = source_ip
        self.cookies = {}
        self.csrf = None

    def request(self, method, path, form=None):
        conn = http.client.HTTPConnection('127.0.0.1', PORT, timeout=15, source_address=(self.source_ip, 0))
        headers = {'Host': '127.0.0.1:%d' % PORT}
        if self.cookies:
            headers['Cookie'] = '; '.join('%s=%s' % kv for kv in self.cookies.items())
        body = None
        if form is not None:
            body = urllib.parse.urlencode(form, encoding='utf-8')
            headers['Content-Type'] = 'application/x-www-form-urlencoded'
        conn.request(method, path, body=body, headers=headers)
        r = conn.getresponse()
        data = r.read().decode('utf-8', 'replace')
        conn.close()
        resp = Resp(r.status, r.msg, data)
        for sc in resp.set_cookies():
            name, _, rest = sc.partition('=')
            value = rest.split(';')[0]
            if 'Max-Age=0' in sc:
                self.cookies.pop(name, None)
            else:
                self.cookies[name] = value
        m = re.search(r'name="_csrf" value="([0-9a-f]{64})"', data)
        if m:
            self.csrf = m.group(1)
        return resp

    def get(self, path):
        return self.request('GET', path)

    def post(self, path, form=None, csrf=True):
        form = dict(form or {})
        if csrf and '_csrf' not in form and self.csrf:
            form['_csrf'] = self.csrf
        return self.request('POST', path, form)


def probe(path, **params):
    conn = http.client.HTTPConnection('127.0.0.1', PORT, timeout=15)
    conn.request('GET', path + '?' + urllib.parse.urlencode(params, encoding='utf-8'))
    r = conn.getresponse()
    data = r.read().decode('utf-8')
    conn.close()
    return data


def q(sql):
    """SELECT 결과를 문자열로 받는다. (열은 탭, 행은 줄바꿈)"""
    return probe('/__probe/query', sql=sql)


def q1(sql):
    """SELECT 결과의 첫 값을 받는다."""
    return q(sql).split('\n')[0].split('\t')[0]


def update(sql):
    return probe('/__probe/update', sql=sql)


def setting(key, value):
    return probe('/__probe/setting', key=key, value=str(value))


def add_user(user_id, nick, email, pw):
    return int(probe('/__probe/adduser', id=user_id, nick=nick, email=email, pw=pw))


def log_count(like, log_type=None):
    sql = "SELECT COUNT(*) FROM GC_LOG WHERE MESSAGE LIKE '%s'" % like.replace("'", "''")
    if log_type:
        sql += " AND LOG_TYPE = '%s'" % log_type
    return int(q1(sql))


def login(client, user_id, password, next_path=None):
    client.get('/login')
    form = {'userId': user_id, 'password': password}
    if next_path is not None:
        form['next'] = next_path
    return client.post('/login', form)


def logged_in_client(user_id, password, source_ip='127.0.0.1'):
    c = Client(source_ip)
    r = login(c, user_id, password)
    if r.status != 303 or 'GCSESSION' not in c.cookies:
        raise RuntimeError('로그인 실패: %s %s' % (user_id, r.status))
    c.get('/')
    return c


# =============================================================================================
def stage3():
    print('== 단계 3. 인증 / 세션 / 초기설정')
    anon = Client()

    # --- 초기설정 전 ---
    r = anon.get('/')
    check('초기설정 전 / -> /setup', r.status == 303 and r.location == '/setup', (r.status, r.location))
    r = anon.get('/login')
    check('초기설정 전 /login -> /setup', r.status == 303 and r.location == '/setup', r.location)
    r = anon.get('/static/css/gitcafe.css')
    check('초기설정 전 정적 리소스 허용', r.status == 200, r.status)
    r = anon.get('/static/js/gitcafe.js')
    check('공통 스크립트 제공', r.status == 200 and 'javascript' in (r.header('Content-Type') or ''), r.header('Content-Type'))
    r = anon.get('/git/abcd.git/info/refs?service=git-upload-pack')
    check('초기설정 전 git 주소는 503 텍스트', r.status == 503 and r.header('Content-Type').startswith('text/plain'), r.status)

    r = anon.get('/setup')
    check('초기설정 화면', r.status == 200 and 'name="userId"' in r.body and 'name="passwordConfirm"' in r.body
          and 'MASTER' in r.body and 'nickname' not in r.body, r.status)
    sc = ' '.join(r.set_cookies())
    check('로그인 전 CSRF 쿠키 (HttpOnly, SameSite=Lax) 와 폼 토큰 일치',
          'GCCSRF=' in sc and 'HttpOnly' in sc and 'SameSite=Lax' in sc and anon.cookies.get('GCCSRF') == anon.csrf, sc)
    csp = r.header('Content-Security-Policy') or ''
    check('CSP 헤더', "script-src 'self'" in csp and "frame-ancestors 'none'" in csp, csp)
    check('화면에 인라인 스크립트/스타일 없음', re.search(r'<script>|onclick=|onsubmit=| style="', r.body) is None, '')

    good = {'userId': MASTER_ID, 'password': MASTER_PW, 'passwordConfirm': MASTER_PW}
    r = anon.post('/setup', good, csrf=False)
    check('CSRF 토큰 없는 POST 는 403', r.status == 403, r.status)
    r = anon.post('/setup', dict(good, _csrf='0' * 64))
    check('CSRF 토큰이 틀린 POST 는 403', r.status == 403, r.status)
    other = Client()
    other.get('/setup')
    r = other.post('/setup', dict(good, _csrf=anon.csrf))
    check('다른 브라우저의 CSRF 토큰은 거부', r.status == 403, r.status)

    r = anon.post('/setup', {'userId': 'abc', 'password': MASTER_PW, 'passwordConfirm': MASTER_PW})
    check('짧은 ID 거부, 입력 값 유지', r.status == 200 and 'ID 는 영문' in r.body and 'value="abc"' in r.body, r.status)
    r = anon.post('/setup', {'userId': '"><b>x', 'password': MASTER_PW, 'passwordConfirm': MASTER_PW})
    check('잘못된 ID 를 다시 보여줄 때 이스케이프', 'value="&quot;&gt;&lt;b&gt;x"' in r.body and '"><b>x' not in r.body, '')
    r = anon.post('/setup', {'userId': MASTER_ID, 'password': 'short', 'passwordConfirm': 'short'})
    check('짧은 비밀번호 거부', '비밀번호는 8자 이상' in r.body, '')
    r = anon.post('/setup', {'userId': MASTER_ID, 'password': MASTER_PW, 'passwordConfirm': MASTER_PW + 'x'})
    check('비밀번호 확인 불일치 거부', '비밀번호 확인이 일치하지 않습니다' in r.body, '')
    check('실패한 초기설정은 테이블도 만들지 않음', q1("SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA='PUBLIC'") == '0', '')

    r = anon.post('/setup', good)
    check('초기설정 성공 -> /login?m=setup', r.status == 303 and r.location == '/login?m=setup', (r.status, r.location))
    check('테이블 9개 생성', q1("SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA='PUBLIC'") == '9', '')
    check('마스터 계정 (닉네임 MASTER, 이메일 없음)',
          q("SELECT USER_ID, NICKNAME, EMAIL, IS_MASTER FROM GC_USER") == MASTER_ID + '\tMASTER\tNULL\tTRUE\n', q("SELECT USER_ID, NICKNAME, EMAIL, IS_MASTER FROM GC_USER"))
    check('기본 게시판 2개', q("SELECT NAME FROM GC_BOARD ORDER BY SORT_ORDER") == '공지사항\n자유 게시판\n', '')
    check('기본 설정값 저장', q1("SELECT SETTING_VALUE FROM GC_SETTING WHERE SETTING_KEY='login.fail.max.count'") == '5', '')
    check('ADMIN 로그: 초기설정 완료', log_count('초기설정 완료%', 'ADMIN') == 1, '')

    r = anon.get('/setup')
    check('초기설정 후 /setup -> /login', r.status == 303 and r.location == '/login', r.location)
    r = anon.post('/setup', {'userId': 'other_admin', 'password': MASTER_PW, 'passwordConfirm': MASTER_PW})
    check('초기설정 후 POST /setup 은 무시', r.status == 303 and q1("SELECT COUNT(*) FROM GC_USER") == '1', '')
    r = anon.get('/')
    check('로그인 전 / -> /login', r.status == 303 and r.location == '/login', r.location)
    r = anon.get('/repo/abcd?x=1')
    check('로그인 전 다른 주소 -> /login?next=', r.status == 303 and r.location == '/login?next=%2Frepo%2Fabcd%3Fx%3D1', r.location)
    r = anon.post('/repo/new', {})
    check('로그인 전 POST -> /login', r.status == 303 and r.location == '/login', r.location)
    r = anon.get('/login?m=setup')
    check('초기설정 완료 안내', r.status == 200 and '초기설정이 완료되었습니다' in r.body, '')
    r = anon.get('/login?next=/repo/abcd')
    check('로그인 화면에 next 유지', 'name="next" value="/repo/abcd"' in r.body, '')
    r = anon.get('/login?next=//evil.example/')
    check('위험한 next 는 버림', 'name="next" value=""' in r.body, '')

    # --- 로그인 실패와 차단 ---
    add_user('user_two', '사용자둘', 'two@example.com', 'user-two-pass')
    a = Client('127.0.0.1')
    a.get('/login')
    r = a.post('/login', {'userId': '', 'password': ''})
    check('빈 입력 안내', '모두 입력해 주세요' in r.body, '')
    for i in range(4):
        r = a.post('/login', {'userId': MASTER_ID.lower(), 'password': 'wrong-%d' % i})
    check('비밀번호 4회 오류: 일반 안내, 입력 ID 유지', r.status == 200 and 'ID 또는 비밀번호가 올바르지 않습니다' in r.body
          and 'value="admin_1"' in r.body, '')
    r = a.post('/login', {'userId': MASTER_ID, 'password': 'wrong-5'})
    check('5회째 오류에 차단 안내', '로그인이 잠시 차단되었습니다' in r.body and '약 5분' in r.body, '')
    r = a.post('/login', {'userId': MASTER_ID, 'password': MASTER_PW})
    check('차단 중에는 맞는 비밀번호도 거부', '차단되었습니다' in r.body and 'GCSESSION' not in a.cookies, '')
    check('오입력 기록 5건 (차단 중 시도는 기록 안 함)', q1("SELECT COUNT(*) FROM GC_LOGIN_FAIL") == '5', '')
    check('오입력 기록에 ID, IP, 일시', q("SELECT DISTINCT USER_ID, CLIENT_IP FROM GC_LOGIN_FAIL") == MASTER_ID + '\t127.0.0.1\n'
          and q1("SELECT COUNT(*) FROM GC_LOGIN_FAIL WHERE FAILED_AT IS NULL") == '0', '')
    check('AUTH 로그: 실패 5, 차단 시작 1, 차단 중 시도 1',
          log_count('로그인 실패: 비밀번호%', 'AUTH') == 5 and log_count('로그인 차단 시작%', 'AUTH') == 1
          and log_count('로그인 차단: 차단 중%', 'AUTH') == 1, '')
    b = Client('127.0.0.2')
    r = login(b, MASTER_ID, MASTER_PW)
    check('ID 기준 차단: 다른 IP 에서도 차단', '차단되었습니다' in r.body, '')
    r = login(b, 'user_two', 'user-two-pass')
    check('다른 IP, 다른 ID 는 로그인 가능', r.status == 303 and 'GCSESSION' in b.cookies, r.status)
    r = login(Client('127.0.0.1'), 'user_two', 'user-two-pass')
    check('IP 기준 차단: 같은 IP 의 다른 ID 도 차단', '차단되었습니다' in r.body, '')
    c3 = Client('127.0.0.3')
    for i in range(7):
        r = login(c3, 'no_such_user', 'whatever-%d' % i)
    check('없는 ID 는 몇 번을 틀려도 차단 없음, 기록 없음', 'ID 또는 비밀번호가 올바르지 않습니다' in r.body
          and q1("SELECT COUNT(*) FROM GC_LOGIN_FAIL") == '5' and log_count('로그인 실패: 존재하지 않는 ID%') == 7, '')
    setting('login.fail.max.count', 2)
    c4 = Client('127.0.0.3')
    login(c4, 'user_two', 'bad-1')
    r = login(c4, 'user_two', 'bad-2')
    check('차단 횟수 설정(2회) 즉시 반영', '차단되었습니다' in r.body, '')
    setting('login.fail.max.count', 5)
    update('DELETE FROM GC_LOGIN_FAIL')
    r = login(Client('127.0.0.1'), MASTER_ID, MASTER_PW)
    check('기록이 지워지면 다시 로그인 가능', r.status == 303, r.status)

    # --- 로그인 성공 ---
    m = Client()
    r = login(m, MASTER_ID.upper(), MASTER_PW, '/repo/abcd?x=1')
    sc = ' '.join(r.set_cookies())
    check('로그인 성공 -> next 로 이동 (ID 대소문자 무시)', r.status == 303 and r.location == '/repo/abcd?x=1', (r.status, r.location))
    check('세션 쿠키 HttpOnly, SameSite=Lax', re.search(r'GCSESSION=[0-9a-f]{64}; Path=/; HttpOnly; SameSite=Lax', sc) is not None, sc)
    check('AUTH 로그: 로그인 성공', log_count('로그인 성공', 'AUTH') >= 2, '')
    for bad_next in ['//evil.example/x', 'http://evil.example/', '/\\evil']:
        r = login(Client(), MASTER_ID, MASTER_PW, bad_next)
        check('외부 next 는 무시: ' + bad_next, r.status == 303 and r.location == '/', r.location)
    r = m.get('/')
    check('로그인 후 홈: 닉네임과 로그아웃 버튼', r.status == 200 and 'MASTER' in r.body and 'action="/logout"' in r.body, r.status)
    check('로그인 후 CSRF 토큰은 세션 토큰 (로그인 전 쿠키와 다름)', m.csrf is not None and m.csrf != m.cookies.get('GCCSRF'), '')
    r = m.get('/login')
    check('로그인 상태로 /login -> /', r.status == 303 and r.location == '/', r.location)
    r = m.get('/no/such/page')
    check('로그인 후 없는 주소는 404', r.status == 404, r.status)

    fake = Client()
    fake.cookies['GCSESSION'] = 'f' * 64
    r = fake.get('/')
    check('없는 세션 쿠키 -> 로그인 화면, 쿠키 삭제', r.status == 303 and r.location == '/login'
          and any('GCSESSION=;' in s and 'Max-Age=0' in s for s in r.set_cookies()), r.set_cookies())

    # --- 로그아웃 ---
    sid = m.cookies['GCSESSION']
    r = m.post('/logout', {}, csrf=False)
    check('CSRF 없는 로그아웃은 403', r.status == 403, r.status)
    r = m.post('/logout', {'_csrf': m.cookies.get('GCCSRF', '')})
    check('로그인 전 CSRF 토큰으로는 로그아웃 불가', r.status == 403, r.status)
    r = m.get('/logout')
    check('GET /logout 은 405', r.status == 405, r.status)
    m.get('/')
    r = m.post('/logout', {})
    check('로그아웃 -> /login?m=logout, 쿠키 삭제', r.status == 303 and r.location == '/login?m=logout'
          and 'GCSESSION' not in m.cookies, (r.status, r.location))
    check('AUTH 로그: 로그아웃', log_count('로그아웃', 'AUTH') == 1, '')
    r = m.get('/login?m=logout')
    check('로그아웃 안내', '로그아웃했습니다' in r.body, '')
    m.cookies['GCSESSION'] = sid
    r = m.get('/')
    check('로그아웃한 세션 ID 는 다시 못 씀', r.status == 303 and r.location == '/login', r.location)

    # --- 잠긴 사용자 ---
    u2 = logged_in_client('user_two', 'user-two-pass')
    update("UPDATE GC_USER SET IS_LOCKED = TRUE WHERE USER_ID = 'user_two'")
    r = u2.get('/')
    check('로그인 중 잠기면 다음 요청에서 로그아웃', r.status == 303 and r.location == '/login', r.location)
    r = login(Client(), 'user_two', 'user-two-pass')
    check('잠긴 사용자는 맞는 비밀번호로도 로그인 불가', '잠긴 계정입니다' in r.body, '')
    r = login(Client(), 'user_two', 'wrong-password')
    check('잠긴 사용자라도 비밀번호가 틀리면 잠금 사실을 알리지 않음', '잠긴 계정' not in r.body and '올바르지 않습니다' in r.body, '')
    check('AUTH 로그: 잠긴 사용자 거부', log_count('로그인 거부: 잠긴%', 'AUTH') == 1, '')
    update("UPDATE GC_USER SET IS_LOCKED = FALSE WHERE USER_ID = 'user_two'")
    update('DELETE FROM GC_LOGIN_FAIL')


# =============================================================================================
SHELL_DIR = os.path.join(os.path.dirname(os.path.dirname(GITCAFE_DIR)), 'shell')


def guide_blocks(body):
    """정보수정 화면의 셸별 git 설정 명령을 {셸: 명령 문자열} 로 뽑는다."""
    blocks = {}
    for m in re.finditer(r'<pre class="gc-code" id="gc-cmd-\w+" data-shell="(\w+)"><code>(.*?)</code></pre>', body, re.S):
        blocks[m.group(1)] = html.unescape(m.group(2))
    return blocks


def run_guide(shell, commands, server):
    """안내 명령(clone 줄 제외)을 실제 셸에서 두 번 실행하고, 임시 git 설정의 결과를 돌려준다.

    실제 사용자의 git 설정을 건드리지 않도록 GIT_CONFIG_GLOBAL 로 임시 파일을 쓴다.
    시스템 설정(Git for Windows 의 credential.helper=manager)은 그대로 두어, 안내 명령이 그것을 막는지도 확인한다.
    """
    d = os.path.join(SHELL_DIR, shell)
    os.makedirs(d, exist_ok=True)
    cfg = os.path.join(d, 'gitconfig')
    lines = [line for line in commands.splitlines() if line and not line.startswith('git clone')]
    env = dict(os.environ, GIT_CONFIG_GLOBAL=cfg, GIT_TERMINAL_PROMPT='0', GCM_INTERACTIVE='never')
    if shell == 'bash':
        path = os.path.join(d, 'cmds.sh')
        with open(path, 'w', encoding='utf-8', newline='\n') as f:
            f.write('\n'.join(lines) + '\n')
        args = [shutil.which('bash'), path.replace('\\', '/')]
    elif shell == 'powershell':
        path = os.path.join(d, 'cmds.ps1')
        with open(path, 'w', encoding='utf-8-sig', newline='\r\n') as f:
            f.write('\n'.join(lines) + '\n')
        args = [shutil.which('powershell'), '-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-File', path]
    else:
        path = os.path.join(d, 'cmds.cmd')
        with open(path, 'w', encoding='utf-8', newline='\r\n') as f:
            f.write('@echo off\nchcp 65001 > nul\n' + '\n'.join(lines) + '\n')
        args = [shutil.which('cmd'), '/c', path]
    outputs = []
    for _ in range(2):
        r = subprocess.run(args, env=env, capture_output=True, timeout=60)
        outputs.append(r.stdout.decode('utf-8', 'replace') + r.stderr.decode('utf-8', 'replace'))
    git = shutil.which('git')

    def get(*key_args):
        r = subprocess.run([git, 'config', '--file', cfg] + list(key_args), capture_output=True, timeout=30)
        return r.stdout.decode('utf-8').splitlines()

    fill = subprocess.run([git, 'credential', 'fill'], env=env, capture_output=True, timeout=30,
                          input=('protocol=http\nhost=%s\n\n' % server.split('//', 1)[1]).encode())
    cred = dict(line.split('=', 1) for line in fill.stdout.decode('utf-8').splitlines() if '=' in line)
    return {
        'name': get('--get', 'user.name'),
        'email': get('--get', 'user.email'),
        'helpers': get('--get-all', 'credential.%s.helper' % server),
        'cred': cred,
        'output': outputs,
    }


def stage4():
    print('== 단계 4. 대시보드 공통 / 정보수정')
    m = logged_in_client(MASTER_ID, MASTER_PW)
    r = m.get('/')
    check('네비게이션: 1레벨 메뉴 5개와 닉네임, 로그아웃 (마스터)', all(x in r.body for x in [
        '<summary>저장소</summary>', 'href="/repo/new">저장소 생성</a>', '<summary>커뮤니티</summary>',
        'href="/me">정보수정</a>', '<summary>관리</summary>', 'gc-nickname">MASTER<', 'action="/logout"']), '')
    check('관리 2레벨 메뉴 5개', all(('<a href="%s">%s</a>' % pair) in r.body for pair in [
        ('/admin/users', '사용자 관리'), ('/admin/repos', '저장소 관리'), ('/admin/boards', '게시판 관리'),
        ('/admin/settings', '기본 설정'), ('/admin/logs', '로그 조회')]), '')
    boards = [line.split('\t') for line in q("SELECT BOARD_NO, NAME FROM GC_BOARD ORDER BY SORT_ORDER").splitlines()]
    check('커뮤니티 2레벨 메뉴: 게시판 목록', all(('<a href="/board/%s">%s</a>' % (no, name)) in r.body for no, name in boards)
          and len(boards) == 2, boards)
    check('저장소가 없을 때 안내', '저장소가 없습니다.' in r.body, '')
    check('공지사항이 없으면 빈 공간', 'gc-notice-empty' in r.body and 'gc-notice-label' not in r.body, '')
    check('메뉴 펼침은 스크립트 없이 details 로 동작', r.body.count('<details class="gc-menu">') == 3, '')

    u2 = logged_in_client('user_two', 'user-two-pass')
    r = u2.get('/')
    check('일반 사용자에게는 관리 메뉴 없음', '<summary>관리</summary>' not in r.body and '/admin/' not in r.body
          and 'gc-nickname">사용자둘<' in r.body, '')
    for p in ['/admin', '/admin/users', '/admin/logs', '/admin/no_such']:
        r = u2.get(p)
        check('일반 사용자의 관리 주소 접근은 403: ' + p, r.status == 403, r.status)
    r = u2.post('/admin/users', {})
    check('일반 사용자의 관리 주소 POST 도 403', r.status == 403, r.status)
    r = m.get('/admin/users')
    check('마스터는 관리 화면 접근 (준비 중)', r.status == 200 and '사용자 관리' in r.body and '준비 중' in r.body, r.status)
    r = u2.get('/board/%s' % boards[1][0])
    check('게시판 메뉴 주소 (준비 중)', r.status == 200 and '준비 중' in r.body, r.status)

    # --- 저장소 메뉴: DB 에 직접 넣어 확인하고 지운다 ---
    master_no = q1("SELECT USER_NO FROM GC_USER WHERE IS_MASTER = TRUE")
    u2_no = q1("SELECT USER_NO FROM GC_USER WHERE USER_ID = 'user_two'")
    for repo_id, name, owner in [('menu_a', '<b>가</b>', master_no), ('menu_b', 'B 저장소', u2_no),
                                 ('menu_c', '권한 받은 저장소', master_no), ('menu_d', '남의 저장소', master_no)]:
        update("INSERT INTO GC_REPO (REPO_ID, NAME, OWNER_NO, CREATED_AT) VALUES ('%s', '%s', %s, NOW())" % (repo_id, name, owner))
    update("INSERT INTO GC_REPO_PERM (REPO_NO, USER_NO, PERM_TYPE, CREATED_AT) SELECT REPO_NO, %s, 'READ', NOW()"
           " FROM GC_REPO WHERE REPO_ID = 'menu_c'" % u2_no)
    r = m.get('/')
    check('마스터 저장소 메뉴: 모든 저장소, 소유자닉네임/이름, 이스케이프', all(x in r.body for x in [
        '<a href="/repo/menu_a">MASTER/&lt;b&gt;가&lt;/b&gt;</a>', '<a href="/repo/menu_b">사용자둘/B 저장소</a>',
        '<a href="/repo/menu_c">MASTER/권한 받은 저장소</a>', '<a href="/repo/menu_d">MASTER/남의 저장소</a>']), '')
    r = u2.get('/')
    check('일반 사용자 저장소 메뉴: 소유 + 권한 받은 저장소만', '/repo/menu_b"' in r.body and '/repo/menu_c"' in r.body
          and '/repo/menu_a"' not in r.body and '/repo/menu_d"' not in r.body and '저장소가 없습니다' not in r.body, '')
    update("DELETE FROM GC_REPO WHERE REPO_ID LIKE 'menu\\_%'")

    # --- 공지사항 ---
    notice_no, free_no = boards[0][0], boards[1][0]
    update("INSERT INTO GC_POST (BOARD_NO, TITLE, CONTENT, AUTHOR_NO, CREATED_AT, UPDATED_AT) VALUES"
           " (%s, '옛 공지', '옛 내용', %s, TIMESTAMP '2026-01-01 00:00:00', TIMESTAMP '2026-01-01 00:00:00')" % (notice_no, master_no))
    update("INSERT INTO GC_POST (BOARD_NO, TITLE, CONTENT, AUTHOR_NO, CREATED_AT, UPDATED_AT) VALUES"
           " (%s, '<i>새</i> 공지', '**중요**' || CHAR(10) || '둘째 줄' || CHAR(10) || '<script>alert(1)</script>'"
           " || CHAR(10) || '[링크](javascript:alert(1))', %s, DATEADD('MINUTE', -1, NOW()), NOW())" % (notice_no, master_no))
    update("INSERT INTO GC_POST (BOARD_NO, TITLE, CONTENT, AUTHOR_NO, CREATED_AT, UPDATED_AT) VALUES"
           " (%s, '자유글', '자유 내용', %s, NOW(), NOW())" % (free_no, master_no))
    r = u2.get('/')
    check('공지사항: 가장 최근 게시글 제목과 본문(Markdown)', '&lt;i&gt;새&lt;/i&gt; 공지' in r.body
          and '<strong>중요</strong>' in r.body and '<br>' in r.body and 'MASTER · ' in r.body, '')
    check('공지사항: HTML 원문과 위험한 링크는 무력화', '&lt;script&gt;alert(1)&lt;/script&gt;' in r.body
          and 'javascript:' not in r.body, '')
    check('공지사항: 옛 공지와 다른 게시판 글은 안 보임', '옛 공지' not in r.body and '자유글' not in r.body, '')
    update("UPDATE GC_POST SET AUTHOR_NO = NULL")
    r = u2.get('/')
    check('공지사항: 작성자가 삭제되었으면 (삭제된 사용자)', '(삭제된 사용자) · ' in r.body, '')
    update("DELETE FROM GC_POST")

    # --- 정보수정: 마스터 ---
    r = m.get('/me')
    check('마스터 정보수정: 닉네임은 바꿀 수 없음', r.status == 200 and 'name="nickname"' not in r.body
          and '마스터 관리자의 닉네임은 바꿀 수 없습니다' in r.body and MASTER_ID in r.body, r.status)
    check('토큰 없음 안내, 자리 표시 경고 (토큰, 이메일)', '발급된 토큰이 없습니다' in r.body
          and '{토큰}' in r.body and '{이메일}' in r.body and '토큰 발급</button>' in r.body, '')
    check('셸별 안내 명령 3벌', sorted(guide_blocks(r.body).keys()) == ['bash', 'cmd', 'powershell'], list(guide_blocks(r.body).keys()))
    r = m.post('/me/profile', {'nickname': 'HACKED', 'email': 'master@example.com'})
    check('마스터 이메일 저장, 닉네임은 MASTER 그대로', r.status == 303 and r.location == '/me'
          and q("SELECT NICKNAME, EMAIL FROM GC_USER WHERE IS_MASTER = TRUE") == 'MASTER\tmaster@example.com\n', '')
    r = m.get('/me')
    check('저장 안내는 한 번만', '정보를 저장했습니다' in r.body and '정보를 저장했습니다' not in m.get('/me').body, '')
    m.post('/me/profile', {'email': ''})
    check('마스터는 이메일을 비울 수 있음', q1("SELECT EMAIL FROM GC_USER WHERE IS_MASTER = TRUE") == 'NULL', '')
    m.post('/me/profile', {'email': 'master@example.com'})

    # --- 정보수정: 일반 사용자 ---
    add_user('user_three', '셋째', 'three@example.com', 'user-three-pass')
    add_user('user_four', 'Alpha', 'four@example.com', 'user-four-pass')
    u2.get('/me')
    cases = [
        ({'nickname': 'MASTER', 'email': 'two@example.com'}, 'MASTER 는 마스터 관리자 전용'),
        ({'nickname': 'master', 'email': 'two@example.com'}, 'MASTER 는 마스터 관리자 전용'),
        ({'nickname': "둘'째", 'email': 'two@example.com'}, '따옴표'),
        ({'nickname': '50%', 'email': 'two@example.com'}, '따옴표'),
        ({'nickname': '셋째', 'email': 'two@example.com'}, '이미 다른 사용자가 쓰고 있는 닉네임'),
        ({'nickname': 'ALPHA', 'email': 'two@example.com'}, '이미 다른 사용자가 쓰고 있는 닉네임'),
        ({'nickname': '사용자둘', 'email': 'MASTER@example.com'}, '이미 다른 사용자가 쓰고 있는 이메일'),
        ({'nickname': '사용자둘', 'email': 'bademail'}, '@ 기호가 하나'),
        ({'nickname': '사용자둘', 'email': ''}, '이메일은 4자 이상'),
        ({'nickname': '가', 'email': 'two@example.com'}, '닉네임은 2자 이상'),
    ]
    for form, expect in cases:
        r = u2.post('/me/profile', form)
        check('정보수정 거부: %s / %s' % (form['nickname'], form['email']), r.status == 200 and expect in r.body, expect)
    r = u2.post('/me/profile', {'nickname': '<b>x</b>', 'email': 'two@example.com'})
    check('거부된 입력 값은 이스케이프해서 다시 채움', 'value="&lt;b&gt;x&lt;/b&gt;"' in r.body and '<b>x</b>' not in r.body, '')
    r = u2.post('/me/profile', {'nickname': '새닉네임', 'email': 'two.new@example.com'}, csrf=False)
    check('CSRF 없는 정보수정은 403', r.status == 403, r.status)
    r = u2.post('/me/profile', {'nickname': ' 새닉네임 ', 'email': ' two.new@example.com '})
    check('정보수정 성공 (앞뒤 공백 정리)', r.status == 303 and q("SELECT NICKNAME, EMAIL FROM GC_USER WHERE USER_ID = 'user_two'")
          == '새닉네임\ttwo.new@example.com\n', q("SELECT NICKNAME, EMAIL FROM GC_USER WHERE USER_ID = 'user_two'"))
    r = u2.get('/')
    check('바뀐 닉네임이 상단 바에 바로 반영', 'gc-nickname">새닉네임<' in r.body, '')
    check('ADMIN 로그: 정보수정 (마스터 3번, 사용자 1번)', log_count('정보수정: 닉네임과 이메일%', 'ADMIN') == 4,
          log_count('정보수정: 닉네임과 이메일%', 'ADMIN'))

    # --- 비밀번호 변경 ---
    other = logged_in_client('user_two', 'user-two-pass', '127.0.0.2')
    u2.get('/me')
    r = u2.post('/me/password', {'currentPassword': 'wrong-pass', 'newPassword': 'new-pass-1234', 'newPasswordConfirm': 'new-pass-1234'})
    check('현재 비밀번호가 틀리면 거부, 오입력으로 기록', '현재 비밀번호가 올바르지 않습니다' in r.body
          and q1("SELECT COUNT(*) FROM GC_LOGIN_FAIL WHERE USER_ID = 'user_two'") == '1'
          and log_count('비밀번호 변경 실패%', 'AUTH') == 1, '')
    r = u2.post('/me/password', {'currentPassword': 'user-two-pass', 'newPassword': 'short', 'newPasswordConfirm': 'short'})
    check('짧은 새 비밀번호 거부', '비밀번호는 8자 이상' in r.body, '')
    r = u2.post('/me/password', {'currentPassword': 'user-two-pass', 'newPassword': 'new-pass-1234', 'newPasswordConfirm': 'new-pass-12345'})
    check('새 비밀번호 확인 불일치 거부', '새 비밀번호 확인이 일치하지 않습니다' in r.body, '')
    r = u2.post('/me/password', {'currentPassword': 'user-two-pass', 'newPassword': 'new-pass-1234', 'newPasswordConfirm': 'new-pass-1234'})
    check('비밀번호 변경 성공', r.status == 303 and r.location == '/me', (r.status, r.location))
    r = u2.get('/me')
    # 단계 3 에서 127.0.0.2 로 로그인한 세션도 남아 있으므로 닫힌 세션 수는 1개 이상이다.
    check('다른 세션은 로그아웃 안내, 지금 세션은 유지', r.status == 200
          and re.search(r'세션 [1-9][0-9]*개는 로그아웃', r.body) is not None, r.status)
    r = other.get('/')
    check('다른 곳의 세션은 로그아웃됨', r.status == 303 and r.location == '/login', r.location)
    check('새 비밀번호로 로그인', login(Client('127.0.0.3'), 'user_two', 'new-pass-1234').status == 303, '')
    check('옛 비밀번호로는 로그인 불가', '올바르지 않습니다' in login(Client('127.0.0.3'), 'user_two', 'user-two-pass').body, '')
    check('ADMIN 로그: 비밀번호 변경', log_count('정보수정: 비밀번호%', 'ADMIN') == 1, '')
    update('DELETE FROM GC_LOGIN_FAIL')

    # --- 토큰 ---
    r = u2.post('/me/token', {}, csrf=False)
    check('CSRF 없는 토큰 발급은 403', r.status == 403, r.status)
    r = u2.post('/me/token', {})
    tok1 = q1("SELECT TOKEN FROM GC_TOKEN WHERE USER_NO = %s" % u2_no)
    check('토큰 발급 -> /me#token, 64자 16진수', r.status == 303 and r.location == '/me#token'
          and re.fullmatch(r'[0-9a-f]{64}', tok1) is not None, (r.status, tok1))
    r = u2.get('/me')
    check('발급한 토큰 조회, 재발급 버튼(확인 창)', tok1 in r.body and '토큰을 발급했습니다' in r.body
          and 'data-confirm=' in r.body and '토큰 재발급</button>' in r.body and 'data-copy="gc-token"' in r.body, '')
    r = u2.post('/me/token', {})
    tok2 = q1("SELECT TOKEN FROM GC_TOKEN WHERE USER_NO = %s" % u2_no)
    r = u2.get('/me')
    check('토큰 재발급: 새 값, 이전 값은 사라짐', tok2 != tok1 and tok2 in r.body and tok1 not in r.body
          and '재발급했습니다' in r.body and q1("SELECT COUNT(*) FROM GC_TOKEN") == '1', '')
    check('ADMIN 로그: 토큰 발급, 재발급 (토큰 값은 기록 안 함)', log_count('토큰 발급', 'ADMIN') == 1
          and log_count('토큰 재발급', 'ADMIN') == 1
          and q1("SELECT COUNT(*) FROM GC_LOG WHERE MESSAGE LIKE '%%%s%%' OR DETAIL LIKE '%%%s%%'" % (tok2, tok2)) == '0', '')

    # --- git 설정 안내 명령: 내용 확인 후 실제 셸에서 실행 ---
    server = 'http://127.0.0.1:%d' % PORT
    blocks = guide_blocks(r.body)
    helper = '!f() { echo username=user_two; echo password=%s; }; f' % tok2
    key = 'credential.%s.helper' % server
    expected_bash = ("git config --global user.name '새닉네임'\n"
                     "git config --global user.email 'two.new@example.com'\n"
                     "git config --global --unset-all '%s'\n"
                     "git config --global --add '%s' \"\"\n"
                     "git config --global --add '%s' '%s'\n"
                     "git clone '%s/git/{저장소고유ID}.git'\n") % (key, key, key, helper, server)
    check('안내 명령 (bash) 내용: 사용자 값이 채워짐', blocks.get('bash') == expected_bash, blocks.get('bash'))
    check('안내 명령 (PowerShell): 빈 값 줄은 --%', ('git --% config --global --add ' + key + ' ""\n') in blocks.get('powershell', ''), '')
    check('안내 명령 (cmd): 큰따옴표', ('git config --global --add "%s" "%s"\n' % (key, helper)) in blocks.get('cmd', ''), '')
    if os.name == 'nt':
        shells = ['bash', 'powershell', 'cmd']
    else:
        shells = ['bash']
    for shell in shells:
        result = run_guide(shell, blocks[shell], server)
        ok = (result['name'] == ['새닉네임'] and result['email'] == ['two.new@example.com']
              and result['helpers'] == ['', helper]
              and result['cred'].get('username') == 'user_two' and result['cred'].get('password') == tok2)
        check('안내 명령을 %s 에서 두 번 실행: 이름/이메일, helper 2개, git credential fill 결과' % shell, ok,
              '' if ok else result)


# =============================================================================================
def final_checks():
    print('== 마무리 검사')
    check('ERROR 로그 없음', log_count('%', 'ERROR') == 0, q("SELECT MESSAGE FROM GC_LOG WHERE LOG_TYPE='ERROR'"))


try:
    stage3()
    stage4()
    final_checks()
except Exception as e:
    import traceback
    traceback.print_exc()
    check('테스트 실행 중 예외 없음', False, e)
print('WEB_FAILS=%d' % fails)
