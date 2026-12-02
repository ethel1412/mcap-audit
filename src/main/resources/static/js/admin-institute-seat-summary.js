function escapeHtmlISS(text) {
    if (text === null || text === undefined) return '';
    const div = document.createElement('div');
    div.textContent = String(text);
    return div.innerHTML;
}

let allInstituteRows = [];

function loadInstituteSeatSummary() {
    axios.get('/admin/api/institute-seat-summary')
        .then(response => {
            allInstituteRows = response.data.institutes || [];
            document.getElementById('grandTotalAccepted').textContent =
                (response.data.totalAcceptedSeats ?? 0).toLocaleString();
            renderInstituteSummaryTable(allInstituteRows);
        })
        .catch(() => {
            document.getElementById('instituteSummaryTableBody').innerHTML =
                '<tr><td colspan="5" class="text-center text-danger py-4">Failed to load data.</td></tr>';
        });
}

function renderInstituteSummaryTable(rows) {
    const tbody = document.getElementById('instituteSummaryTableBody');
    if (!rows || rows.length === 0) {
        tbody.innerHTML = '<tr><td colspan="5" class="text-center text-muted py-4">No accepted seats recorded yet.</td></tr>';
        return;
    }

    const grandTotal = rows.reduce((sum, r) => sum + (r.acceptedCount || 0), 0) || 1;

    tbody.innerHTML = rows.map((r, idx) => {
        const sharePct = ((r.acceptedCount / grandTotal) * 100).toFixed(1);
        return `
        <tr class="institute-summary-row" role="button" data-institute-id="${r.instituteId}">
            <td>${idx + 1}</td>
            <td class="fw-bold">${escapeHtmlISS(r.instituteName)}</td>
            <td class="text-end">${r.acceptedCount.toLocaleString()}</td>
            <td class="text-end">
                <div class="d-flex align-items-center justify-content-end gap-2">
                    <div class="progress flex-grow-1" style="height:6px; max-width:100px;">
                        <div class="progress-bar bg-success" style="width:${sharePct}%"></div>
                    </div>
                    <span class="text-muted small">${sharePct}%</span>
                </div>
            </td>
            <td class="text-end"><i class="fas fa-chevron-right text-muted"></i></td>
        </tr>`;
    }).join('');

    tbody.querySelectorAll('.institute-summary-row').forEach(row => {
        row.addEventListener('click', () => {
            window.location.href = `/admin/institute-seat-summary/${row.dataset.instituteId}`;
        });
    });
}

document.addEventListener('DOMContentLoaded', () => {
    loadInstituteSeatSummary();

    document.getElementById('instituteSearch')?.addEventListener('input', (e) => {
        const term = e.target.value.trim().toLowerCase();
        const filtered = term
            ? allInstituteRows.filter(r => r.instituteName.toLowerCase().includes(term))
            : allInstituteRows;
        renderInstituteSummaryTable(filtered);
    });
});