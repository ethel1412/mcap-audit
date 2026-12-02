document.addEventListener('DOMContentLoaded', function () {
    // Send the CSRF token with axios calls (the CAPTCHA request is rejected with 403 without it)
    var csrfToken = document.querySelector('meta[name="_csrf"]');
    var csrfHeader = document.querySelector('meta[name="_csrf_header"]');
    if (typeof axios !== 'undefined' && csrfToken && csrfHeader) {
        axios.defaults.headers.common[csrfHeader.content] = csrfToken.content;
    }

    // Load the first CAPTCHA immediately (no multistep on this page)
    if (typeof instituteCaptcha !== 'undefined') {
        instituteCaptcha.refresh();
    }

    // Digits-only for mobile (replaces inline oninput, as per NIC audit)
    var mobile = document.getElementById('mobile');
    if (mobile) {
        mobile.addEventListener('input', function () {
            mobile.value = mobile.value.replace(/[^0-9]/g, '');
        });
    }
});
