/*
 * GitCafe 화면 공통 스크립트. 외부 라이브러리 없이 동작한다.
 * Content-Security-Policy 때문에 HTML 안에 인라인 스크립트(onclick 등)를 쓸 수 없으므로, 동작은 모두 여기서 연결한다.
 *
 * - data-confirm="문구" 가 붙은 폼은 보내기 전에 확인 창을 띄운다.
 * - 상단 메뉴(details.gc-menu)는 하나만 펼쳐지게 하고, 바깥을 누르거나 Esc 를 누르면 닫는다.
 * - data-copy="요소id" 가 붙은 버튼을 누르면 그 요소의 글자를 클립보드에 복사한다.
 * - 상단 바의 언어 선택(#gc-lang-select)을 바꾸면 localStorage(gitcafe.lang)에 저장하고, 서버가 읽을 수 있게
 *   같은 값을 GCLANG 쿠키에 넣은 뒤 화면을 다시 연다. 쿠키가 없어졌으면 localStorage 의 값으로 다시 넣는다.
 */
(function () {
  'use strict';

  var LANG_STORAGE_KEY = 'gitcafe.lang';
  var LANG_COOKIE = 'GCLANG';

  // 배포물의 라이선스 원문을 선택한 문서별로 읽고, 글자로만 보여준다.
  var licenseOpen = document.getElementById('gc-license-open');
  var licenseDialog = document.getElementById('gc-license-dialog');
  var licenseSelect = document.getElementById('gc-license-select');
  var licenseText = document.getElementById('gc-license-text');
  var licenseStatus = document.getElementById('gc-license-status');

  function showLicense() {
    var name = licenseSelect.value;
    licenseText.hidden = true;
    licenseStatus.hidden = false;
    licenseStatus.textContent = licenseStatus.getAttribute('data-loading');
    fetch('/static/licenses/' + encodeURIComponent(name)).then(function (response) {
      if (!response.ok) {
        throw new Error('HTTP ' + response.status);
      }
      return response.text();
    }).then(function (text) {
      if (licenseSelect.value !== name) {
        return;
      }
      if (name === 'jgit') {
        var source = new DOMParser().parseFromString(text, 'text/html');
        text = source.body.textContent.trim();
      }
      licenseText.textContent = text;
      licenseText.hidden = false;
      licenseText.scrollTop = 0;
      licenseStatus.hidden = true;
    }).catch(function () {
      if (licenseSelect.value === name) {
        licenseStatus.textContent = licenseStatus.getAttribute('data-error');
      }
    });
  }

  if (licenseOpen && licenseDialog) {
    licenseOpen.addEventListener('click', function () {
      licenseDialog.showModal();
      showLicense();
    });
    licenseSelect.addEventListener('change', showLicense);
  }

  function isSupportedLang(lang) {
    return lang === 'ko' || lang === 'en';
  }

  function readStoredLang() {
    try {
      return window.localStorage.getItem(LANG_STORAGE_KEY);
    } catch (e) {
      return null;
    }
  }

  function storeLang(lang) {
    try {
      window.localStorage.setItem(LANG_STORAGE_KEY, lang);
    } catch (e) {
      // localStorage 를 쓸 수 없어도 쿠키로 이번 언어 전환은 동작한다.
    }
  }

  function readLangCookie() {
    var match = document.cookie.match(/(?:^|;\s*)GCLANG=([a-z]+)/);
    return match ? match[1] : null;
  }

  // 쿠키를 넣고, 실제로 들어갔는지 돌려준다. (쿠키를 막은 브라우저에서 다시 열기를 되풀이하지 않기 위해)
  function writeLangCookie(lang) {
    var secure = window.location.protocol === 'https:' ? '; Secure' : '';
    document.cookie = LANG_COOKIE + '=' + lang + '; Path=/; Max-Age=31536000; SameSite=Lax' + secure;
    return readLangCookie() === lang;
  }

  // 서버가 알려 준 주소(이 서버 안의 주소)를 GET 으로 다시 연다.
  function reloadInLanguage() {
    var url = document.documentElement.getAttribute('data-reload-url') || '/';
    if (url.charAt(0) !== '/' || url.charAt(1) === '/') {
      url = '/';
    }
    window.location.assign(url);
  }

  // 저장해 둔 언어가 쿠키와 다르면 쿠키를 고치고, 화면 언어도 다르면 다시 연다.
  (function syncLanguage() {
    var stored = readStoredLang();
    if (!isSupportedLang(stored) || readLangCookie() === stored) {
      return;
    }
    if (writeLangCookie(stored) && document.documentElement.lang !== stored) {
      reloadInLanguage();
    }
  })();

  document.addEventListener('change', function (event) {
    var select = event.target;
    if (!select || select.id !== 'gc-lang-select' || !isSupportedLang(select.value)) {
      return;
    }
    storeLang(select.value);
    writeLangCookie(select.value);
    reloadInLanguage();
  });

  // data-confirm 속성이 있는 폼은 제출 전에 확인을 받는다.
  document.addEventListener('submit', function (event) {
    var form = event.target;
    if (form && form.getAttribute) {
      var message = form.getAttribute('data-confirm');
      if (message && !window.confirm(message)) {
        event.preventDefault();
      }
    }
  });

  // 열린 상단 메뉴를 닫는다. except 로 준 메뉴는 닫지 않는다.
  function closeMenus(except) {
    var menus = document.querySelectorAll('details.gc-menu[open]');
    for (var i = 0; i < menus.length; i++) {
      if (menus[i] !== except) {
        menus[i].removeAttribute('open');
      }
    }
  }

  // 메뉴 하나를 펼치면 나머지는 닫는다.
  document.addEventListener('toggle', function (event) {
    var target = event.target;
    if (target && target.classList && target.classList.contains('gc-menu') && target.open) {
      closeMenus(target);
    }
  }, true);

  // 메뉴 바깥을 누르면 닫는다.
  document.addEventListener('click', function (event) {
    var node = event.target;
    while (node && node !== document) {
      if (node.classList && node.classList.contains('gc-menu')) {
        return;
      }
      node = node.parentNode;
    }
    closeMenus(null);
  });

  // Esc 를 누르면 닫는다.
  document.addEventListener('keydown', function (event) {
    if (event.key === 'Escape') {
      closeMenus(null);
    }
  });

  // 글자를 클립보드에 복사한다. 보안 연결(https, localhost)이 아니면 navigator.clipboard 를 쓸 수 없으므로 옛 방식으로 복사한다.
  function copyText(text, done) {
    if (navigator.clipboard && window.isSecureContext) {
      navigator.clipboard.writeText(text).then(function () { done(true); }, function () { done(fallbackCopy(text)); });
    } else {
      done(fallbackCopy(text));
    }
  }

  function fallbackCopy(text) {
    var area = document.createElement('textarea');
    area.value = text;
    area.setAttribute('readonly', '');
    area.className = 'gc-offscreen';
    document.body.appendChild(area);
    area.select();
    var ok = false;
    try {
      ok = document.execCommand('copy');
    } catch (e) {
      ok = false;
    }
    document.body.removeChild(area);
    return ok;
  }

  document.addEventListener('click', function (event) {
    var button = event.target;
    if (!button || !button.getAttribute || !button.getAttribute('data-copy')) {
      return;
    }
    var source = document.getElementById(button.getAttribute('data-copy'));
    if (!source) {
      return;
    }
    var label = button.textContent;
    copyText(source.textContent, function (ok) {
      button.textContent = ok ? '복사됨' : '복사 실패';
      window.setTimeout(function () { button.textContent = label; }, 1500);
    });
  });
})();
