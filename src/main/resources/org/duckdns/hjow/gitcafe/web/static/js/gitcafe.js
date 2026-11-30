/*
 * GitCafe 화면 공통 스크립트. 외부 라이브러리 없이 동작한다.
 * Content-Security-Policy 때문에 HTML 안에 인라인 스크립트(onclick 등)를 쓸 수 없으므로, 동작은 모두 여기서 연결한다.
 *
 * - data-confirm="문구" 가 붙은 폼은 보내기 전에 확인 창을 띄운다.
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
})();
