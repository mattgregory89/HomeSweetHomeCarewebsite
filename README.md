# HomeSweetHomeCarewebsite

Responsive Home Sweet Home Care website and Spring Boot REST API with SQLite storage for care inquiries and employment applications. The design uses the supplied logo and a navy, gold, sage, and cream palette.

## Requirements

- Java 17+
- Maven 3.9+

## Run locally

```bash
mkdir -p data
mvn spring-boot:run
```

Open `http://localhost:8080` to view the landing page. Inquiries and employment applications are stored in `data/collected-data.db`; private resumes are stored in `data/resumes/`. Email delivery is attempted using configured SMTP. If delivery fails, the submission remains saved.

Edit `index.html`, `styles.css`, and `script.js` in the project root. Maven packages these files and `assets/` as Spring Boot static resources. Restart the app after editing to copy updated assets. The root `index.html` is the only homepage source; supporting pages live in `src/main/resources/static/`. Opening the HTML directly supports a visual preview, but form submissions require the running backend.

The page includes mobile navigation, Google reCAPTCHA v2, a keyword-based FAQ assistant, expandable FAQs, scroll reveals with reduced-motion support, and form success/error states. Confirm service descriptions with the business before publication.

Submission lists are available only through `GET /api/admin/collected-data` with a configured admin key. The previous public listing endpoint has been removed.

## Website pages

- `/` - landing page + contact form
- `/scheduling.html` - scheduling information
- `/services.html` - services offered
- `/faq.html` - frequently asked questions
- `/careers` and `/careers.html` - careers information and employment application
- `/admin.html` - admin views for contact submissions and employment applications

## API Endpoints

### Submit contact form

`POST /api/collected-data`

The browser loads the public site key from `GET /api/recaptcha/config` and displays the reCAPTCHA v2 checkbox. The backend verifies the resulting token with Google before saving the inquiry.

Request body:

```json
{
  "fullName": "Jane Doe",
  "email": "jane@example.com",
  "phone": "555-1234",
  "message": "I need help with home care services.",
  "recaptchaToken": "<token from the completed reCAPTCHA widget>"
}
```

Submissions require a valid reCAPTCHA response, and email validity is checked before data is stored. Response includes whether a confirmation email was sent.

### List contact submissions (admin)

`GET /api/admin/collected-data`

Required header: `X-Admin-Key`

### Employment applications

- `POST /api/employment/apply` accepts `multipart/form-data` application fields, a required `recaptchaToken`, and an optional `resume` file. A successful response contains only an application reference and a confirmation message.
- `GET /api/admin/employment` lists applications; optional `status` and `q` query parameters filter results.
- `GET /api/admin/employment/{id}` returns application details.
- `PATCH /api/admin/employment/{id}/status` accepts `{"status":"REVIEWED"}`. Allowed statuses: `NEW`, `REVIEWED`, `INTERVIEW_SCHEDULED`, `HIRED`, `NOT_SELECTED`, and `WITHDRAWN`.
- `GET /api/admin/employment/{id}/resume` downloads an attached resume as a private attachment.

All employment administration endpoints require the `X-Admin-Key` header and return no-store responses. The key must be configured server-side as `ADMIN_API_KEY`; the admin page asks for it at runtime and does not put it in a URL or browser storage. The existing single shared-key approach has no user accounts or per-person audit trail, so restrict and rotate the key and use HTTPS.

Resume uploads are optional and limited to 5 MB, PDF or DOCX. The server verifies the PDF structure using PDFBox and checks DOCX ZIP/XML structure, bounds unpacked data, rejects path traversal, and blocks common active-content constructs. Resume storage uses generated UUID filenames and is outside static resources. The applicant's original filename is metadata only. Files are downloaded only after admin authentication with attachment and `nosniff` headers.

Validation is not antivirus scanning and cannot guarantee a resume is malware-free. Uploaded files should only be opened by authorized personnel using current, protected software. Application-level resume encryption and malware scanning are not implemented.

## Configuration

Set these environment variables for production:

- `ADMIN_API_KEY` (required for admin page access; access is disabled when unset)
- `MAIL_FROM_ADDRESS`
- `MAIL_HOST`
- `MAIL_PORT`
- `MAIL_USERNAME`
- `MAIL_PASSWORD`
- `MAIL_SMTP_AUTH`
- `MAIL_SMTP_STARTTLS`
- `RECAPTCHA_SITE_KEY`
- `RECAPTCHA_SECRET_KEY`
- `MAIL_NOTIFICATION_ADDRESSES` (comma-separated business notification recipients; leave empty to disable these notifications)
- `RESUME_STORAGE_PATH` (defaults to `data/resumes`; use `/app/data/resumes` with the production volume)

If SMTP is unavailable, submissions are still saved and the API reports that confirmation email sending failed.

Employment submission sends a brief confirmation to the applicant and a limited notification (reference, name, position, and timestamp) to `MAIL_NOTIFICATION_ADDRESSES`. Resume files are not attached to emails. A delivery failure does not invalidate a successfully stored application.

## Local development and tests

Run locally with the default isolated development paths:

```bash
mkdir -p data/resumes
mvn spring-boot:run
```

Set the environment variables above for reCAPTCHA and SMTP as needed. Do not copy production secrets into a local `.env` or test configuration. The application adds an `employment_applications` table through Hibernate's additive `ddl-auto=update`; existing `collected_data` records are not rewritten. Tests use an in-memory SQLite database, temporary resume directories, mocked SMTP, and a mocked reCAPTCHA HTTP endpoint.

Run all tests and create the packaged application:

```bash
mvn clean test
mvn clean package
```

The package includes the careers HTML, CSS, and JavaScript from `src/main/resources/static/`.

## Live deployment safety notes

- Set a strong `ADMIN_API_KEY` and configure reCAPTCHA keys before exposing the site publicly.
- API error responses are normalized to JSON messages so malformed/invalid requests do not surface unstable server errors to clients.

## Validate before pushing

```bash
mvn clean verify
```

Tests use a separate in-memory SQLite database and cover static resources, verified submissions, email failure, invalid requests, and admin access. Use Java 17 for the verified build. The Care Assistant uses local keyword matching; it does not call an AI service.

## Set up reCAPTCHA

Register a **reCAPTCHA v2 “I'm not a robot” checkbox** site in the [Google reCAPTCHA console](https://www.google.com/recaptcha/admin/create). Add your production hostname and `localhost` for local development. Use keys compatible with the [SiteVerify API](https://developers.google.com/recaptcha/docs/verify), rather than an Enterprise-only integration.

Configure `RECAPTCHA_SITE_KEY` and `RECAPTCHA_SECRET_KEY` in your server environment, then restart the app. The site key is public; keep the secret key on the server and out of Git. The integration does not allow submissions when keys are missing or verification is unavailable.

For local development, set both environment variables in your IDE run configuration or terminal, then run `mvn spring-boot:run` and open `http://localhost:8080`. Live Server, GitHub Pages, and opening `index.html` directly do not run the Java API, so the contact form cannot submit through those previews. A Google script blocker or missing internet access can also prevent the checkbox from loading.

Tests simulate Google verification responses; they do not contact Google or require real keys. Live checkbox testing requires your configured keys.

## Docker

Create a local environment file from the template:

```bash
cp .env.example .env
```

Replace the example values, especially `ADMIN_API_KEY`, reCAPTCHA keys, and SMTP credentials. Then build and start the application:

```bash
docker compose up --build
```

Open `http://localhost:8080`. Docker Compose persists the SQLite database in the `hshc-data` volume.
The same `/app/data` volume also holds `/app/data/resumes/`; the runtime creates and assigns that directory to its unprivileged `app` user. Configure `RESUME_STORAGE_PATH=/app/data/resumes` when deploying on Railway or another host with this volume mounted.

Build and run without Compose:

```bash
docker build -t homesweethomecare:latest .
docker run --env-file .env -p 8080:8080 -v hshc-data:/app/data homesweethomecare:latest
```

## AWS deployment

The image can be deployed to Amazon ECS/Fargate or EC2. Define `ADMIN_API_KEY`, `RECAPTCHA_SITE_KEY`, `RECAPTCHA_SECRET_KEY`, and SMTP variables in AWS Secrets Manager or ECS task environment variables.

Push the image to Amazon ECR:

```bash
aws ecr get-login-password --region <region> | docker login --username AWS --password-stdin <account-id>.dkr.ecr.<region>.amazonaws.com
aws ecr create-repository --repository-name homesweethomecare
docker tag homesweethomecare:latest <account-id>.dkr.ecr.<region>.amazonaws.com/homesweethomecare:latest
docker push <account-id>.dkr.ecr.<region>.amazonaws.com/homesweethomecare:latest
```

Configure ECS or App Runner with container port `8080`, environment `PORT=8080`, and `DB_PATH=/app/data/collected-data.db`. Mount persistent storage or use a managed database for production; SQLite data in a container filesystem is otherwise ephemeral. Amazon EFS can persist SQLite for ECS tasks, but concurrent writers and load-balanced replicas must be avoided. An external relational database is safer for horizontal scaling.

Health check: `GET /api/recaptcha/config` on port `8080`.

## Railway production requirements

Mount the production persistent volume at `/app/data` and configure:

- `DB_PATH=/app/data/collected-data.db`
- `RESUME_STORAGE_PATH=/app/data/resumes`
- `ADMIN_API_KEY` with a strong random secret
- `MAIL_NOTIFICATION_ADDRESSES` with the approved notification recipient(s)
- Existing `MAIL_*` and `RECAPTCHA_*` settings
- Preserve the existing `JAVA_TOOL_OPTIONS=-Djava.net.preferIPv4Stack=true` SMTP connectivity setting

Do not deploy until the owner has confirmed the notification recipients and privacy/retention policy. The application does not modify DNS or platform settings.

## Applicant privacy, retention, and backups

The form collects contact details, location, employment preferences, availability, qualifications, experience, the applicant's statements, acknowledgment, and optional resume metadata/file. This information is used to consider the applicant for employment and contact them about opportunities. Administrative APIs restrict application details and resume downloads to requests with the configured admin key; public submission responses contain only a reference. The privacy notice asks applicants not to submit Social Security numbers, medical records, driver's license numbers, citizenship documents, or other sensitive identification data.

Before production use, the business should approve a written retention schedule with qualified employment-records counsel, including any rules applicable to records for applicants who are not hired. A recommended operational process is to review applications periodically, retain records only for the approved period, delete the corresponding database record and resume together when eligible, and account for copies in backups. Restrict backup access and test restoration. Back up `collected-data.db` and `resumes/` from the same `/app/data` volume as a coordinated set; restoring only one can leave resume references without their files or files without records. Backups and local databases/resumes are excluded from Git and Docker build context.

No retention interval, deletion guarantee, legal-compliance certification, application-level encryption, or malware scanning is provided by this feature. Confirm the storage provider's encryption and backup behavior separately. Maintain a documented procedure for authorized access, key rotation, retention, deletion, and incident response.
