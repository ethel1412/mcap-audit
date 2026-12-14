
document.addEventListener("DOMContentLoaded", () => {

    const messageBox = document.getElementById("messageBox");
    const identitySection = document.getElementById("identitySection");
    const otpSection = document.getElementById("otpSection");
    const passwordSection = document.getElementById("passwordSection");

    const csrfToken =
        document.querySelector('meta[name="_csrf"]')?.content;

    const csrfHeader =
        document.querySelector('meta[name="_csrf_header"]')?.content;

    function showMessage(message, type = "danger") {
        messageBox.textContent = message;
        messageBox.className = `alert alert-${type}`;
    }

    function hideMessage() {
        messageBox.textContent = "";
        messageBox.className = "alert d-none";
    }

    async function postJson(url, data) {

        const headers = {
            "Content-Type": "application/json"
        };

        if (csrfToken && csrfHeader) {
            headers[csrfHeader] = csrfToken;
        }

        const response = await fetch(url, {
            method: "POST",
            credentials: "same-origin",
            headers,
            body: JSON.stringify(data)
        });

        const result = await response.json().catch(() => ({}));

        if (!response.ok) {
            throw new Error(
                result.message || "Request failed. Please try again."
            );
        }

        return result;
    }

    /*
     * Encrypt using the same JSEncrypt RSA mechanism
     * already used by applicant registration.
     */
    async function encryptPassword(password) {

        if (!password) {
            throw new Error("Password is required.");
        }

        if (typeof JSEncrypt === "undefined") {
            throw new Error("Password encryption library is unavailable.");
        }

        const publicKey = await getPublicKey();

        const encryptor = new JSEncrypt();
        encryptor.setPublicKey(publicKey);

        const encryptedPassword = encryptor.encrypt(password);

        if (!encryptedPassword) {
            throw new Error("Unable to encrypt password. Please try again.");
        }

        return encryptedPassword;
    }

    // LOAD CAPTCHA
    async function loadCaptcha(imageElement) {

        try {

            const headers = {
                "Content-Type": "application/x-www-form-urlencoded"
            };

            if (csrfToken && csrfHeader) {
                headers[csrfHeader] = csrfToken;
            }

            const response = await fetch("/captcha/get-captcha", {
                method: "POST",
                credentials: "same-origin",
                headers,
                body: new URLSearchParams({})
            });

            if (!response.ok) {
                throw new Error("Unable to load CAPTCHA.");
            }

            const base64 = await response.text();

            imageElement.src =
                `data:image/png;base64,${base64.trim()}`;

        } catch (error) {
            showMessage(error.message);
        }
    }

    const captchaImage =
        document.getElementById("captchaImage");

    const otpCaptchaImage =
        document.getElementById("otpCaptchaImage");

    document.getElementById("refreshCaptcha")
        .addEventListener("click", () => {
            loadCaptcha(captchaImage);
        });

    document.getElementById("refreshOtpCaptcha")
        .addEventListener("click", () => {
            loadCaptcha(otpCaptchaImage);
        });

    loadCaptcha(captchaImage);

    // STEP 1: REQUEST OTP
    document.getElementById("requestOtpButton")
        .addEventListener("click", async () => {

            hideMessage();

            const data = {
                firstName:
                    document.getElementById("firstName").value.trim(),

                dateOfBirth:
                    document.getElementById("dateOfBirth").value,

                phoneNumber:
                    document.getElementById("phoneNumber").value.trim(),

                email:
                    document.getElementById("email").value.trim(),

                captcha:
                    document.getElementById("captcha").value.trim()
            };

            if (!data.firstName ||
                !data.dateOfBirth ||
                !data.phoneNumber ||
                !data.captcha) {

                showMessage("Please complete all required fields.");
                return;
            }

            const button =
                document.getElementById("requestOtpButton");

            button.disabled = true;

            try {

                const result = await postJson(
                    "/reset-password/request-otp",
                    data
                );

                showMessage(result.message, "success");

                identitySection.classList.add("d-none");
                otpSection.classList.remove("d-none");

                document.getElementById("captcha").value = "";

                await loadCaptcha(otpCaptchaImage);

            } catch (error) {

                showMessage(error.message);

                document.getElementById("captcha").value = "";

                await loadCaptcha(captchaImage);

            } finally {
                button.disabled = false;
            }
        });

    // STEP 2: VERIFY OTP
    document.getElementById("verifyOtpButton")
        .addEventListener("click", async () => {

            hideMessage();

            const otp =
                document.getElementById("otp").value.trim();

            const captcha =
                document.getElementById("otpCaptcha").value.trim();

            if (!/^\d{6}$/.test(otp)) {
                showMessage("Enter a valid six-digit OTP.");
                return;
            }

            if (!captcha) {
                showMessage("Please enter the CAPTCHA.");
                return;
            }

            const button =
                document.getElementById("verifyOtpButton");

            button.disabled = true;

            try {

                await postJson(
                    "/reset-password/verify-otp",
                    {
                        otp,
                        captcha
                    }
                );

                otpSection.classList.add("d-none");
                passwordSection.classList.remove("d-none");

                showMessage(
                    "OTP verified successfully.",
                    "success"
                );

            } catch (error) {

                showMessage(error.message);

                document.getElementById("otpCaptcha").value = "";

                await loadCaptcha(otpCaptchaImage);

            } finally {
                button.disabled = false;
            }
        });

    // STEP 3: COMPLETE PASSWORD RESET
    document.getElementById("completeResetButton")
        .addEventListener("click", async () => {

            hideMessage();

            const newPassword =
                document.getElementById("newPassword").value;

            const confirmPassword =
                document.getElementById("confirmPassword").value;

            const passwordRegex =
                /^(?=.*[0-9])(?=.*[a-z])(?=.*[A-Z])(?=.*[!@#$%^&*()_\-=\\[\]{}|;:,.<>?])(?=\S+$).{8,50}$/;

            if (!passwordRegex.test(newPassword)) {
                showMessage(
                    "Password must be 8–50 characters and contain uppercase, lowercase, number, special character, and no spaces."
                );
                return;
            }

            if (newPassword !== confirmPassword) {
                showMessage("Passwords do not match.");
                return;
            }

            const button =
                document.getElementById("completeResetButton");

            button.disabled = true;

            try {

                // Encrypt both password values before transmission.
                const encryptedNewPassword =
                    await encryptPassword(newPassword);

                const encryptedConfirmPassword =
                    await encryptPassword(confirmPassword);

                const result = await postJson(
                    "/reset-password/complete",
                    {
                        newPassword: encryptedNewPassword,
                        confirmPassword: encryptedConfirmPassword
                    }
                );

                showMessage(result.message, "success");

                document.getElementById("newPassword").value = "";
                document.getElementById("confirmPassword").value = "";

                setTimeout(() => {
                    window.location.href = "/login";
                }, 1500);

            } catch (error) {

                showMessage(error.message);
                button.disabled = false;
            }
        });
});
