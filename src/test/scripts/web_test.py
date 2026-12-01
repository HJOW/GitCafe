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
import base64, gzip, html, http.client, os, re, shutil, socket, subprocess, sys, urllib.parse

PORT = int(sys.argv[1])
GITCAFE_DIR = sys.argv[2]
fails = 0

MASTER_ID = 'Admin_1'
MASTER_PW = 'mstr6p'  # 비밀번호 최소 길이(6자) 그대로로 초기설정한다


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
        self.headers = {}

    def request(self, method, path, form=None):
        conn = http.client.HTTPConnection('127.0.0.1', PORT, timeout=15, source_address=(self.source_ip, 0))
        headers = {'Host': '127.0.0.1:%d' % PORT}
        headers.update(self.headers)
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


def dialog_html(body, dialog_id='gc-dialog-item'):
    """관리 화면의 레이어 팝업(dialog) 하나의 HTML 을 꺼낸다. 없으면 빈 문자열. (팝업은 겹쳐 들어가지 않는다)"""
    found = re.search(r'<dialog id="%s"[^>]*>.*?</dialog>' % re.escape(dialog_id), body, re.S)
    return found.group(0) if found else ''


def is_auto_dialog(html):
    """화면을 열자마자 열리는 팝업인지 확인한다."""
    return html.startswith('<dialog') and 'data-dialog-auto' in html[:html.index('>')]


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
    check('CSP 헤더', "script-src 'self';" in csp and "frame-ancestors 'none'" in csp, csp)
    check('CSP: 스타일과 글꼴은 GitCafe 와 Google Fonts 만', "style-src 'self' https://fonts.googleapis.com;" in csp
          and "font-src 'self' https://fonts.gstatic.com;" in csp and "default-src 'self';" in csp, csp)
    check('화면 틀: Google Fonts 글꼴 CSS 를 GitCafe CSS 보다 먼저 불러옴',
          0 <= r.body.find('href="https://fonts.googleapis.com/css2?family=Nanum+Gothic:wght@400;700;800&amp;family=Nanum+Gothic+Coding')
          < r.body.find('href="/static/css/gitcafe.css'), '')
    check('화면에 인라인 스크립트/스타일 없음', re.search(r'<script>|onclick=|onsubmit=| style="', r.body) is None, '')
    check('초기설정 비밀번호 칸은 6자 이상', 'name="password" required minlength="6"' in r.body
          and 'name="passwordConfirm" required minlength="6"' in r.body and '6자 이상 128자 이하' in r.body)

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
    check('짧은 비밀번호 거부 (5자)', '비밀번호는 6자 이상' in r.body, '')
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


def guide_blocks(body, scope='global'):
    """정보수정 화면의 셸별 git 설정 명령 중 한 등록 범위의 것을 {셸: 명령 문자열} 로 뽑는다.

    scope: global(모든 저장소 탭), clone(저장소 하나 탭의 clone -c 명령), local(저장소 하나 탭의 이미 받은 저장소 명령)
    """
    blocks = {}
    pattern = r'<pre class="gc-code" id="gc-cmd-%s-\w+" data-scope="%s" data-shell="(\w+)"><code>(.*?)</code></pre>' % (scope, scope)
    for m in re.finditer(pattern, body, re.S):
        blocks[m.group(1)] = html.unescape(m.group(2))
    return blocks


GUIDE_TABS = ('<input type="radio" class="gc-tab-input" name="gc-guide-scope" id="gc-guide-tab-global" value="global" checked>'
              '<label class="gc-tab" for="gc-guide-tab-global">%s</label>'
              '<input type="radio" class="gc-tab-input" name="gc-guide-scope" id="gc-guide-tab-repo" value="repo">'
              '<label class="gc-tab" for="gc-guide-tab-repo">%s</label>')


def guide_layout_ok(body):
    """Git 설정 안내가 탭 2개 뒤에 모든 저장소 패널(global 명령 3벌), 저장소 하나 패널(clone, local 명령 각 3벌) 순서인지 본다."""
    tabs = body.find(GUIDE_TABS % ('모든 저장소에 등록', '저장소 하나에만 등록'))
    global_panel = body.find('<div class="gc-tab-panel" id="gc-guide-global">')
    repo_panel = body.find('<div class="gc-tab-panel" id="gc-guide-repo">')
    if not 0 <= tabs < global_panel < repo_panel:
        return False
    for scope, start, end in [('global', global_panel, repo_panel), ('clone', repo_panel, len(body)),
                              ('local', repo_panel, len(body))]:
        if sorted(guide_blocks(body[start:end], scope).keys()) != ['bash', 'cmd', 'powershell']:
            return False
    return body.count('data-scope=') == 9


def shell_command(shell, lines, directory):
    """지정한 셸에 맞는 인코딩으로 스크립트를 써서 실행 인자를 반환한다."""
    if shell == 'bash':
        path = os.path.join(directory, 'cmds.sh')
        with open(path, 'w', encoding='utf-8', newline='\n') as f:
            f.write('\n'.join(lines) + '\n')
        args = [shutil.which('bash'), path.replace('\\', '/')]
    elif shell in ('powershell', 'pwsh'):
        path = os.path.join(directory, 'cmds.ps1')
        with open(path, 'w', encoding='utf-8-sig', newline='\r\n') as f:
            f.write('\n'.join(lines) + '\nexit $LASTEXITCODE\n')
        args = [shutil.which(shell), '-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-File', path]
    else:
        path = os.path.join(directory, 'cmds.cmd')
        with open(path, 'w', encoding='utf-8', newline='\r\n') as f:
            f.write('@echo off\nchcp 65001 > nul\n' + '\n'.join(lines) + '\n')
        args = [shutil.which('cmd'), '/c', path]
    return args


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
    args = shell_command(shell, lines, d)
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
    check('마스터는 관리 화면 접근', r.status == 200 and '사용자 목록' in r.body and '준비 중' not in r.body, r.status)
    r = u2.get('/board/%s' % boards[1][0])
    check('게시판 메뉴 주소: 게시판 목록 화면', r.status == 200 and '아직 게시글이 없습니다' in r.body, r.status)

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
    check('등록 범위 탭 2개(모든 저장소가 처음 선택됨)와 패널별 명령 (모든 저장소 3벌, 저장소 하나 clone/기존 저장소 각 3벌)',
          guide_layout_ok(r.body), '')
    check('저장소 하나 탭의 명령에도 자리 표시 (토큰, 이메일, 저장소고유ID)',
          all('{토큰}' in c and '{이메일}' in c for c in list(guide_blocks(r.body, 'clone').values())
              + list(guide_blocks(r.body, 'local').values()))
          and all('/git/{저장소고유ID}.git' in c for c in guide_blocks(r.body, 'clone').values()), '')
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
    r = u2.post('/me/password', {'currentPassword': 'wrong-pass', 'newPassword': 'np6six', 'newPasswordConfirm': 'np6six'})
    check('현재 비밀번호가 틀리면 거부, 오입력으로 기록', '현재 비밀번호가 올바르지 않습니다' in r.body
          and q1("SELECT COUNT(*) FROM GC_LOGIN_FAIL WHERE USER_ID = 'user_two'") == '1'
          and log_count('비밀번호 변경 실패%', 'AUTH') == 1, '')
    r = u2.post('/me/password', {'currentPassword': 'user-two-pass', 'newPassword': 'short', 'newPasswordConfirm': 'short'})
    check('짧은 새 비밀번호 거부', '비밀번호는 6자 이상' in r.body, '')
    r = u2.post('/me/password', {'currentPassword': 'user-two-pass', 'newPassword': 'np6six', 'newPasswordConfirm': 'np6six7'})
    check('새 비밀번호 확인 불일치 거부', '새 비밀번호 확인이 일치하지 않습니다' in r.body, '')
    r = u2.post('/me/password', {'currentPassword': 'user-two-pass', 'newPassword': 'np6six', 'newPasswordConfirm': 'np6six'})
    check('비밀번호 변경 성공', r.status == 303 and r.location == '/me', (r.status, r.location))
    r = u2.get('/me')
    # 단계 3 에서 127.0.0.2 로 로그인한 세션도 남아 있으므로 닫힌 세션 수는 1개 이상이다.
    check('다른 세션은 로그아웃 안내, 지금 세션은 유지', r.status == 200
          and re.search(r'세션 [1-9][0-9]*개는 로그아웃', r.body) is not None, r.status)
    r = other.get('/')
    check('다른 곳의 세션은 로그아웃됨', r.status == 303 and r.location == '/login', r.location)
    check('새 비밀번호로 로그인', login(Client('127.0.0.3'), 'user_two', 'np6six').status == 303, '')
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
    powershell = blocks.get('powershell', '')
    check('안내 명령 (PowerShell): 새 방식은 빈 문자열, 기존 방식은 --%',
          ("git config --global --add '%s' ''\n" % key) in powershell
          and ('git --% config --global --add ' + key + ' ""\n') in powershell)
    check('안내 명령 (cmd): 큰따옴표', ('git config --global --add "%s" "%s"\n' % (key, helper)) in blocks.get('cmd', ''), '')
    expected_clone = ("git clone \\\n"
                      "  -c 'user.name=새닉네임' \\\n"
                      "  -c 'user.email=two.new@example.com' \\\n"
                      "  -c '%s=' \\\n"
                      "  -c '%s=%s' \\\n"
                      "  '%s/git/{저장소고유ID}.git'\n") % (key, key, helper, server)
    clone_blocks = guide_blocks(r.body, 'clone')
    check('저장소 하나에만 등록: clone 명령 (bash) 내용', clone_blocks.get('bash') == expected_clone, clone_blocks.get('bash'))
    check('저장소 하나에만 등록: clone 명령의 줄 이음 기호 (PowerShell `, cmd ^)',
          clone_blocks.get('powershell', '').startswith('git clone `\n')
          and ("  -c '%s=' `\n" % key) in clone_blocks.get('powershell', '')
          and clone_blocks.get('cmd', '').startswith('git clone ^\n')
          and ('  -c "%s=%s" ^\n' % (key, helper)) in clone_blocks.get('cmd', ''), clone_blocks)
    expected_local = ''.join(line.replace('git config --global ', 'git config ') + '\n'
                             for line in expected_bash.splitlines() if not line.startswith('git clone'))
    local_blocks = guide_blocks(r.body, 'local')
    check('저장소 하나에만 등록: 이미 clone 한 저장소의 명령 (bash) 내용', local_blocks.get('bash') == expected_local,
          local_blocks.get('bash'))
    check('이미 clone 한 저장소의 명령에는 --global 과 clone 이 없음',
          all('--global' not in c and 'git clone' not in c for c in local_blocks.values()) and len(local_blocks) == 3, '')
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
PNG_1X1 = base64.b64decode('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==')
README_MD = ('# 프로젝트 제목\n\n본문 <script>alert(1)</script>\n\n'
             '[안내](docs/guide.md#sec) [밖으로](../outside.md) [외부](https://example.com/) [앵커](#top)'
             ' [한글](src/한글%20파일.txt) [폴더](./docs/)\n\n![로고](img/logo.png)\n\n'
             '| 기능 | 안내 |\n| --- | --- |\n| README | [파일](docs/guide.md) |\n')


def git_result(args, cwd=None, config=None, **extra_env):
    """테스트 쪽에서 격리된 설정으로 시스템 git 을 실행하고 출력과 종료 코드를 받는다."""
    os.makedirs(SHELL_DIR, exist_ok=True)
    empty = os.path.join(SHELL_DIR, 'empty.gitconfig')
    open(empty, 'a').close()
    env = dict(os.environ, GIT_CONFIG_GLOBAL=config or empty, GIT_CONFIG_NOSYSTEM='1', GIT_TERMINAL_PROMPT='0')
    env.update(extra_env)
    return subprocess.run([shutil.which('git'), '-c', 'core.autocrlf=false', '-c', 'user.name=Tester',
                           '-c', 'user.email=tester@example.com'] + args,
                          cwd=cwd, env=env, capture_output=True, timeout=120)


def run_git(args, cwd=None, config=None):
    """시스템 git 을 실행하고 실패하면 오류를 올린다."""
    r = git_result(args, cwd, config)
    if r.returncode != 0:
        raise RuntimeError('git %s 실패: %s' % (args, r.stderr.decode('utf-8', 'replace')))
    return r.stdout.decode('utf-8', 'replace')


def push_content(repo_dir):
    """작업 디렉토리에 여러 종류의 파일을 만들어 커밋하고 bare 저장소 디렉토리로 직접 push 한 뒤 pack 파일로 묶는다."""
    work = os.path.join(SHELL_DIR, 'work')
    shutil.rmtree(work, ignore_errors=True)
    os.makedirs(work)
    files = {
        'README.md': README_MD.encode('utf-8'),
        'docs/guide.md': '# 안내\n'.encode('utf-8'),
        'src/한글 파일.txt': '안녕하세요\n둘째 줄 <b>태그</b>\n'.encode('utf-8'),
        'sub/deep/x.txt': b'deep\n',
        'bin.dat': bytes([0, 1, 2, 3, 255, 0]) * 100,
        'big.txt': b'a' * (1024 * 1024 + 10),
        'img/logo.png': PNG_1X1,
        'img/x.svg': b'<svg xmlns="http://www.w3.org/2000/svg"><script>alert(1)</script></svg>',
        'empty.txt': b'',
        'crlf.txt': b'line1\r\nline2\r\n',
        'euckr.txt': '한글 EUC-KR'.encode('cp949'),
        'a#b%c d.txt': b'special\n',
    }
    for path, data in files.items():
        full = os.path.join(work, *path.split('/'))
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, 'wb') as f:
            f.write(data)
    run_git(['init', '-q', '-b', 'main'], cwd=work)
    run_git(['add', '-A'], cwd=work)
    run_git(['commit', '-q', '-m', '첫 커밋 <b>메시지</b>'], cwd=work)
    run_git(['push', '-q', repo_dir, 'main'], cwd=work)
    run_git(['--git-dir=' + repo_dir, 'repack', '-a', '-d', '-q'])


def enc(path):
    return urllib.parse.quote(path, safe='/')


def stage5():
    print('== 단계 5. 저장소 (웹)')
    u2 = logged_in_client('user_two', 'np6six')
    u3 = logged_in_client('user_three', 'user-three-pass')
    m = logged_in_client(MASTER_ID, MASTER_PW)
    repos_dir = os.path.join(GITCAFE_DIR, 'repos')

    # --- 저장소 생성 ---
    r = u2.get('/repo/new')
    check('저장소 생성 화면', r.status == 200 and all(('name="%s"' % n) in r.body for n in ['repoId', 'name', 'description']), r.status)
    bad = [
        ({'repoId': 'abc', 'name': '이름', 'description': ''}, '고유ID 는 영문'),
        ({'repoId': 'a-bcd', 'name': '이름', 'description': ''}, '고유ID 는 영문'),
        ({'repoId': '한글저장소', 'name': '이름', 'description': ''}, '고유ID 는 영문'),
        ({'repoId': 'x' * 41, 'name': '이름', 'description': ''}, '고유ID 는 영문'),
        ({'repoId': 'Proj_1', 'name': '가', 'description': ''}, '이름은 2자 이상'),
        ({'repoId': 'Proj_1', 'name': 'a&b', 'description': ''}, '&amp; ! @ % 기호'),
        ({'repoId': 'Proj_1', 'name': 'a!b', 'description': ''}, '&amp; ! @ % 기호'),
        ({'repoId': 'Proj_1', 'name': 'a@b', 'description': ''}, '&amp; ! @ % 기호'),
        ({'repoId': 'Proj_1', 'name': '50%', 'description': ''}, '&amp; ! @ % 기호'),
        ({'repoId': 'Proj_1', 'name': 'n' * 256, 'description': ''}, '255자 이하'),
        ({'repoId': 'Proj_1', 'name': '이름', 'description': 'd' * 4000}, '3999자 이하'),
    ]
    for form, expect in bad:
        r = u2.post('/repo/new', form)
        check('저장소 생성 거부: %s / %s' % (form['repoId'][:12], form['name'][:12]), r.status == 200 and expect in r.body, expect)
    r = u2.post('/repo/new', {'repoId': 'abc', 'name': '<b>이름</b>', 'description': '<i>설명</i>'})
    check('거부된 입력 값은 이스케이프해서 다시 채움', 'value="&lt;b&gt;이름&lt;/b&gt;"' in r.body and '&lt;i&gt;설명&lt;/i&gt;</textarea>' in r.body, '')
    check('거부되면 아무것도 만들지 않음', q1("SELECT COUNT(*) FROM GC_REPO") == '0' and os.listdir(repos_dir) == [], os.listdir(repos_dir))
    r = u2.post('/repo/new', {'repoId': 'Proj_1', 'name': 'x', 'description': ''}, csrf=False)
    check('CSRF 없는 저장소 생성은 403', r.status == 403, r.status)

    r = u2.post('/repo/new', {'repoId': ' Proj_1 ', 'name': ' <b>첫</b> 저장소 ', 'description': '설명 첫 줄\r\n<i>둘째</i> 줄'})
    check('저장소 생성 -> 저장소 페이지', r.status == 303 and r.location == '/repo/Proj_1', (r.status, r.location))
    bare = os.path.join(repos_dir, 'Proj_1.git')
    head = open(os.path.join(bare, 'HEAD')).read().strip() if os.path.isfile(os.path.join(bare, 'HEAD')) else ''
    check('bare 저장소 디렉토리 (기본 브랜치 main)', os.path.isdir(os.path.join(bare, 'objects')) and head == 'ref: refs/heads/main', head)
    check('DB 등록 (앞뒤 공백 정리, 줄바꿈 LF)', q("SELECT REPO_ID, NAME, DESCRIPTION FROM GC_REPO")
          == 'Proj_1\t<b>첫</b> 저장소\t설명 첫 줄\n<i>둘째</i> 줄\n', q("SELECT REPO_ID, NAME, DESCRIPTION FROM GC_REPO"))
    check('ADMIN 로그: 저장소 생성', log_count('저장소 생성: Proj_1', 'ADMIN') == 1, '')
    check('생성 안내', '저장소를 만들었습니다' in u2.get('/repo/Proj_1').body, '')
    r = u2.post('/repo/new', {'repoId': 'PROJ_1', 'name': '중복', 'description': ''})
    check('대소문자만 다른 고유ID 거부', '이미 사용 중인 고유ID' in r.body, '')
    os.makedirs(os.path.join(repos_dir, 'Orphan_1.git'))
    r = u2.post('/repo/new', {'repoId': 'Orphan_1', 'name': '남은 디렉토리', 'description': ''})
    check('DB 에 없는 디렉토리가 남아 있으면 거부', '남아 있어' in r.body and q1("SELECT COUNT(*) FROM GC_REPO") == '1', '')
    os.rmdir(os.path.join(repos_dir, 'Orphan_1.git'))

    # --- 빈 저장소 ---
    clone_url = 'http://127.0.0.1:%d/git/Proj_1.git' % PORT
    r = u2.get('/repo/Proj_1')
    check('빈 저장소 페이지: 제목, 설정 버튼(소유자), 설명, 안내, clone 주소', r.status == 200
          and '<h1 class="gc-repo-title"><a href="/repo/Proj_1">&lt;b&gt;첫&lt;/b&gt; 저장소</a></h1>' in r.body
          and 'href="/repo/Proj_1/settings/users">설정</a>' in r.body
          and '설명 첫 줄\n&lt;i&gt;둘째&lt;/i&gt; 줄' in r.body and '아직 커밋이 없습니다' in r.body
          and ('id="gc-clone-url">%s</code>' % clone_url) in r.body and 'git push -u origin main' in r.body, r.status)
    check('저장소 메뉴에 반영 (소유자닉네임/이름)', '<a href="/repo/Proj_1">새닉네임/&lt;b&gt;첫&lt;/b&gt; 저장소</a>' in r.body, '')
    r = u2.get('/repo/Proj_1/tree/src')
    check('빈 저장소의 하위 경로는 404', r.status == 404, r.status)

    # --- 내용 올리기 (테스트 쪽 시스템 git 으로 bare 디렉토리에 직접 push) ---
    push_content(bare)
    r = u2.get('/repo/Proj_1')
    body = r.body
    check('저장소 페이지: 브랜치, 최근 커밋(이스케이프)', r.status == 200 and '브랜치 <strong>main</strong>' in body
          and '첫 커밋 &lt;b&gt;메시지&lt;/b&gt;' in body and 'Tester' in body, r.status)
    names = re.findall(r'<td><a href="[^"]*">([^<]*)</a>', body)
    check('최상위 목록: 폴더 먼저, 그다음 파일 (이름 순서)', names == ['docs', 'img', 'src', 'sub', 'README.md',
          'a#b%c d.txt', 'big.txt', 'bin.dat', 'crlf.txt', 'empty.txt', 'euckr.txt'], names)
    check('목록 링크: 폴더는 tree, 파일은 blob, 특수문자 인코딩', 'href="/repo/Proj_1/tree/docs"' in body
          and 'href="/repo/Proj_1/blob/README.md"' in body and 'href="/repo/Proj_1/blob/a%23b%25c%20d.txt"' in body, '')
    order = [body.find('class="gc-card gc-files"'), body.find('id="gc-clone-url"'), body.find('class="gc-card gc-readme"')]
    check('순서: 파일 목록 → clone 주소 → README', -1 not in order and order == sorted(order), order)
    check('README 렌더링: 제목, HTML 원문 무력화', '<h1>프로젝트 제목</h1>' in body
          and '&lt;script&gt;alert(1)&lt;/script&gt;' in body and '<script>alert' not in body, '')
    check('README GFM 표: 제목 셀과 상대 링크', '<table>' in body and '<th>기능</th>' in body
          and re.search(r'<td><a [^>]*href="/repo/Proj_1/blob/docs/guide.md">파일</a></td>', body))
    check('README 상대 링크는 파일 화면으로', 'href="/repo/Proj_1/blob/docs/guide.md#sec"' in body
          and 'href="/repo/Proj_1/blob/src/%ED%95%9C%EA%B8%80%20%ED%8C%8C%EC%9D%BC.txt"' in body
          and 'href="/repo/Proj_1/blob/docs"' in body, '')
    check('README 의 저장소 밖 링크, 외부 링크, 앵커는 그대로', 'href="../outside.md"' in body
          and 'href="https://example.com/"' in body and 'href="#top"' in body, '')
    check('README 상대 이미지는 원본 주소로', 'src="/repo/Proj_1/raw/img/logo.png"' in body, '')

    # --- 폴더 ---
    r = u2.get('/repo/Proj_1/tree/src')
    check('폴더 화면: 경로 표시, 상위 폴더, 한글 파일 이름', r.status == 200 and 'class="gc-breadcrumb"' in r.body
          and '<strong>src</strong>' in r.body and 'href="/repo/Proj_1" title="상위 폴더">..</a>' in r.body
          and ('href="/repo/Proj_1/blob/%s">한글 파일.txt</a>' % enc('src/한글 파일.txt')) in r.body
          and 'id="gc-clone-url"' not in r.body and 'gc-readme' not in r.body, r.status)
    r = u2.get('/repo/Proj_1/tree/sub/deep')
    check('하위 폴더: 경로 링크와 상위 폴더', r.status == 200 and 'href="/repo/Proj_1/tree/sub">sub</a>' in r.body
          and 'href="/repo/Proj_1/tree/sub" title="상위 폴더">..</a>' in r.body and 'x.txt' in r.body, r.status)
    r = u2.get('/repo/Proj_1/tree/README.md')
    check('파일을 폴더 주소로 열면 파일 화면으로', r.status == 303 and r.location == '/repo/Proj_1/blob/README.md', r.location)
    r = u2.get('/repo/Proj_1/tree')
    check('빈 폴더 경로는 저장소 페이지로', r.status == 303 and r.location == '/repo/Proj_1', r.location)
    r = u2.get('/repo/Proj_1/tree/no/such')
    check('없는 폴더는 404', r.status == 404, r.status)

    # --- 파일 ---
    r = u2.get('/repo/Proj_1/blob/' + enc('src/한글 파일.txt'))
    check('텍스트 파일: 줄 번호, 이스케이프, 크기', r.status == 200
          and '<span class="gc-line">안녕하세요</span>\n<span class="gc-line">둘째 줄 &lt;b&gt;태그&lt;/b&gt;</span>' in r.body
          and '<strong>한글 파일.txt</strong>' in r.body
          and ('%d B' % len('안녕하세요\n둘째 줄 <b>태그</b>\n'.encode('utf-8'))) in r.body, r.status)
    r = u2.get('/repo/Proj_1/blob/crlf.txt')
    check('CRLF 파일은 줄 끝의 CR 제거', '<span class="gc-line">line1</span>\n<span class="gc-line">line2</span>\n</code>' in r.body, '')
    r = u2.get('/repo/Proj_1/blob/euckr.txt')
    check('UTF-8 이 아니면 MS949 로 읽기', '한글 EUC-KR' in r.body, '')
    r = u2.get('/repo/Proj_1/blob/bin.dat')
    check('바이너리 파일 안내', r.status == 200 and '바이너리 파일이라' in r.body and 'gc-line' not in r.body, '')
    r = u2.get('/repo/Proj_1/blob/big.txt')
    check('1MB 넘는 파일 안내', r.status == 200 and '1MB 초과' in r.body and '1.0 MB' in r.body, '')
    r = u2.get('/repo/Proj_1/blob/empty.txt')
    check('빈 파일 안내', '빈 파일입니다' in r.body, '')
    r = u2.get('/repo/Proj_1/blob/' + enc('a#b%c d.txt'))
    check('특수문자 파일 이름', r.status == 200 and 'special' in r.body, r.status)
    r = u2.get('/repo/Proj_1/blob/docs')
    check('폴더를 파일 주소로 열면 폴더 화면으로', r.status == 303 and r.location == '/repo/Proj_1/tree/docs', r.location)
    r = u2.get('/repo/Proj_1/blob/no_such.txt')
    check('없는 파일은 404', r.status == 404, r.status)
    for path in ['/repo/Proj_1/blob/../Proj_1.git/config', '/repo/Proj_1/blob/%2e%2e/x', '/repo/Proj_1/blob/a%2Fb', '/repo/Proj_1/blob/a\\b']:
        r = u2.get(path)
        check('경로 조작 거부: ' + path, r.status == 400, r.status)

    # --- 이미지 원본 ---
    conn = http.client.HTTPConnection('127.0.0.1', PORT, timeout=15)
    conn.request('GET', '/repo/Proj_1/raw/img/logo.png', headers={'Cookie': 'GCSESSION=' + u2.cookies['GCSESSION']})
    resp = conn.getresponse()
    data = resp.read()
    conn.close()
    check('이미지 원본 (image/png, 내용 일치, nosniff)', resp.status == 200 and resp.getheader('Content-Type') == 'image/png'
          and data == PNG_1X1 and resp.getheader('X-Content-Type-Options') == 'nosniff', resp.status)
    for path in ['/repo/Proj_1/raw/README.md', '/repo/Proj_1/raw/img/x.svg', '/repo/Proj_1/raw/img/none.png']:
        r = u2.get(path)
        check('이미지가 아니거나 없는 원본은 404: ' + path, r.status == 404, r.status)

    # --- 권한 ---
    for path in ['/repo/Proj_1', '/repo/Proj_1/tree/src', '/repo/Proj_1/blob/README.md', '/repo/Proj_1/raw/img/logo.png',
                 '/repo/Proj_1/settings', '/repo/Proj_1/settings/users', '/repo/Proj_1/settings/delete']:
        r = u3.get(path)
        check('권한 없는 사용자는 403: ' + path, r.status == 403, r.status)
    r = u3.post('/repo/Proj_1/settings/delete', {})
    check('권한 없는 사용자의 삭제 요청은 403', r.status == 403 and os.path.isdir(bare), r.status)
    r = u3.get('/')
    check('권한 없는 저장소는 메뉴에 없음', '/repo/Proj_1"' not in r.body, '')
    for path in ['/repo/No_Such_Repo', '/repo/a-b', '/repo/abc/tree/x']:
        r = u2.get(path)
        check('없는 저장소는 404: ' + path, r.status == 404, r.status)
    r = m.get('/repo/Proj_1')
    check('마스터는 소유자가 아니어도 읽기 가능, 설정 버튼은 없음', r.status == 200 and '/settings/users">설정</a>' not in r.body
          and '내 권한: 마스터 관리자' in r.body, r.status)
    r = m.get('/repo/Proj_1/settings/users')
    check('마스터도 소유자가 아니면 저장소 설정은 403', r.status == 403, r.status)

    # --- 저장소 설정 > 사용자 관리 ---
    r = u2.get('/repo/Proj_1/settings')
    check('설정 첫 화면은 사용자 관리', r.status == 303 and r.location == '/repo/Proj_1/settings/users', r.location)
    r = u2.get('/repo/Proj_1/settings/users')
    check('사용자 관리 화면: 돌아가기 버튼, 메뉴 2개, 빈 목록, 추가 칸', r.status == 200
          and 'href="/repo/Proj_1">저장소로 돌아가기</a>' in r.body and '>사용자 관리</a>' in r.body
          and '>저장소 삭제</a>' in r.body and '아직 권한을 받은 사용자가 없습니다' in r.body
          and 'action="/repo/Proj_1/settings/users/add"' in r.body, r.status)
    add_errors = [
        ({'userId': '', 'permType': 'READ'}, '추가할 사용자의 ID'),
        ({'userId': 'nobody_here', 'permType': 'READ'}, '인 사용자가 없습니다'),
        ({'userId': 'user_two', 'permType': 'READ'}, '소유자는 이미'),
        ({'userId': MASTER_ID.lower(), 'permType': 'READ'}, '마스터 관리자는 이미'),
        ({'userId': 'user_three', 'permType': 'ADMIN'}, '권한 종류를 골라'),
    ]
    for form, expect in add_errors:
        r = u2.post('/repo/Proj_1/settings/users/add', form)
        check('사용자 추가 거부: %s' % (form['userId'] or '(빈 값)'), r.status == 200 and expect in r.body, expect)
    r = u2.post('/repo/Proj_1/settings/users/add', {'userId': 'user_three', 'permType': 'READ'}, csrf=False)
    check('CSRF 없는 사용자 추가는 403', r.status == 403, r.status)
    r = u2.post('/repo/Proj_1/settings/users/add', {'userId': 'USER_THREE', 'permType': 'READ'})
    check('사용자 추가 (ID 대소문자 무시)', r.status == 303 and q1("SELECT PERM_TYPE FROM GC_REPO_PERM") == 'READ', r.status)
    r = u2.get('/repo/Proj_1/settings/users')
    u3_no = q1("SELECT USER_NO FROM GC_USER WHERE USER_ID = 'user_three'")
    check('목록에 추가한 사용자 (ID, 닉네임, 권한 선택, 삭제 확인)', 'user_three' in r.body and '셋째' in r.body
          and '<option value="READ" selected>읽기 전용</option>' in r.body and 'data-confirm="user_three 사용자의 권한을 철회할까요?"' in r.body
          and ('name="userNo" value="%s"' % u3_no) in r.body and '읽기 전용 권한을 주었습니다' in r.body, '')
    r = u2.post('/repo/Proj_1/settings/users/add', {'userId': 'user_three', 'permType': 'PUSH'})
    check('이미 있는 사용자는 다시 추가하지 않음', '이미 목록에 있는 사용자' in r.body, '')
    r = u3.get('/repo/Proj_1')
    check('읽기 전용 사용자: 저장소 보기 가능, 설정 버튼 없음, 메뉴에 표시', r.status == 200 and '내 권한: 읽기 전용' in r.body
          and '/settings/users">설정</a>' not in r.body and '<a href="/repo/Proj_1">' in r.body, r.status)
    check('읽기 전용 사용자도 저장소 설정은 403', u3.get('/repo/Proj_1/settings/users').status == 403, '')
    r = u2.post('/repo/Proj_1/settings/users/update', {'userNo': u3_no, 'permType': 'PUSH'})
    check('권한 종류 변경 (푸시 허용)', r.status == 303 and q1("SELECT PERM_TYPE FROM GC_REPO_PERM") == 'PUSH'
          and '내 권한: 푸시 허용' in u3.get('/repo/Proj_1').body, r.status)
    r = u2.post('/repo/Proj_1/settings/users/update', {'userNo': u3_no, 'permType': 'OWNER'})
    check('잘못된 권한 종류는 400', r.status == 400, r.status)
    r = u2.post('/repo/Proj_1/settings/users/update', {'userNo': 'abc', 'permType': 'READ'})
    check('잘못된 사용자 값은 400', r.status == 400, r.status)
    update("INSERT INTO GC_REPO_PERM (REPO_NO, USER_NO, PERM_TYPE, CREATED_AT) SELECT r.REPO_NO, u.USER_NO, 'READ', NOW()"
           " FROM GC_REPO r, GC_USER u WHERE r.REPO_ID = 'Proj_1' AND u.USER_ID IN ('%s', 'user_two')" % MASTER_ID)
    r = u2.get('/repo/Proj_1/settings/users')
    check('목록에는 소유자와 마스터가 나오지 않음', r.body.count('name="userNo"') == 2 and MASTER_ID not in r.body
          and '>user_two<' not in r.body, r.body.count('name="userNo"'))
    update("DELETE FROM GC_REPO_PERM WHERE USER_NO <> %s" % u3_no)
    r = u2.post('/repo/Proj_1/settings/users/remove', {'userNo': u3_no})
    check('권한 철회', r.status == 303 and q1("SELECT COUNT(*) FROM GC_REPO_PERM") == '0'
          and u3.get('/repo/Proj_1').status == 403, r.status)
    r = u2.post('/repo/Proj_1/settings/users/remove', {'userNo': u3_no})
    r = u2.get('/repo/Proj_1/settings/users')
    check('목록에 없는 사용자 철회는 안내만', '목록에 없는 사용자입니다' in r.body, '')
    check('ADMIN 로그: 권한 추가, 변경, 철회', log_count('저장소 권한 추가: Proj_1 / USER_THREE%', 'ADMIN') == 1
          and log_count('저장소 권한 변경: Proj_1 / user_three / 푸시 허용', 'ADMIN') == 1
          and log_count('저장소 권한 철회: Proj_1 / user_three', 'ADMIN') == 1, '')

    # --- 저장소 삭제 ---
    u2.post('/repo/Proj_1/settings/users/add', {'userId': 'user_three', 'permType': 'READ'})
    u2.get('/repo/Proj_1/blob/README.md')  # pack 파일을 연 뒤에도 지울 수 있는지 본다.
    r = u2.get('/repo/Proj_1/settings/delete')
    check('삭제 확인 화면', r.status == 200 and '되돌릴 수 없습니다' in r.body
          and 'action="/repo/Proj_1/settings/delete"' in r.body and 'href="/repo/Proj_1">취소</a>' in r.body, r.status)
    r = u2.post('/repo/Proj_1/settings/delete', {}, csrf=False)
    check('CSRF 없는 삭제는 403', r.status == 403 and os.path.isdir(bare), r.status)
    r = u2.post('/repo/Proj_1/settings/delete', {})
    check('삭제 -> 로그인 직후 화면', r.status == 303 and r.location == '/', (r.status, r.location))
    trash = os.path.join(GITCAFE_DIR, 'trash')
    check('삭제: 디렉토리, DB 행, 권한 행, 휴지통 모두 정리', not os.path.exists(bare)
          and q1("SELECT COUNT(*) FROM GC_REPO") == '0' and q1("SELECT COUNT(*) FROM GC_REPO_PERM") == '0'
          and (not os.path.isdir(trash) or os.listdir(trash) == []), os.listdir(trash) if os.path.isdir(trash) else '')
    r = u2.get('/')
    check('삭제 안내, 메뉴에서 사라짐', '을(를) 삭제했습니다' in r.body and '/repo/Proj_1"' not in r.body, '')
    check('삭제한 저장소는 404', u2.get('/repo/Proj_1').status == 404, '')
    check('ADMIN 로그: 저장소 삭제', log_count('저장소 삭제: Proj_1', 'ADMIN') == 1, '')
    r = u2.post('/repo/new', {'repoId': 'proj_1', 'name': '다시 만든 저장소', 'description': ''})
    check('지운 고유ID 로 다시 만들기 (빈 저장소)', r.status == 303 and '아직 커밋이 없습니다' in u2.get('/repo/proj_1').body, r.status)

    # --- 파일 위치 ---
    home = os.path.dirname(GITCAFE_DIR)
    check('JGit 이 ~/.gitcafe 밖에 파일을 만들지 않음 (~/.config, ~/.gitconfig 없음)', sorted(os.listdir(home)) == ['.gitcafe'], os.listdir(home))


def git_http(path, credentials=None, method='GET', headers=None, body=None):
    """웹 세션 없이 Git 요청을 보내고 응답 본문을 바이트로 받는다."""
    headers = dict(headers or {})
    if credentials:
        value = base64.b64encode(('%s:%s' % credentials).encode('ascii')).decode('ascii')
        headers['Authorization'] = 'Basic ' + value
    conn = http.client.HTTPConnection('127.0.0.1', PORT, timeout=20)
    try:
        conn.request(method, path, body=body, headers=headers)
        response = conn.getresponse()
        return Resp(response.status, response.msg, response.read())
    finally:
        conn.close()


def stage6():
    print('== 단계 6. Git Smart HTTP')
    server = 'http://127.0.0.1:%d' % PORT
    path = '/git/proj_1.git'
    remote = server + path
    read = path + '/info/refs?service=git-upload-pack'
    write = path + '/info/refs?service=git-receive-pack'
    receive = path + '/git-receive-pack'
    owner = logged_in_client('user_two', 'np6six')
    guest = logged_in_client('user_three', 'user-three-pass')
    master = logged_in_client(MASTER_ID, MASTER_PW)

    owner_token = q1("SELECT TOKEN FROM GC_TOKEN JOIN GC_USER USING (USER_NO) WHERE USER_ID = 'user_two'")
    owner_auth = ('USER_TWO', owner_token)
    auth_failures = log_count('Git 인증 실패', 'AUTH')
    web_failures = q1('SELECT COUNT(*) FROM GC_LOGIN_FAIL')
    challenge = 'Basic realm="GitCafe"'
    r = owner.get(read)
    check('웹 세션이 있어도 Git Basic 인증 필요', r.status == 401 and r.header('WWW-Authenticate') == challenge
          and r.header('Content-Type').startswith('text/plain'), r.status)
    for label, credentials, headers in [
        ('잘못된 Base64', None, {'Authorization': 'Basic !!'}),
        ('잘못된 인증 방식', None, {'Authorization': 'Bearer ignored'}),
        ('없는 ID', ('nobody', owner_token), {}),
        ('웹 비밀번호', ('user_two', 'np6six'), {}),
        ('틀린 토큰', ('user_two', '0' * 64), {}),
        ('토큰 미발급', ('user_three', owner_token), {}),
    ]:
        r = git_http(read, credentials, headers=headers)
        check('Git 인증 거부: ' + label, r.status == 401 and r.header('WWW-Authenticate') == challenge, r.status)
    check('인증 없는 요청은 존재하지 않는 Git 경로에서도 401',
          git_http('/git/missing/info/refs').status == 401)
    check('인증한 뒤 없는 저장소는 404',
          git_http(read.replace('/proj_1.git/', '/missing.git/'), owner_auth).status == 404)
    check('지원하지 않는 서비스는 403',
          git_http(read.replace('git-upload-pack', 'unknown'), owner_auth).status == 403)
    check('잘못된 RPC 미디어 타입은 415',
          git_http(receive, owner_auth, method='POST', body=b'0000').status == 415)
    for service, route in [('git-upload-pack', read), ('git-receive-pack', write)]:
        r = git_http(route.replace('/proj_1.git/', '/PROJ_1.git/'), owner_auth)
        prefix = ('# service=' + service + '\n').encode('ascii')
        framed = ('%04x' % (len(prefix) + 4)).encode('ascii') + prefix + b'0000'
        check(service + ' 광고: MIME, pkt-line, flush, 캐시 금지', r.status == 200
              and r.header('Content-Type') == 'application/x-' + service + '-advertisement'
              and r.body.startswith(framed) and r.body.endswith(b'0000') and 'no-store' in r.header('Cache-Control'))
    r = git_http(read, owner_auth, headers={'Git-Protocol': 'version=1'})
    check('Git 프로토콜 v1 광고', r.status == 200 and b'000e' + b'version 1\n' in r.body)

    blocks = guide_blocks(owner.get('/me').body)
    shells = ['bash', 'powershell', 'cmd'] if os.name == 'nt' else ['bash']
    if os.name == 'nt' and shutil.which('pwsh'):
        shells.append('pwsh')
    for index, shell in enumerate(shells):
        directory = os.path.abspath(os.path.join(SHELL_DIR, 'smart-' + shell))
        os.makedirs(directory)
        config = os.path.join(directory, 'gitconfig')
        env = dict(os.environ, GIT_CONFIG_GLOBAL=config, GIT_TERMINAL_PROMPT='0', GCM_INTERACTIVE='never')
        guide_shell = 'powershell' if shell == 'pwsh' else shell
        setup_and_clone = blocks[guide_shell].replace('{저장소고유ID}', 'proj_1').splitlines()
        args = shell_command(shell, setup_and_clone[:-1], directory)
        result = subprocess.run(args, cwd=directory, env=env, capture_output=True, timeout=60)
        key = 'credential.%s.helper' % server
        helper = '!f() { echo username=user_two; echo password=%s; }; f' % owner_token
        configured = result.returncode == 0 and run_git(
            ['config', '--file', config, '--get-all', key]).splitlines() == ['', helper]
        check(shell + ' 안내 명령으로 빈 helper 와 GitCafe helper 등록', configured)
        if not configured:
            raise RuntimeError(shell + ' helper 설정 실패')
        args = shell_command(shell, setup_and_clone[-1:], directory)
        result = subprocess.run(args, cwd=directory, env=env, capture_output=True, timeout=60)
        clone = os.path.join(directory, 'proj_1')
        cloned = result.returncode == 0 and os.path.isdir(os.path.join(clone, '.git'))
        check(shell + ' 안내 명령으로 실제 clone', cloned,
              result.stderr.decode('utf-8', 'replace') if not cloned else '')
        if not cloned:
            raise RuntimeError(shell + ' clone 실패')
        note = os.path.join(clone, 'note.txt')
        if index:
            check(shell + ' clone 은 topic 브랜치와 이전 push 내용을 체크아웃',
                  run_git(['symbolic-ref', '--short', 'HEAD'], cwd=clone).strip() == 'topic'
                  and os.path.isfile(note))
        else:
            check('빈 저장소 clone 에 원격 참조와 체크아웃된 파일이 없음',
                  not run_git(['for-each-ref'], cwd=clone).strip() and sorted(os.listdir(clone)) == ['.git'])
        with open(note, 'w', encoding='utf-8', newline='\n') as f:
            f.write(shell + '\n')
        commands = ['git -C proj_1 switch --orphan topic'] if not index else []
        # 첫 클론의 추적 파일은 비어 있으므로 switch --orphan 은 새로 쓴 note.txt 를 유지한다.
        commands.extend(['git -C proj_1 add note.txt', 'git -C proj_1 commit -m ' + shell,
                         'git -C proj_1 push -u origin topic'])
        args = shell_command(shell, commands, directory)
        result = subprocess.run(args, cwd=directory, env=env, capture_output=True, timeout=60)
        pushed = result.returncode == 0 and run_git(['log', '-1', '--format=%s'], cwd=clone).strip() == shell
        check(shell + ' 안내 명령으로 등록한 helper 로 실제 push', pushed,
              result.stderr.decode('utf-8', 'replace') if result.returncode else '')
        if not index:
            first_clone, first_config = clone, config

    # --- 단계 15: 저장소 하나에만 등록. 전역 설정 없이 clone -c 로 받고 push, 이미 받은 저장소에는 저장소 설정으로 등록하고 fetch ---
    # 시스템 설정(Git for Windows 의 credential.helper=manager)은 그대로 두어, 저장소 설정의 빈 helper 가 그것을 막는지도 확인한다.
    me = owner.get('/me').body
    clone_blocks, local_blocks = guide_blocks(me, 'clone'), guide_blocks(me, 'local')
    key = 'credential.%s.helper' % server
    helper = '!f() { echo username=user_two; echo password=%s; }; f' % owner_token
    git = shutil.which('git')
    for shell in shells:
        directory = os.path.abspath(os.path.join(SHELL_DIR, 'scope-' + shell))
        os.makedirs(directory)
        config = os.path.join(directory, 'gitconfig')
        open(config, 'w').close()
        env = dict(os.environ, GIT_CONFIG_GLOBAL=config, GIT_TERMINAL_PROMPT='0', GCM_INTERACTIVE='never')
        guide_shell = 'powershell' if shell == 'pwsh' else shell
        lines = clone_blocks[guide_shell].replace('{저장소고유ID}', 'proj_1').splitlines()
        result = subprocess.run(shell_command(shell, lines, directory), cwd=directory, env=env, capture_output=True, timeout=60)
        clone = os.path.join(directory, 'proj_1')
        clone_config = os.path.join(clone, '.git', 'config')
        cloned = result.returncode == 0 and os.path.isfile(clone_config)
        check(shell + ' 저장소 하나에만 등록: clone -c 명령으로 실제 clone', cloned,
              result.stderr.decode('utf-8', 'replace') if not cloned else '')
        if not cloned:
            raise RuntimeError(shell + ' clone -c 실패')

        def repo_config(path, *args):
            return run_git(['config', '--file', path] + list(args)).splitlines()

        check(shell + ' clone -c: 저장소 설정에 이름, 이메일, helper 2개가 들어가고 전역 설정은 비어 있음',
              repo_config(clone_config, '--get-all', key) == ['', helper]
              and repo_config(clone_config, '--get', 'user.name') == ['새닉네임']
              and repo_config(clone_config, '--get', 'user.email') == ['two.new@example.com']
              and os.path.getsize(config) == 0, repo_config(clone_config, '--list'))
        with open(os.path.join(clone, 'scope.txt'), 'w', encoding='utf-8', newline='\n') as f:
            f.write(shell + '\n')
        branch = 'scope-' + shell
        commands = ['git -C proj_1 add scope.txt', 'git -C proj_1 commit -m ' + branch,
                    'git -C proj_1 push origin HEAD:refs/heads/' + branch]
        result = subprocess.run(shell_command(shell, commands, directory), cwd=directory, env=env, capture_output=True,
                                timeout=60)
        pushed = (result.returncode == 0 and ('refs/heads/' + branch) in run_git(['ls-remote', remote], config=first_config)
                  and run_git(['log', '-1', '--format=%an <%ae>'], cwd=clone).strip() == '새닉네임 <two.new@example.com>')
        check(shell + ' clone -c 로 등록한 저장소 설정(이름, 이메일, helper)으로 실제 commit, push', pushed,
              result.stderr.decode('utf-8', 'replace') if result.returncode else '')

        work = os.path.join(directory, 'work')
        run_git(['init', '-q', work])
        run_git(['-C', work, 'remote', 'add', 'origin', remote])
        args = shell_command(shell, local_blocks[guide_shell].splitlines(), directory)
        for _ in range(2):
            subprocess.run(args, cwd=work, env=env, capture_output=True, timeout=60)
        work_config = os.path.join(work, '.git', 'config')
        check(shell + ' 이미 받은 저장소의 명령을 저장소 폴더에서 두 번 실행: helper 2개(쌓이지 않음), 이름, 이메일, 전역 설정은 비어 있음',
              repo_config(work_config, '--get-all', key) == ['', helper]
              and repo_config(work_config, '--get', 'user.name') == ['새닉네임']
              and repo_config(work_config, '--get', 'user.email') == ['two.new@example.com']
              and os.path.getsize(config) == 0, repo_config(work_config, '--list'))
        fetched = subprocess.run([git, '-C', work, 'fetch', 'origin'], env=env, capture_output=True, timeout=60)
        check(shell + ' 저장소 설정에 등록한 helper 로 실제 fetch', fetched.returncode == 0
              and run_git(['-C', work, 'rev-parse', 'origin/' + branch]).strip()
              == run_git(['rev-parse', 'HEAD'], cwd=clone).strip(), fetched.stderr.decode('utf-8', 'replace'))
        # 저장소 밖(전역 설정만 적용)에서 물어본다. 시스템 설정의 manager 가 창을 띄우거나 기다리지 않도록 시스템 설정은 빼고,
        # 이 검사 폴더가 프로젝트 저장소 안에 있으므로 GIT_CEILING_DIRECTORIES 로 위쪽 저장소를 찾지 않게 한다.
        outside_env = dict(env, GIT_CONFIG_NOSYSTEM='1', GIT_CEILING_DIRECTORIES=os.path.abspath(SHELL_DIR))
        outside = subprocess.run([git, 'credential', 'fill'], cwd=directory, env=outside_env, capture_output=True, timeout=30,
                                 input=('protocol=http\nhost=%s\n\n' % server.split('//', 1)[1]).encode())
        check(shell + ' 저장소 밖에서는 GitCafe helper 가 쓰이지 않음', owner_token.encode() not in outside.stdout)

    remote_head = run_git(['ls-remote', '--symref', remote, 'HEAD'], config=first_config)
    check('첫 push 가 main 이 아니면 서버 HEAD 가 첫 브랜치를 가리킴',
          'ref: refs/heads/topic\tHEAD' in remote_head)
    commit = remote_head.splitlines()[-1].split()[0]
    want = ('want ' + commit + '\n').encode('ascii')
    body = gzip.compress(('%04x' % (len(want) + 4)).encode('ascii') + want + b'00000009done\n')
    r = git_http(path + '/git-upload-pack', owner_auth, method='POST', body=body,
                 headers={'Content-Type': 'application/x-git-upload-pack-request', 'Content-Encoding': 'gzip'})
    check('gzip 요청으로 upload-pack: chunked 응답에 pack 전송', r.status == 200
          and r.header('Content-Type') == 'application/x-git-upload-pack-result'
          and r.header('Transfer-Encoding') == 'chunked' and b'PACK' in r.body, r.status)

    guest.post('/me/token', {})
    guest_token = q1("SELECT TOKEN FROM GC_TOKEN JOIN GC_USER USING (USER_NO) WHERE USER_ID = 'user_three'")
    guest_auth = ('user_three', guest_token)
    check('토큰이 있어도 권한이 없으면 읽기/쓰기 광고 403',
          git_http(read, guest_auth).status == 403 and git_http(write, guest_auth).status == 403)
    owner.post('/repo/proj_1/settings/users/add', {'userId': 'user_three', 'permType': 'READ'})
    guest_config = os.path.join(SHELL_DIR, 'bash', 'gitconfig')
    run_guide('bash', guide_blocks(guest.get('/me').body)['bash'], server)
    guest_clone = os.path.join(SHELL_DIR, 'smart-read')
    run_git(['-c', 'protocol.version=1', 'clone', remote, guest_clone], config=guest_config)
    check('읽기 전용 사용자가 Git v1 로 실제 clone',
          run_git(['rev-parse', 'HEAD'], cwd=guest_clone).strip() == commit)
    check('읽기 전용 사용자: push 광고와 직접 RPC 모두 403',
          git_http(write, guest_auth).status == 403 and git_http(receive, guest_auth, method='POST',
                   headers={'Content-Type': 'application/x-git-receive-pack-request'}, body=b'0000').status == 403)
    denied = git_result(['push', 'origin', 'HEAD:refs/heads/contributor'], guest_clone, guest_config)
    check('읽기 전용 사용자의 실제 git push 는 403', denied.returncode != 0 and b'403' in denied.stderr)
    guest_no = q1("SELECT USER_NO FROM GC_USER WHERE USER_ID = 'user_three'")
    owner.post('/repo/proj_1/settings/users/update', {'userNo': guest_no, 'permType': 'PUSH'})
    run_git(['push', 'origin', 'HEAD:refs/heads/contributor'], cwd=guest_clone, config=guest_config)
    check('푸시 허용 사용자가 실제 push 하고 기존 HEAD 유지',
          ('%s\trefs/heads/contributor' % commit) in run_git(['ls-remote', 'origin'], cwd=guest_clone, config=guest_config)
          and 'ref: refs/heads/topic\tHEAD' in run_git(['ls-remote', '--symref', 'origin', 'HEAD'],
                                                       cwd=guest_clone, config=guest_config))
    master.post('/me/token', {})
    master_auth = (MASTER_ID, q1("SELECT TOKEN FROM GC_TOKEN JOIN GC_USER USING (USER_NO) WHERE IS_MASTER = TRUE"))
    check('소유자가 아닌 마스터도 읽기/쓰기 광고 허용',
          git_http(read, master_auth).status == 200 and git_http(write, master_auth).status == 200)

    run_git(['pull', '--ff-only'], cwd=first_clone, config=first_config)
    bulk = os.urandom(3 * 1024 * 1024)
    bulk_file = 'bulk.dat'
    with open(os.path.join(first_clone, bulk_file), 'wb') as f:
        f.write(bulk)
    run_git(['add', bulk_file], cwd=first_clone)
    run_git(['commit', '-m', 'chunked push'], cwd=first_clone)
    pushed = git_result(['-c', 'http.version=HTTP/1.1', '-c', 'http.postBuffer=65536', 'push'],
                        first_clone, first_config, GIT_TRACE_CURL='1', GIT_TRACE_CURL_NO_DATA='1', GIT_TRACE_REDACT='1')
    check('3 MiB 실제 git push 는 Transfer-Encoding: chunked 사용',
          pushed.returncode == 0 and b'=> Send header: Transfer-Encoding: chunked' in pushed.stderr,
          pushed.stderr.decode('utf-8', 'replace') if pushed.returncode else '')
    run_git(['fetch', 'origin'], cwd=guest_clone, config=guest_config)
    check('실제 git fetch 로 새 커밋을 가져옴',
          run_git(['rev-parse', 'origin/topic'], cwd=guest_clone).strip()
          == run_git(['rev-parse', 'HEAD'], cwd=first_clone).strip())
    run_git(['pull', '--ff-only'], cwd=guest_clone, config=guest_config)
    with open(os.path.join(guest_clone, bulk_file), 'rb') as f:
        check('실제 git pull 로 받은 대용량 파일은 원본과 일치', f.read() == bulk)

    update("UPDATE GC_USER SET IS_LOCKED = TRUE WHERE USER_ID = 'user_three'")
    check('잠긴 사용자의 유효 토큰은 401', git_http(read, guest_auth).status == 401)
    update("UPDATE GC_USER SET IS_LOCKED = FALSE WHERE USER_ID = 'user_three'")
    update("DELETE FROM GC_TOKEN WHERE USER_NO = " + guest_no)
    check('무효화된 토큰은 401', git_http(read, guest_auth).status == 401)
    check('Git 인증 실패는 AUTH 로그와 별도로 웹 로그인 실패 횟수를 늘리지 않음',
          log_count('Git 인증 실패', 'AUTH') >= auth_failures + 8
          and q1('SELECT COUNT(*) FROM GC_LOGIN_FAIL') == web_failures)
    check('Git 접근 로그에 완료 및 거부와 push 결과 기록',
          log_count('Git 요청 완료: git-receive-pack (proj_1)', 'GIT') > 0
          and log_count('Git 요청 완료: git-upload-pack (proj_1)', 'GIT') > 0
          and log_count('Git 요청 거부: git-receive-pack (proj_1)', 'GIT') > 0
          and log_count('Git push 결과 (proj_1): 1/1개 참조 반영', 'GIT') > 0)
    for token in (owner_token, guest_token, master_auth[1]):
        check('Git 토큰이 로그에 기록되지 않음',
              q1("SELECT COUNT(*) FROM GC_LOG WHERE MESSAGE LIKE '%%%s%%' OR DETAIL LIKE '%%%s%%'" % (token, token)) == '0')

    authorization = base64.b64encode(('%s:%s' % owner_auth).encode('ascii')).decode('ascii')
    headers = ('POST %s HTTP/1.1\r\nHost: 127.0.0.1:%d\r\nAuthorization: Basic %s\r\n'
               'Content-Type: application/x-git-receive-pack-request\r\nContent-Length: 4\r\n'
               'Expect: 100-continue\r\nConnection: close\r\n\r\n') % (receive, PORT, authorization)
    with socket.create_connection(('127.0.0.1', PORT), timeout=15) as conn, conn.makefile('rb') as stream:
        conn.sendall(headers.encode('ascii'))
        interim = stream.readline()
        check('Git RPC 는 본문을 읽기 전에 100 Continue 응답',
              interim.startswith(b'HTTP/1.1 100 ') and stream.readline() == b'\r\n')
        busy = owner.post('/repo/proj_1/settings/delete', {})
        check('진행 중인 Git push 가 있는 동안 저장소 삭제 거부',
              busy.status == 200 and '사용 중이라' in busy.body)
        conn.sendall(b'0000')
        check('본문 수신 후 Git RPC 정상 응답', stream.read().startswith(b'HTTP/1.1 200 '))
    r = owner.post('/repo/proj_1/settings/delete', {})
    check('Git 전송 후 저장소 삭제 성공 및 Git 주소 404',
          r.status == 303 and git_http(read, owner_auth).status == 404)


# =============================================================================================
def stage7():
    print('== 단계 7. 커뮤니티 (게시판)')
    add_user('board_a', '글쓴이A', 'board_a@example.com', 'board-a-pass')
    add_user('board_b', '글쓴이B', 'board_b@example.com', 'board-b-pass')
    a = logged_in_client('board_a', 'board-a-pass')
    b = logged_in_client('board_b', 'board-b-pass')
    m = logged_in_client(MASTER_ID, MASTER_PW)
    notice_no = q1("SELECT BOARD_NO FROM GC_BOARD WHERE IS_SYSTEM = TRUE")
    free_no = q1("SELECT BOARD_NO FROM GC_BOARD WHERE IS_SYSTEM = FALSE ORDER BY BOARD_NO")
    free = '/board/%s' % free_no
    update("DELETE FROM GC_POST")

    # --- 목록과 글쓰기 권한 ---
    r = a.get(free)
    check('게시판 목록: 이름, 빈 안내, 글쓰기 버튼', r.status == 200 and '>자유 게시판</h1>' in r.body
          and '아직 게시글이 없습니다' in r.body and ('href="%s/new">글쓰기</a>' % free) in r.body, r.status)
    r = a.get('/board/%s' % notice_no)
    check('관리자만 등록 게시판: 일반 사용자에게 글쓰기 버튼 없음, 안내', r.status == 200
          and '/new">글쓰기' not in r.body and '관리자만 글을 쓸 수 있는 게시판' in r.body, r.status)
    check('관리자만 등록 게시판: 일반 사용자 글쓰기 화면 403', a.get('/board/%s/new' % notice_no).status == 403)
    r = a.post('/board/%s/new' % notice_no, {'title': 't', 'content': 'c'})
    check('관리자만 등록 게시판: 일반 사용자 등록 403', r.status == 403 and q1("SELECT COUNT(*) FROM GC_POST") == '0', r.status)
    r = m.get('/board/%s' % notice_no)
    check('관리자만 등록 게시판: 마스터에게는 글쓰기 버튼', ('href="/board/%s/new">글쓰기</a>' % notice_no) in r.body)
    for p in ['/board/999999', '/board/abc', '/board/0', '/board/01', free + '/999999', free + '/abc', free + '/1/x']:
        check('없는 게시판/게시글 주소 404: ' + p, a.get(p).status == 404)

    # --- 글쓰기 거부 ---
    r = a.get(free + '/new')
    check('글쓰기 화면', r.status == 200 and 'name="title"' in r.body and 'name="content"' in r.body
          and ('action="%s/new"' % free) in r.body and 'Markdown' in r.body, r.status)
    for form, expect in [({'title': '', 'content': '본문'}, '제목은 1자 이상'),
                         ({'title': '   ', 'content': '본문'}, '제목은 1자 이상'),
                         ({'title': 'x' * 256, 'content': '본문'}, '제목은 1자 이상'),
                         ({'title': '제\x01목', 'content': '본문'}, '제목에는 제어 문자'),
                         ({'title': '제목', 'content': '  \r\n '}, '본문을 입력해'),
                         ({'title': '제목', 'content': 'x' * 20001}, '20000자 이하'),
                         ({'title': '제목', 'content': '본\x07문'}, '본문에 쓸 수 없는')]:
        r = a.post(free + '/new', form)
        check('글쓰기 거부: ' + expect, r.status == 200 and expect in r.body, r.status)
    r = a.post(free + '/new', {'title': '<b>"x"</b>', 'content': '</textarea><script>1</script>'})
    check('거부 아님: 위험한 글자는 저장 후 이스케이프', r.status == 303, r.status)
    update("DELETE FROM GC_POST")
    r = a.post(free + '/new', {'title': '<b>"x"</b>', 'content': ' '})
    check('거부 후 입력 값을 이스케이프해 다시 채움', '&lt;b&gt;&quot;x&quot;&lt;/b&gt;' in r.body and '<b>"x"</b>' not in r.body)
    r = a.post(free + '/new', {'title': '제목', 'content': '본문'}, csrf=False)
    check('CSRF 없는 글쓰기는 403', r.status == 403 and q1("SELECT COUNT(*) FROM GC_POST") == '0', r.status)

    # --- 등록과 읽기 ---
    content = ('**굵게**\n둘째 줄\n<script>alert(1)</script>\n[링크](javascript:alert(1))\n\n'
               '```\ncode <b>\n```\n</textarea>끝')
    r = a.post(free + '/new', {'title': '<i>첫</i> 글', 'content': content.replace('\n', '\r\n')})
    post_no = q1("SELECT MAX(POST_NO) FROM GC_POST")
    post = '%s/%s' % (free, post_no)
    check('글 등록 후 글 화면으로 이동', r.status == 303 and r.location == post, r.location)
    check('본문 줄바꿈은 LF 로 저장, 작성자 기록',
          q1("SELECT POSITION(CHAR(13) IN CONTENT) FROM GC_POST WHERE POST_NO = %s" % post_no) == '0'
          and q1("SELECT u.USER_ID FROM GC_POST p JOIN GC_USER u ON u.USER_NO = p.AUTHOR_NO") == 'board_a')
    r = a.get(post)
    check('글 읽기: 제목 이스케이프, 작성자, 등록 안내, Markdown', r.status == 200 and '&lt;i&gt;첫&lt;/i&gt; 글' in r.body
          and '글쓴이A · ' in r.body and '게시글을 등록했습니다' in r.body and '<strong>굵게</strong>' in r.body
          and '<br>' in r.body and 'code &lt;b&gt;' in r.body, r.status)
    check('글 읽기: HTML 원문과 위험한 링크 무력화', '&lt;script&gt;alert(1)&lt;/script&gt;' in r.body
          and 'javascript:' not in r.body and '<script>alert' not in r.body and '</textarea>끝' not in r.body)
    check('작성자에게 수정, 삭제(확인 창) 버튼', ('href="%s/edit">수정</a>' % post) in r.body
          and ('action="%s/delete"' % post) in r.body and 'data-confirm="이 게시글을 삭제할까요?' in r.body)
    check('게시글 등록 ADMIN 로그', log_count('게시글 등록: 자유 게시판(#%s) 글 #%s %%' % (free_no, post_no), 'ADMIN') == 1)

    r = b.get(post)
    check('다른 사용자: 읽기 가능, 수정/삭제 버튼 없음', r.status == 200 and '/edit">수정' not in r.body
          and '/delete"' not in r.body, r.status)
    check('다른 사용자: 수정 화면 403', b.get(post + '/edit').status == 403)
    check('다른 사용자: 수정 403', b.post(post + '/edit', {'title': 'x', 'content': 'y'}).status == 403)
    check('다른 사용자: 삭제 403', b.post(post + '/delete', {}).status == 403
          and q1("SELECT TITLE FROM GC_POST WHERE POST_NO = %s" % post_no) == '<i>첫</i> 글')
    check('다른 게시판 주소로 글 접근은 404', a.get('/board/%s/%s' % (notice_no, post_no)).status == 404)

    # --- 수정 ---
    r = a.get(post + '/edit')
    check('수정 화면: 기존 값 이스케이프, 본문 첫 줄 보존', r.status == 200 and 'value="&lt;i&gt;첫&lt;/i&gt; 글"' in r.body
          and re.search(r'>\r?\n\*\*굵게\*\*', r.body) is not None and '&lt;/textarea&gt;끝</textarea>' in r.body, r.status)
    r = a.post(post + '/edit', {'title': '', 'content': 'y'})
    check('수정 거부: 빈 제목', r.status == 200 and '제목은 1자 이상' in r.body and ('action="%s/edit"' % post) in r.body)
    r = a.post(post + '/edit', {'title': '고친 제목', 'content': '\n    들여쓴 코드'})
    check('수정 후 글 화면으로 이동', r.status == 303 and r.location == post, r.location)
    r = a.get(post)
    check('수정 결과와 수정 일시 표시', '고친 제목' in r.body and '(수정 ' in r.body and '<pre><code>들여쓴 코드' in r.body)
    check('게시글 수정 ADMIN 로그', log_count('게시글 수정: 자유 게시판(#%s) 글 #%s %%' % (free_no, post_no), 'ADMIN') == 1)

    # --- 목록 쪽 나누기 ---
    for i in range(23):
        update("INSERT INTO GC_POST (BOARD_NO, TITLE, CONTENT, AUTHOR_NO, CREATED_AT, UPDATED_AT) SELECT %s, '옛 글 %02d',"
               " '숨은 본문 %02d', USER_NO, DATEADD('MINUTE', -%d, NOW()), NOW() FROM GC_USER WHERE USER_ID = 'board_b'"
               % (free_no, i, i, 100 - i))
    r = a.get(free)
    rows = re.findall(r'<td class="gc-col-num">(\d+)</td>', r.body)
    check('목록 1쪽: 24개 중 20개, 최근 글부터 큰 번호', '게시글 24개' in r.body and len(rows) == 20 and rows[0] == '24'
          and rows[-1] == '5' and r.body.index('고친 제목') < r.body.index('옛 글 22'), rows[:2])
    check('목록에는 본문이 나오지 않음', '숨은 본문' not in r.body)
    check('쪽 이동 링크', ('href="%s?page=2">2</a>' % free) in r.body and 'aria-current="page">1<' in r.body
          and ('href="%s?page=2">다음</a>' % free) in r.body)
    r = a.get(free + '?page=2')
    rows = re.findall(r'<td class="gc-col-num">(\d+)</td>', r.body)
    check('목록 2쪽: 나머지 4개', rows == ['4', '3', '2', '1'] and '옛 글 00' in r.body
          and ('href="%s?page=1">이전</a>' % free) in r.body, rows)
    r = a.get(free + '?page=999')
    check('범위를 넘는 쪽은 마지막 쪽', 'aria-current="page">2<' in r.body)
    r = a.get(free + '?page=abc')
    check('숫자가 아닌 쪽은 1쪽', 'aria-current="page">1<' in r.body)

    # --- 마스터: 남의 글 수정, 삭제 ---
    r = m.get(post)
    check('마스터에게는 남의 글 수정, 삭제 버튼', ('href="%s/edit">수정</a>' % post) in r.body and ('action="%s/delete"' % post) in r.body)
    r = m.post(post + '/edit', {'title': '마스터가 고침', 'content': '내용'})
    check('마스터가 남의 글 수정, 로그에 작성자', r.status == 303
          and log_count('게시글 수정: %마스터가 고침\' (작성자: 글쓴이A)', 'ADMIN') == 1, r.status)

    # --- 관리자만 등록 허용으로 바뀐 게시판 ---
    update("UPDATE GC_BOARD SET ADMIN_ONLY_WRITE = TRUE WHERE BOARD_NO = %s" % free_no)
    r = a.get(post)
    check('관리자만 등록 게시판이 되면 작성자는 수정 불가, 삭제는 가능', '/edit">수정' not in r.body
          and ('action="%s/delete"' % post) in r.body and a.get(post + '/edit').status == 403
          and a.post(post + '/edit', {'title': 'x', 'content': 'y'}).status == 403)
    update("UPDATE GC_BOARD SET ADMIN_ONLY_WRITE = FALSE WHERE BOARD_NO = %s" % free_no)

    # --- 공지사항: 마스터가 쓰면 로그인 직후 화면에 나온다 ---
    r = m.post('/board/%s/new' % notice_no, {'title': '새 <공지>', 'content': '공지 **본문**'})
    notice_post = q1("SELECT MAX(POST_NO) FROM GC_POST WHERE BOARD_NO = %s" % notice_no)
    check('마스터의 공지 등록', r.status == 303 and r.location == '/board/%s/%s' % (notice_no, notice_post), r.location)
    r = a.get('/')
    check('로그인 직후 화면: 최근 공지와 글 링크', ('href="/board/%s/%s">새 &lt;공지&gt;</a>' % (notice_no, notice_post)) in r.body
          and '공지 <strong>본문</strong>' in r.body)

    # --- 삭제 ---
    r = a.post(post + '/delete', {}, csrf=False)
    check('CSRF 없는 삭제는 403', r.status == 403)
    r = a.post(post + '/delete', {})
    check('작성자 삭제 후 목록으로 이동', r.status == 303 and r.location == free
          and q1("SELECT COUNT(*) FROM GC_POST WHERE POST_NO = %s" % post_no) == '0', r.location)
    check('게시글 삭제 ADMIN 로그', log_count('게시글 삭제: 자유 게시판(#%s) 글 #%s %%' % (free_no, post_no), 'ADMIN') == 1)
    check('지운 글은 404', a.get(post).status == 404 and a.post(post + '/delete', {}).status == 404)
    other = q1("SELECT MAX(POST_NO) FROM GC_POST WHERE BOARD_NO = %s" % free_no)
    r = m.post('%s/%s/delete' % (free, other), {})
    check('마스터의 남의 글 삭제, 로그에 작성자', r.status == 303
          and log_count('게시글 삭제: %(작성자: 글쓴이B)', 'ADMIN') == 1, r.status)
    update("DELETE FROM GC_POST")


# =============================================================================================
def stage8_users():
    print('== 단계 8-1. 관리 > 사용자 관리')
    m = logged_in_client(MASTER_ID, MASTER_PW)
    r = m.get('/admin')
    check('/admin 은 사용자 관리로 이동', r.status == 303 and r.location == '/admin/users', r.location)
    r = m.get('/admin/users')
    users = int(q1("SELECT COUNT(*) FROM GC_USER"))
    master_no = q1("SELECT USER_NO FROM GC_USER WHERE IS_MASTER = TRUE")
    check('사용자 목록: 사용자 수, 마스터 먼저, 상태 표시', r.status == 200 and ('%d명' % users) in r.body
          and r.body.index(MASTER_ID) < r.body.index('board_a') and 'gc-badge-ok">마스터<' in r.body, r.status)
    check('관리 옆 메뉴 5개, 현재 메뉴 표시', all(('href="%s"' % p) in r.body for p in
          ['/admin/users', '/admin/repos', '/admin/boards', '/admin/settings', '/admin/logs'])
          and 'href="/admin/users" class="gc-active"' in r.body)
    create = dialog_html(r.body, 'gc-dialog-create')
    check('목록: 생성 폼은 생성 버튼으로 여는 닫힌 팝업 안에만 있음', 'data-dialog-open="gc-dialog-create"' in r.body
          and 'action="/admin/users/new"' in create and not is_auto_dialog(create)
          and r.body.count('action="/admin/users/new"') == 1 and 'data-dialog-return="/admin/users"' in create
          and '>닫기</button>' in create and 'id="gc-dialog-item"' not in r.body)
    check('목록: 사용자를 누르면 관리 팝업 (줄 전체, 링크), 목록에서는 고칠 수 없음',
          ('<a href="/admin/users/%s" data-dialog-link' % master_no) in r.body and 'data-row-link' in r.body
          and '/profile"' not in r.body and '/lock"' not in r.body and '/delete"' not in r.body)

    good = {'userId': 'Made_1', 'nickname': '만든이', 'email': 'made1@example.com',
            'password': 'made-pass-1', 'passwordConfirm': 'made-pass-1'}
    for change, expect in [({'userId': 'ab'}, 'ID 는 영문'), ({'userId': 'bad-id'}, 'ID 는 영문'),
                           ({'userId': 'BOARD_A'}, '이미 쓰이고 있는 ID'), ({'nickname': 'master'}, 'MASTER 는 마스터 관리자 전용'),
                           ({'nickname': '글쓴이a'}, '닉네임입니다'), ({'nickname': 'a/b'}, '닉네임에는 / 기호'),
                           ({'email': 'BOARD_A@example.com'}, '이메일입니다'), ({'email': 'no-at-sign'}, '@ 기호가 하나'),
                           ({'email': 'a"b@x.com'}, '이메일에는 따옴표'), ({'password': 'short', 'passwordConfirm': 'short'}, '비밀번호는 6자 이상'),
                           ({'passwordConfirm': 'other-pass-1'}, '비밀번호 확인이 일치')]:
        form = dict(good)
        form.update(change)
        r = m.post('/admin/users/new', form)
        create = dialog_html(r.body, 'gc-dialog-create')
        check('사용자 생성 거부 (생성 팝업이 열린 채 안내): %s' % expect, r.status == 200 and expect in create
              and 'gc-alert-error' in create and is_auto_dialog(create) and 'data-row-link' in r.body, r.status)
    check('거부된 사용자는 만들어지지 않음', int(q1("SELECT COUNT(*) FROM GC_USER")) == users)
    form = dict(good, nickname='<b>닉</b>', email='bad')
    r = m.post('/admin/users/new', form)
    check('거부 후 입력 값 이스케이프, 비밀번호는 다시 채우지 않음', 'value="&lt;b&gt;닉&lt;/b&gt;"' in dialog_html(r.body, 'gc-dialog-create')
          and 'made-pass-1' not in r.body)
    check('CSRF 없는 사용자 생성은 403', m.post('/admin/users/new', good, csrf=False).status == 403)
    r = m.post('/admin/users/new', good)
    made_no = q1("SELECT USER_NO FROM GC_USER WHERE USER_ID = 'Made_1'")
    check('사용자 생성 후 목록으로 이동', r.status == 303 and r.location == '/admin/users', r.location)
    r = m.get('/admin/users')
    check('목록 위에 생성 안내, 팝업은 닫힘', '사용자 Made_1 을(를) 만들었습니다' in r.body
          and not is_auto_dialog(dialog_html(r.body, 'gc-dialog-create')) and 'id="gc-dialog-item"' not in r.body)
    check('생성한 사용자: 일반 사용자, 잠기지 않음, 토큰 없음',
          q("SELECT NICKNAME, EMAIL, IS_MASTER, IS_LOCKED FROM GC_USER WHERE USER_NO = %s" % made_no)
          == '만든이\tmade1@example.com\tFALSE\tFALSE\n'
          and q1("SELECT COUNT(*) FROM GC_TOKEN WHERE USER_NO = %s" % made_no) == '0')
    check('사용자 생성 ADMIN 로그, 비밀번호는 기록 안 됨', log_count('사용자 생성: Made_1 %', 'ADMIN') == 1
          and log_count('%made-pass-1%') == 0)
    made = logged_in_client('made_1', 'made-pass-1')
    check('생성한 사용자로 로그인', made.get('/').status == 200)

    base = '/admin/users/%s' % made_no
    r = m.get(base)
    item = dialog_html(r.body)
    check('사용자 관리 팝업 (자동으로 열림): 정보, 비밀번호, 토큰, 잠금, 소유 저장소, 삭제', r.status == 200 and is_auto_dialog(item)
          and all(x in item for x in [
              '>Made_1 <span class="gc-badge', 'value="만든이"', 'value="made1@example.com"', 'action="%s/profile"' % base,
              'action="%s/password"' % base, '발급된 토큰이 없습니다', 'action="%s/lock"' % base, '소유한 저장소가 없습니다',
              'action="%s/delete"' % base, 'data-dialog-return="/admin/users"']), r.status)
    check('관리 팝업 뒤에 목록, 생성 팝업은 닫힘', 'data-row-link' in r.body and r.body.count('<dialog id="gc-dialog-') == 2
          and not is_auto_dialog(dialog_html(r.body, 'gc-dialog-create')) and 'href="/admin/users" class="gc-active"' in r.body)
    for p in ['/admin/users/999999', '/admin/users/abc', '/admin/users/0']:
        check('없는 사용자 404: ' + p, m.get(p).status == 404)

    # --- 정보 수정 ---
    r = m.post(base + '/profile', {'nickname': '글쓴이A', 'email': 'made1@example.com'})
    check('정보 수정 거부 (관리 팝업 안에 안내): 닉네임 중복', r.status == 200
          and '이미 다른 사용자가 쓰고 있는 닉네임' in dialog_html(r.body) and is_auto_dialog(dialog_html(r.body)))
    r = m.post(base + '/profile', {'nickname': '만든이', 'email': ''})
    check('정보 수정 거부: 일반 사용자는 이메일 필수', r.status == 200 and '이메일은 4자 이상' in dialog_html(r.body))
    r = m.post(base + '/profile', {'nickname': '바뀐이', 'email': 'made2@example.com'})
    check('정보 수정 후 관리 팝업 주소로', r.status == 303 and r.location == base
          and q("SELECT NICKNAME, EMAIL FROM GC_USER WHERE USER_NO = %s" % made_no)
          == '바뀐이\tmade2@example.com\n' and log_count('사용자 정보 수정: Made_1 %', 'ADMIN') == 1, (r.status, r.location))
    r = m.get(base)
    item = dialog_html(r.body)
    check('저장 안내는 다시 열린 관리 팝업 안에 (목록 위에는 없음)', is_auto_dialog(item)
          and '사용자 정보를 저장했습니다' in item and r.body.count('사용자 정보를 저장했습니다') == 1 and 'value="바뀐이"' in item)
    check('다시 열면 안내는 사라짐', '사용자 정보를 저장했습니다' not in m.get(base).body)
    check('바뀐 닉네임이 본인 상단 바에 반영', 'gc-nickname">바뀐이<' in made.get('/').body)
    r = m.get('/admin/users/%s' % master_no)
    item = dialog_html(r.body)
    check('마스터 관리 팝업: 닉네임 고정, 잠금/삭제 불가 안내', item != '' and 'name="nickname"' not in item
          and '마스터 관리자는 잠글 수 없습니다' in item and '마스터 관리자는 삭제할 수 없습니다' in item
          and '/lock"' not in item and '/delete"' not in item)
    master_email = q1("SELECT EMAIL FROM GC_USER WHERE IS_MASTER = TRUE")
    r = m.post('/admin/users/%s/profile' % master_no, {'nickname': 'HACK', 'email': ''})
    check('마스터 정보 수정: 닉네임은 그대로, 이메일은 비울 수 있음', r.status == 303
          and q("SELECT NICKNAME, EMAIL FROM GC_USER WHERE IS_MASTER = TRUE") == 'MASTER\tNULL\n', r.status)
    update("UPDATE GC_USER SET EMAIL = %s WHERE IS_MASTER = TRUE"
           % ('NULL' if master_email == 'NULL' else "'%s'" % master_email))

    # --- 비밀번호 변경 ---
    other_session = logged_in_client('made_1', 'made-pass-1', '127.0.0.2')
    r = m.post(base + '/password', {'newPassword': 'short', 'newPasswordConfirm': 'short'})
    check('비밀번호 변경 거부 (관리 팝업 안에 안내): 짧음', r.status == 200 and '비밀번호는 6자 이상' in dialog_html(r.body))
    r = m.post(base + '/password', {'newPassword': 'made-pass-2', 'newPasswordConfirm': 'made-pass-x'})
    check('비밀번호 변경 거부: 확인 불일치', r.status == 200 and '확인이 일치하지' in dialog_html(r.body))
    r = m.post(base + '/password', {'newPassword': 'made-pass-2', 'newPasswordConfirm': 'made-pass-2'})
    check('비밀번호 변경 후 그 사용자의 세션 모두 종료', r.status == 303 and r.location == base and made.get('/').status == 303
          and other_session.get('/').status == 303, r.status)
    check('관리자 세션은 그대로', m.get('/admin/users').status == 200)
    check('새 비밀번호로 로그인, 옛 비밀번호 거부', login(Client(), 'made_1', 'made-pass-2').status == 303
          and login(Client(), 'made_1', 'made-pass-1').status == 200)
    update("DELETE FROM GC_LOGIN_FAIL")
    check('비밀번호 변경 ADMIN 로그, 값은 기록 안 됨', log_count('사용자 비밀번호 변경: Made_1', 'ADMIN') == 1
          and log_count('%made-pass-2%') == 0)
    made = logged_in_client('made_1', 'made-pass-2')

    # --- 토큰 무효화 ---
    made.get('/me')
    made.post('/me/token', {})
    token = q1("SELECT TOKEN FROM GC_TOKEN WHERE USER_NO = %s" % made_no)
    r = m.get('/admin/users')
    check('목록에 토큰 발급 여부', re.search(r'Made_1</a></td>(?:(?!</tr>).)*gc-badge-ok">발급됨<', r.body, re.S) is not None)
    r = m.get(base)
    check('사용자 화면: 토큰 값은 보이지 않음', '토큰이 발급되어 있습니다' in r.body and token not in r.body
          and ('action="%s/token/revoke"' % base) in r.body)
    r = m.post(base + '/token/revoke', {})
    check('토큰 무효화', r.status == 303 and r.location == base
          and q1("SELECT COUNT(*) FROM GC_TOKEN WHERE USER_NO = %s" % made_no) == '0'
          and log_count('토큰 무효화: Made_1', 'ADMIN') == 1, r.status)
    item = dialog_html(m.get(base).body)
    check('무효화 안내 후 토큰 없음 표시 (관리 팝업 안)', '토큰을 무효화했습니다' in item and '발급된 토큰이 없습니다' in item)
    m.post(base + '/token/revoke', {})
    check('토큰이 없을 때 무효화는 안내만', '발급된 토큰이 없습니다' in m.get(base).body
          and log_count('토큰 무효화: Made_1', 'ADMIN') == 1)
    check('무효화된 토큰으로 git 인증 실패', git_http('/git/no_repo.git/info/refs?service=git-upload-pack',
                                            ('made_1', token)).status == 401)
    check('사용자 본인은 정보수정에서 다시 발급 가능', '토큰 발급</button>' in made.get('/me').body)

    # --- 잠금 ---
    r = m.post(base + '/lock', {})
    check('잠금: 세션 종료, 로그인 불가', r.status == 303 and r.location == base
          and q1("SELECT IS_LOCKED FROM GC_USER WHERE USER_NO = %s" % made_no)
          == 'TRUE' and made.get('/').status == 303 and '잠긴 계정입니다' in login(Client(), 'made_1', 'made-pass-2').body)
    check('잠금 표시와 ADMIN 로그', 'gc-badge-danger">잠김<' in m.get(base).body and log_count('사용자 잠금: Made_1', 'ADMIN') == 1)
    r = m.post('/admin/users/%s/lock' % master_no, {})
    check('마스터는 잠글 수 없음', r.status == 303 and q1("SELECT IS_LOCKED FROM GC_USER WHERE IS_MASTER = TRUE") == 'FALSE'
          and '마스터 관리자는 잠글 수 없습니다' in m.get(r.location.split('#')[0]).body)
    r = m.post(base + '/unlock', {})
    check('잠금 해제 후 로그인', r.status == 303 and login(Client(), 'made_1', 'made-pass-2').status == 303
          and log_count('사용자 잠금 해제: Made_1', 'ADMIN') == 1, r.status)

    # --- 일반 사용자는 관리 기능 불가 ---
    made = logged_in_client('made_1', 'made-pass-2')
    for method, p in [('GET', '/admin/users'), ('GET', base), ('POST', '/admin/users/new'), ('POST', base + '/lock'),
                      ('POST', '/admin/users/%s/password' % master_no), ('POST', base + '/delete')]:
        r = made.get(p) if method == 'GET' else made.post(p, dict(good))
        check('일반 사용자의 관리 요청은 403: %s %s' % (method, p), r.status == 403, r.status)
    check('일반 사용자 요청으로 바뀐 것 없음', q1("SELECT COUNT(*) FROM GC_USER WHERE USER_ID = 'Made_1'") == '1'
          and q1("SELECT IS_LOCKED FROM GC_USER WHERE USER_NO = %s" % made_no) == 'FALSE')

    # --- 6자 비밀번호 (최소 길이) ---
    r = m.get('/admin/users')
    check('생성 팝업의 비밀번호 칸은 6자 이상', 'name="password" required minlength="6"' in dialog_html(r.body, 'gc-dialog-create'))
    r = m.post('/admin/users/new', {'userId': 'six_pw', 'nickname': '여섯자', 'email': 'six@example.com',
                                    'password': 'sixpw1', 'passwordConfirm': 'sixpw1'})
    six_no = q1("SELECT USER_NO FROM GC_USER WHERE USER_ID = 'six_pw'")
    check('관리자: 6자 비밀번호로 사용자 생성, 로그인', r.status == 303 and six_no != ''
          and login(Client(), 'six_pw', 'sixpw1').status == 303, r.status)
    check('관리 팝업의 새 비밀번호 칸은 6자 이상',
          'name="newPassword" required minlength="6"' in dialog_html(m.get('/admin/users/%s' % six_no).body))
    r = m.post('/admin/users/%s/password' % six_no, {'newPassword': 'sixpw2', 'newPasswordConfirm': 'sixpw2'})
    check('관리자: 6자 비밀번호로 변경, 로그인', r.status == 303 and login(Client(), 'six_pw', 'sixpw2').status == 303, r.status)
    r = m.post('/admin/users/%s/password' % six_no, {'newPassword': 'abcde', 'newPasswordConfirm': 'abcde'})
    check('관리자: 5자 비밀번호는 거부', r.status == 200 and '비밀번호는 6자 이상' in dialog_html(r.body))
    m.post('/admin/users/%s/delete' % six_no, {})
    check('6자 비밀번호 확인용 사용자 정리', q1("SELECT COUNT(*) FROM GC_USER WHERE USER_ID = 'six_pw'") == '0')
    update("DELETE FROM GC_LOGIN_FAIL")
    return made_no


REPO_SQL = "(SELECT REPO_NO FROM GC_REPO WHERE REPO_ID = 'Adm_Repo')"


def stage8_repos(made_no):
    print('== 단계 8-2. 관리 > 저장소 관리, 사용자 삭제')
    m = logged_in_client(MASTER_ID, MASTER_PW)
    made = logged_in_client('made_1', 'made-pass-2')
    r = made.post('/repo/new', {'repoId': 'Adm_Repo', 'name': '관리 <대상>', 'description': '설명 <i>'})
    check('관리 대상 저장소 준비', r.status == 303, r.status)
    repo_dir = os.path.join(GITCAFE_DIR, 'repos', 'Adm_Repo.git')
    r = m.get('/admin/repos')
    check('저장소 목록: 모든 저장소, 이스케이프, 누르면 관리 팝업', r.status == 200 and '관리 &lt;대상&gt;' in r.body
          and '<a href="/admin/repos/Adm_Repo" data-dialog-link' in r.body and 'data-row-link' in r.body and '바뀐이' in r.body
          and 'href="/admin/repos" class="gc-active"' in r.body, r.status)
    check('저장소 목록: 생성 버튼은 저장소 생성 화면 링크, 목록에서는 고칠 수 없음',
          '<a class="gc-button gc-button-small" href="/repo/new">저장소 생성</a>' in r.body
          and '<dialog id="gc-dialog-' not in r.body and '/owner"' not in r.body and '/delete"' not in r.body)
    for p in ['/admin/repos/no_such_repo', '/admin/repos/ab', '/admin/repos/a%2Fb']:
        check('없는 저장소 404: ' + p, m.get(p).status in (400, 404))
    base = '/admin/repos/Adm_Repo'
    r = m.get('/admin/repos/adm_repo')
    item = dialog_html(r.body)
    check('저장소 관리 팝업 (고유ID 대소문자 무시, 자동으로 열림)', r.status == 200 and is_auto_dialog(item) and all(x in item for x in [
        '>관리 &lt;대상&gt;</h2>', '설명 &lt;i&gt;', 'action="%s/owner"' % base, 'action="%s/users/add"' % base,
        'action="%s/delete"' % base, 'href="/repo/Adm_Repo"', 'href="/admin/users/%s"' % made_no,
        'data-dialog-return="/admin/repos"']) and 'data-row-link' in r.body, r.status)

    # --- 사용자 권한 ---
    for form, expect in [({'userId': '', 'permType': 'READ'}, '추가할 사용자의 ID'),
                         ({'userId': 'nobody_here', 'permType': 'READ'}, '인 사용자가 없습니다'),
                         ({'userId': 'made_1', 'permType': 'READ'}, '소유자는 이미'),
                         ({'userId': MASTER_ID, 'permType': 'READ'}, '마스터 관리자는 이미'),
                         ({'userId': 'board_a', 'permType': 'OWNER'}, '권한 종류를 골라')]:
        r = m.post(base + '/users/add', form)
        item = dialog_html(r.body)
        check('권한 추가 거부 (관리 팝업 안에 안내): ' + expect, r.status == 200 and expect in item and is_auto_dialog(item), r.status)
    r = m.post(base + '/users/add', {'userId': 'BOARD_A', 'permType': 'READ'})
    a_no = q1("SELECT USER_NO FROM GC_USER WHERE USER_ID = 'board_a'")
    check('권한 추가 후 관리 팝업 주소로', r.status == 303 and r.location == base
          and q1("SELECT PERM_TYPE FROM GC_REPO_PERM WHERE USER_NO = %s" % a_no) == 'READ'
          and log_count('저장소 권한 추가: Adm_Repo / BOARD_A / 읽기 전용', 'ADMIN') == 1, r.status)
    check('권한 추가 안내는 관리 팝업 안에', 'BOARD_A 사용자에게 읽기 전용 권한을 주었습니다' in dialog_html(m.get(base).body))
    r = m.post(base + '/users/add', {'userId': 'board_a', 'permType': 'PUSH'})
    check('이미 있는 사용자 추가 거부', '이미 목록에 있는 사용자' in dialog_html(r.body))
    r = m.post(base + '/users/update', {'userNo': a_no, 'permType': 'PUSH'})
    check('권한 변경', r.status == 303 and r.location == base
          and q1("SELECT PERM_TYPE FROM GC_REPO_PERM WHERE USER_NO = %s" % a_no) == 'PUSH')
    item = dialog_html(m.get(base).body)
    check('목록 화면의 권한 사용자 수, 관리 팝업 표시', 'board_a' in item and 'value="PUSH" selected' in item
          and re.search(r'Adm_Repo</a></td>(?:(?!</tr>).)*gc-col-num">1<', m.get('/admin/repos').body, re.S) is not None)
    a = logged_in_client('board_a', 'board-a-pass')
    check('권한 받은 사용자의 저장소 접근', a.get('/repo/Adm_Repo').status == 200)
    r = m.post(base + '/users/remove', {'userNo': a_no})
    check('권한 철회', r.status == 303 and q1("SELECT COUNT(*) FROM GC_REPO_PERM WHERE REPO_NO = %s" % REPO_SQL) == '0'
          and a.get('/repo/Adm_Repo').status == 403, r.status)
    check('잘못된 권한 변경 요청은 400', m.post(base + '/users/update', {'userNo': 'x', 'permType': 'READ'}).status == 400
          and m.post(base + '/users/update', {'userNo': a_no, 'permType': 'BAD'}).status == 400)

    # --- 사용자 삭제: 소유 저장소가 있으면 거부 ---
    made_base = '/admin/users/%s' % made_no
    r = m.get(made_base)
    item = dialog_html(r.body)
    check('소유 저장소 표시와 삭제 불가 안내', 'href="/admin/repos/Adm_Repo"' in item
          and '소유한 저장소가 1개 있어 삭제할 수 없습니다' in item and ('action="%s/delete"' % made_base) not in r.body)
    r = m.post(made_base + '/delete', {})
    check('소유 저장소가 있는 사용자 삭제 거부 (관리 팝업 안에 안내)', r.status == 303 and r.location == made_base
          and q1("SELECT COUNT(*) FROM GC_USER WHERE USER_NO = %s" % made_no) == '1'
          and '삭제할 수 없습니다' in dialog_html(m.get(r.location).body))

    # --- 소유자 변경 ---
    m.post(base + '/users/add', {'userId': 'board_a', 'permType': 'READ'})
    for form, expect in [({'ownerId': ''}, '새 소유자의 ID 를 입력해 주세요'), ({'ownerId': 'nobody_here'}, '인 사용자가 없습니다'),
                         ({'ownerId': 'MADE_1'}, '이미 이 저장소의 소유자')]:
        r = m.post(base + '/owner', form)
        item = dialog_html(r.body)
        check('소유자 변경 거부 (입력 값 유지): ' + expect, r.status == 200 and expect in item
              and ('name="ownerId" value="%s"' % form['ownerId']) in item, r.status)
    r = m.post(base + '/owner', {'ownerId': 'board_a'}, csrf=False)
    check('CSRF 없는 소유자 변경은 403', r.status == 403)
    r = m.post(base + '/owner', {'ownerId': 'board_a'})
    check('소유자 변경: 새 소유자의 권한 행은 지움', r.status == 303 and r.location == base
          and q1("SELECT OWNER_NO FROM GC_REPO WHERE REPO_ID = 'Adm_Repo'") == a_no
          and q1("SELECT COUNT(*) FROM GC_REPO_PERM WHERE REPO_NO = %s" % REPO_SQL) == '0'
          and log_count('저장소 소유자 변경: Adm_Repo (바뀐이 → board_a)', 'ADMIN') == 1, r.status)
    check('새 소유자는 설정 사용, 이전 소유자는 접근 불가', a.get('/repo/Adm_Repo/settings/users').status == 200
          and made.get('/repo/Adm_Repo').status == 403)

    # --- 사용자 삭제 ---
    update("INSERT INTO GC_POST (BOARD_NO, TITLE, CONTENT, AUTHOR_NO, CREATED_AT, UPDATED_AT) SELECT BOARD_NO, '남는 글',"
           " '내용', %s, NOW(), NOW() FROM GC_BOARD WHERE IS_SYSTEM = FALSE ORDER BY BOARD_NO FETCH FIRST 1 ROWS ONLY" % made_no)
    made.post('/me/token', {})
    update("INSERT INTO GC_REPO_PERM (REPO_NO, USER_NO, PERM_TYPE, CREATED_AT) SELECT REPO_NO, %s, 'READ', NOW()"
           " FROM GC_REPO WHERE REPO_ID = 'Adm_Repo'" % made_no)
    item = dialog_html(m.get(base).body)
    check('소유자 변경 안내와 새 소유자는 관리 팝업 안에', '소유자를 board_a 사용자로 바꿨습니다' in item
          and ('href="/admin/users/%s"' % a_no) in item)
    item = dialog_html(m.get(made_base).body)
    check('삭제 버튼과 확인 창', ('action="%s/delete"' % made_base) in item and 'data-confirm="사용자 Made_1 을(를) 삭제할까요?' in item)
    r = m.post(made_base + '/delete', {})
    check('사용자 삭제: 토큰과 권한은 함께 삭제, 세션 종료', r.status == 303 and r.location == '/admin/users'
          and q1("SELECT COUNT(*) FROM GC_USER WHERE USER_NO = %s" % made_no) == '0'
          and q1("SELECT COUNT(*) FROM GC_TOKEN WHERE USER_NO = %s" % made_no) == '0'
          and q1("SELECT COUNT(*) FROM GC_REPO_PERM WHERE USER_NO = %s" % made_no) == '0'
          and made.get('/').status == 303, r.status)
    check('삭제한 사용자의 글은 남고 (삭제된 사용자) 표시', q1("SELECT AUTHOR_NO FROM GC_POST WHERE TITLE = '남는 글'") == 'NULL'
          and '(삭제된 사용자)' in a.get('/board/%s' % q1("SELECT BOARD_NO FROM GC_POST WHERE TITLE = '남는 글'")).body)
    check('사용자 삭제 ADMIN 로그', log_count('사용자 삭제: Made_1 %', 'ADMIN') == 1)
    check('삭제한 사용자 화면은 404', m.get(made_base).status == 404 and m.post(made_base + '/delete', {}).status == 404)
    r = m.post('/admin/users/%s/delete' % q1("SELECT USER_NO FROM GC_USER WHERE IS_MASTER = TRUE"), {})
    check('마스터는 삭제할 수 없음', r.status == 303 and q1("SELECT COUNT(*) FROM GC_USER WHERE IS_MASTER = TRUE") == '1')
    update("DELETE FROM GC_POST")

    # --- 저장소 삭제 ---
    check('삭제 전 디렉토리 있음', os.path.isdir(repo_dir))
    r = m.post(base + '/delete', {}, csrf=False)
    check('CSRF 없는 저장소 삭제는 403', r.status == 403 and os.path.isdir(repo_dir))
    r = m.post(base + '/delete', {})
    check('저장소 삭제: DB, 디렉토리 정리 후 목록으로', r.status == 303 and r.location == '/admin/repos'
          and q1("SELECT COUNT(*) FROM GC_REPO WHERE REPO_ID = 'Adm_Repo'") == '0' and not os.path.exists(repo_dir)
          and log_count('저장소 삭제: Adm_Repo (소유자: 글쓴이A)', 'ADMIN') == 1, r.status)
    check('삭제한 저장소는 404', m.get(base).status == 404 and a.get('/repo/Adm_Repo').status == 404)
    check('일반 사용자의 저장소 관리 요청은 403', a.get('/admin/repos').status == 403
          and a.post('/admin/repos/Adm_Repo/delete', {}).status == 403)


def stage8_boards():
    print('== 단계 8-3. 관리 > 게시판 관리')
    m = logged_in_client(MASTER_ID, MASTER_PW)
    a = logged_in_client('board_a', 'board-a-pass')
    notice_no = q1("SELECT BOARD_NO FROM GC_BOARD WHERE IS_SYSTEM = TRUE")
    free_no = q1("SELECT BOARD_NO FROM GC_BOARD WHERE IS_SYSTEM = FALSE ORDER BY BOARD_NO")
    max_sort = int(q1("SELECT MAX(SORT_ORDER) FROM GC_BOARD"))
    r = m.get('/admin/boards')
    create = dialog_html(r.body, 'gc-dialog-create')
    check('게시판 목록: 시스템 게시판 표시, 글 등록 권한, 누르면 설정 팝업', r.status == 200
          and ('<a href="/admin/boards/%s" data-dialog-link' % notice_no) in r.body
          and ('<a href="/admin/boards/%s" data-dialog-link' % free_no) in r.body and 'data-row-link' in r.body
          and '시스템 게시판</span>' in r.body and 'gc-badge-warn">관리자만<' in r.body and 'gc-badge-muted">모든 사용자<' in r.body
          and 'href="/admin/boards" class="gc-active"' in r.body, r.status)
    check('게시판 목록: 목록에서는 고칠 수 없고 신설 폼은 닫힌 팝업 안에만', '/edit"' not in r.body and '/delete"' not in r.body
          and 'data-dialog-open="gc-dialog-create"' in r.body and 'action="/admin/boards/new"' in create
          and r.body.count('action="/admin/boards/new"') == 1 and not is_auto_dialog(create) and 'id="gc-dialog-item"' not in r.body)
    check('신설 칸의 표시 순서 기본값은 가장 큰 값 + 1', ('name="sortOrder" value="%d"' % (max_sort + 1)) in create)
    boards = q1("SELECT COUNT(*) FROM GC_BOARD")
    for form, expect in [({'name': '', 'sortOrder': '1'}, '게시판 이름은 1자 이상'),
                         ({'name': '   ', 'sortOrder': '1'}, '게시판 이름은 1자 이상'),
                         ({'name': 'x' * 101, 'sortOrder': '1'}, '게시판 이름은 1자 이상'),
                         ({'name': '이름', 'sortOrder': 'abc'}, '표시 순서는 0 이상'),
                         ({'name': '이름', 'sortOrder': '-1'}, '표시 순서는 0 이상'),
                         ({'name': '이름', 'sortOrder': '10000'}, '표시 순서는 0 이상')]:
        r = m.post('/admin/boards/new', form)
        create = dialog_html(r.body, 'gc-dialog-create')
        check('게시판 신설 거부 (신설 팝업이 열린 채 안내): ' + expect, r.status == 200 and expect in create
              and 'gc-alert-error' in create and is_auto_dialog(create), r.status)
    check('거부된 게시판은 만들어지지 않음', q1("SELECT COUNT(*) FROM GC_BOARD") == boards)
    r = m.post('/admin/boards/new', {'name': '<b>x</b>', 'sortOrder': 'abc', 'adminOnly': '1'})
    create = dialog_html(r.body, 'gc-dialog-create')
    check('거부 후 입력 값 이스케이프, 체크 유지', 'value="&lt;b&gt;x&lt;/b&gt;"' in create and 'value="abc"' in create
          and 'name="adminOnly" value="1" checked> 관리자만 글을' in create)
    check('CSRF 없는 게시판 신설은 403', m.post('/admin/boards/new', {'name': 'x', 'sortOrder': '1'}, csrf=False).status == 403)

    r = m.post('/admin/boards/new', {'name': '<질문> 게시판', 'sortOrder': '0', 'adminOnly': '1'})
    new_no = q1("SELECT MAX(BOARD_NO) FROM GC_BOARD")
    check('게시판 신설', r.status == 303 and r.location == '/admin/boards'
          and q("SELECT NAME, SORT_ORDER, ADMIN_ONLY_WRITE, IS_SYSTEM FROM GC_BOARD WHERE BOARD_NO = %s" % new_no)
          == '<질문> 게시판\t0\tTRUE\tFALSE\n'
          and log_count('게시판 신설: <질문> 게시판(#%s) (표시 순서 0, 관리자만 등록: 예)' % new_no, 'ADMIN') == 1, r.status)
    r = a.get('/')
    menu = r.body[r.body.index('<summary>커뮤니티</summary>'):]
    check('새 게시판이 커뮤니티 메뉴 맨 앞에 (이스케이프)',
          menu.index('<a href="/board/%s">&lt;질문&gt; 게시판</a>' % new_no) < menu.index('<a href="/board/%s">' % notice_no))
    r = a.get('/board/%s' % new_no)
    check('관리자만 등록 게시판: 일반 사용자 글쓰기 불가', r.status == 200 and '/new">글쓰기' not in r.body
          and a.post('/board/%s/new' % new_no, {'title': 't', 'content': 'c'}).status == 403)

    board_base = '/admin/boards/%s' % new_no
    r = m.get(board_base)
    item = dialog_html(r.body)
    check('게시판 설정 팝업 (자동으로 열림): 이름, 표시 순서, 관리자만 등록, 게시글 수, 삭제', r.status == 200 and is_auto_dialog(item)
          and all(x in item for x in ['>&lt;질문&gt; 게시판</h2>', 'action="%s/edit"' % board_base, 'value="&lt;질문&gt; 게시판"',
                                      'name="sortOrder" value="0"', 'name="adminOnly" value="1" checked', '게시글 0개',
                                      'href="/board/%s"' % new_no, 'action="%s/delete"' % board_base,
                                      'data-dialog-return="/admin/boards"'])
          and 'data-row-link' in r.body and not is_auto_dialog(dialog_html(r.body, 'gc-dialog-create')), r.status)
    item = dialog_html(m.get('/admin/boards/%s' % notice_no).body)
    check('시스템 게시판 설정 팝업: 고칠 수는 있고 삭제 버튼 대신 안내', ('action="/admin/boards/%s/edit"' % notice_no) in item
          and '/delete"' not in item and '시스템 게시판</span></h2>' in item and '로그인 직후 화면에 쓰이므로 삭제할 수 없습니다' in item)
    for p in ['/admin/boards/999999', '/admin/boards/abc', '/admin/boards/0']:
        check('없는 게시판 설정 팝업 404: ' + p, m.get(p).status == 404)

    edit = board_base + '/edit'
    r = m.post(edit, {'name': '', 'sortOrder': '1'})
    item = dialog_html(r.body)
    check('설정 변경 거부 (설정 팝업 안에 안내): 빈 이름', r.status == 200 and is_auto_dialog(item)
          and '게시판 이름은 1자 이상' in item and 'gc-alert-error' in item)
    r = m.post(edit, {'name': '<질문>', 'sortOrder': '99999'})
    item = dialog_html(r.body)
    check('설정 변경 거부: 표시 순서 범위 (입력 값 유지)', r.status == 200 and '표시 순서는 0 이상' in item
          and 'value="&lt;질문&gt;"' in item and 'name="sortOrder" value="99999"' in item
          and 'name="adminOnly" value="1">' in item and '>&lt;질문&gt; 게시판</h2>' in item
          and q1("SELECT NAME FROM GC_BOARD WHERE BOARD_NO = %s" % new_no) == '<질문> 게시판')
    r = m.post(edit, {'name': ' 질문 ', 'sortOrder': '5'})
    check('설정 변경: 이름, 표시 순서, 관리자만 등록 해제 후 설정 팝업 주소로', r.status == 303 and r.location == board_base
          and q("SELECT NAME, SORT_ORDER, ADMIN_ONLY_WRITE FROM GC_BOARD WHERE BOARD_NO = %s" % new_no) == '질문\t5\tFALSE\n'
          and log_count("게시판 설정 변경: #%s 이름 '<질문> 게시판' → '질문', 표시 순서 0 → 5, 관리자만 등록 예 → 아니오"
                        % new_no, 'ADMIN') == 1, r.status)
    r = m.get(board_base)
    item = dialog_html(r.body)
    check('저장 안내는 다시 열린 설정 팝업 안에, 목록에도 반영', "게시판 &#39;질문&#39; 의 설정을 저장했습니다" in item
          and 'value="질문"' in item and ('<a href="%s" data-dialog-link aria-haspopup="dialog">질문</a>' % board_base) in r.body)
    r = a.post('/board/%s/new' % new_no, {'title': '질문 있어요', 'content': '내용'})
    check('관리자만 등록을 풀면 일반 사용자도 글쓰기', r.status == 303, r.status)
    a.post('/board/%s/new' % new_no, {'title': '질문 둘', 'content': '내용'})

    r = m.post('/admin/boards/%s/edit' % notice_no, {'name': '알림', 'sortOrder': '1', 'adminOnly': '1'})
    check('시스템 게시판도 이름 변경 가능', r.status == 303 and q1("SELECT NAME FROM GC_BOARD WHERE BOARD_NO = %s" % notice_no) == '알림')
    m.post('/admin/boards/%s/edit' % notice_no, {'name': '공지사항', 'sortOrder': '1', 'adminOnly': '1'})
    m.get('/admin/boards/%s' % notice_no)
    r = m.post('/admin/boards/%s/delete' % notice_no, {})
    check('시스템 게시판은 삭제 거부 (설정 팝업 안에 안내)', r.status == 303 and r.location == '/admin/boards/%s' % notice_no
          and q1("SELECT COUNT(*) FROM GC_BOARD WHERE BOARD_NO = %s" % notice_no) == '1'
          and '삭제할 수 없습니다' in dialog_html(m.get(r.location).body), r.status)

    item = dialog_html(m.get(board_base).body)
    check('삭제 확인 창에 게시글 수', 'data-confirm="게시판 &#39;질문&#39; 과(와) 게시글 2개를 모두 삭제할까요?' in item
          and '게시글 2개' in item)
    check('CSRF 없는 게시판 삭제는 403', m.post('/admin/boards/%s/delete' % new_no, {}, csrf=False).status == 403)
    r = m.post('/admin/boards/%s/delete' % new_no, {})
    check('게시판 삭제: 게시글도 함께 삭제, 목록으로', r.status == 303 and r.location == '/admin/boards'
          and q1("SELECT COUNT(*) FROM GC_BOARD WHERE BOARD_NO = %s" % new_no) == '0'
          and q1("SELECT COUNT(*) FROM GC_POST WHERE BOARD_NO = %s" % new_no) == '0'
          and log_count('게시판 삭제: 질문(#%s), 게시글 2개 함께 삭제' % new_no, 'ADMIN') == 1, r.status)
    r = m.get('/admin/boards')
    check('삭제 안내는 목록 위에, 팝업은 닫힘', "게시판 &#39;질문&#39; 과(와) 게시글 2개를 삭제했습니다" in r.body
          and 'id="gc-dialog-item"' not in r.body and m.get(board_base).status == 404)
    check('삭제한 게시판은 404, 메뉴에서 빠짐', a.get('/board/%s' % new_no).status == 404
          and ('href="/board/%s"' % new_no) not in a.get('/').body)
    for p in ['/admin/boards/999999/edit', '/admin/boards/abc/delete']:
        check('없는 게시판 관리 요청 404: ' + p, m.post(p, {'name': 'x', 'sortOrder': '1'}).status == 404)
    check('일반 사용자의 게시판 관리 요청은 403', a.get('/admin/boards').status == 403
          and a.get('/admin/boards/%s' % free_no).status == 403
          and a.post('/admin/boards/new', {'name': 'x', 'sortOrder': '1'}).status == 403
          and a.post('/admin/boards/%s/delete' % free_no, {}).status == 403
          and q1("SELECT COUNT(*) FROM GC_BOARD WHERE BOARD_NO = %s" % free_no) == '1')


SETTING_KEYS = ['login.fail.max.count', 'login.fail.window.minutes', 'session.timeout.minutes', 'log.retention.days']


def stage8_settings():
    print('== 단계 8-4. 관리 > 기본 설정')
    m = logged_in_client(MASTER_ID, MASTER_PW)
    a = logged_in_client('board_a', 'board-a-pass')
    current = dict((k, q1("SELECT SETTING_VALUE FROM GC_SETTING WHERE SETTING_KEY = '%s'" % k)) for k in SETTING_KEYS)
    r = m.get('/admin/settings')
    check('기본 설정 화면: 실행 중 설정 4개(현재 값), 서버 기동 설정', r.status == 200
          and all(('name="%s" value="%s"' % (k, v)) in r.body for k, v in current.items())
          and '로그인 차단 기준 횟수' in r.body and '지금 실행 중: 포트' in r.body and 'name="port"' in r.body
          and 'name="bind"' in r.body and 'href="/admin/settings" class="gc-active"' in r.body, r.status)
    for change, expect in [({'login.fail.max.count': '0'}, '로그인 차단 기준 횟수 은(는) 1 이상 1000 이하'),
                           ({'login.fail.max.count': 'abc'}, '로그인 차단 기준 횟수 은(는)'),
                           ({'login.fail.window.minutes': ''}, '로그인 차단 판정 시간 및 차단 시간 은(는) 1 이상 1440 이하'),
                           ({'session.timeout.minutes': '10081'}, '세션 만료 시간 은(는) 1 이상 10080 이하'),
                           ({'log.retention.days': '3651'}, 'DB 로그 보관 기간 은(는) 1 이상 3650 이하')]:
        form = dict(current)
        form['login.fail.max.count'] = '3'
        form.update(change)
        r = m.post('/admin/settings', form)
        check('실행 중 설정 거부: ' + expect, r.status == 200 and expect in r.body and 'gc-alert-error' in r.body, r.status)
    check('거부하면 하나도 저장하지 않음', q1("SELECT SETTING_VALUE FROM GC_SETTING WHERE SETTING_KEY = 'login.fail.max.count'")
          == current['login.fail.max.count'])
    r = m.post('/admin/settings', dict(current, **{'session.timeout.minutes': '<b>'}))
    check('거부 후 입력 값 이스케이프', 'value="&lt;b&gt;"' in r.body)
    check('CSRF 없는 설정 저장은 403', m.post('/admin/settings', dict(current), csrf=False).status == 403)
    r = m.post('/admin/settings', dict(current))
    check('바뀐 값이 없으면 안내만', r.status == 303 and '바뀐 값이 없습니다' in m.get('/admin/settings').body
          and log_count('기본 설정 변경:%', 'ADMIN') == 0, r.status)

    r = m.post('/admin/settings', dict(current, **{'login.fail.max.count': '3', 'session.timeout.minutes': '45'}))
    check('실행 중 설정 저장', r.status == 303 and q1("SELECT SETTING_VALUE FROM GC_SETTING WHERE SETTING_KEY ="
                                                 " 'login.fail.max.count'") == '3'
          and q1("SELECT SETTING_VALUE FROM GC_SETTING WHERE SETTING_KEY = 'session.timeout.minutes'") == '45', r.status)
    check('바뀐 설정만 ADMIN 로그', log_count('기본 설정 변경: 로그인 차단 기준 횟수(login.fail.max.count) %s → 3회'
                                         % current['login.fail.max.count'], 'ADMIN') == 1
          and log_count('기본 설정 변경: 세션 만료 시간(session.timeout.minutes) %s → 45분'
                        % current['session.timeout.minutes'], 'ADMIN') == 1
          and log_count('기본 설정 변경:%', 'ADMIN') == 2)
    r = m.get('/admin/settings')
    check('저장 안내와 저장된 값 표시', '설정 2개를 저장했습니다' in r.body and 'name="login.fail.max.count" value="3"' in r.body)
    update("DELETE FROM GC_LOGIN_FAIL")
    for i in range(3):
        login(Client('127.0.0.3'), 'board_b', 'wrong-password')
    r = login(Client('127.0.0.3'), 'board_b', 'board-b-pass')
    check('바꾼 차단 기준(3회)이 바로 적용', r.status == 200 and '로그인이 잠시 차단되었습니다' in r.body, r.status)
    update("DELETE FROM GC_LOGIN_FAIL")
    m.post('/admin/settings', dict(current))
    check('설정 되돌리기', all(q1("SELECT SETTING_VALUE FROM GC_SETTING WHERE SETTING_KEY = '%s'" % k) == v
                            for k, v in current.items()))

    props = os.path.join(GITCAFE_DIR, 'gitcafe.properties')
    with open(props, 'rb') as f:
        original = f.read()
    for form, expect in [({'port': '0', 'bind': '0.0.0.0'}, '포트는 1 이상 65535 이하'),
                         ({'port': '70000', 'bind': '0.0.0.0'}, '포트는 1 이상 65535 이하'),
                         ({'port': 'x', 'bind': '0.0.0.0'}, '포트는 1 이상 65535 이하'),
                         ({'port': '18999', 'bind': 'bad host!'}, '바인딩 주소는 영문'),
                         ({'port': '18999', 'bind': ''}, '바인딩 주소는 영문')]:
        r = m.post('/admin/settings/server', form)
        check('서버 기동 설정 거부: ' + expect, r.status == 200 and expect in r.body, r.status)
    with open(props, 'rb') as f:
        check('거부하면 파일을 바꾸지 않음', f.read() == original)
    check('CSRF 없는 서버 설정 저장은 403', m.post('/admin/settings/server', {'port': '18999', 'bind': '127.0.0.1'},
                                             csrf=False).status == 403)
    r = m.post('/admin/settings/server', {'port': '18999', 'bind': '127.0.0.1'})
    with open(props, 'r', encoding='utf-8') as f:
        text = f.read()
    check('서버 기동 설정 저장: 파일에 기록', r.status == 303 and 'server.port=18999' in text and 'server.bind=127.0.0.1' in text
          and log_count('서버 기동 설정 변경: 포트 % → 18999, 바인딩 주소 % → 127.0.0.1 (재시작 후 적용)', 'ADMIN') == 1, r.status)
    r = m.get('/admin/settings')
    check('재시작 후 적용 안내, 실행 중인 값은 그대로', '다시 시작해야 적용됩니다' in r.body
          and '저장된 값(포트 18999, 바인딩 주소 127.0.0.1)은 다시 시작하면 적용됩니다' in r.body
          and 'name="port" value="18999"' in r.body)
    with open(props, 'wb') as f:
        f.write(original)
    check('일반 사용자의 기본 설정 요청은 403', a.get('/admin/settings').status == 403
          and a.post('/admin/settings', dict(current, **{'login.fail.max.count': '1'})).status == 403
          and a.post('/admin/settings/server', {'port': '1', 'bind': '1.1.1.1'}).status == 403
          and q1("SELECT SETTING_VALUE FROM GC_SETTING WHERE SETTING_KEY = 'login.fail.max.count'")
          == current['login.fail.max.count'])


def stage8_logs():
    print('== 단계 8-5. 관리 > 로그 조회, ADMIN 로그')
    m = logged_in_client(MASTER_ID, MASTER_PW)
    a = logged_in_client('board_a', 'board-a-pass')
    total = int(q1("SELECT COUNT(*) FROM GC_LOG"))
    newest = q1("SELECT MESSAGE FROM GC_LOG ORDER BY CREATED_AT DESC, LOG_NO DESC FETCH FIRST 1 ROWS ONLY")
    r = m.get('/admin/logs')
    rows = re.findall(r'<td class="gc-col-date">\d{4}-\d\d-\d\d \d\d:\d\d:\d\d</td>', r.body)
    check('로그 목록: 전체 건수, 최근 로그부터, 한 쪽 50건', r.status == 200 and ('%d건' % total) in r.body
          and html.escape(newest, quote=True).replace('&#x27;', '&#39;') in r.body and len(rows) == min(50, total)
          and 'href="/admin/logs" class="gc-active"' in r.body, (total, len(rows)))
    check('로그 목록: 검색 칸 (유형, 심각도, 기간, 키워드)', all(x in r.body for x in [
        'name="type"', '<option value="ADMIN">관리 (ADMIN)</option>', 'name="level"', 'name="from"', 'name="to"', 'name="q"']))
    check('로그 쪽 이동', total <= 50 or 'href="/admin/logs?page=2">2</a>' in r.body)

    admin_count = int(q1("SELECT COUNT(*) FROM GC_LOG WHERE LOG_TYPE = 'ADMIN'"))
    r = m.get('/admin/logs?type=ADMIN')
    types = re.findall(r'<td class="gc-col-date">[^<]*</td><td>([^<]*)</td>', r.body)
    check('유형 조건', ('%d건' % admin_count) in r.body and types and set(types) == {'관리'}
          and '<option value="ADMIN" selected>' in r.body, (admin_count, set(types)))
    warn_count = int(q1("SELECT COUNT(*) FROM GC_LOG WHERE LOG_LEVEL = 'WARN'"))
    r = m.get('/admin/logs?level=WARN')
    check('심각도 조건', ('%d건' % warn_count) in r.body and 'gc-badge-muted">INFO<' not in r.body, warn_count)
    r = m.get('/admin/logs?type=NOPE&level=x')
    check('알 수 없는 유형과 심각도는 전체', ('%d건' % total) in r.body)

    update("INSERT INTO GC_LOG (LOG_TYPE, LOG_LEVEL, USER_ID, CLIENT_IP, MESSAGE, DETAIL, CREATED_AT) VALUES ('GIT', 'WARN',"
           " 'someone', '10.1.2.3', '<script>zqx</script> 100%_done', 'line1' || CHAR(10) || '<b>trace</b>',"
           " TIMESTAMP '2026-01-15 10:00:00')")
    log_no = q1("SELECT LOG_NO FROM GC_LOG WHERE USER_ID = 'someone'")
    q_ = urllib.parse.quote
    for keyword, expect in [('100%_done', 1), ('100%_d', 1), ('100x', 0), ('zqx', 1), ('ZQX', 1),
                            ('someone', 1), ('10.1.2.3', 1), ('%_d', 1)]:
        r = m.get('/admin/logs?q=' + q_(keyword))
        check('키워드 조건 (%%, _ 는 글자 그대로, 대소문자 무시): %s → %d건' % (keyword, expect), ('>%d건<' % expect) in r.body)
    r = m.get('/admin/logs?q=done')
    check('메시지 이스케이프, 상세 표시', '&lt;script&gt;zqx&lt;/script&gt; 100%_done' in r.body and '<script>zqx' not in r.body
          and 'gc-badge-muted">상세<' in r.body and 'gc-badge-warn">WARN<' in r.body)
    for query, expect in [('from=2026-01-15&to=2026-01-15', 1), ('from=2026-01-16&to=2026-01-14', 1),
                          ('from=2026-01-16&to=2026-01-20', 0), ('to=2026-01-14', 0), ('to=2026-01-15', 1)]:
        r = m.get('/admin/logs?' + query)
        check('기간 조건: %s → %d건' % (query, expect), ('>%d건<' % expect) in r.body)
    r = m.get('/admin/logs?from=2026-13-40&to=abc')
    check('형식이 틀린 날짜는 무시하고 안내', ('>%d건<' % (total + 1)) in r.body
          and '시작일 형식이 올바르지 않아 무시했습니다' in r.body and '종료일 형식이' in r.body)

    r = m.get('/admin/logs?type=GIT&q=' + q_('100%_done'))
    link = '/admin/logs/%s?type=GIT&amp;q=100%%25_done&amp;page=1' % log_no
    check('상세 링크에 검색 조건 유지', ('href="%s"' % link) in r.body, link)
    r = m.get(link.replace('&amp;', '&'))
    check('로그 상세: 항목, 상세 내용 이스케이프, 목록으로 돌아가는 링크', r.status == 200 and all(x in r.body for x in [
        '로그 #%s' % log_no, '2026-01-15 10:00:00', 'Git (GIT)', 'someone', '10.1.2.3',
        '&lt;script&gt;zqx&lt;/script&gt; 100%_done', 'line1\n&lt;b&gt;trace&lt;/b&gt;',
        'href="/admin/logs?type=GIT&amp;q=100%25_done&amp;page=1"']) and '<b>trace' not in r.body, r.status)
    for p in ['/admin/logs/999999999', '/admin/logs/abc', '/admin/logs/0']:
        check('없는 로그 404: ' + p, m.get(p).status == 404)
    update("DELETE FROM GC_LOG WHERE USER_ID = 'someone'")
    check('일반 사용자의 로그 조회는 403', a.get('/admin/logs').status == 403 and a.get('/admin/logs/%s' % log_no).status == 403)

    for prefix in ['사용자 생성:', '사용자 정보 수정:', '사용자 비밀번호 변경:', '토큰 무효화:', '사용자 잠금:', '사용자 잠금 해제:',
                   '사용자 삭제:', '저장소 권한 추가:', '저장소 권한 변경:', '저장소 권한 철회:', '저장소 소유자 변경:', '저장소 삭제:',
                   '게시판 신설:', '게시판 설정 변경:', '게시판 삭제:', '기본 설정 변경:', '서버 기동 설정 변경:',
                   '게시글 등록:', '게시글 수정:', '게시글 삭제:']:
        check('ADMIN 로그 기록: ' + prefix, log_count(prefix + '%', 'ADMIN') >= 1)
    check('관리 작업 로그에 관리자 ID 와 IP', q("SELECT USER_ID, CLIENT_IP FROM GC_LOG WHERE LOG_TYPE = 'ADMIN'"
                                         " AND MESSAGE LIKE '사용자 생성: Made_1%'") == MASTER_ID + '\t127.0.0.1\n')


# =============================================================================================
HANGUL = re.compile('[가-힣]+')


def data_words():
    """DB 에 들어 있는 사용자 데이터(닉네임, 저장소 이름과 설명, 게시판 이름, 게시글 제목)를 모은다. 한글 검사에서 뺀다."""
    words = set()
    for sql in ["SELECT NICKNAME FROM GC_USER", "SELECT NAME FROM GC_REPO", "SELECT DESCRIPTION FROM GC_REPO",
                "SELECT NAME FROM GC_BOARD", "SELECT TITLE FROM GC_POST", "SELECT CONTENT FROM GC_POST"]:
        for line in q(sql).split('\n'):
            for word in HANGUL.findall(line):
                words.add(word)
    words.add('한국어')
    return words


def hangul_left(body, allowed):
    """화면에 남은 한글 중 사용자 데이터가 아닌 것을 돌려준다."""
    found = set(HANGUL.findall(html.unescape(body))) - allowed
    return sorted(found)


def english_client(user_id=None, password=None):
    c = Client() if user_id is None else logged_in_client(user_id, password)
    c.cookies['GCLANG'] = 'en'
    return c


def stage_i18n():
    print('== 다국어: 언어 판정, 언어 선택, 영어 화면')
    c = Client()
    c.headers['Accept-Language'] = 'en-US,en;q=0.9,ko;q=0.8'
    r = c.get('/login')
    check('Accept-Language 가 영어이면 영어 화면', r.status == 200 and '<html lang="en"' in r.body
          and r.header('Content-Language') == 'en', r.header('Content-Language'))
    check('언어 선택 상자: 두 언어, 지금 언어 선택됨', '<select id="gc-lang-select" aria-label="Language"' in r.body
          and '<option value="ko">한국어</option><option value="en" selected>English</option>' in r.body)
    check('GET 화면의 다시 열 주소는 지금 주소', 'data-reload-url="/login"' in r.body)
    r = Client().get('/login')
    check('언어 정보가 없으면 한국어', '<html lang="ko"' in r.body and r.header('Content-Language') == 'ko'
          and '<option value="ko" selected>한국어</option>' in r.body)
    c = Client()
    c.headers['Accept-Language'] = 'ko-KR,ko;q=0.9'
    c.cookies['GCLANG'] = 'en'
    check('쿠키가 Accept-Language 보다 먼저', '<html lang="en"' in c.get('/login').body)
    c.cookies['GCLANG'] = 'xx'
    check('알 수 없는 쿠키 값은 무시', '<html lang="ko"' in c.get('/login').body)
    c = Client()
    c.headers['Accept-Language'] = 'ja-JP,fr;q=0.8'
    check('지원하지 않는 언어만 있으면 영어', '<html lang="en"' in c.get('/login').body)
    r = Client().get('/static/js/gitcafe.js')
    check('언어 전환 스크립트: localStorage 저장과 쿠키', r.status == 200 and "localStorage.setItem(LANG_STORAGE_KEY" in r.body
          and "LANG_STORAGE_KEY = 'gitcafe.lang'" in r.body and "LANG_COOKIE = 'GCLANG'" in r.body)

    allowed = data_words()
    m = english_client(MASTER_ID, MASTER_PW)
    r = m.get('/')
    check('영어: 상단 바 메뉴', all(x in r.body for x in ['<summary>Repositories</summary>', '>New repository</a>',
          '<summary>Community</summary>', '>Profile</a>', '<summary>Administration</summary>', '>Log out</button>',
          '<a href="/admin/users">Users</a>', 'aria-label="Main menu"']), '')
    check('영어: 처음 화면에 데이터 외 한글 없음', not hangul_left(r.body, allowed), hangul_left(r.body, allowed))
    free_no = q1("SELECT BOARD_NO FROM GC_BOARD WHERE IS_SYSTEM = FALSE ORDER BY BOARD_NO")
    r = m.get('/board/%s' % free_no)
    check('영어: 게시판 목록', r.status == 200 and '>New post</a>' in r.body and not hangul_left(r.body, allowed),
          hangul_left(r.body, allowed))
    r = m.get('/board/%s/new' % free_no)
    check('영어: 글쓰기 화면', r.status == 200 and '>Cancel</a>' in r.body and 'You can use Markdown' in r.body
          and not hangul_left(r.body, allowed), hangul_left(r.body, allowed))
    m.headers['Referer'] = 'http://127.0.0.1:%d/board/%s/new' % (PORT, free_no)
    r = m.post('/board/%s/new' % free_no, {'title': '', 'content': 'x'})
    check('영어: 입력 검증 문구, POST 화면의 다시 열 주소는 직전 화면', r.status == 200
          and 'Enter a title of 1 to 255 characters.' in r.body
          and ('data-reload-url="/board/%s/new"' % free_no) in r.body, r.status)
    m.headers['Referer'] = 'http://evil.example/board/1'
    r = m.post('/board/%s/new' % free_no, {'title': '', 'content': 'x'})
    check('다른 서버의 Referer 는 다시 열 주소로 쓰지 않음', 'data-reload-url="/"' in r.body)
    del m.headers['Referer']
    m.post('/board/%s/new' % free_no, {'title': 'english post', 'content': 'body'})
    post_no = q1("SELECT MAX(POST_NO) FROM GC_POST")
    r = m.get('/board/%s/%s' % (free_no, post_no))
    check('영어: 글 화면과 안내', r.status == 200 and 'The post was published.' in r.body and '>Back to list</a>' in r.body
          and 'Delete this post? This cannot be undone.' in r.body and not hangul_left(r.body, allowed),
          hangul_left(r.body, allowed))
    update("DELETE FROM GC_POST WHERE POST_NO = %s" % post_no)
    r = m.get('/board/999999')
    check('영어: 오류 화면 (문구 키)', r.status == 404 and 'The board could not be found.' in r.body and '>Not found</h1>' in r.body
          and 'Go to the home page' in r.body and not hangul_left(r.body, allowed), hangul_left(r.body, allowed))
    r = m.get('/no/such/page')
    check('영어: 라우터의 404', r.status == 404 and 'The page could not be found.' in r.body)
    r = m.post('/board/%s/new' % free_no, {'title': 't', 'content': 'c', '_csrf': 'x' * 64})
    check('영어: CSRF 오류 화면', r.status == 403 and 'The security check failed' in r.body)
    u = english_client('board_a', 'board-a-pass')
    r = u.get('/admin/users')
    check('영어: 관리 메뉴 403', r.status == 403 and 'This menu is for the administrator only.' in r.body)
    check('찾지 못한 문구 키 없음', probe('/__probe/missing-keys') == '', probe('/__probe/missing-keys'))


def push_ascii(repo_dir):
    """영어 화면 검사용: 한글이 없는 파일들을 커밋해 bare 저장소 디렉토리로 직접 push 한다."""
    work = os.path.join(SHELL_DIR, 'work_en')
    shutil.rmtree(work, ignore_errors=True)
    os.makedirs(work)
    files = {'README.md': b'# Hello\n\nEnglish readme\n', 'docs/guide.txt': b'guide\n',
             'bin.dat': bytes([0, 1, 2, 255]) * 50, 'big.txt': b'a' * (1024 * 1024 + 10), 'empty.txt': b''}
    for path, data in files.items():
        full = os.path.join(work, *path.split('/'))
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, 'wb') as f:
            f.write(data)
    run_git(['init', '-q', '-b', 'main'], cwd=work)
    run_git(['add', '-A'], cwd=work)
    run_git(['commit', '-q', '-m', 'first commit'], cwd=work)
    run_git(['push', '-q', repo_dir, 'main'], cwd=work)


def log_words():
    """로그 조회 화면에는 DB 로그(한국어로 기록함)가 그대로 나오므로 그 낱말도 뺀다."""
    words = set()
    for line in q("SELECT MESSAGE FROM GC_LOG").split('\n') + q("SELECT DETAIL FROM GC_LOG WHERE DETAIL IS NOT NULL").split('\n'):
        words.update(HANGUL.findall(line))
    return words


def stage_i18n_sweep():
    print('== 다국어: 모든 화면을 영어로 확인')
    m = english_client(MASTER_ID, MASTER_PW)
    r = m.post('/repo/new', {'repoId': 'i18n_repo', 'name': 'i18n repo', 'description': 'english desc'})
    check('영어: 저장소 생성 후 안내', r.status == 303)
    push_ascii(os.path.join(GITCAFE_DIR, 'repos', 'i18n_repo.git'))
    m.get('/repo/i18n_repo/settings/users')
    m.post('/repo/i18n_repo/settings/users/add', {'userId': 'board_a', 'permType': 'READ'})
    master_no = q1("SELECT USER_NO FROM GC_USER WHERE IS_MASTER = TRUE")
    a_no = q1("SELECT USER_NO FROM GC_USER WHERE USER_ID = 'board_a'")
    notice_no = q1("SELECT BOARD_NO FROM GC_BOARD WHERE IS_SYSTEM = TRUE")
    log_no = q1("SELECT MAX(LOG_NO) FROM GC_LOG")
    allowed = data_words()
    with_logs = allowed | log_words()
    pages = ['/', '/me', '/repo/new', '/repo/i18n_repo', '/repo/i18n_repo/tree/docs', '/repo/i18n_repo/blob/docs/guide.txt',
             '/repo/i18n_repo/blob/bin.dat', '/repo/i18n_repo/blob/big.txt', '/repo/i18n_repo/blob/empty.txt',
             '/repo/i18n_repo/settings/users', '/repo/i18n_repo/settings/delete', '/board/%s' % notice_no,
             '/admin/users', '/admin/users/%s' % master_no, '/admin/users/%s' % a_no, '/admin/repos', '/admin/repos/i18n_repo',
             '/admin/boards', '/admin/boards/%s' % notice_no, '/admin/settings', '/admin/logs', '/admin/logs/%s' % log_no,
             '/admin/logs?from=bad&to=2026-99-99']
    for p in pages:
        r = m.get(p)
        left = hangul_left(r.body, with_logs if p.startswith('/admin/logs') else allowed)
        check('영어 화면: ' + p, r.status == 200 and '<html lang="en"' in r.body and not left, (r.status, left))
    for p in ['/repo/no_such_repo', '/repo/i18n_repo/blob/none.txt', '/admin/users/999999', '/board/1/999999']:
        r = m.get(p)
        check('영어 오류 화면: ' + p, r.status == 404 and not hangul_left(r.body, allowed), hangul_left(r.body, allowed))

    a = english_client('board_a', 'board-a-pass')
    for p in ['/', '/me', '/repo/i18n_repo', '/repo/i18n_repo/settings/users']:
        r = a.get(p)
        expect = 403 if p.endswith('/settings/users') else 200
        check('영어 화면 (일반 사용자): ' + p, r.status == expect and not hangul_left(r.body, allowed),
              (r.status, hangul_left(r.body, allowed)))

    posts = [(m, '/me/profile', {'email': 'bad'}), (a, '/me/password', {'currentPassword': 'wrong-pass-1', 'newPassword': 'x',
              'newPasswordConfirm': 'x'}), (m, '/repo/new', {'repoId': 'ab', 'name': 'n', 'description': ''}),
             (m, '/repo/i18n_repo/settings/users/add', {'userId': 'nobody_here', 'permType': 'READ'}),
             (m, '/admin/users/new', {'userId': 'ab', 'nickname': 'n', 'email': 'e', 'password': 'p', 'passwordConfirm': 'p'}),
             (m, '/admin/users/%s/profile' % a_no, {'nickname': '', 'email': ''}),
             (m, '/admin/users/%s/password' % a_no, {'newPassword': 'short', 'newPasswordConfirm': 'short'}),
             (m, '/admin/repos/i18n_repo/owner', {'ownerId': 'nobody_here'}),
             (m, '/admin/boards/new', {'name': '', 'sortOrder': 'x'}),
             (m, '/admin/boards/%s/edit' % notice_no, {'name': '', 'sortOrder': '1'}),
             (m, '/admin/settings', {'login.fail.max.count': '0'}),
             (m, '/admin/settings/server', {'port': '0', 'bind': '0.0.0.0'})]
    for client, path, form in posts:
        client.get('/me')
        r = client.post(path, form)
        left = hangul_left(r.body, allowed)
        check('영어 입력 오류 화면: POST ' + path, r.status == 200 and 'gc-alert-error' in r.body and not left, (r.status, left))
    update("DELETE FROM GC_LOGIN_FAIL")

    for path, form, after in [('/admin/boards/new', {'name': 'tmp board', 'sortOrder': '50'}, '/admin/boards'),
                              ('/admin/boards/%s/edit' % notice_no,
                               {'name': q1("SELECT NAME FROM GC_BOARD WHERE IS_SYSTEM = TRUE"), 'adminOnly': '1',
                                'sortOrder': q1("SELECT SORT_ORDER FROM GC_BOARD WHERE IS_SYSTEM = TRUE")},
                               '/admin/boards/%s' % notice_no),
                              ('/admin/users/%s/lock' % a_no, {}, '/admin/users/%s' % a_no),
                              ('/admin/users/%s/unlock' % a_no, {}, '/admin/users/%s' % a_no),
                              ('/repo/i18n_repo/settings/users/update', {'userNo': a_no, 'permType': 'PUSH'},
                               '/repo/i18n_repo/settings/users')]:
        m.get(after)
        r = m.post(path, form)
        page = m.get(after)
        left = hangul_left(page.body, allowed)
        check('영어 안내 문구 (flash): POST ' + path, r.status == 303 and 'gc-alert-success' in page.body and not left, left)
    update("DELETE FROM GC_BOARD WHERE NAME = 'tmp board'")

    anon = Client()
    anon.headers['Accept-Language'] = 'en'
    anon.get('/login')
    r = anon.post('/login', {'userId': 'board_a', 'password': 'wrong-password'})
    check('영어 로그인 실패 안내', r.status == 200 and 'gc-alert-error' in r.body and not hangul_left(r.body, allowed),
          hangul_left(r.body, allowed))
    update("DELETE FROM GC_LOGIN_FAIL")

    a = english_client('board_a', 'board-a-pass')
    a.get('/me')
    a.post('/me/token', {})
    token = q1("SELECT TOKEN FROM GC_TOKEN WHERE USER_NO = %s" % a_no)
    refs = '/git/%s.git/info/refs?service=git-upload-pack'
    for name, credentials, repo, status in [('저장소 없음', ('board_a', token), 'no_such_repo', 404),
                                            ('푸시 권한 없음', ('board_a', token), 'i18n_repo', 403),
                                            ('인증 실패', ('board_a', 'x' * 64), 'i18n_repo', 401)]:
        path = refs % repo if status != 403 else '/git/i18n_repo.git/info/refs?service=git-receive-pack'
        if status == 403:
            update("UPDATE GC_REPO_PERM SET PERM_TYPE = 'READ' WHERE USER_NO = %s" % a_no)
        en = git_http(path, credentials, headers={'Accept-Language': 'en-US,en;q=0.9'})
        ko = git_http(path, credentials, headers={'Accept-Language': 'ko-KR,ko;q=0.9'})
        plain = git_http(path, credentials)
        en_text, ko_text = en.body.decode('utf-8'), ko.body.decode('utf-8')
        check('git 응답 언어 (%s): 영어/한국어/헤더 없음' % name, en.status == ko.status == plain.status == status
              and not HANGUL.search(en_text) and HANGUL.search(ko_text) and plain.body == ko.body, (en_text, ko_text))
    remote = 'http://board_a:%s@127.0.0.1:%d/git/no_such_repo.git' % (token, PORT)
    r_en = git_result(['ls-remote', remote], LANGUAGE='en', LC_ALL='en_US.UTF-8', LANG='en_US.UTF-8')
    r_ko = git_result(['ls-remote', remote], LANGUAGE='ko', LC_ALL='ko_KR.UTF-8', LANG='ko_KR.UTF-8')
    err_en = r_en.stderr.decode('utf-8', 'replace')
    err_ko = r_ko.stderr.decode('utf-8', 'replace')
    check('실제 git 클라이언트: 영어 환경에서 remote: 안내가 영어', r_en.returncode != 0 and 'remote: ' in err_en
          and not HANGUL.search(err_en.split('remote: ', 1)[1].split('\n')[0]), err_en)
    check('실제 git 클라이언트: 한국어 환경에서 remote: 안내가 한국어', r_ko.returncode != 0 and 'remote: ' in err_ko
          and HANGUL.search(err_ko.split('remote: ', 1)[1].split('\n')[0]) is not None, err_ko)
    check('찾지 못한 문구 키 없음 (전체 화면)', probe('/__probe/missing-keys') == '', probe('/__probe/missing-keys'))


# =============================================================================================
def stage_security():
    print('== 보안 점검에서 나온 수정 사항')
    m = logged_in_client(MASTER_ID, MASTER_PW)
    add_user('sec_user', '보안확인', 'sec@example.com', 'sec-user-pass')
    sec_no = q1("SELECT USER_NO FROM GC_USER WHERE USER_ID = 'sec_user'")
    u = logged_in_client('sec_user', 'sec-user-pass')

    # 다른 사람(마스터)처럼 보이는 닉네임
    u.get('/me')
    for nickname, expect in [('MASTER​', '보이지 않는 문자'), ('MASTER ', '보이지 않는 문자'),
                             ('ＭＡＳＴＥＲ', 'MASTER 는 마스터 관리자 전용'),
                             ('ab‮cd', '보이지 않는 문자')]:
        r = u.post('/me/profile', {'nickname': nickname, 'email': 'sec@example.com'})
        check('닉네임 거부: %r' % nickname, r.status == 200 and expect in r.body, r.status)
    m.get('/admin/users')
    r = m.post('/admin/users/new', {'userId': 'sec_two', 'nickname': 'MASTER⁠', 'email': 'sec2@example.com',
                                    'password': 'sec-two-pass', 'passwordConfirm': 'sec-two-pass'})
    check('관리자 사용자 생성에서도 닉네임 거부', r.status == 200 and '보이지 않는 문자' in r.body
          and q1("SELECT COUNT(*) FROM GC_USER WHERE USER_ID = 'sec_two'") == '0', r.status)
    check('평범한 공백이 든 닉네임은 허용', u.post('/me/profile', {'nickname': '보안 확인', 'email': 'sec@example.com'}).status == 303)

    # ID 칸에 비밀번호를 붙여 넣은 경우
    login(Client('127.0.0.3'), 'Secret!Pw#42', 'whatever-password')
    login(Client('127.0.0.3'), 'unknown_id_1', 'whatever-password')
    check('형식에 맞지 않는 입력 ID 는 로그에 남기지 않음 (길이만)',
          q1("SELECT COUNT(*) FROM GC_LOG WHERE USER_ID LIKE '%Secret%' OR MESSAGE LIKE '%Secret%'") == '0'
          and q1("SELECT COUNT(*) FROM GC_LOG WHERE USER_ID = '(형식에 맞지 않는 ID, 12자)'") == '1')
    check('형식에 맞는 없는 ID 는 그대로 기록', q1("SELECT COUNT(*) FROM GC_LOG WHERE USER_ID = 'unknown_id_1'") == '1')
    update("DELETE FROM GC_LOGIN_FAIL")

    # 관리자 본인 비밀번호는 관리 화면에서 바꾸지 못함
    master_no = q1("SELECT USER_NO FROM GC_USER WHERE IS_MASTER = TRUE")
    hash_before = q1("SELECT PW_HASH FROM GC_USER WHERE IS_MASTER = TRUE")
    r = m.get('/admin/users/%s' % master_no)
    check('관리자 본인 화면: 비밀번호 폼 대신 정보수정 안내', 'name="newPassword"' not in r.body and 'href="/me#password"' in r.body)
    r = m.post('/admin/users/%s/password' % master_no, {'newPassword': 'hijacked-pass', 'newPasswordConfirm': 'hijacked-pass'})
    check('관리자 본인 비밀번호 변경 요청은 정보수정으로 보내고 바꾸지 않음', r.status == 303 and r.location == '/me#password'
          and q1("SELECT PW_HASH FROM GC_USER WHERE IS_MASTER = TRUE") == hash_before, r.location)
    check('관리자 세션 유지, 원래 비밀번호로 로그인', m.get('/').status == 200 and login(Client(), MASTER_ID, MASTER_PW).status == 303)

    # 비밀번호를 바꿀 때 토큰도 무효화
    u.get('/me')
    u.post('/me/token', {})
    r = m.get('/admin/users/%s' % sec_no)
    check('비밀번호 폼에 토큰 무효화 선택 칸 (처음에 선택됨)', 'name="revokeToken" value="1" checked' in r.body)
    m.post('/admin/users/%s/password' % sec_no, {'newPassword': 'sec-user-pass2', 'newPasswordConfirm': 'sec-user-pass2'})
    check('선택하지 않으면 토큰 유지', q1("SELECT COUNT(*) FROM GC_TOKEN WHERE USER_NO = %s" % sec_no) == '1')
    r = m.post('/admin/users/%s/password' % sec_no, {'newPassword': 'sec-user-pass3', 'newPasswordConfirm': 'sec-user-pass3',
                                                    'revokeToken': '1'})
    check('선택하면 토큰도 무효화, 안내와 로그', r.status == 303 and q1("SELECT COUNT(*) FROM GC_TOKEN WHERE USER_NO = %s" % sec_no) == '0'
          and 'Git 토큰도 무효화했습니다' in m.get(r.location.split('#')[0]).body
          and log_count('사용자 비밀번호 변경: sec_user (토큰 무효화 함께)', 'ADMIN') == 1, r.status)

    # 잠긴 사용자는 소유자로 지정할 수 없음
    m.post('/repo/new', {'repoId': 'sec_repo', 'name': 'sec repo', 'description': ''})
    m.post('/admin/users/%s/lock' % sec_no, {})
    r = m.post('/admin/repos/sec_repo/owner', {'ownerId': 'sec_user'})
    check('잠긴 사용자에게 소유자 변경 거부', r.status == 200 and '잠긴 사용자는 소유자로 지정할 수 없습니다' in r.body
          and q1("SELECT OWNER_NO FROM GC_REPO WHERE REPO_ID = 'sec_repo'") == master_no, r.status)
    m.post('/admin/users/%s/unlock' % sec_no, {})
    m.post('/admin/repos/sec_repo/delete', {})

    # 사용자를 지우면 비밀번호 오입력 기록도 지움
    for i in range(2):
        login(Client('127.0.0.2'), 'sec_user', 'wrong-password')
    check('삭제 전 오입력 기록', q1("SELECT COUNT(*) FROM GC_LOGIN_FAIL WHERE USER_ID = 'sec_user'") == '2')
    m.get('/admin/users/%s' % sec_no)
    r = m.post('/admin/users/%s/delete' % sec_no, {})
    check('사용자 삭제 시 오입력 기록도 삭제', r.status == 303 and q1("SELECT COUNT(*) FROM GC_USER WHERE USER_ID = 'sec_user'") == '0'
          and q1("SELECT COUNT(*) FROM GC_LOGIN_FAIL WHERE USER_ID = 'sec_user'") == '0', r.status)
    update("DELETE FROM GC_LOGIN_FAIL")


# =============================================================================================
def css_block(css, selector):
    """CSS 에서 selector 로 시작하는 블록의 선언을 주석과 공백을 지운 목록으로 돌려준다. (중첩 괄호가 없는 블록용)"""
    start = css.index(selector + ' {') + len(selector) + 2
    body = css[start:css.index('}', start)]
    body = re.sub(r'/\*.*?\*/', '', body, flags=re.S)
    return [d.strip() for d in body.split(';') if d.strip()]


def stage_theme():
    print('== 밝은/어두운 화면 토글 (단계 17)')
    m = logged_in_client(MASTER_ID, MASTER_PW)
    r = m.get('/me')
    check('토글 버튼: 언어 선택 오른쪽, 스크립트가 켤 때까지 숨김, 눌림 상태와 설명', r.status == 200
          and re.search(r'<select id="gc-lang-select"[^>]*>.*?</select>\s*<button type="button" id="gc-theme-toggle" class="gc-theme-toggle"'
                        r' aria-pressed="false" aria-label="어두운 화면"\s+title="어두운 화면으로 바꾸기" data-title-dark="어두운 화면으로 바꾸기"'
                        r' data-title-light="밝은 화면으로 바꾸기" hidden>', r.body, re.S) is not None
          and 'class="gc-theme-moon"' in r.body and 'class="gc-theme-sun"' in r.body, r.status)
    check('고른 밝기가 없으면 html 에 data-theme 없음 (운영체제 설정을 따름)', 'data-theme=' not in r.body.split('>', 2)[1], '')
    for value in ('dark', 'light'):
        m.cookies['GCTHEME'] = value
        r = m.get('/me')
        check('GCTHEME=%s 쿠키이면 html 에 data-theme="%s"' % (value, value),
              re.search(r'<html lang="ko" data-reload-url="/me" data-theme="%s">' % value, r.body) is not None, '')
    for value in ('blue', '%22%3E%3Cscript%3E', ''):
        m.cookies['GCTHEME'] = value
        check('알 수 없는 GCTHEME 값은 무시: ' + repr(value), 'data-theme=' not in m.get('/me').body.split('>', 2)[1], '')
    m.cookies['GCTHEME'] = 'dark'
    r = m.get('/no/such/page')
    check('오류 화면도 고른 밝기를 따름', r.status == 404 and 'data-theme="dark"' in r.body.split('>', 2)[1], r.status)
    m.cookies.pop('GCTHEME', None)
    c = Client()
    c.cookies['GCTHEME'] = 'dark'
    check('로그인 전 화면(로그인)도 고른 밝기를 따름', 'data-theme="dark"' in c.get('/login').body.split('>', 2)[1], '')
    e = Client()
    e.headers['Accept-Language'] = 'en-US,en;q=0.9'
    r = e.get('/login')
    check('영어 화면의 토글 버튼 이름과 설명', 'aria-label="Dark theme"' in r.body
          and 'data-title-dark="Switch to the dark theme"' in r.body and 'data-title-light="Switch to the light theme"' in r.body, '')
    css = Client().get('/static/css/gitcafe.css').body
    forced, system = css_block(css, ':root[data-theme="dark"]'), css_block(css, ':root:not([data-theme="light"])')
    check('어두운 화면 토큰: 고른 경우(data-theme)와 운영체제 설정(media)의 두 블록이 같음', forced == system and len(forced) > 30,
          sorted(set(forced) ^ set(system)))
    check('운영체제 설정 블록은 prefers-color-scheme: dark 안에 있음',
          re.search(r'@media \(prefers-color-scheme: dark\) \{\s*:root:not\(\[data-theme="light"\]\) \{', css) is not None, '')
    check('팝업은 :root 의 color-scheme 을 물려받음 (light dark 고정 없음)', 'color-scheme: light dark' not in css, '')
    js = Client().get('/static/js/gitcafe.js').body
    check('토글 스크립트: localStorage(gitcafe.theme)와 GCTHEME 쿠키', "THEME_STORAGE_KEY = 'gitcafe.theme'" in js
          and "THEME_COOKIE = 'GCTHEME'" in js, '')


def final_checks():
    print('== 마무리 검사')
    check('ERROR 로그 없음', log_count('%', 'ERROR') == 0, q("SELECT MESSAGE FROM GC_LOG WHERE LOG_TYPE='ERROR'"))


try:
    stage3()
    stage4()
    stage5()
    stage6()
    stage7()
    made_no = stage8_users()
    stage8_repos(made_no)
    stage8_boards()
    stage8_settings()
    stage8_logs()
    stage_i18n()
    stage_i18n_sweep()
    stage_theme()
    stage_security()
    final_checks()
except Exception as e:
    import traceback
    traceback.print_exc()
    check('테스트 실행 중 예외 없음', False, e)
print('WEB_FAILS=%d' % fails)
