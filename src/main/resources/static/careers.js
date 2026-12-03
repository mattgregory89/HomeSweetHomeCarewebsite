const menuToggle = document.querySelector('.menu-toggle');
const navigation = document.querySelector('#navigation');
const applicationForm = document.querySelector('#employment-form');
const applicationStatus = document.querySelector('#employment-status');
const recaptchaStatus = document.querySelector('#verification-status');
const retryButton = document.querySelector('#verification-retry');
const resumeInput = document.querySelector('#resume');
const resumeName = document.querySelector('#resume-name');
const removeResumeButton = document.querySelector('#remove-resume');
const submitButton = document.querySelector('#employment-submit');
const idempotencyKeyInput = applicationForm.elements.idempotencyKey;
const availabilityInputs = [...applicationForm.querySelectorAll('input[name="availability"]')];
const primaryAvailabilityInput = availabilityInputs[0];
let recaptchaWidgetId = null;
let recaptchaScriptPromise;

function newIdempotencyKey() {
  const bytes = new Uint8Array(16);
  crypto.getRandomValues(bytes);
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = [...bytes].map(value => value.toString(16).padStart(2, '0')).join('');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

function updateAvailabilityValidity() {
  primaryAvailabilityInput.setCustomValidity(
    availabilityInputs.some(input => input.checked) ? '' : 'Select at least one availability option.'
  );
}

idempotencyKeyInput.value = newIdempotencyKey();
availabilityInputs.forEach(input => input.addEventListener('change', updateAvailabilityValidity));
updateAvailabilityValidity();

function closeMenu() {
  menuToggle.setAttribute('aria-expanded', 'false');
  navigation.classList.remove('is-open');
}

menuToggle.addEventListener('click', () => {
  const isOpen = menuToggle.getAttribute('aria-expanded') !== 'true';
  menuToggle.setAttribute('aria-expanded', String(isOpen));
  navigation.classList.toggle('is-open', isOpen);
});
navigation.querySelectorAll('a').forEach(link => link.addEventListener('click', closeMenu));
document.addEventListener('keydown', event => {
  if (event.key === 'Escape' && menuToggle.getAttribute('aria-expanded') === 'true') {
    closeMenu();
    menuToggle.focus();
  }
});
document.querySelector('#year').textContent = new Date().getFullYear();

function loadRecaptchaScript() {
  if (window.grecaptcha?.render) return Promise.resolve();
  if (recaptchaScriptPromise) return recaptchaScriptPromise;
  recaptchaScriptPromise = new Promise((resolve, reject) => {
    const script = document.createElement('script');
    const timeout = setTimeout(fail, 15000);
    function fail() {
      clearTimeout(timeout);
      script.remove();
      recaptchaScriptPromise = null;
      reject(new Error('reCAPTCHA could not load. Check your connection and retry.'));
    }
    window.onEmploymentRecaptchaLoaded = () => {
      clearTimeout(timeout);
      resolve();
    };
    script.src = 'https://www.google.com/recaptcha/api.js?onload=onEmploymentRecaptchaLoaded&render=explicit';
    script.async = true;
    script.defer = true;
    script.onerror = fail;
    document.head.appendChild(script);
  });
  return recaptchaScriptPromise;
}

async function loadRecaptcha() {
  if (recaptchaWidgetId !== null) return;
  retryButton.hidden = true;
  recaptchaStatus.textContent = 'Loading verification…';
  recaptchaStatus.classList.remove('error');
  try {
    const response = await fetch('/api/recaptcha/config', { cache: 'no-store' });
    const data = await response.json().catch(() => null);
    if (!response.ok || !data?.siteKey) {
      throw new Error(data?.message || 'Verification is unavailable. Please try again later.');
    }
    await loadRecaptchaScript();
    recaptchaWidgetId = window.grecaptcha.render('employment-recaptcha', {
      sitekey: data.siteKey,
      size: window.matchMedia('(max-width: 420px)').matches ? 'compact' : 'normal',
      callback: () => { recaptchaStatus.textContent = ''; },
      'expired-callback': () => { recaptchaStatus.textContent = 'Verification expired. Please check the box again.'; },
      'error-callback': () => { recaptchaStatus.textContent = 'Verification could not connect. Please try again.'; }
    });
    recaptchaStatus.textContent = '';
  } catch (error) {
    recaptchaStatus.textContent = error.message || 'Unable to load verification. Please retry.';
    recaptchaStatus.classList.add('error');
    retryButton.hidden = false;
  }
}

retryButton.addEventListener('click', loadRecaptcha);

function updateResumeSelection() {
  const file = resumeInput.files?.[0];
  if (!file) {
    resumeName.textContent = 'No file selected.';
    removeResumeButton.hidden = true;
    return;
  }
  resumeName.textContent = `${file.name} (${(file.size / (1024 * 1024)).toFixed(2)} MB)`;
  removeResumeButton.hidden = false;
}

resumeInput.addEventListener('change', () => {
  const file = resumeInput.files?.[0];
  if (file && (!/\.(pdf|docx)$/i.test(file.name) || file.size > 5 * 1024 * 1024 || file.size === 0)) {
    resumeInput.value = '';
    updateResumeSelection();
    applicationStatus.className = 'error';
    applicationStatus.textContent = 'Choose a non-empty PDF or DOCX resume that is 5 MB or smaller.';
    return;
  }
  applicationStatus.textContent = '';
  applicationStatus.className = '';
  updateResumeSelection();
});

removeResumeButton.addEventListener('click', () => {
  resumeInput.value = '';
  updateResumeSelection();
  resumeInput.focus();
});

applicationForm.addEventListener('submit', async event => {
  event.preventDefault();
  if (submitButton.disabled) return;
  applicationStatus.textContent = '';
  applicationStatus.className = '';

  updateAvailabilityValidity();
  if (!applicationForm.reportValidity()) return;

  const token = recaptchaWidgetId !== null ? window.grecaptcha.getResponse(recaptchaWidgetId) : '';
  if (!token) {
    recaptchaStatus.textContent = 'Please complete reCAPTCHA before submitting your application.';
    recaptchaStatus.classList.add('error');
    return;
  }

  const formData = new FormData(applicationForm);
  formData.set('recaptchaToken', token);
  formData.delete('g-recaptcha-response');
  if (!resumeInput.files?.length) formData.delete('resume');
  submitButton.disabled = true;
  submitButton.textContent = 'Submitting your application…';

  try {
    const response = await fetch('/api/employment/apply', {
      method: 'POST',
      body: formData
    });
    const data = await response.json().catch(() => ({}));
    if (!response.ok) throw new Error(data.message || 'We could not submit your application. Please try again.');
    applicationForm.reset();
    idempotencyKeyInput.value = newIdempotencyKey();
    updateAvailabilityValidity();
    updateResumeSelection();
    applicationStatus.className = 'success';
    applicationStatus.textContent = `Thank you. Your application was received. Reference: ${data.applicationReference}.`;
  } catch (error) {
    applicationStatus.className = 'error';
    applicationStatus.textContent = `${error.message || 'Unable to submit your application.'} Your information is still here.`;
  } finally {
    if (recaptchaWidgetId !== null) window.grecaptcha.reset(recaptchaWidgetId);
    submitButton.disabled = false;
    submitButton.innerHTML = 'Submit application <span aria-hidden="true">↗</span>';
  }
});

loadRecaptcha();
