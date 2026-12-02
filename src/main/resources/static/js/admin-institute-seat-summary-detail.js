function escapeHtmlISD(text) {
    if (text === null || text === undefined) return '';
    const div = document.createElement('div');
    div.textContent = String(text);
    return div.innerHTML;
}

function loadInstituteSeatDetail() {
    const section = document.getElementById('detailSection');
    const instituteId = section?.dataset.instituteId;
    if (!instituteId) return;

    axios.get(`/admin/api/institute-seat-summary/${instituteId}`)
        .then(response => renderDepartmentBreakdown(response.data))
        .catch(() => {
            document.getElementById('instituteNameHeading').textContent = 'Not Found';
            document.getElementById('departmentBreakdownContainer').innerHTML =
                '<div class="alert alert-danger">Failed to load this institute\'s accepted-seat breakdown.</div>';
        });
}

function renderDepartmentBreakdown(data) {
    document.getElementById('instituteNameHeading').textContent = data.instituteName;
    document.getElementById('instituteTotalAccepted').textContent = (data.totalAcceptedSeats ?? 0).toLocaleString();
    document.title = `Accepted Seats — ${data.instituteName} - MCAP Admin`;

    const container = document.getElementById('departmentBreakdownContainer');

    if (!data.departments || data.departments.length === 0) {
        container.innerHTML = `
            <div class="text-center text-muted py-5">
                <i class="fas fa-inbox fa-3x mb-3"></i>
                <p>No accepted seats recorded for this institute yet.</p>
            </div>`;
        return;
    }

    container.innerHTML = data.departments.map(dept => `
        <div class="card shadow-sm mb-3">
            <div class="card-header d-flex justify-content-between align-items-center bg-light">
                <span class="fw-bold"><i class="fas fa-layer-group me-2 text-primary"></i>${escapeHtmlISD(dept.departmentName)}</span>
                <span class="badge bg-success fs-6">${dept.acceptedCount.toLocaleString()} accepted</span>
            </div>
            <div class="table-responsive">
                <table class="table table-sm mb-0">
                    <thead class="table-light">
                        <tr>
                            <th>Programme</th>
                            <th>Shift</th>
                            <th class="text-end">Accepted Seats</th>
                        </tr>
                    </thead>
                    <tbody>
                        ${dept.programmes.map(p => `
                            <tr>
                                <td>${escapeHtmlISD(p.programmeName)}</td>
                                <td><span class="badge bg-light text-dark border">${escapeHtmlISD(p.shift)}</span></td>
                                <td class="text-end">${p.acceptedCount.toLocaleString()}</td>
                            </tr>
                        `).join('')}
                    </tbody>
                </table>
            </div>
        </div>
    `).join('');
}

document.addEventListener('DOMContentLoaded', loadInstituteSeatDetail);