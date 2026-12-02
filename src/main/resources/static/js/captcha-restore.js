// Refills a form after a wrong-CAPTCHA redirect (values saved by CaptchaValidationFilter).
(function () {
    if (new URLSearchParams(location.search).get('error') !== 'captcha') return;

    const sleep = ms => new Promise(r => setTimeout(r, ms));

    async function waitForOption(select, value, timeout = 4000) {
        const start = Date.now();
        while (Date.now() - start < timeout) {
            if ([...select.options].some(o => o.value === value)) return true;
            await sleep(100);
        }
        return false;
    }

    async function restore(data) {
        const form = document.querySelector('form[method="post"]:not([action*="logout"])') || document.querySelector('form');
        if (!form || !data || !Object.keys(data).length) return;

        const done = new Set();
        // Go in page order so parent dropdowns (state, district) fill before children (block)
        for (const el of form.elements) {
            const name = el.name;
            if (!name || done.has(name) || !(name in data) || el.type === 'file') continue;
            const values = data[name];

            if (el.type === 'checkbox' || el.type === 'radio') {
                form.querySelectorAll(`[name="${CSS.escape(name)}"]`)
                    .forEach(e => { e.checked = values.includes(e.value); });
                done.add(name);
                continue;
            }

            done.add(name);
            const value = values[0] ?? '';
            if (el.tagName === 'SELECT') {
                await waitForOption(el, value);
                el.value = value;
                el.dispatchEvent(new Event('change', { bubbles: true }));
            } else {
                el.value = value;
                el.dispatchEvent(new Event('input', { bubbles: true }));
            }
        }

        // Multistep forms: move forward to the last step (where the CAPTCHA is)
        const next = document.getElementById('nextBtn');
        const steps = form.querySelectorAll('.form-step').length;
        for (let i = 0; next && i < steps && !next.classList.contains('d-none'); i++) {
            next.click();
            await sleep(150);
        }
        document.querySelector('[name="captcha"]')?.focus();
    }

    window.addEventListener('load', () => {
        fetch('/captcha/form-data', { credentials: 'same-origin', cache: 'no-store' })
            .then(r => (r.ok ? r.json() : {}))
            .then(restore)
            .catch(() => {});
    });
})();
