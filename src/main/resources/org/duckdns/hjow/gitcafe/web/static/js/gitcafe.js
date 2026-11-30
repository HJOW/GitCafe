/*
 * GitCafe 화면 공통 스크립트. 외부 라이브러리 없이 동작한다.
 * Content-Security-Policy 때문에 HTML 안에 인라인 스크립트(onclick 등)를 쓸 수 없으므로, 동작은 모두 여기서 연결한다.
 *
 * - data-confirm="문구" 가 붙은 폼은 보내기 전에 확인 창을 띄운다.
 * - 상단 메뉴(details.gc-menu)는 하나만 펼쳐지게 하고, 바깥을 누르거나 Esc 를 누르면 닫는다.
 * - data-copy="요소id" 가 붙은 버튼을 누르면 그 요소의 글자를 클립보드에 복사한다.
 */
(function () {
  'use strict';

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
