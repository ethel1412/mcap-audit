
document.addEventListener('DOMContentLoaded', function () {

    const form = document.getElementById('createUserForm');
    if (!form) return;

    const ownerType = document.getElementById('orgOwnerType');
    const departmentDiv = document.getElementById('departmentDiv');
    const department = document.getElementById('allottedDepartmentId');

    function toggleDepartment() {
        if (!ownerType || !departmentDiv || !department) return;

        if (ownerType.value === 'INSTITUTE_DEPARTMENT') {
            departmentDiv.classList.remove('d-none');
            department.required = true;
        } else {
            departmentDiv.classList.add('d-none');
            department.required = false;
            department.value = '';
        }
    }

    if (ownerType) {
        ownerType.addEventListener('change', toggleDepartment);
        toggleDepartment();
    }

    async function encryptPassword(password) {

        if (typeof JSEncrypt === 'undefined') {
            throw new Error("Password encryption library is unavailable.");
        }

        const publicKey = await getPublicKey();

        const encryptor = new JSEncrypt();
        encryptor.setPublicKey(publicKey);

        const encryptedPassword = encryptor.encrypt(password);

        if (!encryptedPassword) {
            throw new Error("Unable to encrypt password.");
        }

        return encryptedPassword;
    }

    form.addEventListener('submit', async function (e) {

        e.preventDefault();

        form.querySelectorAll('.is-invalid')
            .forEach(el => el.classList.remove('is-invalid'));

        if (!form.checkValidity()) {
            form.querySelectorAll(':invalid')
                .forEach(el => el.classList.add('is-invalid'));
            return;
        }

        const passwordField =
            document.getElementById('password');

        const confirmField =
            document.getElementById('confirmPassword');

        if (passwordField && confirmField &&
            passwordField.value !== confirmField.value) {

            confirmField.classList.add('is-invalid');

            const feedback = confirmField.nextElementSibling;

            if (feedback) {
                feedback.textContent = "Passwords do not match.";
            }

            return;
        }

        const password = passwordField.value;

        const data = formToJSON(form);

        // Do not transmit the confirmation field.
        delete data.confirmPassword;

        const submitButton =
            document.getElementById('createBtn');

        submitButton.disabled = true;

        try {

            // Encrypt password before sending to the backend.
            data.password = await encryptPassword(password);

            const res = await axios.post(
                '/user-management/data/create-user',
                data,
                {
                    headers: {
                        'Content-Type': 'application/json'
                    }
                }
            );

            showAlert(
                'success',
                extractMessage(
                    res.data,
                    'User created successfully.'
                )
            );

            form.reset();
            toggleDepartment();

        } catch (err) {

            const errors = err?.response?.data?.errors;

            if (Array.isArray(errors)) {

                errors.forEach(error => {

                    let msg = '';

                    if (typeof error === 'string') {
                        msg = error;
                    } else if (error && typeof error === 'object') {
                        msg = error.message ||
                            error.defaultMessage ||
                            JSON.stringify(error);
                    }

                    if (!msg) return;

                    const lower = msg.toLowerCase();

                    if (lower.includes('username')) {
                        markInvalid('username', msg);
                    }
                    else if (lower.includes('password')) {
                        markInvalid('password', msg);
                    }
                    else if (lower.includes('role')) {
                        markInvalid('roleName', msg);
                    }
                    else if (lower.includes('orgownertype')) {
                        markInvalid('orgOwnerType', msg);
                    }
                    else if (
                        lower.includes('allotteddepartment') ||
                        lower.includes('department')
                    ) {
                        markInvalid('allottedDepartmentId', msg);
                    }
                    else {
                        showAlert('danger', msg);
                    }
                });

            } else {

                showAlert(
                    'danger',
                    extractMessage(
                        err?.response?.data ?? err?.message,
                        'Failed to create user.'
                    )
                );
            }

        } finally {
            submitButton.disabled = false;
        }
    });

    function markInvalid(fieldId, message) {

        const input = document.getElementById(fieldId);
        if (!input) return;

        input.classList.add('is-invalid');

        let feedback = input.nextElementSibling;

        if (!feedback ||
            !feedback.classList.contains('invalid-feedback')) {

            feedback = document.createElement('div');
            feedback.className = 'invalid-feedback';

            input.insertAdjacentElement('afterend', feedback);
        }

        feedback.textContent = message;
    }

    function extractMessage(data, fallback) {

        if (!data) return fallback;

        if (typeof data === 'string') return data;

        if (typeof data.message === 'string' &&
            data.message.trim()) {
            return data.message;
        }

        if (Array.isArray(data.errors) && data.errors.length) {
            return data.errors
                .map(e => typeof e === 'string' ? e : e.message || '')
                .filter(Boolean)
                .join('\n');
        }

        try {
            return JSON.stringify(data);
        } catch {
            return fallback;
        }
    }

    function showAlert(type, message) {

        const box = document.getElementById('alert-box');
        if (!box) return;

        box.textContent = '';

        const alert = document.createElement('div');
        alert.className =
            `alert alert-${type} alert-dismissible fade show`;
        alert.setAttribute('role', 'alert');

        alert.appendChild(document.createTextNode(message));

        const closeButton = document.createElement('button');
        closeButton.type = 'button';
        closeButton.className = 'btn-close';
        closeButton.setAttribute('data-bs-dismiss', 'alert');

        alert.appendChild(closeButton);
        box.appendChild(alert);
    }
});
