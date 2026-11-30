# -*- coding: utf-8 -*-
"""격리된 홈에서 실행 jar 의 포트 및 HTTPS 를 검사한다.

프로젝트 루트에서 python src/test/scripts/startup_test.py [java] [openssl] 로 실행한다.
선택한 JDK 의 keytool, OpenSSL, Git 과 빌드된 target/gitcafe.jar 가 필요하다.
"""

import contextlib
import http.client
import os
from pathlib import Path
import re
import shutil
import socket
import ssl
import subprocess
import sys
import tempfile
import time
import zipfile

from jar_test import ADMIN_ID, ADMIN_PW, Client


ROOT = Path(__file__).resolve().parents[3]
JAR = ROOT / 'target' / 'gitcafe.jar'
SETUP = {'userId': ADMIN_ID, 'password': ADMIN_PW, 'passwordConfirm': ADMIN_PW}
LOGIN = {'userId': ADMIN_ID, 'password': ADMIN_PW}


def free_port():
    with socket.socket() as sock:
        sock.bind(('127.0.0.1', 0))
        return sock.getsockname()[1]


def run(args, cwd=None, env=None, expected=0):
    result = subprocess.run(args, cwd=cwd, env=env, capture_output=True,
                            encoding='utf-8', errors='replace', timeout=45)
    output = result.stdout + result.stderr
    if result.returncode != expected:
        raise AssertionError(f'{args[0]}: expected {expected}, got {result.returncode}\n{output}')
    return output


def server_command(java, home, *args):
    return [java, f'-Duser.home={home}', '-Dfile.encoding=UTF-8', '-Dgitcafe.lang=en',
            '-Dsun.stdout.encoding=UTF-8', '-Dsun.stderr.encoding=UTF-8',
            '-Dstdout.encoding=UTF-8', '-Dstderr.encoding=UTF-8', '-jar', JAR, *args]


@contextlib.contextmanager
def server(java, home, port, client, *args):
    with tempfile.TemporaryFile() as log:
        process = subprocess.Popen(server_command(java, home, *args), stdout=log, stderr=log)
        try:
            deadline = time.monotonic() + 30
            last_error = None
            while time.monotonic() < deadline and process.poll() is None:
                try:
                    # 인증서 확인 및 HTTP 처리까지 완료해야 기동으로 본다.
                    if client.get('/static/css/gitcafe.css')[0] == 200:
                        break
                except (OSError, http.client.HTTPException) as error:
                    last_error = error
                    time.sleep(0.15)
            else:
                raise AssertionError(f'서버가 포트 {port} 에서 기동하지 않았습니다.') from last_error
            yield
        except Exception:
            log.seek(0)
            print(log.read().decode('utf-8', 'replace'))
            raise
        finally:
            if process.poll() is None:
                process.terminate()
                process.wait(timeout=15)


def write_config(path, port, *settings):
    path.write_bytes(('\r\n'.join((f'server.port={port}', 'server.bind=127.0.0.1', *settings))
                      + '\r\n').encode('utf-8'))


def login(client):
    assert client.get('/login')[0] == 200
    assert client.post('/login', LOGIN)[0] == 303 and 'GCSESSION' in client.cookies


def check_ports(java, home, properties):
    for options in [('-h',), ('--help',)]:
        assert 'Usage:' in run(server_command(java, home, *options))
    for options in [('-p',), ('-p', '0'), ('-p', '-1'), ('--port', '65536'),
                    ('--port=broken',), ('--port=',), ('-p', '+9881'),
                    ('-p', '8080', '--port=8081'), ('--unknown',)]:
        assert 'Usage:' in run(server_command(java, home, *options), expected=2)
    assert not home.exists()

    port = free_port()
    with server(java, home, port, Client(port), '-p', str(port)):
        assert Client(port).get('/')[1] == '/setup'
    assert f'server.port={port}' in properties.read_text(encoding='utf-8')
    write_config(properties, port, '# 다음에 그대로 유지할 주석', 'other.property = value')
    pre_setup_port = free_port()
    with server(java, home, pre_setup_port, Client(pre_setup_port), '--port', str(pre_setup_port)):
        assert Client(pre_setup_port).get('/')[1] == '/setup'
    assert f'server.port={pre_setup_port}' in properties.read_text(encoding='utf-8')
    with server(java, home, pre_setup_port, Client(pre_setup_port)):
        client = Client(pre_setup_port)
        assert client.get('/setup')[0] == 200
        assert all('Secure' not in header for header in client.set_cookies)
        assert client.post('/setup', SETUP)[0] == 303
        assert client.get('/login')[0] == 200
        # Windows 의 프로세스 종료는 JVM 종료 훅을 건너뛴다. H2 의 지연 기록을 기다린다.
        time.sleep(1)
    saved_text = properties.read_bytes()
    override = free_port()
    with server(java, home, override, Client(override), f'--port={override}'):
        client = Client(override)
        login(client)
        _, _, body = client.get('/admin/settings')
        assert f'<strong>{override}</strong>' in body and f'value="{pre_setup_port}"' in body
        assert '연결 방식: HTTP' in body
    assert properties.read_bytes() == saved_text
    with server(java, home, pre_setup_port, Client(pre_setup_port)):
        assert Client(pre_setup_port).get('/')[1].startswith('/login')
    print('PASS 도움말, 잘못된 포트, 초기설정 전 저장, 초기설정 후 일회성 포트')


def generate_key_stores(keytool, directory):
    common = [keytool, '-genkeypair', '-keyalg', 'RSA', '-keysize', '2048', '-storepass', 'store-pass',
              '-ext', 'SAN=ip:127.0.0.1,dns:localhost', '-noprompt']
    run([*common, '-storetype', 'PKCS12', '-keystore', 'server.p12',
         '-alias', 'p12', '-dname', 'CN=GitCafe P12', '-validity', '2'], cwd=directory)
    run([keytool, '-exportcert', '-rfc', '-storetype', 'PKCS12', '-keystore', 'server.p12', '-storepass', 'store-pass',
         '-alias', 'p12', '-file', 'public.pem'], cwd=directory)
    for alias in ['another', 'selected']:
        run([*common, '-storetype', 'JKS', '-keystore', 'server.jks', '-keypass', 'key-pass',
             '-alias', alias, '-dname', f'CN={alias}', '-validity', '2'], cwd=directory)
    run([keytool, '-exportcert', '-rfc', '-storetype', 'JKS', '-keystore', 'server.jks',
         '-storepass', 'store-pass', '-alias', 'selected', '-file', 'jks-public.pem'], cwd=directory)
    run([*common, '-storetype', 'JKS', '-keystore', 'expired.jks', '-keypass', 'store-pass',
         '-alias', 'expired', '-dname', 'CN=Expired', '-startdate', '2020/01/01 00:00:00',
         '-validity', '1'], cwd=directory)


def check_pkcs12(java, home, properties, directory, work):
    port = free_port()
    public = directory / 'public.pem'
    tls = ssl.create_default_context(cafile=str(public))
    tls.minimum_version = tls.maximum_version = ssl.TLSVersion.TLSv1_2
    settings = ('# UTF-8 설정 보존', 'server.ssl.keystore=ssl/server.p12',
                'server.ssl.keystore.password=store-pass', 'custom.setting : hello\\', '  world')
    write_config(properties, port, *settings)
    base = f'https://127.0.0.1:{port}'

    with server(java, home, port, Client(port, tls)):
        client = Client(port, tls)
        assert client.get('/login')[0] == 200 and any(
            sc.startswith('GCCSRF=') and '; Secure' in sc for sc in client.set_cookies)
        assert client.post('/login', LOGIN)[0] == 303 and any(
            sc.startswith('GCSESSION=') and '; Secure' in sc for sc in client.set_cookies)
        assert client.get('/repo/new')[0] == 200
        assert client.post('/repo/new', {'repoId': 'tls_repo', 'name': 'TLS repo', 'description': ''})[0] == 303
        assert f'{base}/git/tls_repo.git' in client.get('/repo/tls_repo')[2]
        assert client.post('/me/token', {})[0] == 303
        _, _, profile = client.request('GET', '/me', headers={'Accept-Language': 'en'})
        assert f'credential.{base}.helper' in profile and f'http.{base}/.sslCAInfo' in profile
        assert 'self-signed certificate' in profile
        token = re.search(r'id="gc-token">([0-9a-f]{64})<', profile).group(1)
        _, _, english = client.request('GET', '/admin/settings', headers={'Accept-Language': 'en'})
        assert 'Transport: HTTPS' in english and 'Certificate subject: GitCafe P12' in english
        assert 'store-pass' not in english and 'server.p12' not in english
        _, _, korean = client.get('/admin/settings')
        assert '연결 방식: HTTPS' in korean and '인증서 주체: GitCafe P12' in korean
        assert client.post('/admin/settings/server', {'port': str(free_port()), 'bind': '127.0.0.1'})[0] == 303
        assert properties.read_bytes().splitlines()[-len(settings):] == [
            line.encode('utf-8') for line in settings]

        git_env = {**os.environ, 'GIT_CONFIG_GLOBAL': str(work / 'gitconfig'),
                   'GIT_CONFIG_NOSYSTEM': '1', 'GIT_TERMINAL_PROMPT': '0'}
        git_env.pop('GIT_SSL_NO_VERIFY', None)
        for key, val in [(f'http.{base}/.sslCAInfo', str(public)),
                         (f'credential.{base}.helper', f'!f() {{ echo username={ADMIN_ID}; echo password={token}; }}; f')]:
            run(['git', 'config', '--global', key, val], env=git_env)
        repo = work / 'clone'
        run(['git', 'clone', f'{base}/git/tls_repo.git', repo], env=git_env)
        (repo / 'README.md').write_text('# HTTPS 검사\n', encoding='utf-8')
        run(['git', 'add', 'README.md'], cwd=repo, env=git_env)
        run(['git', '-c', 'user.name=test', '-c', 'user.email=test@example.org', 'commit', '-m', 'TLS test'],
            cwd=repo, env=git_env)
        run(['git', 'push', 'origin', 'HEAD:main'], cwd=repo, env=git_env)
        assert '<h1>HTTPS 검사</h1>' in client.get('/repo/tls_repo')[2]

        try:
            Client(port).get('/login')
        except (http.client.RemoteDisconnected, ConnectionResetError, http.client.BadStatusLine):
            pass
        else:
            raise AssertionError('HTTPS 포트가 일반 HTTP 요청을 처리했습니다.')
        older = ssl.create_default_context(cafile=str(public))
        older.minimum_version = older.maximum_version = ssl.TLSVersion.TLSv1_1
        older.set_ciphers('DEFAULT:@SECLEVEL=0')
        try:
            Client(port, older).get('/login')
        except ssl.SSLError as e:
            assert e.reason in ('TLSV1_ALERT_PROTOCOL_VERSION', 'SSLV3_ALERT_HANDSHAKE_FAILURE'), e
        else:
            raise AssertionError('TLS 1.1 연결을 허용했습니다.')
        assert client.post('/logout', {})[0] == 303
        assert any(sc.startswith('GCSESSION=') and 'Max-Age=0' in sc and '; Secure' in sc
                   for sc in client.set_cookies)
        assert "window.location.protocol === 'https:' ? '; Secure'" in client.get('/static/js/gitcafe.js')[2]
        time.sleep(1)

    # 저장소 안을 가리키는 인증서 설정도 그 파일을 ZIP 에서 제외한다.
    backup = work / 'backup.zip'
    relative_store = 'repos/tls_repo.git/test-material'
    shutil.copyfile(directory / 'server.p12', properties.parent / relative_store)
    write_config(properties, port, f'server.ssl.keystore={relative_store}', 'server.ssl.keystore.password=store-pass')
    run([java, f'-Duser.home={home}', '-cp', JAR, 'org.duckdns.hjow.gitcafe.tools.BackupTool',
         'backup', backup, '--yes'])
    with zipfile.ZipFile(backup) as archive:
        assert not any(name == relative_store or name.startswith('ssl/') or name.endswith(('.pem', '.jks', '.p12'))
                       for name in archive.namelist())
        assert f'server.ssl.keystore={relative_store}'.encode() in archive.read('gitcafe.properties')
    print('PASS PKCS12, TLS 1.2/HTTP/TLS 1.1, 쿠키, 한영 UI, 설정 보존, HTTPS Git clone/push, 백업')


def generate_pem(openssl, directory):
    def ossl(*args):
        return run([openssl, *args], cwd=directory)

    ossl('req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-subj', '/CN=Test Root',
         '-addext', 'basicConstraints=critical,CA:TRUE', '-addext', 'keyUsage=critical,keyCertSign,cRLSign',
         '-addext', 'subjectKeyIdentifier=hash', '-days', '2', '-out', 'root.pem', '-keyout', 'root-key.pem')
    ossl('req', '-new', '-newkey', 'rsa:2048', '-nodes', '-subj', '/CN=Test Intermediate',
         '-out', 'intermediate.csr', '-keyout', 'intermediate-key.pem')
    (directory / 'intermediate.ext').write_text(
        'basicConstraints=critical,CA:TRUE,pathlen:0\nkeyUsage=critical,keyCertSign,cRLSign\n'
        'subjectKeyIdentifier=hash\nauthorityKeyIdentifier=keyid\n')
    ossl('x509', '-req', '-in', 'intermediate.csr', '-CA', 'root.pem', '-CAkey', 'root-key.pem',
         '-CAcreateserial', '-days', '2', '-extfile', 'intermediate.ext', '-out', 'intermediate.pem')
    ossl('req', '-new', '-newkey', 'rsa:2048', '-nodes', '-subj', '/CN=PEM Server',
         '-out', 'server.csr', '-keyout', 'pkcs8.pem')
    (directory / 'server.ext').write_text(
        'basicConstraints=CA:FALSE\nsubjectAltName=IP:127.0.0.1\nextendedKeyUsage=serverAuth\n'
        'keyUsage=digitalSignature,keyEncipherment\nsubjectKeyIdentifier=hash\nauthorityKeyIdentifier=keyid\n')
    ossl('x509', '-req', '-in', 'server.csr', '-CA', 'intermediate.pem', '-CAkey', 'intermediate-key.pem',
         '-CAcreateserial', '-days', '2', '-extfile', 'server.ext', '-out', 'leaf.pem')
    ossl('rsa', '-in', 'pkcs8.pem', '-traditional', '-out', 'pkcs1.pem')
    ossl('ecparam', '-name', 'prime256v1', '-genkey', '-noout', '-out', 'sec1.pem')
    ossl('req', '-x509', '-new', '-key', 'sec1.pem', '-subj', '/CN=EC Server',
         '-addext', 'subjectAltName=IP:127.0.0.1', '-days', '2', '-out', 'ec-public.pem')
    ossl('pkcs8', '-topk8', '-in', 'pkcs8.pem', '-out', 'encrypted.pem', '-passout', 'pass:secret')
    (directory / 'fullchain.pem').write_bytes(
        (directory / 'leaf.pem').read_bytes() + (directory / 'intermediate.pem').read_bytes())


def check_material(java, home, properties, directory):
    store = ('server.ssl.keystore=ssl/server.jks', 'server.ssl.keystore.password=store-pass',
             'server.ssl.key.password=key-pass', 'server.ssl.key.alias=selected', 'server.ssl.keystore.type=JKS')
    port = free_port()
    for trust, settings in [
        ('jks-public.pem', store),
        ('root.pem', ('server.ssl.certificate=ssl/leaf.pem', 'server.ssl.certificate.key=ssl/pkcs8.pem',
                      'server.ssl.certificate.chain=ssl/intermediate.pem')),
        ('root.pem', ('server.ssl.certificate=ssl/fullchain.pem', 'server.ssl.certificate.key=ssl/pkcs1.pem')),
        ('ec-public.pem', (f'server.ssl.certificate={(directory / "ec-public.pem").as_posix()}',
                           'server.ssl.certificate.key=ssl/sec1.pem')),
    ]:
        write_config(properties, port, *settings)
        tls = ssl.create_default_context(cafile=str(directory / trust))
        client = Client(port, tls)
        with server(java, home, port, client):
            assert client.get('/login')[0] == 200
            if trust == 'root.pem':
                login(client)
                assert 'sslCAInfo' not in client.get('/me')[2]

    for settings, key, filename, reason in [
        (('server.ssl.keystore=ssl/missing.p12',), 'server.ssl.keystore', 'missing.p12', '읽을 수 없습니다'),
        (('server.ssl.keystore=ssl/server.p12', 'server.ssl.keystore.password=secret-failed'),
         'server.ssl.keystore.password', 'server.p12', '비밀번호'),
        ((*store[:2], 'server.ssl.key.password=secret-failed'), 'server.ssl.key.password', 'server.jks', '비밀번호'),
        ((*store[:3], 'server.ssl.key.alias=missing'), 'server.ssl.key.alias', 'server.jks', '개인키 항목'),
        (('server.ssl.certificate=ssl/leaf.pem',), 'server.ssl.certificate.key', 'gitcafe.properties', '경로'),
        (('server.ssl.certificate=ssl/leaf.pem', 'server.ssl.certificate.key=ssl/root-key.pem'),
         'server.ssl.certificate.key', 'root-key.pem', '짝이 맞지'),
        (('server.ssl.certificate=ssl/leaf.pem', 'server.ssl.certificate.key=ssl/encrypted.pem'),
         'server.ssl.certificate.key', 'encrypted.pem', 'openssl pkcs8'),
        (('server.ssl.certificate=ssl/leaf.pem', 'server.ssl.certificate.key=ssl/pkcs8.pem',
          'server.ssl.certificate.chain=ssl/root.pem'), 'server.ssl.certificate.chain', 'root.pem', '체인'),
        (('server.ssl.keystore=ssl/server.p12', 'server.ssl.certificate=ssl/leaf.pem'),
         'server.ssl.certificate', 'gitcafe.properties', '중 하나'),
    ]:
        write_config(properties, port, *settings)
        output = run(server_command(java, home), expected=1)
        assert all(part in output for part in (key, filename, reason)), output
        assert 'secret-failed' not in output
        log = (properties.parent / 'logs' / 'gitcafe.0.log').read_text(encoding='utf-8')
        assert filename in log and 'secret-failed' not in log
        assert '시작 완료' not in output

    write_config(properties, port, 'server.ssl.keystore=ssl/expired.jks', 'server.ssl.keystore.password=store-pass')
    # 이 검사는 클라이언트가 실제로 만료된 인증서를 받아 보는 데에만 검증을 끈다.
    tls = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    tls.check_hostname = False
    tls.verify_mode = ssl.CERT_NONE
    with server(java, home, port, Client(port, tls)):
        log = (properties.parent / 'logs' / 'gitcafe.0.log').read_text(encoding='utf-8')
        assert 'SSL 인증서가 만료되었습니다' in log
    print('PASS JKS, RSA PKCS#8/PKCS#1, EC SEC1, 체인, 만료 경고, 잘못된 TLS 설정 기동 거부')


def main():
    java = shutil.which(sys.argv[1] if len(sys.argv) > 1 else 'java')
    openssl = sys.argv[2] if len(sys.argv) > 2 else 'openssl'
    if not java or not JAR.exists():
        raise SystemExit('빌드된 target/gitcafe.jar 와 JDK 의 java가 필요합니다.')
    keytool = Path(java).with_name('keytool' + Path(java).suffix)
    target = ROOT / 'target'
    with tempfile.TemporaryDirectory(prefix='startup-', dir=target) as name:
        work = Path(name)
        home = work / 'home'
        properties = home / '.gitcafe' / 'gitcafe.properties'
        check_ports(java, home, properties)
        directory = properties.parent / 'ssl'
        directory.mkdir()
        generate_key_stores(keytool, directory)
        check_pkcs12(java, home, properties, directory, work)
        generate_pem(openssl, directory)
        check_material(java, home, properties, directory)


if __name__ == '__main__':
    main()
