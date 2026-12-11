
document.addEventListener('DOMContentLoaded', () => {
    const modalElement = document.getElementById('grievanceDetailModal');
    if (!modalElement) return;

    const modal = new bootstrap.Modal(modalElement);
    const body = document.getElementById('grievanceDetailBody');

    if (!body) return;

    const csrfToken =
        document.querySelector('meta[name="_csrf"]')?.content || '';
    const csrfHeader =
        document.querySelector('meta[name="_csrf_header"]')?.content || 'X-CSRF-TOKEN';

    /**
     * Create an element and assign its text safely.
     * Never interpret server-provided values as HTML.
     */
    function createTextElement(tag, className, value) {
        const element = document.createElement(tag);

        if (className) {
            element.className = className;
        }

        element.textContent = value == null ? '' : String(value);
        return element;
    }

    function appendTableRow(tbody, label, value, valueClass = '') {
        const row = document.createElement('tr');

        const heading = createTextElement('th', 'table-light', label);
        const cell = document.createElement('td');

        if (valueClass) {
            const valueElement = createTextElement('span', valueClass, value);
            cell.appendChild(valueElement);
        } else {
            cell.textContent = value == null ? '' : String(value);
        }

        row.appendChild(heading);
        row.appendChild(cell);
        tbody.appendChild(row);
    }

    function showLoading() {
        body.innerHTML = `
            <div class="text-center py-4">
                <div class="spinner-border text-primary" role="status">
                    <span class="visually-hidden">Loading...</span>
                </div>
            </div>`;
    }

    function showError(message) {
        body.replaceChildren(
            createTextElement('div', 'alert alert-danger', message)
        );
    }

    function renderGrievance(g) {
        body.replaceChildren();

        const table = document.createElement('table');
        table.className = 'table table-bordered table-sm mb-4';

        const tbody = document.createElement('tbody');

        appendTableRow(tbody, 'Ticket Code', g.ticketCode, 'font-monospace fw-bold text-primary');
        appendTableRow(tbody, 'Submitted By', g.submittedBy);
        appendTableRow(tbody, 'Category', g.category);

        const submittedAt = g.submittedAt
            ? new Date(g.submittedAt).toLocaleString('en-IN')
            : '';

        appendTableRow(tbody, 'Submitted At', submittedAt);

        const statusRow = document.createElement('tr');
        const statusHeading = createTextElement('th', 'table-light', 'Status');
        const statusCell = document.createElement('td');

        const isOpen = g.status === 'OPEN';
        const statusBadge = createTextElement(
            'span',
            isOpen ? 'badge bg-warning text-dark' : 'badge bg-success',
            isOpen ? 'OPEN' : 'RESOLVED'
        );

        statusCell.appendChild(statusBadge);
        statusRow.append(statusHeading, statusCell);
        tbody.appendChild(statusRow);

        if (g.institute) {
            appendTableRow(tbody, 'Concerned Institute', g.institute);
        }

        table.appendChild(tbody);
        body.appendChild(table);

        // Grievance message is untrusted user input.
        // textContent ensures that HTML/script input is displayed as text.
        const messageCard = document.createElement('div');
        messageCard.className = 'card border-0 bg-light mb-3';

        const messageHeader = document.createElement('div');
        messageHeader.className = 'card-header fw-bold bg-white border-bottom';

        const messageIcon = document.createElement('i');
        messageIcon.className = 'bi bi-chat-left-text me-2 text-primary';

        messageHeader.appendChild(messageIcon);
        messageHeader.appendChild(document.createTextNode('Message'));

        const messageBody = document.createElement('div');
        messageBody.className = 'card-body';

        const messageParagraph = createTextElement(
            'p',
            'mb-0 text-pre-wrap',
            g.message
        );

        messageBody.appendChild(messageParagraph);
        messageCard.append(messageHeader, messageBody);
        body.appendChild(messageCard);

        // Status action button
        const actionContainer = document.createElement('div');
        actionContainer.className = 'text-end border-top pt-3';

        const targetStatus = isOpen ? 'RESOLVED' : 'OPEN';
        const buttonClass = isOpen
            ? 'btn-success'
            : 'btn-warning text-dark';

        const buttonText = isOpen
            ? 'Mark as Resolved'
            : 'Reopen Ticket';

        const buttonIconClass = isOpen
            ? 'bi bi-check-circle me-1'
            : 'bi bi-arrow-counterclockwise me-1';

        const statusButton = document.createElement('button');
        statusButton.type = 'button';
        statusButton.className =
            `btn btn-sm ${buttonClass} status-toggle-btn`;

        statusButton.dataset.id = String(g.id);
        statusButton.dataset.status = targetStatus;

        const buttonIcon = document.createElement('i');
        buttonIcon.className = buttonIconClass;

        statusButton.appendChild(buttonIcon);
        statusButton.appendChild(document.createTextNode(buttonText));

        actionContainer.appendChild(statusButton);
        body.appendChild(actionContainer);
    }

    document.querySelectorAll('.grievance-row').forEach(row => {
        row.addEventListener('click', function (event) {
            event.preventDefault();

            const id = this.dataset.id;

            // Only accept a positive integer ID in the URL.
            if (!/^[1-9]\d*$/.test(id || '')) {
                showError('Invalid grievance reference.');
                modal.show();
                return;
            }

            showLoading();
            modal.show();

            fetch(`/grievances/${encodeURIComponent(id)}/detail`, {
                credentials: 'same-origin',
                headers: {
                    'Accept': 'application/json'
                }
            })
                .then(response => {
                    if (!response.ok) {
                        throw new Error('Failed to load grievance details.');
                    }

                    return response.json();
                })
                .then(g => {
                    if (!g || typeof g !== 'object') {
                        throw new Error('Invalid grievance response.');
                    }

                    renderGrievance(g);
                })
                .catch(() => {
                    showError('Failed to load grievance details.');
                });
        });
    });

    // Handle status changes using event delegation.
    body.addEventListener('click', function (event) {
        const button = event.target.closest('.status-toggle-btn');

        if (!button || !body.contains(button)) return;

        const id = button.dataset.id;
        const status = button.dataset.status;

        if (!/^[1-9]\d*$/.test(id || '') ||
            !['OPEN', 'RESOLVED'].includes(status)) {
            alert('Invalid grievance status request.');
            return;
        }

        button.disabled = true;
        button.textContent = 'Updating...';

        fetch(`/grievances/${encodeURIComponent(id)}/status`, {
            method: 'POST',
            credentials: 'same-origin',
            headers: {
                'Content-Type': 'application/json',
                'Accept': 'application/json',
                [csrfHeader]: csrfToken
            },
            body: JSON.stringify({ status })
        })
            .then(async response => {
                const data = await response.json().catch(() => ({}));

                if (!response.ok) {
                    throw new Error(data.error || 'Failed to update status.');
                }

                return data;
            })
            .then(() => {
                window.location.reload();
            })
            .catch(error => {
                alert(error.message || 'Network error occurred.');
                button.disabled = false;
                button.textContent =
                    status === 'RESOLVED'
                        ? 'Mark as Resolved'
                        : 'Reopen Ticket';
            });
    });
});
