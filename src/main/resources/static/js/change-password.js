
document.addEventListener("DOMContentLoaded", function () {

    const form = document.getElementById("changePasswordForm");
    const submitButton = document.getElementById("updatePasswordButton");

    let isSubmitting = false;

    if (!form || !submitButton) {
        return;
    }

    const PASSWORD_REGEX =
        /^(?=.*[0-9])(?=.*[a-z])(?=.*[A-Z])(?=.*[!@#$%^&*()_\-=\\[\]{}|;:,.<>?])(?=\S+$).{8,50}$/;

    function showAlert(type, message) {

        const alertBox = document.getElementById("alert-box");

        if (!alertBox) {
            return;
        }

        const alert = document.createElement("div");

        alert.className = `alert alert-${type}`;
        alert.setAttribute("role", "alert");
        alert.textContent = message;

        alertBox.replaceChildren(alert);
    }

    form.addEventListener("submit", async function (event) {

        event.preventDefault();

        if (isSubmitting) {
            return;
        }

        const currentPassword =
            form.elements["currentPassword"].value;

        const newPassword =
            form.elements["newPassword"].value;

        const confirmPassword =
            form.elements["confirmPassword"].value;

        if (!currentPassword || !newPassword || !confirmPassword) {
            showAlert("danger", "All fields are required.");
            return;
        }

        if (!PASSWORD_REGEX.test(newPassword)) {
            showAlert(
                "danger",
                "Password must be 8–50 characters and contain uppercase, lowercase, number, special character, and no spaces."
            );
            return;
        }

        if (newPassword !== confirmPassword) {
            showAlert(
                "danger",
                "New password and confirm password do not match."
            );
            return;
        }

        if (currentPassword === newPassword) {
            showAlert(
                "danger",
                "New password must be different from the current password."
            );
            return;
        }

        isSubmitting = true;
        submitButton.disabled = true;

        try {

            const publicKey = await getPublicKey();

            if (!publicKey) {
                throw new Error("Failed to load encryption key.");
            }

            const encryptor = new JSEncrypt();
            encryptor.setPublicKey(publicKey);

            const encryptedCurrent =
                encryptor.encrypt(currentPassword);

            const encryptedNew =
                encryptor.encrypt(newPassword);

            const encryptedConfirm =
                encryptor.encrypt(confirmPassword);

            if (!encryptedCurrent || !encryptedNew || !encryptedConfirm) {
                throw new Error("Password encryption failed.");
            }

            const payload = {
                currentPassword: encryptedCurrent,
                newPassword: encryptedNew,
                confirmPassword: encryptedConfirm
            };

            const response = await axios.post(
                "/profile/change-password",
                payload,
                {
                    headers: {
                        "Content-Type": "application/json"
                    },
                    withCredentials: true
                }
            );

            showAlert(
                "success",
                response.data || "Password changed successfully."
            );

            form.reset();

        } catch (error) {

            const responseMessage = error.response?.data;

            const message =
                typeof responseMessage === "string"
                    ? responseMessage
                    : responseMessage?.message;

            showAlert(
                "danger",
                message || error.message ||
                "Failed to change password. Please try again."
            );

        } finally {

            isSubmitting = false;
            submitButton.disabled = false;
        }
    });
});
