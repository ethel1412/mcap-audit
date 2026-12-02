(function () {
    'use strict';

    const csrfHeaders = () => {
        const token = document.querySelector('meta[name="_csrf"]')?.content;
        const header = document.querySelector('meta[name="_csrf_header"]')?.content;
        return (token && header) ? { [header]: token } : {};
    };

    let currentApplicantType = 'WITH_ENTRANCE';
    let currentPage = 0;
    const PAGE_SIZE = 20;

    const tbody = document.getElementById('applicantsTableBody');
    const cuetTab = document.getElementById('tab-cuet-btn');
    const nonCuetTab = document.getElementById('tab-noncuet-btn');
    const nameFilter = document.getElementById('nameFilter');
    const programmeFilter = document.getElementById('programmeFilter');
    const shiftFilter = document.getElementById('shiftFilter');
    const statusFilter = document.getElementById('statusFilter');
    const applyBtn = document.getElementById('applyFiltersBtn');
    const paginationEl = document.getElementById('applicantsPagination');

    function switchTab(applicantType) {
        currentApplicantType = applicantType;
        cuetTab.classList.toggle('active', applicantType === 'WITH_ENTRANCE');
        nonCuetTab.classList.toggle('active', applicantType === 'WITHOUT_ENTRANCE');
        currentPage = 0;
        loadList();
    }

    cuetTab.addEventListener('click', () => switchTab('WITH_ENTRANCE'));
    nonCuetTab.addEventListener('click', () => switchTab('WITHOUT_ENTRANCE'));
    applyBtn.addEventListener('click', () => { currentPage = 0; loadList(); });
    statusFilter.addEventListener('change', () => { currentPage = 0; loadList(); });
    nameFilter.addEventListener('keyup', (e) => { if (e.key === 'Enter') { currentPage = 0; loadList(); } });

    async function loadList() {
        tbody.innerHTML = '<tr><td colspan="8" class="text-center text-muted py-4">Loading...</td></tr>';
        paginationEl.innerHTML = '';

        const params = new URLSearchParams();
        params.set('applicantType', currentApplicantType);
        if (nameFilter.value.trim()) params.set('name', nameFilter.value.trim());
        if (programmeFilter.value) params.set('programmeOfferedId', programmeFilter.value);
        if (shiftFilter.value) params.set('shift', shiftFilter.value);
        if (statusFilter.value) params.set('status', statusFilter.value);
        params.set('page', String(currentPage));
        params.set('size', String(PAGE_SIZE));

        try {
            const res = await fetch(`/api/institute/unallotted/list?${params.toString()}`);
            const body = await res.json();
            if (!res.ok) {
                tbody.innerHTML = `<tr><td colspan="8" class="text-center text-danger py-4">${escapeHtml(body.message || 'Failed to load applicants.')}</td></tr>`;
                return;
            }
            renderRows(body.data);
            renderPagination(body);
        } catch (err) {
            tbody.innerHTML = '<tr><td colspan="8" class="text-center text-danger py-4">Failed to load applicants. Please try again.</td></tr>';
        }
    }

    function renderPagination(pageInfo) {
        if (!pageInfo || pageInfo.totalPages <= 1) {
            paginationEl.innerHTML = '';
            return;
        }
        const page = pageInfo.page;
        const totalPages = pageInfo.totalPages;

        const pageItem = (label, targetPage, disabled, active) => `
            <li class="page-item ${disabled ? 'disabled' : ''} ${active ? 'active' : ''}">
                <button type="button" class="page-link" data-page="${targetPage}">${label}</button>
            </li>`;

        let items = '';
        items += pageItem('&laquo;', page - 1, page <= 0, false);

        const start = Math.max(0, page - 2);
        const end = Math.min(totalPages - 1, page + 2);
        for (let p = start; p <= end; p++) {
            items += pageItem(String(p + 1), p, false, p === page);
        }

        items += pageItem('&raquo;', page + 1, page >= totalPages - 1, false);

        paginationEl.innerHTML = `
            <div class="d-flex justify-content-between align-items-center mt-3">
                <small class="text-muted">Showing page ${page + 1} of ${totalPages} (${pageInfo.totalElements} total)</small>
                <ul class="pagination pagination-sm mb-0">${items}</ul>
            </div>`;
    }

    paginationEl?.addEventListener('click', (e) => {
        const btn = e.target.closest('.page-link');
        if (!btn || btn.closest('.page-item').classList.contains('disabled')) return;
        const target = Number(btn.dataset.page);
        if (Number.isNaN(target) || target === currentPage) return;
        currentPage = target;
        loadList();
    });

    function statusBadgeClass(status) {
        switch (status) {
            case 'ACCEPTED':
                return 'bg-success';
            case 'PENDING':
            case 'PENDING_VERIFICATION':
                return 'bg-warning text-dark';
            case 'SLIDE_UP':
                return 'bg-info text-dark';
            case 'REJECTED':
            case 'INSTITUTE_REJECTED':
                return 'bg-danger';
            case 'UNATTENDED':
                return 'bg-secondary';
            case 'Not Allotted':
                return 'bg-light text-dark border';
            default:
                return 'bg-secondary';
        }
    }

    function formatStatusLabel(status) {
        if (!status || status === 'Not Allotted') return 'Not Allotted';
        return status.replace(/_/g, ' ').replace(/\w\S*/g, w => w.charAt(0) + w.slice(1).toLowerCase());
    }

    function renderRows(rows) {
        if (!rows || rows.length === 0) {
            tbody.innerHTML = '<tr><td colspan="8" class="text-center text-muted py-4">No applicants found.</td></tr>';
            return;
        }
        tbody.innerHTML = rows.map(r => {
            const isAccepted = r.allotmentStatus === 'ACCEPTED';
            const allotButton = isAccepted
                ? `<button class="btn btn-outline-success fw-bold btn-view-allotment"
                       data-institute="${escapeHtml(r.acceptedElsewhereInstituteName || '')}"
                       data-programme="${escapeHtml(r.acceptedElsewhereProgrammeName || '')}"
                       data-shift="${escapeHtml(r.acceptedElsewhereShift || '')}">
                       <i class="bi bi-eye me-1"></i>View Allotment Details
                   </button>`
                : `<a class="btn btn-warning fw-bold" href="/institute/unallotted-applicants/${r.applicationId}/allot">
                       <i class="bi bi-check2-square me-1"></i>Allot This Applicant
                   </a>`;
            return `
            <tr>
                <td>${escapeHtml(r.applicationNo)}</td>
                <td>${escapeHtml(r.fullName)}</td>
                <td>${escapeHtml(r.phoneNumber || '')}</td>
                <td><span class="badge ${r.routeLabel === 'CUET' ? 'bg-primary' : 'bg-secondary'}">${r.routeLabel}</span></td>
                <td><span class="badge ${r.applicantPool === 'LATE' ? 'bg-dark' : 'bg-light text-dark border'}">${escapeHtml(r.applicantPool || '-')}</span></td>
                <td class="small">${escapeHtml(r.preferencesAtThisInstitute || '-')}</td>
                <td>
                    <span class="badge ${statusBadgeClass(r.allotmentStatus)}">${escapeHtml(formatStatusLabel(r.allotmentStatus))}</span>
                </td>
                <td>
                    <div class="btn-group btn-group-sm" role="group">
                        <button class="btn btn-outline-primary btn-view-personal" data-application-id="${r.applicationId}" title="Personal Details"><i class="bi bi-person"></i></button>
                        <button class="btn btn-outline-primary btn-view-academic" data-application-id="${r.applicationId}" title="Academic Details"><i class="bi bi-mortarboard"></i></button>
                        <button class="btn btn-outline-primary btn-view-preferences" data-application-id="${r.applicationId}" title="Preferences"><i class="bi bi-list-ol"></i></button>
                        <button class="btn btn-outline-primary btn-view-documents" data-application-id="${r.applicationId}" title="Documents"><i class="bi bi-folder2-open"></i></button>
                        <div class="btn-group btn-group-sm" role="group">
                            <button class="btn btn-outline-primary dropdown-toggle" data-bs-toggle="dropdown" title="Application Form"><i class="bi bi-file-earmark-text"></i></button>
                            <ul class="dropdown-menu">
                                <li><a class="dropdown-item btn-view-application" href="#" data-application-id="${r.applicationId}"><i class="bi bi-eye me-2"></i>View Application Form</a></li>
                                <li><a class="dropdown-item btn-download-application" href="#" data-application-id="${r.applicationId}"><i class="bi bi-download me-2"></i>Download Application Form</a></li>
                            </ul>
                        </div>
                        ${allotButton}
                    </div>
                </td>
            </tr>
        `;
        }).join('');
    }

    // ---------------------------------------------------------------
    // Delegate action button clicks (CSP-safe: no inline onclick attrs)
    // ---------------------------------------------------------------
    tbody.addEventListener('click', (e) => {
        const personalBtn = e.target.closest('.btn-view-personal');
        if (personalBtn) return viewPersonal(personalBtn.dataset.applicationId);

        const academicBtn = e.target.closest('.btn-view-academic');
        if (academicBtn) return viewAcademic(academicBtn.dataset.applicationId);

        const prefsBtn = e.target.closest('.btn-view-preferences');
        if (prefsBtn) return viewPreferences(prefsBtn.dataset.applicationId);

        const docsBtn = e.target.closest('.btn-view-documents');
        if (docsBtn) return viewDocuments(docsBtn.dataset.applicationId);

        const viewAppBtn = e.target.closest('.btn-view-application');
        if (viewAppBtn) {
            e.preventDefault();
            window.open(`/api/institute/unallotted/${viewAppBtn.dataset.applicationId}/application-pdf?mode=inline`, '_blank');
            return;
        }

        const downloadAppBtn = e.target.closest('.btn-download-application');
        if (downloadAppBtn) {
            e.preventDefault();
            window.location.href = `/api/institute/unallotted/${downloadAppBtn.dataset.applicationId}/application-pdf?mode=download`;
            return;
        }

        const viewAllotmentBtn = e.target.closest('.btn-view-allotment');
        if (viewAllotmentBtn) {
            document.getElementById('allotmentDetailsInstitute').textContent = viewAllotmentBtn.dataset.institute || '-';
            document.getElementById('allotmentDetailsProgramme').textContent = viewAllotmentBtn.dataset.programme || '-';
            document.getElementById('allotmentDetailsShift').textContent = viewAllotmentBtn.dataset.shift || '-';
            new bootstrap.Modal(document.getElementById('allotmentDetailsModal')).show();
            return;
        }
    });

    function escapeHtml(s) {
        if (s === null || s === undefined) return '';
        return String(s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
    }

    // ---- Modal actions (called from the delegated click handler above) ----

    async function viewPersonal (applicationId) {
        const modalEl = document.getElementById('personalModal');
        const body = document.getElementById('personalModalBody');
        body.innerHTML = 'Loading...';
        new bootstrap.Modal(modalEl).show();
        try {
            const res = await fetch(`/api/institute/unallotted/${applicationId}/personal-details`);
            const dto = await res.json();
            if (!res.ok) { body.innerHTML = `<div class="alert alert-danger">${escapeHtml(dto.message || 'Failed to load.')}</div>`; return; }
            body.innerHTML = renderKeyValueTable(dto);
        } catch (e) {
            body.innerHTML = '<div class="alert alert-danger">Failed to load personal details.</div>';
        }
    };

    async function viewAcademic (applicationId) {
        const modalEl = document.getElementById('academicModal');
        const body = document.getElementById('academicModalBody');
        body.innerHTML = 'Loading...';
        new bootstrap.Modal(modalEl).show();
        try {
            const res = await fetch(`/api/institute/unallotted/${applicationId}/academic-details`);
            const dto = await res.json();
            if (!res.ok) { body.innerHTML = `<div class="alert alert-danger">${escapeHtml(dto.message || 'Failed to load.')}</div>`; return; }
            body.innerHTML = renderKeyValueTable(dto);
        } catch (e) {
            body.innerHTML = '<div class="alert alert-danger">Failed to load academic details.</div>';
        }
    };

    async function viewPreferences (applicationId) {
        const modalEl = document.getElementById('preferencesModal');
        const body = document.getElementById('preferencesModalBody');
        body.innerHTML = 'Loading...';
        new bootstrap.Modal(modalEl).show();
        try {
            const res = await fetch(`/api/institute/unallotted/${applicationId}/preferences`);
            const list = await res.json();
            if (!res.ok) { body.innerHTML = `<div class="alert alert-danger">${escapeHtml(list.message || 'Failed to load.')}</div>`; return; }
            if (!list.length) { body.innerHTML = '<p class="text-muted">No active preferences found.</p>'; return; }
            body.innerHTML = `
                <table class="table table-sm table-bordered">
                    <thead><tr><th>#</th><th>Programme</th><th>Institute</th><th>Shift</th></tr></thead>
                    <tbody>
                        ${list.map(p => `<tr><td>${p.preferenceOrder}</td><td>${escapeHtml(p.programmeName)}</td><td>${escapeHtml(p.instituteName)}</td><td>${escapeHtml(p.shift)}</td></tr>`).join('')}
                    </tbody>
                </table>`;
        } catch (e) {
            body.innerHTML = '<div class="alert alert-danger">Failed to load preferences.</div>';
        }
    };

    async function viewDocuments (applicationId) {
        const modalEl = document.getElementById('documentsModal');
        const body = document.getElementById('documentsModalBody');
        body.innerHTML = 'Loading...';
        new bootstrap.Modal(modalEl).show();
        try {
            const res = await fetch(`/api/institute/unallotted/${applicationId}/document-review`);
            const html = await res.text();
            body.innerHTML = html;
            wireDocumentPreviewClicks(body);
        } catch (e) {
            body.innerHTML = '<div class="alert alert-danger">Failed to load documents.</div>';
        }
    };

    // ---- Zoomable document viewer ----
    const zoomModalEl = document.getElementById('documentZoomModal');
    const zoomModal = zoomModalEl ? new bootstrap.Modal(zoomModalEl) : null;
    const zoomImage = document.getElementById('documentZoomImage');
    const zoomFrame = document.getElementById('documentZoomFrame');
    const zoomImageWrap = document.getElementById('documentZoomImageWrap');
    const zoomLevelLabel = document.getElementById('zoomLevelLabel');
    const zoomTitle = document.getElementById('documentZoomTitle');
    const zoomControls = document.getElementById('documentZoomControls');

    const ZOOM_MIN = 0.5, ZOOM_MAX = 4, ZOOM_STEP = 0.25;
    let currentZoom = 1;

    function applyZoom() {
        currentZoom = Math.min(ZOOM_MAX, Math.max(ZOOM_MIN, currentZoom));
        zoomImage.style.transform = `scale(${currentZoom})`;
        zoomLevelLabel.textContent = Math.round(currentZoom * 100) + '%';
    }

    document.getElementById('zoomInBtn')?.addEventListener('click', () => { currentZoom += ZOOM_STEP; applyZoom(); });
    document.getElementById('zoomOutBtn')?.addEventListener('click', () => { currentZoom -= ZOOM_STEP; applyZoom(); });
    document.getElementById('zoomResetBtn')?.addEventListener('click', () => { currentZoom = 1; applyZoom(); });

    // Mouse wheel zoom while hovering the image
    document.getElementById('documentZoomBody')?.addEventListener('wheel', (e) => {
        if (zoomFrame && !zoomFrame.classList.contains('d-none')) return; // PDFs use their own viewer's zoom
        e.preventDefault();
        currentZoom += (e.deltaY < 0 ? ZOOM_STEP : -ZOOM_STEP);
        applyZoom();
    }, { passive: false });

    // Click image to zoom in one step (double-click resets)
    zoomImage?.addEventListener('click', () => { currentZoom += ZOOM_STEP; applyZoom(); });
    zoomImage?.addEventListener('dblclick', () => { currentZoom = 1; applyZoom(); });

    function openDocumentZoom(documentId, isImage, filename) {
        zoomTitle.textContent = filename || 'Document';
        currentZoom = 1;

        if (isImage) {
            zoomImage.src = `/applicants/documents/${documentId}`;
            zoomImageWrap.classList.remove('d-none');
            zoomFrame.classList.add('d-none');
            zoomControls.classList.remove('d-none');
            applyZoom();
        } else {
            zoomFrame.src = `/applicants/documents/${documentId}`;
            zoomFrame.classList.remove('d-none');
            zoomImageWrap.classList.add('d-none');
            // PDFs zoom via the browser's own built-in PDF viewer toolbar
            zoomControls.classList.add('d-none');
        }
        zoomModal.show();
    }

    function wireDocumentPreviewClicks(container) {
        container.querySelectorAll('.clickable-preview').forEach(el => {
            el.addEventListener('click', () => {
                const documentId = el.dataset.documentId;
                if (!documentId) return;
                const isImage = el.querySelector('img') !== null;
                openDocumentZoom(documentId, isImage, el.dataset.documentType);
            });
        });
    }

    function renderKeyValueTable(obj) {
        const rows = Object.entries(obj || {})
            .filter(([k]) => !k.startsWith('_'))
            .map(([k, v]) => `<tr><th class="text-muted small text-uppercase align-top" style="width:35%">${escapeHtml(splitCamel(k))}</th><td>${formatValue(v)}</td></tr>`)
            .join('');
        return `<table class="table table-sm table-borderless mb-0"><tbody>${rows}</tbody></table>`;
    }

    function splitCamel(k) {
        return k.replace(/([A-Z])/g, ' $1').replace(/^./, c => c.toUpperCase());
    }

    // Recursively renders any value: primitives as text, objects as a nested
    // key/value table, arrays of objects as a numbered stack of nested tables,
    // arrays of primitives as a comma-separated list. Never falls back to
    // raw JSON.stringify — that's what produced the unreadable dumps before.
    function formatValue(v) {
        if (v === null || v === undefined || v === '') return '<span class="text-muted">-</span>';
        if (typeof v === 'boolean') return v ? 'Yes' : 'No';

        if (Array.isArray(v)) {
            if (v.length === 0) return '<span class="text-muted">-</span>';
            if (v.every(item => item === null || typeof item !== 'object')) {
                return escapeHtml(v.filter(x => x !== null && x !== '').join(', ') || '-');
            }
            return v.map((item, i) => `
                <div class="border rounded p-2 mb-2 bg-light">
                    <div class="small fw-bold text-secondary mb-1">#${i + 1}</div>
                    ${formatValue(item)}
                </div>
            `).join('');
        }

        if (typeof v === 'object') {
            const entries = Object.entries(v).filter(([k, val]) => !k.startsWith('_'));
            if (entries.length === 0) return '<span class="text-muted">-</span>';
            return renderKeyValueTable(v);
        }

        return escapeHtml(String(v));
    }

    loadList();
})();