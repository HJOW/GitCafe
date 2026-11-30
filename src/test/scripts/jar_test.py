# -*- coding: utf-8 -*-
"""실행 jar(java -jar gitcafe.jar) 를 실제로 띄워 검사하는 시나리오. run-jar-test.sh 가 단계별로 부른다.

사용법: python jar_test.py <포트> <단계> <작업 디렉토리>
  fresh     : 초기설정 전 상태인지 확인한다. (모든 화면이 /setup 으로 가고, git 주소는 503)
  setup     : 초기설정, 로그인, 저장소 생성, 토큰 발급, git clone/push, 게시판, 관리 화면을 확인한다.
  persisted : 다시 띄운 뒤 데이터가 남아 있는지 확인한다. (로그인, 저장소, 게시글, git clone)
항목마다 PASS 또는 FAIL 을 출력하고, 끝에 JAR_FAILS=실패수 를 출력한다.
"""
import http.client, os, re, shutil, subprocess, sys, urllib.parse

ADMIN_ID = 'jar_admin'
ADMIN_PW = 'jar-admin-pass'
fails = 0


def check(name, ok, detail=''):
    global fails
    print(('PASS ' if ok else 'FAIL ') + name + ((' : ' + str(detail)) if detail != '' else ''))
    if not ok:
        fails += 1


class Client:
    """쿠키와 CSRF 토큰을 기억하는 간단한 브라우저 흉내. 리다이렉트는 따라가지 않는다."""

    def __init__(self, port=None, tls=None):
        self.port = PORT if port is None else port
        self.tls = tls
        self.cookies = {}
        self.csrf = None
        self.set_cookies = []

    def request(self, method, path, form=None, headers=None):
        if self.tls is None:
            conn = http.client.HTTPConnection('127.0.0.1', self.port, timeout=30)
        else:
            conn = http.client.HTTPSConnection('127.0.0.1', self.port, timeout=30, context=self.tls)
        hdrs = {'Host': '127.0.0.1:%d' % self.port}
        hdrs.update(headers or {})
        if self.cookies:
            hdrs['Cookie'] = '; '.join('%s=%s' % kv for kv in self.cookies.items())
        body = None
        if form is not None:
            form = dict(form)
            if '_csrf' not in form and self.csrf:
                form['_csrf'] = self.csrf
            body = urllib.parse.urlencode(form, encoding='utf-8')
            hdrs['Content-Type'] = 'application/x-www-form-urlencoded'
        conn.request(method, path, body=body, headers=hdrs)
        r = conn.getresponse()
        data = r.read().decode('utf-8', 'replace')
        conn.close()
        self.set_cookies = r.msg.get_all('Set-Cookie') or []
        for sc in self.set_cookies:
            name, _, rest = sc.partition('=')
            if 'Max-Age=0' in sc:
                self.cookies.pop(name, None)
            else:
                self.cookies[name] = rest.split(';')[0]
        m = re.search(r'name="_csrf" value="([0-9a-f]{64})"', data)
        if m:
            self.csrf = m.group(1)
        return r.status, r.getheader('Location'), data

    def get(self, path):
        return self.request('GET', path)

    def post(self, path, form):
        return self.request('POST', path, form)


def git(args, cwd=None):
    """사용자의 git 설정을 건드리지 않도록 빈 전역 설정으로 git 을 실행한다."""
    env = dict(os.environ)
    env['GIT_CONFIG_GLOBAL'] = os.path.join(WORK, 'gitconfig')
    env['GIT_CONFIG_NOSYSTEM'] = '1'
    env['GIT_TERMINAL_PROMPT'] = '0'
    open(env['GIT_CONFIG_GLOBAL'], 'a').close()
    return subprocess.run(['git'] + args, cwd=cwd, env=env, capture_output=True, text=True, encoding='utf-8')


def login():
    c = Client()
    c.get('/login')
    status, location, _ = c.post('/login', {'userId': ADMIN_ID, 'password': ADMIN_PW})
    return c, status == 303 and 'GCSESSION' in c.cookies


def remote(token):
    return 'http://%s:%s@127.0.0.1:%d/git/jar_repo.git' % (ADMIN_ID, token, PORT)


def phase_fresh():
    c = Client()
    for path in ['/', '/login', '/admin/users', '/board/1', '/repo/new']:
        status, location, _ = c.get(path)
        check('초기설정 전: %s 는 /setup 으로' % path, status == 303 and location == '/setup', (status, location))
    status, _, body = c.get('/setup')
    check('초기설정 화면', status == 200 and 'GitCafe 초기설정' in body and 'name="userId"' in body, status)
    status, _, _ = c.request('GET', '/git/jar_repo.git/info/refs?service=git-upload-pack')
    check('초기설정 전 git 주소는 503', status == 503, status)
    status, _, body = Client().request('GET', '/setup', headers={'Accept-Language': 'en-US,en;q=0.9'})
    left = sorted(set(re.findall('[가-힣]+', body)) - {'한국어'})
    check('초기설정 화면 (영어)', status == 200 and '<html lang="en"' in body and not left, left)
    check('공통 바닥글과 라이선스 창', 'Copyright 2026 HJOW' in body and '>License</button>' in body
          and '<dialog id="gc-license-dialog"' in body and 'GitCafe and third-party licenses' in body)
    for name, text in {
        'gitcafe': 'Apache License',
        'h2': 'Mozilla Public License',
        'jgit': 'Eclipse Distribution License',
        'javaewah': 'Apache License',
        'slf4j': 'Permission is hereby granted',
        'commonmark': 'Atlassian',
    }.items():
        status, _, body = c.get('/static/licenses/' + name)
        check('배포 라이선스 원문: ' + name, status == 200 and text in body, status)
    check('라이선스 허용 목록 밖의 파일은 404', c.get('/static/licenses/MANIFEST.MF')[0] == 404)


def phase_setup():
    c = Client()
    c.get('/setup')
    status, location, _ = c.post('/setup', {'userId': ADMIN_ID, 'password': ADMIN_PW, 'passwordConfirm': ADMIN_PW})
    check('초기설정 완료 후 로그인 화면으로', status == 303 and location.startswith('/login'), (status, location))
    status, location, _ = Client().get('/')
    check('초기설정 후 첫 화면은 로그인', status == 303 and location.startswith('/login'), (status, location))
    c, ok = login()
    check('마스터 로그인', ok)
    status, _, body = c.get('/')
    check('로그인 직후 화면과 메뉴', status == 200 and '<summary>관리</summary>' in body and 'gc-nickname">MASTER<' in body, status)
    for path in ['/admin/users', '/admin/repos', '/admin/boards', '/admin/settings', '/admin/logs', '/board/1', '/board/2', '/me']:
        status, _, body = c.get(path)
        check('화면 열기: ' + path, status == 200 and '준비 중' not in body, status)
    status, location, _ = c.post('/board/1/new', {'title': 'jar 공지', 'content': '**실행 jar** 검사'})
    check('공지 등록', status == 303, status)
    status, _, body = c.get('/')
    check('공지가 로그인 직후 화면에', 'jar 공지' in body and '<strong>실행 jar</strong>' in body)
    status, location, _ = c.post('/repo/new', {'repoId': 'jar_repo', 'name': 'jar 저장소', 'description': ''})
    check('저장소 생성', status == 303 and location == '/repo/jar_repo', (status, location))
    c.get('/me')
    status, _, _ = c.post('/me/token', {})
    _, _, body = c.get('/me')
    m = re.search(r'id="gc-token">([0-9a-f]{64})<', body)
    check('토큰 발급', m is not None)
    token = m.group(1) if m else 'x'
    clone_dir = os.path.join(WORK, 'clone1')
    shutil.rmtree(clone_dir, ignore_errors=True)
    r = git(['clone', remote(token), clone_dir])
    check('빈 저장소 clone', r.returncode == 0, r.stderr.strip()[-200:])
    if r.returncode == 0:
        with open(os.path.join(clone_dir, 'README.md'), 'w', encoding='utf-8') as f:
            f.write('# jar 저장소\n\n실행 jar 검사\n')
        git(['add', 'README.md'], cwd=clone_dir)
        git(['-c', 'user.name=jar', '-c', 'user.email=jar@example.com', 'commit', '-m', 'first'], cwd=clone_dir)
        r = git(['push', 'origin', 'HEAD:main'], cwd=clone_dir)
        check('push', r.returncode == 0, r.stderr.strip()[-200:])
    status, _, body = c.get('/repo/jar_repo')
    check('저장소 페이지에 README', status == 200 and '실행 jar 검사' in body and 'README.md' in body, status)
    with open(os.path.join(WORK, 'token'), 'w') as f:
        f.write(token)


def phase_persisted():
    status, location, _ = Client().get('/')
    check('다시 띄운 뒤 첫 화면은 로그인 (초기설정 아님)', status == 303 and location.startswith('/login'), (status, location))
    c, ok = login()
    check('다시 띄운 뒤 마스터 로그인', ok)
    status, _, body = c.get('/repo/jar_repo')
    check('다시 띄운 뒤 저장소와 README', status == 200 and '실행 jar 검사' in body, status)
    status, _, body = c.get('/')
    check('다시 띄운 뒤 공지', 'jar 공지' in body)
    with open(os.path.join(WORK, 'token')) as f:
        token = f.read().strip()
    clone_dir = os.path.join(WORK, 'clone2')
    shutil.rmtree(clone_dir, ignore_errors=True)
    r = git(['clone', remote(token), clone_dir])
    check('다시 띄운 뒤 clone', r.returncode == 0 and os.path.isfile(os.path.join(clone_dir, 'README.md')),
          r.stderr.strip()[-200:])


if __name__ == '__main__':
    PORT, phase, WORK = int(sys.argv[1]), sys.argv[2], sys.argv[3]
    try:
        {'fresh': phase_fresh, 'setup': phase_setup, 'persisted': phase_persisted}[phase]()
    except Exception as e:
        import traceback
        traceback.print_exc()
        check('검사 실행 중 예외 없음', False, e)
    print('JAR_FAILS=%d' % fails)
