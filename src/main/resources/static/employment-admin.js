const employmentForm = document.querySelector('#employment-admin-form');
const employmentStatus = document.querySelector('#employment-admin-status');
const employmentTable = document.querySelector('#employment-results-table');
const employmentTableBody = employmentTable.querySelector('tbody');
const employmentDetails = document.querySelector('#employment-details');
const employmentSearch = document.querySelector('#employment-search');
const employmentStatusFilter = document.querySelector('#employment-status-filter');
const employmentStatuses = ['NEW', 'REVIEWED', 'INTERVIEW_SCHEDULED', 'HIRED', 'NOT_SELECTED', 'WITHDRAWN'];

function addCell(row, value) {
  const cell = document.createElement('td');
  cell.textContent = value == null ? '' : String(value);
  row.appendChild(cell);
  return cell;
}

async function employmentRequest(url, options = {}) {
  return fetch(url, {
    ...options,
    headers: {
      ...(options.headers || {}),
      'X-Admin-Key': employmentForm.elements.adminKey.value
    }
  });
}

function appendDetail(label, value) {
  const wrapper = document.createElement('div');
  const term = document.createElement('strong');
  const description = document.createElement('p');
  term.textContent = label;
  description.textContent = value == null || value === '' ? 'Not provided' : String(value);
  wrapper.append(term, description);
  employmentDetails.appendChild(wrapper);
}

async function showEmploymentDetails(id) {
  employmentDetails.replaceChildren();
  employmentDetails.hidden = true;
  const response = await employmentRequest(`/api/admin/employment/${encodeURIComponent(id)}`);
  const data = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(data.message || 'Unable to load application details.');

  const heading = document.createElement('h3');
  heading.textContent = `Application ${data.applicationReference}`;
  employmentDetails.appendChild(heading);
  const fields = [
    ['Name', `${data.firstName} ${data.lastName}`],
    ['Email', data.email],
    ['Phone', data.phone],
    ['Location', `${data.city}, ${data.state} ${data.zipCode}`],
    ['Position', data.position],
    ['Employment preference', data.employmentPreference],
    ['Experience', data.experience],
    ['Availability', (data.availability || []).join(', ')],
    ['Earliest start date', data.earliestStartDate],
    ['At least 18', data.ageOver18],
    ['Authorized to work in the United States', data.authorizedToWork],
    ['Reliable transportation', data.reliableTransportation],
    ['Current CPR certification', data.cprCertified],
    ['Current First Aid certification', data.firstAidCertified],
    ['Current CNA certification', data.cnaCertified],
    ['Willing to complete required screening', data.willingToScreen],
    ['Caregiving experience', data.caregivingExperience],
    ['Skills and certifications', data.skillsAndCertifications],
    ['Interest statement', data.interestStatement],
    ['Additional comments', data.additionalComments],
    ['Acknowledged', data.acknowledged ? 'Yes' : 'No'],
    ['Submitted', data.submittedAt],
    ['Updated', data.updatedAt]
  ];
  fields.forEach(([label, value]) => appendDetail(label, value));

  const statusLabel = document.createElement('label');
  statusLabel.textContent = 'Application status';
  const statusSelect = document.createElement('select');
  employmentStatuses.forEach(status => {
    const option = document.createElement('option');
    option.value = status;
    option.textContent = status.replaceAll('_', ' ');
    option.selected = status === data.status;
    statusSelect.appendChild(option);
  });
  statusLabel.appendChild(statusSelect);
  const updateButton = document.createElement('button');
  updateButton.type = 'button';
  updateButton.textContent = 'Update status';
  updateButton.addEventListener('click', async () => {
    updateButton.disabled = true;
    try {
      const update = await employmentRequest(`/api/admin/employment/${encodeURIComponent(id)}/status`, {
        method: 'PATCH',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ status: statusSelect.value })
      });
      const result = await update.json().catch(() => ({}));
      if (!update.ok) throw new Error(result.message || 'Unable to update status.');
      employmentStatus.textContent = `Updated ${result.applicationReference}.`;
      await loadEmploymentApplications();
      await showEmploymentDetails(id);
    } catch (error) {
      employmentStatus.textContent = error.message || 'Unable to update status.';
      employmentStatus.className = 'status error';
    } finally {
      updateButton.disabled = false;
    }
  });
  employmentDetails.append(statusLabel, updateButton);

  if (data.resumeOriginalFilename) {
    const downloadButton = document.createElement('button');
    downloadButton.type = 'button';
    downloadButton.textContent = `Download resume (${data.resumeOriginalFilename}, ${data.resumeSize} bytes)`;
    downloadButton.addEventListener('click', async () => {
      try {
        const resumeResponse = await employmentRequest(`/api/admin/employment/${encodeURIComponent(id)}/resume`);
        if (!resumeResponse.ok) {
          const error = await resumeResponse.json().catch(() => ({}));
          throw new Error(error.message || 'Unable to download resume.');
        }
        const objectUrl = URL.createObjectURL(await resumeResponse.blob());
        const link = document.createElement('a');
        link.href = objectUrl;
        link.download = data.resumeOriginalFilename.replace(/[\u0000-\u001f\u007f-\u009f\\/]/g, '_');
        link.click();
        URL.revokeObjectURL(objectUrl);
      } catch (error) {
        employmentStatus.textContent = error.message || 'Unable to download resume.';
        employmentStatus.className = 'status error';
      }
    });
    employmentDetails.appendChild(downloadButton);
  }
  employmentDetails.hidden = false;
}

async function loadEmploymentApplications() {
  employmentStatus.textContent = 'Loading applications…';
  employmentStatus.className = 'status';
  employmentTableBody.replaceChildren();
  employmentDetails.hidden = true;
  try {
    const response = await employmentRequest('/api/admin/employment/search', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        query: employmentSearch.value.trim(),
        status: employmentStatusFilter.value || null
      })
    });
    const rows = await response.json().catch(() => ({}));
    if (!response.ok) throw new Error(rows.message || 'Unable to load applications.');
    rows.forEach(application => {
      const row = document.createElement('tr');
      addCell(row, application.submittedAt);
      addCell(row, application.applicationReference);
      addCell(row, `${application.firstName} ${application.lastName}`);
      addCell(row, application.position);
      addCell(row, application.status.replaceAll('_', ' '));
      addCell(row, application.hasResume ? 'Available' : 'None');
      const actionCell = document.createElement('td');
      const detailsButton = document.createElement('button');
      detailsButton.type = 'button';
      detailsButton.textContent = 'View details';
      detailsButton.addEventListener('click', async () => {
        try {
          await showEmploymentDetails(application.id);
        } catch (error) {
          employmentStatus.textContent = error.message || 'Unable to load application details.';
          employmentStatus.className = 'status error';
        }
      });
      actionCell.appendChild(detailsButton);
      row.appendChild(actionCell);
      employmentTableBody.appendChild(row);
    });
    employmentTable.hidden = false;
    employmentStatus.textContent = `Loaded ${rows.length} application(s).`;
    employmentStatus.className = 'status success';
  } catch (error) {
    employmentStatus.textContent = error.message || 'Unable to load applications.';
    employmentStatus.className = 'status error';
    employmentTable.hidden = true;
  }
}

employmentForm.addEventListener('submit', event => {
  event.preventDefault();
  loadEmploymentApplications();
});
