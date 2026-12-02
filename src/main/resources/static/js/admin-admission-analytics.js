// Admin Admission Analytics — system-wide funnel of every SUBMITTED
// application: pool (REGULAR/LATE), route (CUET/Non-CUET), and current
// allotment outcome. Cards are clickable -> drill-down modal (capped
// preview) with a "Download Full CSV" button for the untruncated list.

function escapeHtmlAA(text) {
    if (text === null || text === undefined) return '';
    const div = document.createElement('div');
    div.textContent = String(text);
    return div.innerHTML;
}

const ANALYTICS_CARD_DEFS = [
    { key: 'totalSubmitted', category: 'ALL', icon: 'fa-file-signature', color: 'bg-gradient-primary', label: 'Total Applications Submitted', sub: 'REGULAR + LATE, CUET + Non-CUET' },
    { key: 'regularCount', category: 'REGULAR', icon: 'fa-calendar-check', color: 'bg-gradient-info', label: 'REGULAR Pool', sub: 'Submitted on time' },
    { key: 'lateCount', category: 'LATE', icon: 'fa-hourglass-half', color: 'bg-gradient-dark', label: 'LATE Pool', sub: 'Submitted after regular cutoff' },
    { key: 'cuetCount', category: 'CUET', icon: 'fa-award', color: 'bg-gradient-info', label: 'CUET Applicants', sub: 'Entrance-based route' },
    { key: 'nonCuetCount', category: 'NON_CUET', icon: 'fa-user-graduate', color: 'bg-gradient-secondary', label: 'Non-CUET Applicants', sub: 'Merit-based route' },
    { key: 'acceptedCount', category: 'ACCEPTED', icon: 'fa-check-circle', color: 'bg-gradient-success', label: 'Accepted (Got a Seat)', sub: 'Currently holding an accepted seat' },
    { key: 'pendingCount', category: 'PENDING', icon: 'fa-clock', color: 'bg-gradient-warning', label: 'Pending Decision', sub: 'Offer made, awaiting response' },
    { key: 'slideUpPendingCount', category: 'SLIDE_UP_PENDING', icon: 'fa-level-up-alt', color: 'bg-gradient-teal', label: 'Slide-Up Offer Pending', sub: 'Offered a better seat, deciding' },
    { key: 'everSlideUpCount', category: 'EVER_SLIDE_UP', icon: 'fa-rocket', color: 'bg-gradient-purple', label: 'Ever Slid Up', sub: 'Moved to a better programme at some point' },
    { key: 'selfRejectedCount', category: 'SELF_REJECTED', icon: 'fa-user-times', color: 'bg-gradient-danger', label: 'Applicant Rejected Seat', sub: 'Declined their own offer' },
    { key: 'instituteRejectedCount', category: 'INSTITUTE_REJECTED', icon: 'fa-ban', color: 'bg-gradient-danger', label: 'Rejected by Institute', sub: 'Institute declined the applicant' },
    { key: 'unattendedCount', category: 'UNATTENDED', icon: 'fa-bell-slash', color: 'bg-gradient-secondary', label: 'Unattended Offers', sub: 'Offer lapsed with no response' },
    { key: 'notAllottedCount', category: 'NOT_ALLOTTED', icon: 'fa-times-circle', color: 'bg-gradient-dark', label: 'Never Allotted', sub: 'No offer at all, any round' },
    { key: 'manualAcceptedCount', category: 'MANUAL_ACCEPTED', icon: 'fa-hand-holding', color: 'bg-gradient-orange', label: 'Manually Allotted', sub: 'Placed directly by an institute' },
];

function loadAdmissionAnalytics() {
    axios.get('/admin/api/admission-analytics/overview')
        .then(response => renderAnalyticsCards(response.data))
        .catch(error => {
            console.error('Failed to load admission analytics:', error);
            const container = document.getElementById('analytics-container');
            if (!container) return;
            container.innerHTML = `
                <div class="col-12 text-center text-danger py-5">
                    <i class="fas fa-exclamation-triangle fa-3x mb-3"></i>
                    <p>Failed to load admission analytics</p>
                    <button class="btn btn-primary btn-sm" onclick="loadAdmissionAnalytics()"><i class="fas fa-redo me-1"></i>Retry</button>
                </div>`;
        });
}

function renderAnalyticsCards(stats) {
    const container = document.getElementById('analytics-container');
    if (!container) return;

    let html = ANALYTICS_CARD_DEFS.map(def => `
        <div class="col-xl-3 col-md-6 mb-4">
            <div class="card stat-card ${def.color} shadow h-100 analytics-card" role="button"
                 data-category="${def.category}" data-label="${escapeHtmlAA(def.label)}">
                <div class="card-body">
                    <div class="stat-icon"><i class="fas ${def.icon}"></i></div>
                    <div class="stat-number">${(stats[def.key] ?? 0).toLocaleString()}</div>
                    <div class="stat-label">${escapeHtmlAA(def.label)}</div>
                    <div class="small text-white-50 mt-1">${escapeHtmlAA(def.sub)}</div>
                </div>
                <div class="card-footer">
                    <span class="text-white text-decoration-none">
                        View &amp; Export <i class="fas fa-arrow-right ms-1"></i>
                    </span>
                </div>
            </div>
        </div>
    `).join('');

    // Seat capacity — informational, not clickable (no per-applicant list makes sense here)
    html += `
        <div class="col-xl-3 col-md-6 mb-4">
            <div class="card stat-card bg-gradient-navy shadow h-100">
                <div class="card-body">
                    <div class="stat-icon"><i class="fas fa-chair"></i></div>
                    <div class="stat-number">${(stats.totalSeats ?? 0).toLocaleString()}</div>
                    <div class="stat-label">Total Seat Capacity</div>
                    <div class="small text-white-50 mt-1">${(stats.vacantSeats ?? 0).toLocaleString()} still vacant</div>
                </div>
                <div class="card-footer"><span class="text-white-50">Across all seat matrices</span></div>
            </div>
        </div>`;

    container.innerHTML = html;

    container.querySelectorAll('.analytics-card').forEach(card => {
        card.addEventListener('click', () => openDrilldown(card.dataset.category, card.dataset.label));
    });
}

let currentDrilldownCategory = null;

function openDrilldown(category, label) {
    currentDrilldownCategory = category;
    document.getElementById('drilldownModalTitle').textContent = label;
    document.getElementById('drilldownRowCount').textContent = 'Loading...';
    document.getElementById('drilldownTableBody').innerHTML =
        '<tr><td colspan="10" class="text-center text-muted py-4">Loading...</td></tr>';

    const modal = new bootstrap.Modal(document.getElementById('analyticsDrilldownModal'));
    modal.show();

    axios.get(`/admin/api/admission-analytics/breakdown?category=${encodeURIComponent(category)}`)
        .then(response => renderDrilldown(response.data))
        .catch(() => {
            document.getElementById('drilldownRowCount').textContent = '';
            document.getElementById('drilldownTableBody').innerHTML =
                '<tr><td colspan="10" class="text-center text-danger py-4">Failed to load details.</td></tr>';
        });
}

function renderDrilldown(data) {
    const countLabel = data.truncated
        ? `Showing first ${data.rows.length.toLocaleString()} of ${data.totalCount.toLocaleString()} — download the CSV for the full list.`
        : `${data.totalCount.toLocaleString()} record${data.totalCount === 1 ? '' : 's'}`;
    document.getElementById('drilldownRowCount').textContent = countLabel;

    const tbody = document.getElementById('drilldownTableBody');
    if (!data.rows || data.rows.length === 0) {
        tbody.innerHTML = '<tr><td colspan="10" class="text-center text-muted py-4">No records in this category.</td></tr>';
        return;
    }

    tbody.innerHTML = data.rows.map(r => `
        <tr>
            <td>${escapeHtmlAA(r.applicationNo)}</td>
            <td>${escapeHtmlAA(r.applicantNo)}</td>
            <td>${escapeHtmlAA(r.fullName)}</td>
            <td>${escapeHtmlAA(r.phoneNumber)}</td>
            <td><span class="badge ${r.applicantPool === 'LATE' ? 'bg-dark' : 'bg-light text-dark border'}">${escapeHtmlAA(r.applicantPool)}</span></td>
            <td><span class="badge ${r.applicantType === 'WITH_ENTRANCE' ? 'bg-primary' : 'bg-secondary'}">${r.applicantType === 'WITH_ENTRANCE' ? 'CUET' : 'Non-CUET'}</span></td>
            <td>${escapeHtmlAA(r.allotmentStatus)}</td>
            <td>${escapeHtmlAA(r.instituteName)}</td>
            <td>${escapeHtmlAA(r.programmeName)}</td>
            <td>${escapeHtmlAA(r.shift)}</td>
        </tr>
    `).join('');
}

document.addEventListener('DOMContentLoaded', () => {
    document.getElementById('drilldownCsvBtn')?.addEventListener('click', () => {
        if (!currentDrilldownCategory) return;
        window.location.href = `/admin/api/admission-analytics/breakdown/csv?category=${encodeURIComponent(currentDrilldownCategory)}`;
    });

    if (window.location.pathname.includes('/admin/dashboard')) {
        loadAdmissionAnalytics();
    }
});