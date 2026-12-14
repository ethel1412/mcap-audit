let rejectionModalInstance; 
let confirmationModalInstance;

/**
 * Update the number displayed on status cards (Accepted, Rejected, Pending, etc.)
 */
function updateStatCard(direction, status) {
    const statEl = document.querySelector(`[data-stat="${status.toLowerCase()}"]`);
    if (statEl) {
        let count = parseInt(statEl.textContent, 10);
        statEl.textContent = direction === 'increment' ? count + 1 : Math.max(0, count - 1);
    }
}

/**
 * Called when Accept/Reject/Correction buttons are clicked.
 * Decides which modal to open based on status.
 */
function updateStatus(button, status) {
    const instituteId = button.getAttribute('data-id');
    const instituteName = button.closest('tr').querySelector('td:nth-child(2)').textContent.trim();
    const normalizedStatus = status.toUpperCase();

    if (normalizedStatus === 'ACCEPTED') {
        showConfirmationModal(instituteId, normalizedStatus, instituteName);
    } else if (normalizedStatus === 'REJECTED' || normalizedStatus === 'CORRECTION_REQUIRED') {
        showRejectionModal(instituteId, instituteName, normalizedStatus);
    }
}

/**
 * Show confirmation modal when accepting an institute.
 */
function showConfirmationModal(instituteId, status, instituteName) {
    const modalEl = document.getElementById('confirmationModal');
    const inputId = document.getElementById('confirmationInstituteId');
    const inputStatus = document.getElementById('confirmationStatus');
    const nameEl = document.getElementById('confirmationInstituteName');
    const actionEl = document.getElementById('confirmationAction');

    if (!modalEl || !inputId || !inputStatus || !nameEl || !actionEl) {
        console.error('Confirmation modal elements missing');
        showToast('Confirmation dialog is not available. Please refresh the page and try again.', 'danger');
        return;
    }

    inputId.value = instituteId;
    inputStatus.value = status;
    nameEl.textContent = instituteName;
    actionEl.textContent = status.toLowerCase();
    new bootstrap.Modal(modalEl).show();
}

/**
 * Show rejection/correction modal.
 * Adjusts title, placeholder and buttons depending on action.
 */
function showRejectionModal(instituteId, instituteName, statusToSet) {
    const modalEl = document.getElementById('rejectionModal');
    const inputId = document.getElementById('rejectionInstituteId');
    const visibleNameEl = document.getElementById('rejectionInstituteName');
    const rejectionReasonText = document.getElementById('rejectionReasonText');
    const submitRejectionBtn = document.getElementById('submitRejectionBtn');
    const sendForCorrectionBtn = document.getElementById('sendForCorrectionBtn');

    if (!modalEl || !inputId || !visibleNameEl || !rejectionReasonText || !submitRejectionBtn || !sendForCorrectionBtn) {
        console.error('Rejection modal elements missing');
        showToast('Rejection dialog is not available. Please refresh the page and try again.', 'danger');
        return;
    }

    inputId.value = instituteId;
    visibleNameEl.textContent = instituteName;
    rejectionReasonText.value = '';

    submitRejectionBtn.style.display = 'inline-block';
    sendForCorrectionBtn.style.display = 'inline-block';

    if (statusToSet === 'REJECTED') {
        rejectionReasonText.placeholder = 'Enter detailed reason for permanent rejection...';
        rejectionModalLabel.innerHTML = '<i class="fas fa-times-circle me-2"></i>Reason for Rejection';
    } else if (statusToSet === 'CORRECTION_REQUIRED') {
        rejectionReasonText.placeholder = 'Describe specific corrections required by the institute...';
        rejectionModalLabel.innerHTML = '<i class="fas fa-edit me-2"></i>Reason for Correction';
    } else {
        rejectionReasonText.placeholder = 'Please provide a reason for action...';
        rejectionModalLabel.innerHTML = '<i class="fas fa-exclamation-triangle me-2 text-warning"></i>Institute Application Action';
    }

    new bootstrap.Modal(modalEl).show();
}



function showInstituteCredentials(username, password) {
    let modalEl = document.getElementById('instituteCredentialsModal');

    if (!modalEl) {
        modalEl = document.createElement('div');
        modalEl.id = 'instituteCredentialsModal';
        modalEl.className = 'modal fade';
        modalEl.tabIndex = -1;
        modalEl.setAttribute('aria-hidden', 'true');

        modalEl.innerHTML = `
            <div class="modal-dialog modal-dialog-centered">
                <div class="modal-content">
                    <div class="modal-header bg-success text-white">
                        <h5 class="modal-title">
                            Institute Approved - Initial Credentials
                        </h5>
                        <button type="button"
                                class="btn-close btn-close-white"
                                data-bs-dismiss="modal"
                                aria-label="Close"></button>
                    </div>
                    <div class="modal-body">
                        <div class="alert alert-warning">
                            This temporary password is displayed only once.
                            Copy it and communicate it securely to the institute.
                        </div>

                        <label class="form-label fw-bold">Username</label>
                        <div class="input-group mb-3">
                            <input id="credentialUsername"
                                   class="form-control"
                                   readonly>
                            <button class="btn btn-outline-secondary"
                                    type="button"
                                    id="copyCredentialUsername">
                                Copy
                            </button>
                        </div>

                        <label class="form-label fw-bold">Temporary Password</label>
                        <div class="input-group">
                            <input id="credentialPassword"
                                   type="password"
                                   class="form-control"
                                   readonly>
                            <button class="btn btn-outline-secondary"
                                    type="button"
                                    id="toggleCredentialPassword">
                                Show
                            </button>
                            <button class="btn btn-primary"
                                    type="button"
                                    id="copyCredentialPassword">
                                Copy
                            </button>
                        </div>

                        <p class="text-danger small mt-3 mb-0">
                            The institute must change this password after its first login.
                            Closing this window will discard the displayed password.
                        </p>
                    </div>
                    <div class="modal-footer">
                        <button type="button"
                                class="btn btn-secondary"
                                data-bs-dismiss="modal">
                            Close
                        </button>
                    </div>
                </div>
            </div>
        `;

        document.body.appendChild(modalEl);
    }

    const usernameInput = modalEl.querySelector('#credentialUsername');
    const passwordInput = modalEl.querySelector('#credentialPassword');

    usernameInput.value = username;
    passwordInput.value = password;
    passwordInput.type = 'password';

    const toggleButton =
        modalEl.querySelector('#toggleCredentialPassword');

    toggleButton.textContent = 'Show';
    toggleButton.onclick = () => {
        const hidden = passwordInput.type === 'password';
        passwordInput.type = hidden ? 'text' : 'password';
        toggleButton.textContent = hidden ? 'Hide' : 'Show';
    };

    modalEl.querySelector('#copyCredentialUsername').onclick = async () => {
        await navigator.clipboard.writeText(usernameInput.value);
        showToast('Username copied.', 'success');
    };

    modalEl.querySelector('#copyCredentialPassword').onclick = async () => {
        await navigator.clipboard.writeText(passwordInput.value);
        showToast('Temporary password copied.', 'success');
    };

    modalEl.addEventListener('hidden.bs.modal', () => {
        usernameInput.value = '';
        passwordInput.value = '';
        passwordInput.type = 'password';
    }, { once: true });

    bootstrap.Modal.getOrCreateInstance(modalEl).show();
}

function performAjaxUpdate(instituteId, status, reason = null, button) {
    if (!button) {
        button = document.querySelector(
            `.action-btn[data-id='${instituteId}']`
        );

        if (!button) {
            window.location.reload();
            return;
        }
    }

    const normalized = status.toUpperCase();

    axios.post(
        `/admin/institute/${instituteId}/status`,
        { status: normalized, reason }
    )
    .then(({ data }) => {
        const row = button.closest('tr');

        updateStatCard('decrement', 'pending');
        updateStatCard('increment', normalized.toLowerCase());

        if (row) {
            const statusCell = row.querySelector('.status-cell');
            const actionCell = row.querySelector('.action-cell');

            let badgeClass;
            let statusText;

            if (normalized === 'ACCEPTED') {
                badgeClass = 'text-bg-success';
                statusText = 'ACCEPTED';
            } else if (normalized === 'REJECTED') {
                badgeClass = 'text-bg-danger';
                statusText = 'REJECTED';
            } else if (normalized === 'CORRECTION_REQUIRED') {
                badgeClass = 'text-bg-warning';
                statusText = 'CORRECTION REQUIRED';
            } else {
                badgeClass = 'text-bg-info';
                statusText = 'PENDING';
            }

            statusCell.textContent = '';
            const badge = document.createElement('span');
            badge.className = `badge rounded-pill ${badgeClass}`;
            badge.textContent = statusText;
            statusCell.appendChild(badge);

            actionCell.textContent = '';

            const previewButton = document.createElement('button');
            previewButton.type = 'button';
            previewButton.className = 'btn btn-sm btn-info';
            previewButton.dataset.action = 'preview';
            previewButton.dataset.id = instituteId;
            previewButton.textContent = 'Preview';

            actionCell.appendChild(previewButton);
        }

        showToast(data.message, 'success');

        if (normalized === 'ACCEPTED') {
            if (data.username && data.temporaryPassword) {
                showInstituteCredentials(
                    data.username,
                    data.temporaryPassword
                );
            } else {
                showToast(
                    'Institute approved, but credentials were not returned. Contact support.',
                    'warning'
                );
            }
        }

    })
    .catch(err => {
        showToast(
            err.response?.data?.message ||
            'Update failed. Please try again.',
            'danger'
        );
    });
}


/**
 * Toggle institute active/inactive status via AJAX.
 */
function toggleInstituteActive(checkbox) {
    const instituteId = checkbox.getAttribute('data-id');
    const originalState = checkbox.checked;

    // Disable while waiting to prevent double-clicks
    checkbox.disabled = true;

    axios.post(`/admin/institutes/${instituteId}/toggle-active`)
        .then(({ data }) => {
            checkbox.checked = data.isActive; // sync with actual DB value
            showToast(data.message, 'success');
        })
        .catch(err => {
            checkbox.checked = !originalState; // revert on failure
            showToast(err.response?.data?.message || 'Failed to update active status.', 'danger');
        })
        .finally(() => {
            checkbox.disabled = false;
        });
}

/**
 * Show "Preview" modal with institute details loaded via AJAX.
 */
function previewInstitute(button) {
    const instituteId = button.getAttribute('data-id');
    const modalEl = document.getElementById('instituteModal');
    if (!modalEl) {
        console.warn('Institute preview modal not found.');
        return;
    }
    const modal = new bootstrap.Modal(modalEl);

    axios.get(`/admin/institute/${instituteId}/preview`)
        .then(({ data }) => {
            const inst = data.institute || {};
            const addr = inst.addressDTO || {};
            const setText = (id, txt) => {
                const el = document.getElementById(id);
                if (el) el.textContent = txt || 'N/A';
            };
            setText('modalInstituteName', inst.instituteName);
            setText('modalAISHEId', inst.aisheid);
            setText('modalUniversityName', inst.universityName);
            setText('modalYearEstablished', inst.yearEstablished);
            setText('modalBorderDistrictArea', inst.borderDistrictArea);
            setText('modalManagementTypeName', data.managementTypeName);
            setText('modalAffiliationTypeName', data.affiliationTypeName);
            setText('modalHead', inst.institutionHeadDetails);
            setText('modalContact', inst.institutionOfficialContactNumber);
            setText('modalEmail', inst.institutionOfficialEmailId);
            setText('modalAddress1', addr.addressLine1);
            setText('modalAddress2', addr.addressLine2);
            setText('modalPinCode', addr.pincode);
            setText('modalStateName', data.stateName);
            setText('modalDistrictName', data.districtName);
            setText('modalBlockName', data.blockName);

            const link = document.getElementById('modalWebsite');
            if (link) {
                link.textContent = inst.institutionWebsite || 'Not Available';
                link.href = inst.institutionWebsite ? `//${inst.institutionWebsite.replace(/^https?:\/\//, '')}` : '#';
            }

            modal.show();
        })
        .catch(() => showToast('Failed to load preview details.', 'danger'));
}

/**
 * Initialize DataTable for institutes list.
 */
function initInstituteManagement() {
    const tbl = document.getElementById('institutesTable');
    if (tbl) {
        if ($.fn.dataTable.isDataTable('#institutesTable')) {
            $('#institutesTable').DataTable();
        } else {
            $('#institutesTable').DataTable({
                pageLength: 10,
                lengthMenu: [[10,25,50,-1],[10,25,50,'All']],
                language: {
                    emptyTable: 'No institute applications found.',
                    zeroRecords: 'No matching records found.'
                },
                order: [[0,'asc']],
                columnDefs: [{ orderable: false, targets: -1 }]
            });
        }
    }
}

// Event delegation for action buttons (Accept, Reject, Preview, Correction)
document.addEventListener('click', function(e) {
    const button = e.target.closest('button[data-action]');
    if (button) {
        const action = button.getAttribute('data-action');
        if (action === 'preview') {
            previewInstitute(button);
        } else if (action === 'accept') {
            updateStatus(button, 'ACCEPTED');
        } else if (action === 'reject') {
            updateStatus(button, 'REJECTED');
        } else if (action === 'correction') {
            updateStatus(button, 'CORRECTION_REQUIRED');
        }
    }
});

// Event delegation for Active toggle switches
document.addEventListener('change', function(e) {
    const toggle = e.target.closest('input.institute-active-toggle');
    if (toggle) {
        toggleInstituteActive(toggle);
    }
});


/**
 * Main initializer - attaches event handlers once DOM is ready.
 */
document.addEventListener('DOMContentLoaded', () => {
    initInstituteManagement();

    const rejectionForm = document.getElementById('rejectionForm');
    if (rejectionForm) {
        const submitRejectionBtn = document.getElementById('submitRejectionBtn');
        if (submitRejectionBtn) {
            submitRejectionBtn.addEventListener('click', (e) => {
                e.preventDefault();
                const instituteId = document.getElementById('rejectionInstituteId').value;
                const reason = document.getElementById('rejectionReasonText').value.trim();
                if (!reason) {
                    showToast('Please provide a reason for rejection.', 'warning');
                    return;
                }
                performAjaxUpdate(instituteId, 'REJECTED', reason);
                bootstrap.Modal.getInstance(document.getElementById('rejectionModal')).hide();
            });
        }

        const sendForCorrectionBtn = document.getElementById('sendForCorrectionBtn');
        if (sendForCorrectionBtn) {
            sendForCorrectionBtn.addEventListener('click', (e) => {
                e.preventDefault();
                const instituteId = document.getElementById('rejectionInstituteId').value;
                const reason = document.getElementById('rejectionReasonText').value.trim();
                if (!reason) {
                    showToast('Please provide a reason to send for correction.', 'warning');
                    return;
                }
                performAjaxUpdate(instituteId, 'CORRECTION_REQUIRED', reason);
                bootstrap.Modal.getInstance(document.getElementById('rejectionModal')).hide();
            });
        }
    }

    const confirmAcceptRejectBtn = document.getElementById('confirmAcceptReject');
    if (confirmAcceptRejectBtn) {
        confirmAcceptRejectBtn.addEventListener('click', () => {
            const instituteId = document.getElementById('confirmationInstituteId').value;
            const status = document.getElementById('confirmationStatus').value;
            performAjaxUpdate(instituteId, status);
            bootstrap.Modal.getInstance(document.getElementById('confirmationModal')).hide();
        });
    }

    const tooltipTriggerList = [].slice.call(document.querySelectorAll('[data-bs-toggle="tooltip"]'))
    tooltipTriggerList.map(function (tooltipTriggerEl) {
        return new bootstrap.Tooltip(tooltipTriggerEl)
    });
});

window.updateStatus = updateStatus;
window.previewInstitute = previewInstitute;

/**
 * Bootstrap Toast manager.
 */
function showToast(message, type = 'info') {
    const toastContainer = document.querySelector('.toast-container#toastContainer');
    if (!toastContainer) {
        console.warn('Toast container not found. Cannot display toast:', message);
        return;
    }

    const statusToastEl = document.getElementById('statusToast');
    if (statusToastEl) {
        const toastBody = statusToastEl.querySelector('.toast-body');
        const toastHeaderStrong = statusToastEl.querySelector('.toast-header strong.me-auto');

        if (toastBody) toastBody.textContent = message;
        if (toastHeaderStrong) toastHeaderStrong.textContent = type.charAt(0).toUpperCase() + type.slice(1);

        statusToastEl.classList.remove('bg-info', 'bg-success', 'bg-warning', 'bg-danger', 'text-white');

        let headerIconClass = '';
        switch(type) {
            case 'success': headerIconClass = 'fas fa-check-circle text-success'; break;
            case 'danger':  headerIconClass = 'fas fa-times-circle text-danger'; break;
            case 'warning': headerIconClass = 'fas fa-exclamation-triangle text-warning'; break;
            case 'info':
            default:        headerIconClass = 'fas fa-info-circle text-info'; break;
        }

        const toastHeaderIcon = statusToastEl.querySelector('.toast-header i.fa-bell');
        if (toastHeaderIcon) {
            toastHeaderIcon.className = headerIconClass + ' me-2';
        }

        statusToastEl.classList.add(`bg-${type}`);
        if (type !== 'info') {
            statusToastEl.classList.add('text-white');
        } else {
            statusToastEl.classList.remove('text-white');
        }

        const toast = new bootstrap.Toast(statusToastEl);
        toast.show();

        statusToastEl.addEventListener('hidden.bs.toast', () => {
            if (toastHeaderIcon) toastHeaderIcon.className = 'fas fa-bell me-2';
            if (toastHeaderStrong) toastHeaderStrong.textContent = 'Notification';
            statusToastEl.classList.remove('bg-info', 'bg-success', 'bg-warning', 'bg-danger', 'text-white');
            statusToastEl.classList.add('bg-light');
        }, { once: true });
    } else {
        console.warn('Predefined statusToast not found:', message);
    }
}