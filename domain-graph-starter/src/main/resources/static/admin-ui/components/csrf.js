// CSRF protection (SecurityConfig): every write this page makes to its own server carries the XSRF-TOKEN cookie's value
// as the X-XSRF-TOKEN header. Installed before anything else runs, so every fetch here, and any extension's, sends it.
(function () {
  var UNSAFE = ['POST', 'PUT', 'PATCH', 'DELETE'];

  function token() {
    var match = /(?:^|;\s*)XSRF-TOKEN=([^;]*)/.exec(document.cookie);
    return match ? decodeURIComponent(match[1]) : null;
  }

  function urlOf(input) {
    if (input instanceof Request) return input.url;
    if (input instanceof URL) return input.href;
    return input;
  }

  var original = window.fetch;
  window.fetch = function (input, init) {
    init = init || {};
    var request = input instanceof Request ? input : null;
    var method = (init.method || (request && request.method) || 'GET').toUpperCase();
    var url = new URL(urlOf(input), window.location.href);
    var value = token();
    if (UNSAFE.indexOf(method) >= 0 && url.origin === window.location.origin && value) {
      var headers = new Headers(init.headers || (request && request.headers) || undefined);
      headers.set('X-XSRF-TOKEN', value);
      init = Object.assign({}, init, { headers: headers });
    }
    return original.call(window, input, init);
  };

  // Signing out is a POST, so another site can't sign someone out by linking to it.
  window.ntrlocSignOut = function () {
    var form = document.createElement('form');
    form.method = 'post';
    form.action = '/logout';
    var field = document.createElement('input');
    field.type = 'hidden';
    field.name = '_csrf';
    field.value = token() || '';
    form.appendChild(field);
    document.body.appendChild(form);
    form.submit();
  };
})();
