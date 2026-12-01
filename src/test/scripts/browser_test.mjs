// GitCafe 관리 화면의 레이어 팝업을 실제 브라우저(Chromium 계열 headless, DevTools 프로토콜)로 확인한다.
// web_test.py 는 HTTP 만 보므로, 팝업을 여닫는 화면 스크립트(gitcafe.js)와 화면 배치는 이 검사로 확인한다.
//
// 사용법 (프로젝트 루트에서, mvn package 후): node src/test/scripts/browser_test.mjs [브라우저 실행 파일] [java]
//   * Node 22 이상이 필요하다. (내장 WebSocket, fetch 사용. 외부 패키지 없음)
//   * 브라우저를 주지 않으면 Edge, Chrome 의 기본 설치 경로에서 찾는다. java 를 주지 않으면 PATH 의 java 를 쓴다.
//   * target/gitcafe.jar 를 임시 홈(target/browser-work/home)으로 띄운다. (포트 18095, 브라우저 디버깅 포트 9333)
//   * 화면 사진은 target/browser-work/shots 에 남는다. 모두 통과하면 마지막 줄이 "== 결과: 실패 0 건" 이고 종료 코드가 0 이다.
import { spawn } from 'node:child_process';
import { existsSync, mkdirSync, writeFileSync, rmSync } from 'node:fs';
import { join, resolve } from 'node:path';

const BROWSERS = [
  'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
  'C:/Program Files/Microsoft/Edge/Application/msedge.exe',
  'C:/Program Files/Google/Chrome/Application/chrome.exe',
  (process.env.LOCALAPPDATA || '') + '/Google/Chrome/Application/chrome.exe',
  '/usr/bin/microsoft-edge', '/usr/bin/google-chrome', '/usr/bin/chromium',
];
const edgePath = process.argv[2] || BROWSERS.find((p) => existsSync(p));
const javaPath = process.argv[3] || 'java';
const jarPath = resolve('target/gitcafe.jar');
const workDir = resolve('target/browser-work');
if (!edgePath || !existsSync(jarPath)) {
  console.log('브라우저 또는 target/gitcafe.jar 를 찾지 못했습니다. 사용법: node src/test/scripts/browser_test.mjs [브라우저 실행 파일] [java]');
  process.exit(2);
}
const PORT = 18095;
const DEBUG_PORT = 9333;
const BASE = `http://127.0.0.1:${PORT}`;
const home = join(workDir, 'home');
const profile = join(workDir, 'browser-profile');
const shots = join(workDir, 'shots');

rmSync(workDir, { recursive: true, force: true });
mkdirSync(join(home, '.gitcafe'), { recursive: true });
mkdirSync(profile, { recursive: true });
mkdirSync(shots, { recursive: true });
writeFileSync(join(home, '.gitcafe', 'gitcafe.properties'), `server.port=${PORT}\nserver.bind=127.0.0.1\n`);

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
let failures = 0;
function check(name, ok, detail) {
  console.log((ok ? 'PASS ' : 'FAIL ') + name + (ok || detail === undefined ? '' : ' : ' + JSON.stringify(detail)));
  if (!ok) failures++;
}

function connect(url) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(url);
    let nextId = 1;
    const pending = new Map();
    const listeners = [];
    ws.onmessage = (ev) => {
      const msg = JSON.parse(ev.data);
      if (msg.id && pending.has(msg.id)) {
        const { res, rej } = pending.get(msg.id);
        pending.delete(msg.id);
        if (msg.error) rej(new Error(msg.error.message)); else res(msg.result);
      } else if (msg.method) {
        for (const l of listeners.slice()) l(msg);
      }
    };
    ws.onerror = (e) => reject(e);
    ws.onopen = () => resolve({
      send(method, params = {}) {
        const id = nextId++;
        ws.send(JSON.stringify({ id, method, params }));
        return new Promise((res, rej) => pending.set(id, { res, rej }));
      },
      on(method, fn) {
        listeners.push((msg) => { if (msg.method === method) fn(msg.params); });
      },
      once(method, timeout = 15000) {
        return new Promise((res, rej) => {
          const l = (msg) => { if (msg.method === method) { clearTimeout(t); remove(); res(msg.params); } };
          const remove = () => { const i = listeners.indexOf(l); if (i >= 0) listeners.splice(i, 1); };
          const t = setTimeout(() => { remove(); rej(new Error('timeout ' + method)); }, timeout);
          listeners.push(l);
        });
      },
      close() { ws.close(); },
    });
  });
}

let cdp;
async function js(expr) {
  const r = await cdp.send('Runtime.evaluate', { expression: expr, awaitPromise: true, returnByValue: true });
  if (r.exceptionDetails) {
    throw new Error('JS error: ' + ((r.exceptionDetails.exception && r.exceptionDetails.exception.description) || r.exceptionDetails.text));
  }
  return r.result.value;
}
async function navigating(action) {
  const load = cdp.once('Page.loadEventFired');
  await action();
  await load;
  await sleep(100);
}
async function go(path) {
  await navigating(() => cdp.send('Page.navigate', { url: BASE + path }));
}
async function waitFor(expr, timeout = 5000) {
  const end = Date.now() + timeout;
  while (Date.now() < end) {
    if (await js(expr)) return true;
    await sleep(100);
  }
  return false;
}
async function clickAt(selector) {
  const box = await js(`(() => { const el = document.querySelector(${JSON.stringify(selector)}); if (!el) return null;
    el.scrollIntoView({block: 'center'}); const r = el.getBoundingClientRect();
    return {x: r.left + Math.min(r.width / 2, 24), y: r.top + r.height / 2}; })()`);
  if (!box) throw new Error('no element: ' + selector);
  await cdp.send('Input.dispatchMouseEvent', { type: 'mouseMoved', x: box.x, y: box.y });
  await cdp.send('Input.dispatchMouseEvent', { type: 'mousePressed', x: box.x, y: box.y, button: 'left', clickCount: 1 });
  await cdp.send('Input.dispatchMouseEvent', { type: 'mouseReleased', x: box.x, y: box.y, button: 'left', clickCount: 1 });
}
async function pressKey(name, keyCode, text) {
  const key = { key: name, code: name, windowsVirtualKeyCode: keyCode, nativeVirtualKeyCode: keyCode };
  // text 를 주면 글자 입력(keypress)도 함께 일어난다. 버튼을 Enter 로 누를 때 필요하다.
  await cdp.send('Input.dispatchKeyEvent', Object.assign({ type: 'keyDown' }, key, text ? { text } : {}));
  await cdp.send('Input.dispatchKeyEvent', Object.assign({ type: 'keyUp' }, key));
}
// 밝은/어두운 화면 토글 상태: html 의 data-theme, 버튼(보임, 눌림, 설명, 언어 선택 오른쪽인지, 아이콘), 저장 값, 바탕색
const themeState = `(() => { const b = document.getElementById('gc-theme-toggle'); const icon = (c) => b ? getComputedStyle(b.querySelector(c)).display : null;
  return { attr: document.documentElement.getAttribute('data-theme'), pressed: b && b.getAttribute('aria-pressed'),
    shown: !!b && !b.hidden && b.getClientRects().length > 0, title: b && b.title,
    right: !!b && b.getBoundingClientRect().left >= document.getElementById('gc-lang-select').getBoundingClientRect().right,
    moon: icon('.gc-theme-moon'), sun: icon('.gc-theme-sun'), bg: getComputedStyle(document.body).backgroundColor,
    stored: localStorage.getItem('gitcafe.theme'), cookie: (document.cookie.match(/(?:^|;\\s*)GCTHEME=([a-z]+)/) || [])[1] || null }; })()`;
const LIGHT_BG = 'rgb(244, 238, 233)';
const DARK_BG = 'rgb(13, 16, 19)';
async function pressEscape() {
  await pressKey('Escape', 27);
}
// 정보수정의 Git 설정 범위 탭 상태: 보이는 패널, 선택된 라디오 버튼, 보이는 명령 블록 id
const guideTabs = `(() => { const shown = (el) => !!el && el.getClientRects().length > 0;
  const checked = document.querySelector('input[name="gc-guide-scope"]:checked');
  return { global: shown(document.getElementById('gc-guide-global')), repo: shown(document.getElementById('gc-guide-repo')),
    checked: checked ? checked.value : null,
    blocks: [...document.querySelectorAll('pre[data-scope]')].filter(shown).map((p) => p.id) }; })()`;
async function fill(formSelector, values) {
  await js(`(() => { const f = document.querySelector(${JSON.stringify(formSelector)}); const v = ${JSON.stringify(values)};
    for (const k in v) { const el = f.elements[k]; if (el.type === 'checkbox') el.checked = !!v[k]; else el.value = v[k]; } return true; })()`);
}
async function submit(formSelector, confirmYes = false) {
  await navigating(() => js(`(() => { ${confirmYes ? 'window.confirm = () => true;' : ''}
    document.querySelector(${JSON.stringify(formSelector)}).requestSubmit(); return true; })()`));
}
async function shot(name) {
  const r = await cdp.send('Page.captureScreenshot', { format: 'png' });
  writeFileSync(join(shots, name + '.png'), Buffer.from(r.data, 'base64'));
}
const openState = (id) => `(() => { const d = document.getElementById('${id}'); return !!d && d.open && d.matches(':modal'); })()`;
const noneOpen = `!document.querySelector('dialog[open]')`;
const path = () => js('location.pathname');
async function markRow(text, id) {
  return js(`(() => { const tr = [...document.querySelectorAll('tr[data-row-link]')].find((t) => t.textContent.includes(${JSON.stringify(text)}));
    if (!tr) return false; tr.id = ${JSON.stringify(id)}; return true; })()`);
}

// 화면 틀(layout.html)이 불러오는 Google Fonts 글꼴 CSS 주소의 시작 부분. 이 PC 에서 접속할 수 있는지 먼저 본다.
const FONT_CSS = 'https://fonts.googleapis.com/css2?family=Nanum+Gothic:wght@400;700;800&family=Nanum+Gothic+Coding:wght@400;700';
const FONT_CDN = /fonts\.(googleapis|gstatic)\.com/;
const SANS = '"Nanum Gothic", "Noto Sans", "Noto Sans JP", "Noto Sans SC", sans-serif';
const MONO = '"Nanum Gothic Coding", "Noto Sans", "Noto Sans JP", "Noto Sans SC", monospace';

async function fontCdnReachable() {
  try {
    const r = await fetch(FONT_CSS, { signal: AbortSignal.timeout(8000) });
    return r.ok;
  } catch (e) {
    return false;
  }
}

async function scenario() {
  const cdnOnline = await fontCdnReachable();
  const errors = [];
  cdp.on('Runtime.exceptionThrown', (p) => errors.push('exception: ' + p.exceptionDetails.text));
  cdp.on('Log.entryAdded', (p) => {
    // 글꼴 CDN 에 접속할 수 없는 PC 에서는 글꼴 요청 실패를 오류로 세지 않는다. (다음 글꼴로 표시되는 것이 정상 동작)
    if (p.entry.level !== 'error' || (!cdnOnline && FONT_CDN.test((p.entry.url || '') + ' ' + p.entry.text))) return;
    errors.push(p.entry.source + ': ' + p.entry.text);
  });
  await cdp.send('Page.enable');
  await cdp.send('Runtime.enable');
  await cdp.send('Log.enable');
  await cdp.send('Network.enable');
  await cdp.send('Network.setExtraHTTPHeaders', { headers: { 'Accept-Language': 'ko-KR,ko;q=0.9' } });
  // CSP 위반을 화면마다 기록해 둔다. (같은 탭의 sessionStorage 는 화면을 옮겨도 남는다)
  await cdp.send('Page.addScriptToEvaluateOnNewDocument', { source: `document.addEventListener('securitypolicyviolation', function (e) {
    try { sessionStorage.setItem('gcCsp', (sessionStorage.getItem('gcCsp') || '') + e.violatedDirective + ' ' + e.blockedURI + '\\n'); } catch (x) {} });` });

  // 초기설정과 로그인
  await go('/');
  await fill('form[action="/setup"]', { userId: 'master', password: 'mstr6p', passwordConfirm: 'mstr6p' });
  await submit('form[action="/setup"]');
  await fill('form[action="/login"]', { userId: 'master', password: 'mstr6p' });
  await submit('form[action="/login"]');
  check('초기설정 후 로그인', (await path()) === '/', await path());

  // CSP 위반 기록이 실제로 동작하는지 먼저 본다. (허용하지 않은 주소의 스타일은 막혀야 한다. 요청은 나가지 않는다)
  await js(`(() => { const l = document.createElement('link'); l.rel = 'stylesheet'; l.href = 'https://csp-selftest.invalid/x.css';
    document.head.appendChild(l); return true; })()`);
  check('CSP: 허용하지 않은 외부 스타일은 막히고 기록됨', await waitFor(`(sessionStorage.getItem('gcCsp') || '').includes('csp-selftest.invalid')`));
  await sleep(300);
  await js(`sessionStorage.removeItem('gcCsp'), true`);
  errors.length = 0;

  // ---- 글꼴 (Google Fonts CDN) ----
  await go('/me');
  const fonts = await js(`(async () => {
    const families = ['400 16px "Nanum Gothic"', '700 16px "Nanum Gothic"', '400 16px "Nanum Gothic Coding"'];
    await Promise.all(families.map((f) => document.fonts.load(f, 'GitCafe 가나다').catch(() => [])));
    await document.fonts.ready;
    const probe = document.createElement('pre');
    document.body.appendChild(probe);
    const pre = getComputedStyle(probe).fontFamily;
    probe.remove();
    const loaded = [...document.fonts].filter((f) => f.status === 'loaded').map((f) => f.family.replace(/["']/g, '') + ' ' + f.weight);
    return { body: getComputedStyle(document.body).fontFamily, pre: pre,
      input: getComputedStyle(document.querySelector('form input:not([type="hidden"])')).fontFamily,
      code: document.querySelector('code') ? getComputedStyle(document.querySelector('code')).fontFamily : null,
      loaded: [...new Set(loaded)] };
  })()`);
  check('기본 글꼴: Nanum Gothic, Noto Sans, Noto Sans JP, Noto Sans SC, sans-serif', fonts.body === SANS, fonts.body);
  check('입력칸도 기본 글꼴', fonts.input === SANS, fonts.input);
  check('소스 내용(pre, code) 글꼴: Nanum Gothic Coding, Noto Sans, Noto Sans JP, Noto Sans SC, monospace',
    fonts.pre === MONO && fonts.code === MONO, [fonts.pre, fonts.code]);
  if (cdnOnline) {
    check('Google Fonts 에서 Nanum Gothic(400, 700), Nanum Gothic Coding 을 받아 씀 (CSP 가 막지 않음)',
      ['Nanum Gothic 400', 'Nanum Gothic 700', 'Nanum Gothic Coding 400'].every((f) => fonts.loaded.includes(f)), fonts.loaded);
  } else {
    console.log('SKIP Google Fonts 에 접속할 수 없어 글꼴을 받는지는 확인하지 않음');
  }
  await shot('00-profile-fonts');
  if (await js(`(() => { const pre = document.querySelector('pre'); if (!pre) return false; pre.scrollIntoView({block: 'center'}); return true; })()`)) {
    await shot('00-profile-code-font');
  }

  // ---- 정보수정: Git 설정 범위 탭 (스크립트 없이 라디오 버튼과 CSS 로 바뀜) ----
  let tabs = await js(guideTabs);
  check('Git 설정: 처음에는 모든 저장소 탭만 보임 (전역 명령 3벌)', tabs.global && !tabs.repo && tabs.checked === 'global'
    && tabs.blocks.join() === 'gc-cmd-global-bash,gc-cmd-global-powershell,gc-cmd-global-cmd', tabs);
  await clickAt('label[for="gc-guide-tab-repo"]');
  tabs = await js(guideTabs);
  check('저장소 하나에만 등록 탭을 누르면 그 안내만 보임 (clone 명령 3벌, 이미 받은 저장소 명령 3벌)', !tabs.global && tabs.repo
    && tabs.checked === 'repo' && tabs.blocks.join() === ['clone', 'local'].flatMap((s) => ['bash', 'powershell', 'cmd']
      .map((sh) => `gc-cmd-${s}-${sh}`)).join(), tabs);
  await js(`document.querySelector('.gc-tabs').scrollIntoView({block: 'start'}), true`);
  await shot('00-profile-guide-repo');
  await js(`document.getElementById('gc-guide-tab-repo').focus(), true`);
  await pressKey('ArrowLeft', 37);
  tabs = await js(guideTabs);
  check('키보드(왼쪽 화살표)로 모든 저장소 탭으로 돌아가고 탭에 초점 표시', tabs.global && !tabs.repo && tabs.checked === 'global'
    && await js(`getComputedStyle(document.querySelector('label[for="gc-guide-tab-global"]')).outlineStyle === 'solid'`), tabs);
  await shot('00-profile-guide-global');

  // ---- 밝은/어두운 화면 토글 (단계 17). 기본은 운영체제 설정을 따른다 ----
  await cdp.send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'light' }] });
  await go('/me');
  let th = await js(themeState);
  check('토글 버튼: 스크립트가 켜면 언어 선택 오른쪽에 보임, 처음에는 운영체제 설정(밝음)을 따름', th.shown && th.right
    && th.attr === null && th.pressed === 'false' && th.bg === LIGHT_BG && th.moon === 'block' && th.sun === 'none'
    && th.title === '어두운 화면으로 바꾸기' && th.stored === null && th.cookie === null, th);
  const pair = await js(`(() => { const s = document.getElementById('gc-lang-select').getBoundingClientRect();
    const b = document.getElementById('gc-theme-toggle').getBoundingClientRect();
    return { selectTop: s.top, selectHeight: s.height, toggleTop: b.top, toggleHeight: b.height,
      padding: getComputedStyle(document.getElementById('gc-lang-select')).paddingTop }; })()`);
  check('언어 선택 상자와 토글 버튼은 높이와 위치가 같음 (상자 안 한글 아랫부분이 잘리지 않게 위아래 여백 없음)',
    Math.abs(pair.selectHeight - pair.toggleHeight) < 0.5 && Math.abs(pair.selectTop - pair.toggleTop) < 0.5 && pair.padding === '0px', pair);
  await clickAt('#gc-theme-toggle');
  th = await js(themeState);
  check('누르면 어두운 화면: data-theme, 눌림, localStorage, 쿠키, 바탕색, 해 아이콘, 설명', th.attr === 'dark' && th.pressed === 'true'
    && th.stored === 'dark' && th.cookie === 'dark' && th.bg === DARK_BG && th.sun === 'block' && th.moon === 'none'
    && th.title === '밝은 화면으로 바꾸기', th);
  await js(`window.scrollTo(0, 0), true`);
  await shot('00-theme-dark-chosen');
  const served = await js(`fetch(location.href, { credentials: 'same-origin' }).then((r) => r.text())
    .then((t) => /<html [^>]*data-theme="dark"/.test(t))`);
  await go('/me');
  th = await js(themeState);
  check('다시 열면 서버가 쿠키를 보고 data-theme="dark" 를 넣음 (처음부터 어두운 화면)', served && th.attr === 'dark' && th.bg === DARK_BG,
    { served, th });
  await clickAt('#gc-theme-toggle');
  th = await js(themeState);
  check('다시 누르면 운영체제 설정(밝음)과 같아지므로 고른 것을 지움', th.attr === null && th.stored === null && th.cookie === null
    && th.bg === LIGHT_BG && th.pressed === 'false', th);
  await cdp.send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'dark' }] });
  check('고른 것이 없으면 운영체제가 어두운 모드일 때 어두운 화면, 버튼도 눌림으로 바뀜',
    await waitFor(`(${themeState}).pressed === 'true'`) && (th = await js(themeState)).bg === DARK_BG && th.attr === null, th);
  await js(`document.getElementById('gc-theme-toggle').focus(), true`);
  await pressKey('Enter', 13, '\r');
  th = await js(themeState);
  check('키보드(Enter)로 밝은 화면을 고름: 운영체제(어두움)와 다르므로 data-theme="light" 로 저장', th.attr === 'light' && th.stored === 'light'
    && th.cookie === 'light' && th.bg === LIGHT_BG && th.pressed === 'false', th);
  check('토글 버튼의 키보드 초점 표시', await js(`getComputedStyle(document.getElementById('gc-theme-toggle')).outlineStyle === 'solid'`));
  await shot('00-theme-light-chosen-on-dark-os');
  await pressKey('Enter', 13, '\r');
  th = await js(themeState);
  check('다시 누르면 운영체제 설정(어두움)으로 돌아감', th.attr === null && th.stored === null && th.cookie === null && th.bg === DARK_BG, th);
  await cdp.send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'light' }] });

  // ---- 사용자 관리 ----
  await go('/admin/users');
  check('사용자 목록: 열린 팝업 없음', await js(noneOpen));
  await shot('01-users-list');
  await clickAt('[data-dialog-open="gc-dialog-create"]');
  check('생성 버튼으로 생성 팝업(modal) 열림', await waitFor(openState('gc-dialog-create')));
  check('생성 팝업: ID 칸에 초점', await js(`document.activeElement && document.activeElement.name === 'userId'`));
  await shot('02-users-create');
  await pressEscape();
  check('Esc 로 생성 팝업 닫힘', await waitFor(noneOpen));

  await clickAt('[data-dialog-open="gc-dialog-create"]');
  await waitFor(openState('gc-dialog-create'));
  await fill('#gc-dialog-create form.gc-form', { userId: 'master', nickname: '둘째', email: 'two@example.com', password: 'two-pass-1', passwordConfirm: 'two-pass-1' });
  await submit('#gc-dialog-create form.gc-form');
  check('입력 오류: 생성 팝업이 자동으로 열리고 안내', await waitFor(openState('gc-dialog-create'))
    && await js(`!!document.querySelector('#gc-dialog-create .gc-alert-error')`) && (await path()) === '/admin/users/new');
  await shot('03-users-create-error');
  await clickAt('#gc-dialog-create .gc-dialog-head button');
  check('닫기 버튼: 팝업 닫히고 주소와 다시 열 주소가 목록으로', await waitFor(noneOpen)
    && await waitFor(`location.pathname === '/admin/users' && document.documentElement.getAttribute('data-reload-url') === '/admin/users'`),
    await path());

  await clickAt('[data-dialog-open="gc-dialog-create"]');
  await waitFor(openState('gc-dialog-create'));
  await fill('#gc-dialog-create form.gc-form', { userId: 'user_two', nickname: '둘째', email: 'two@example.com', password: 'two-pass-1', passwordConfirm: 'two-pass-1' });
  await submit('#gc-dialog-create form.gc-form');
  check('생성 성공: 목록과 안내, 팝업 닫힘', (await path()) === '/admin/users' && await js(noneOpen)
    && await js(`!!document.querySelector('main .gc-alert-success')`) && await markRow('user_two', 'row-two'));

  await js('window.__gcMarker = 42');
  await clickAt('#row-two td:nth-child(3)');
  check('줄의 빈 곳을 누르면 관리 팝업이 화면을 다시 읽지 않고 열림', await waitFor(openState('gc-dialog-item'))
    && await js('window.__gcMarker === 42'));
  const userUrl = await path();
  check('관리 팝업 주소 반영', /^\/admin\/users\/\d+$/.test(userUrl)
    && await js(`document.documentElement.getAttribute('data-reload-url') === location.pathname`), userUrl);
  check('관리 팝업 내용', await js(`(() => { const d = document.getElementById('gc-dialog-item');
    return d.querySelector('h2').textContent.includes('user_two') && !!d.querySelector('form[action$="/profile"]')
      && !!d.querySelector('form[action$="/lock"]') && !!d.querySelector('form[action$="/delete"]'); })()`));
  await shot('04-users-item');
  await js(`document.getElementById('gc-dialog-item').scrollTop = 100000`);
  check('관리 팝업을 내려도 제목 줄은 위에 남음', await js(`(() => { const d = document.getElementById('gc-dialog-item');
    return d.scrollTop > 0 && Math.abs(d.querySelector('.gc-dialog-head').getBoundingClientRect().top - d.getBoundingClientRect().top) < 3; })()`));
  await shot('05-users-item-scrolled');
  await pressEscape();
  check('Esc 로 관리 팝업 닫힘, 주소는 목록으로', await waitFor(noneOpen) && await waitFor(`location.pathname === '/admin/users'`));

  await clickAt('#row-two a[data-dialog-link]');
  check('ID 링크를 눌러도 관리 팝업이 열림 (화면 유지)', await waitFor(openState('gc-dialog-item')) && await js('window.__gcMarker === 42')
    && await js(`document.querySelectorAll('#gc-dialog-item').length === 1`));
  await submit('#gc-dialog-item form[action$="/lock"]', true);
  check('팝업 안에서 잠금: 같은 팝업이 다시 열리고 결과 안내가 팝업 안에', await waitFor(openState('gc-dialog-item'))
    && (await path()) === userUrl && await js(`!!document.querySelector('#gc-dialog-item .gc-alert-success')`)
    && await js(`!document.querySelector('main > .gc-alert-success, .gc-settings-body > .gc-alert-success')`)
    && await js(`document.getElementById('row-two') === null && [...document.querySelectorAll('tr[data-row-link]')]
      .some((t) => t.textContent.includes('user_two') && t.textContent.includes('잠김'))`));
  await shot('06-users-item-locked');
  await submit('#gc-dialog-item form[action$="/unlock"]');
  check('잠금 해제도 팝업 안에서', await waitFor(openState('gc-dialog-item')) && await js(`!!document.querySelector('#gc-dialog-item form[action$="/lock"]')`));
  await clickAt('#gc-dialog-item .gc-dialog-head button');
  await waitFor(noneOpen);
  await waitFor(`location.pathname === '/admin/users'`);
  await navigating(() => js('location.reload(), true'));
  check('닫은 뒤 새로 고치면 목록만 (팝업 없음)', (await path()) === '/admin/users' && await js(noneOpen));

  // ---- 게시판 관리 ----
  await go('/admin/boards');
  check('게시판 목록: 목록에 고치는 칸 없음', await js(`!document.querySelector('main table input, main table form')`));
  await shot('07-boards-list');
  await clickAt('[data-dialog-open="gc-dialog-create"]');
  check('게시판 신설 팝업 열림, 이름 칸에 초점', await waitFor(openState('gc-dialog-create'))
    && await js(`document.activeElement && document.activeElement.name === 'name'`));
  await shot('08-boards-create');
  await fill('#gc-dialog-create form.gc-form', { name: '새 게시판', sortOrder: '7' });
  await submit('#gc-dialog-create form.gc-form');
  check('게시판 신설 후 목록', (await path()) === '/admin/boards' && await js(noneOpen) && await markRow('새 게시판', 'row-board'));
  await js('window.__gcMarker = 7');
  await clickAt('#row-board td:nth-child(2)');
  check('게시판 줄을 누르면 설정 팝업', await waitFor(openState('gc-dialog-item')) && await js('window.__gcMarker === 7')
    && await js(`document.querySelector('#gc-dialog-item input[name="name"]').value === '새 게시판'`));
  const boardUrl = await path();
  await fill('#gc-dialog-item form[action$="/edit"]', { name: '바뀐 게시판', adminOnly: true });
  await submit('#gc-dialog-item form[action$="/edit"]');
  check('설정 저장: 팝업이 다시 열리고 안내, 목록 반영', await waitFor(openState('gc-dialog-item')) && (await path()) === boardUrl
    && await js(`!!document.querySelector('#gc-dialog-item .gc-alert-success')`)
    && await js(`[...document.querySelectorAll('tr[data-row-link]')].some((t) => t.textContent.includes('바뀐 게시판') && t.textContent.includes('관리자만'))`));
  await shot('09-boards-item');
  await fill('#gc-dialog-item form[action$="/edit"]', { name: '   ' });
  await submit('#gc-dialog-item form[action$="/edit"]');
  check('설정 입력 오류: 팝업 안에 안내', await waitFor(openState('gc-dialog-item')) && await js(`!!document.querySelector('#gc-dialog-item .gc-alert-error')`));
  await submit('#gc-dialog-item form[action$="/delete"]', true);
  check('팝업 안에서 삭제: 목록으로, 팝업 없음', (await path()) === '/admin/boards' && await js(noneOpen)
    && await js(`!document.body.textContent.includes('바뀐 게시판') || !!document.querySelector('main .gc-alert-success')`));

  // ---- 저장소 관리 ----
  await go('/admin/repos');
  check('저장소 목록: 생성 버튼은 저장소 생성 화면 링크', await js(`!!document.querySelector('main a.gc-button[href="/repo/new"]')`)
    && await js(`!document.querySelector('[data-dialog-open]')`));
  await clickAt('main a.gc-button[href="/repo/new"]');
  await cdp.once('Page.loadEventFired');
  check('생성 버튼으로 저장소 생성 화면', (await path()) === '/repo/new');
  await fill('form[action="/repo/new"]', { repoId: 'demo_repo', name: '데모 저장소', description: '설명입니다' });
  await submit('form[action="/repo/new"]');
  await go('/admin/repos');
  await markRow('demo_repo', 'row-repo');
  await clickAt('#row-repo td:nth-child(2)');
  check('저장소 줄을 누르면 관리 팝업', await waitFor(openState('gc-dialog-item'))
    && await js(`document.querySelector('#gc-dialog-item h2').textContent === '데모 저장소'`));
  await fill('#gc-dialog-item form[action$="/users/add"]', { userId: 'user_two' });
  await submit('#gc-dialog-item form[action$="/users/add"]');
  check('팝업 안에서 사용자 권한 추가: 팝업이 다시 열리고 목록에 사용자', await waitFor(openState('gc-dialog-item'))
    && await js(`!!document.querySelector('#gc-dialog-item .gc-alert-success') && document.getElementById('gc-dialog-item').textContent.includes('user_two')`));
  await shot('10-repos-item');

  // ---- 어두운 화면, 좁은 화면 ----
  await cdp.send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'dark' }] });
  await go(userUrl);
  check('주소로 바로 들어오면 관리 팝업이 자동으로 열림', await waitFor(openState('gc-dialog-item')));
  await shot('11-users-item-dark');
  await cdp.send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'light' }] });
  await cdp.send('Emulation.setDeviceMetricsOverride', { width: 390, height: 780, deviceScaleFactor: 1, mobile: true });
  await go('/admin/users');
  await js(`document.querySelector('[data-dialog-open="gc-dialog-create"]').click(), true`);
  // 휴대폰이 실제로 보여주는 영역(visual viewport) 안에 팝업 전체가 들어오는지 본다.
  const fits = (id) => `(() => { const r = document.getElementById('${id}').getBoundingClientRect(); const v = visualViewport;
    return {left: r.left, right: r.right, top: r.top, bottom: r.bottom, innerWidth: innerWidth, scrollWidth: document.documentElement.scrollWidth,
      vvLeft: v.offsetLeft, vvWidth: v.width, vvTop: v.offsetTop, vvHeight: v.height, scale: v.scale,
      ok: r.left >= v.offsetLeft - 1 && r.right <= v.offsetLeft + v.width + 1 && r.top >= v.offsetTop - 1
        && r.bottom <= v.offsetTop + v.height + 1 && document.documentElement.scrollWidth <= innerWidth}; })()`;
  let box = (await waitFor(openState('gc-dialog-create'))) ? await js(fits('gc-dialog-create')) : null;
  check('좁은 화면에서도 생성 팝업이 화면 안에', box && box.ok, box);
  await shot('12-users-create-mobile');
  await go(userUrl);
  box = (await waitFor(openState('gc-dialog-item'))) ? await js(fits('gc-dialog-item')) : null;
  check('좁은 화면에서도 관리 팝업이 화면 안에', box && box.ok, box);
  await shot('13-users-item-mobile');
  // 긴 clone 명령은 명령 상자 안에서 옆으로 스크롤하고, 화면 전체는 넓어지지 않아야 한다.
  await go('/me');
  await js(`document.getElementById('gc-guide-tab-repo').click(), true`);
  const narrow = await js(`(() => { const pre = document.getElementById('gc-cmd-clone-bash'); pre.scrollIntoView({block: 'center'});
    return { scrollWidth: document.documentElement.scrollWidth, innerWidth: innerWidth, preRight: pre.getBoundingClientRect().right,
      preScrolls: pre.scrollWidth > pre.clientWidth }; })()`);
  check('좁은 화면: 저장소 하나 탭의 긴 명령은 상자 안에서 스크롤, 화면은 넓어지지 않음', (await js(guideTabs)).repo
    && narrow.scrollWidth <= narrow.innerWidth && narrow.preRight <= narrow.innerWidth && narrow.preScrolls, narrow);
  await shot('14-profile-guide-mobile');
  await cdp.send('Emulation.clearDeviceMetricsOverride');

  const csp = await js(`sessionStorage.getItem('gcCsp') || ''`);
  check('CSP 위반 없음 (Google Fonts 포함)', csp === '', csp);
  check('스크립트 오류, 콘솔 오류 없음', errors.length === 0, errors);
}

async function main() {
  const server = spawn(javaPath, [`-Duser.home=${home}`, '-jar', jarPath], { stdio: ['ignore', 'pipe', 'pipe'] });
  let serverLog = '';
  server.stdout.on('data', (d) => { serverLog += d; });
  server.stderr.on('data', (d) => { serverLog += d; });
  let edge = null;
  try {
    let up = false;
    for (let i = 0; i < 150 && !up; i++) {
      try { await fetch(BASE + '/login', { redirect: 'manual' }); up = true; } catch (e) { await sleep(200); }
    }
    if (!up) throw new Error('GitCafe 가 뜨지 않음\n' + serverLog);
    edge = spawn(edgePath, ['--headless=new', `--remote-debugging-port=${DEBUG_PORT}`, `--user-data-dir=${profile}`,
      '--no-first-run', '--no-default-browser-check', '--disable-gpu', '--disable-extensions', '--window-size=1280,900', 'about:blank'],
    { stdio: 'ignore' });
    let page = null;
    for (let i = 0; i < 150 && !page; i++) {
      try {
        const targets = await (await fetch(`http://127.0.0.1:${DEBUG_PORT}/json/list`)).json();
        page = targets.find((t) => t.type === 'page') || null;
      } catch (e) { /* 아직 뜨지 않음 */ }
      if (!page) await sleep(200);
    }
    if (!page) throw new Error('Edge DevTools 에 연결하지 못함');
    cdp = await connect(page.webSocketDebuggerUrl);
    await scenario();
  } catch (e) {
    failures++;
    console.log('FAIL 실행 오류: ' + (e && e.stack || e));
  } finally {
    if (cdp) {
      try { await Promise.race([cdp.send('Browser.close'), sleep(3000)]); } catch (e) { /* 이미 닫힘 */ }
      cdp.close();
    }
    if (edge) edge.kill();
    server.kill();
    await sleep(500);
  }
  console.log('== 결과: 실패 ' + failures + ' 건');
  process.exit(failures === 0 ? 0 : 1);
}

main();
