(function () {
    'use strict';

    const csrfHeaders = () => {
        const token = document.querySelector('meta[name="_csrf"]')?.content;
        const header = document.querySelector('meta[name="_csrf_header"]')?.content;
        return (token && header) ? { [header]: token, 'Content-Type': 'application/json' } : { 'Content-Type': 'application/json' };
    };

    const applicationId = document.getElementById('applicationId').value;
    const tbody = document.getElementById('programmesTableBody');
    const shiftTabs = document.querySelectorAll('#shiftTabs .nav-link');

    let currentShift = null;
    let selectedProgrammeOfferedId = null;
    let selectedProgrammeName = null;

    if (shiftTabs.length) {
        currentShift = shiftTabs[0].getAttribute('data-shift');
        shiftTabs.forEach(btn => {
            btn.addEventListener('click', () => {
                shiftTabs.forEach(b => b.classList.remove('active'));
                btn.classList.add('active');
                currentShift = btn.getAttribute('data-shift');
                loadProgrammes();
            });
        });
    }

    function escapeHtml(s) {
        if (s === null || s === undefined) return '';
        return String(s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
    }

    async function loadProgrammes() {
        tbody.innerHTML = '<tr><td colspan="6" class="text-center text-muted py-4">Loading...</td></tr>';
        const params = new URLSearchParams();
        params.set('applicationId', applicationId);
        if (currentShift) params.set('shift', currentShift);

        try {
            const res = await fetch(`/api/institute/manual-allotment/programmes?${params.toString()}`);
            const data = await res.json();

            if (!res.ok) {
                tbody.innerHTML = `<tr><td colspan="6" class="text-center text-danger py-4">${escapeHtml(data.message || 'Failed to load programmes.')}</td></tr>`;
                return;
            }
            renderProgrammes(data);
        } catch (e) {
            tbody.innerHTML = '<tr><td colspan="6" class="text-center text-danger py-4">Failed to load programmes.</td></tr>';
        }
    }

    function renderProgrammes(rows) {
        if (!rows || rows.length === 0) {
            tbody.innerHTML = '<tr><td colspan="6" class="text-center text-muted py-4">No programmes found.</td></tr>';
            return;
        }
        tbody.innerHTML = rows.map(r => `
            <tr>
                <td>${escapeHtml(r.programmeName)}</td>
                <td>${escapeHtml(r.shift)}</td>
                <td class="text-center">${r.totalSeats}</td>
                <td class="text-center">${r.occupiedSeats}</td>
                <td class="text-center fw-bold ${r.remainingSeats > 0 ? 'text-success' : 'text-danger'}">${r.remainingSeats}</td>
                <td class="text-end">
                    ${r.canAllot
                        ? `<button class="btn btn-warning btn-sm fw-bold btn-allot-here" data-programme-offered-id="${r.programmeOfferedId}" data-programme-name="${escapeHtml(r.programmeName)}">Allot Here</button>`
                        : `<span class="text-muted small">No seats left</span>`}
                </td>
            </tr>
        `).join('');
    }

    function openConfirmAllot(programmeOfferedId, programmeName) {
        selectedProgrammeOfferedId = programmeOfferedId;
        selectedProgrammeName = programmeName;
        document.getElementById('confirmProgrammeName').textContent = programmeName;
        new bootstrap.Modal(document.getElementById('confirmAllotModal')).show();
    }

    // Delegate action button clicks (CSP-safe: no inline onclick attrs)
    tbody.addEventListener('click', (e) => {
        const allotBtn = e.target.closest('.btn-allot-here');
        if (allotBtn) {
            openConfirmAllot(Number(allotBtn.dataset.programmeOfferedId), allotBtn.dataset.programmeName);
        }
    });

    document.getElementById('confirmAllotBtn').addEventListener('click', async () => {
        const btn = document.getElementById('confirmAllotBtn');
        btn.disabled = true;
        btn.textContent = 'Allotting...';
        try {
            const res = await fetch('/api/institute/manual-allotment/allot', {
                method: 'POST',
                headers: csrfHeaders(),
                body: JSON.stringify({ applicationId: Number(applicationId), programmeOfferedId: selectedProgrammeOfferedId })
            });
            const data = await res.json();
            bootstrap.Modal.getInstance(document.getElementById('confirmAllotModal')).hide();

            if (!res.ok) {
                alert(data.message || 'Failed to allot applicant.');
                loadProgrammes(); // refresh in case seats/status changed
                return;
            }

            document.getElementById('feeProgrammeName').textContent = data.programmeName;
            document.getElementById('feeInstituteName').textContent = data.instituteName;
            document.getElementById('feeShift').textContent = data.shift;
            document.getElementById('feeAmount').textContent = data.acceptanceFee != null
                ? `Acceptance fee: ₹${data.acceptanceFee}`
                : 'Acceptance fee: not configured for this programme';

            new bootstrap.Modal(document.getElementById('feeModal')).show();
        } catch (e) {
            alert('Failed to allot applicant. Please try again.');
        } finally {
            btn.disabled = false;
            btn.textContent = 'Yes, Allot This Applicant';
        }
    });

    // ---- Fee modal: Cancel / close ----
    // Nothing is persisted until Pay Offline is confirmed, so closing or
    // cancelling here is just backing out of the dialog — there's no
    // dangling row to undo.
    document.getElementById('feeModalCloseBtn').addEventListener('click', () => {
        bootstrap.Modal.getInstance(document.getElementById('feeModal'))?.hide();
    });

    document.getElementById('cancelAllotmentBtn').addEventListener('click', () => {
        bootstrap.Modal.getInstance(document.getElementById('feeModal'))?.hide();
    });

    // ---- Pay Offline: opens double-confirmation first ----
    document.getElementById('payOfflineBtn').addEventListener('click', () => {
        bootstrap.Modal.getInstance(document.getElementById('feeModal'))?.hide();
        new bootstrap.Modal(document.getElementById('offlineConfirmModal')).show();
    });

    // "Cancel" here just returns to the fee modal — it does NOT cancel the
    // allotment itself. Cancelling the allotment is only ever done explicitly
    // via the fee modal's own Cancel button, never as a side effect of backing
    // out of the offline-payment confirmation step.
    document.getElementById('offlineGoBackBtn').addEventListener('click', () => {
        bootstrap.Modal.getInstance(document.getElementById('offlineConfirmModal'))?.hide();
        new bootstrap.Modal(document.getElementById('feeModal')).show();
    });

    document.getElementById('offlineFinalConfirmBtn').addEventListener('click', async () => {
        const btn = document.getElementById('offlineFinalConfirmBtn');
        btn.disabled = true;
        btn.textContent = 'Confirming...';
        try {
            const res = await fetch('/api/institute/manual-allotment/pay-offline', {
                method: 'POST',
                headers: csrfHeaders(),
                body: JSON.stringify({
                    applicationId: Number(applicationId),
                    programmeOfferedId: selectedProgrammeOfferedId,
                    confirmed: true
                })
            });
            const data = await res.json();
            bootstrap.Modal.getInstance(document.getElementById('offlineConfirmModal')).hide();

            if (!res.ok) {
                alert(data.message || 'Failed to confirm payment.');
                return;
            }
            showSuccess(`<i class="bi bi-check-circle text-success fs-1 d-block mb-2"></i>
                <p class="mb-0">${escapeHtml(data.message)}</p>
                <p class="text-muted small mt-2">The applicant is now ACCEPTED into <strong>${escapeHtml(selectedProgrammeName)}</strong>.</p>
                <a class="btn btn-outline-primary btn-sm mt-2" href="/api/institute/manual-allotment/${data.allotmentId}/receipt?mode=download" target="_blank">
                    <i class="bi bi-download me-1"></i>Download Receipt
                </a>`);
        } catch (e) {
            alert('Failed to confirm payment. Please try again.');
        } finally {
            btn.disabled = false;
            btn.textContent = 'Yes, Payment Received — Mark ACCEPTED';
        }
    });

    /* Pay Online removed per admin decision — offline confirmation only.
    // ---- Pay Online: simple confirmation, no status change ----
    document.getElementById('payOnlineBtn').addEventListener('click', async () => {
        if (!confirm('Proceed? The applicant will be able to pay the seat acceptance fee online through their own dashboard.')) return;

        const btn = document.getElementById('payOnlineBtn');
        btn.disabled = true;
        try {
            const res = await fetch(`/api/institute/manual-allotment/${currentAllotmentId}/pay-online-notify`, {
                method: 'POST',
                headers: csrfHeaders()
            });
            const data = await res.json();
            bootstrap.Modal.getInstance(document.getElementById('feeModal'))?.hide();

            if (!res.ok) {
                alert(data.message || 'Failed to proceed.');
                return;
            }
            showSuccess(`<i class="bi bi-phone text-primary fs-1 d-block mb-2"></i><p class="mb-0">${escapeHtml(data.message)}</p>`);
        } catch (e) {
            alert('Failed to proceed. Please try again.');
        } finally {
            btn.disabled = false;
        }
    });
    */

    function showSuccess(html) {
        document.getElementById('successModalBody').innerHTML = html;
        new bootstrap.Modal(document.getElementById('successModal')).show();
    }

    loadProgrammes();
})();