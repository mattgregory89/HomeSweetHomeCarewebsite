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
- `GET /api/admin/employment` lists applications; optional `status` filters results. `POST /api/admin/employment/search` accepts search text and an optional status in its authenticated JSON body, keeping applicant names and email addresses out of URL query strings.
- `GET /api/admin/employment/{id}` returns application details.
- `PATCH /api/admin/employment/{id}/status` accepts `{"status":"REVIEWED"}`. Allowed statuses: `NEW`, `REVIEWED`, `INTERVIEW_SCHEDULED`, `HIRED`, `NOT_SELECTED`, and `WITHDRAWN`.
- `GET /api/admin/employment/{id}/resume` downloads an attached resume as a private attachment.

All employment administration endpoints require the `X-Admin-Key` header and return no-store responses. The key must be configured server-side as `ADMIN_API_KEY`; the admin page asks for it at runtime and does not put it in a URL or browser storage. The existing single shared-key approach has no user accounts or per-person audit trail, so restrict and rotate the key and use HTTPS.

Resume uploads are optional and limited to 5 MB, PDF or DOCX. PDF parsing uses a 32 MB in-memory scratch limit and rejects encrypted, active-content, empty, and over-500-page documents. DOCX archives are checked through their central directory; entry count and expanded size are capped, XML parsing disables external entities, and all package relationship files are rejected if they reference external or active content. Macro-enabled content, embedded packages, executable-like parts, traversal names, control characters, and filenames longer than 255 characters are rejected. The application does not extract uploaded archives. Files use generated UUID names in a private directory; files are owner-readable/writable only. Downloads do not follow symbolic links and are sent only after admin authentication with `attachment`, `nosniff`, and `no-store` headers.

These checks are not antivirus scanning and cannot guarantee that a resume is malware-free. No paid scanner, background scanner, or resource-intensive scanner service is installed. Safe administrator workflow: download only from a managed, patched workstation using the authenticated admin page; save the file into a restricted quarantine folder; scan locally with the organization's current endpoint protection (for example Microsoft Defender or macOS XProtect) before opening; do not upload applicant documents to public scanning services; do not enable macros; and do not open files that the scanner flags. Record and escalate suspicious files under the organization's incident process. Application-level resume encryption and automated quarantine/scanning are not implemented.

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

Set the environment variables above for reCAPTCHA and SMTP as needed. Do not copy production secrets into a local `.env` or test configuration. The application adds an `employment_applications` table through Hibernate's additive `ddl-auto=update`; existing `collected_data` records are not rewritten. Most tests use in-memory SQLite and temporary resume directories. A dedicated compatibility test creates a disposable SQLite file with an existing `collected_data` schema and record before starting the application, then verifies contact submissions, employment persistence/status updates, integrity, and persistence after a second application context starts. SMTP is mocked and reCAPTCHA HTTP calls use a mock server; tests do not send real emails or contact Google.

Run all tests and create the packaged application:

```bash
mvn clean verify
```

The package includes the careers HTML, CSS, and JavaScript from `src/main/resources/static/`.

## Live deployment safety notes

- Set a strong `ADMIN_API_KEY` and configure reCAPTCHA keys before exposing the site publicly.
- API error responses are normalized to JSON messages so malformed/invalid requests do not surface unstable server errors to clients.

## Validate before pushing

```bash
mvn clean verify
```

Tests cover static resources, both contact email notifications, email failure, duplicate submissions, invalid requests, resume parsing/storage protections, admin access/rate limiting, and the SQLite compatibility fixture. Use Java 17 for the verified build. The Care Assistant uses local keyword matching; it does not call an AI service.

## Pre-merge security review status

The dependency set was updated without moving to a new Spring Boot major: Spring Boot `3.5.16`, PDFBox `3.0.8`, and SQLite JDBC `3.54.1.0`. Spring Boot's managed Tomcat, Jackson, and Log4j versions are overridden to `10.1.62`, `2.21.7`, and `2.25.5`, respectively, to address advisories found in the prior resolved versions.

On 2026-12-02, the OSV vulnerability API was queried for all 73 resolved runtime Maven artifacts; all queries succeeded. It reported two remaining Spring Framework advisories for Spring MVC `6.2.19`: GHSA-j9f9-w8pj-32f8 (SSE fragment rendering) and GHSA-pc63-qcmh-9cmg (`XsltView` path limitation). The application does not use either feature, but the advisories affect this resolved version. The Spring team identifies `6.2.19` as the last OSS release of that line; the fixes are in Spring Framework `7.0.9`. Spring Boot `3.5.16` is also the last OSS release of its generation. Therefore, this branch must not be described as fully dependency-secure or production-ready: before production deployment, either complete and verify a supported Spring Boot 4.x migration or obtain an approved supported patch from the Spring vendor. The project does not enable GitHub Dependabot alerts. Apache PDFBox's security page states CVE-2026-23907 and CVE-2026-33929 affect its example extraction utility rather than the core library; the project nevertheless uses fixed release `3.0.8`. No OSV advisory was returned for the updated PDFBox or SQLite JDBC versions.

Employment admin search sends names and email search text in an authenticated `POST` body, not a URL. Applicant fields are rendered with `textContent`. Admin responses use `Cache-Control: no-store`; a configured admin key shorter than 32 UTF-8 bytes prevents application startup. Failed employment-admin authentication is limited to five attempts per source address per minute, with bounded in-memory tracking. This limiter resets on restart and is per application instance; deployments with multiple instances or a proxy that hides client addresses should also enforce rate limits at the trusted edge.

SQLite schema changes use additive Hibernate `update`: the `employment_applications` table is created as needed, and the idempotency key is nullable for compatibility with any pre-existing employment rows. The migration test uses only a generated temporary database and never accesses the production database.

## Production backup, merge, and rollback

Before any approved deployment, take and verify a coordinated backup of `/app/data/collected-data.db` and `/app/data/resumes/`. Quiesce writes or use a SQLite-consistent backup/snapshot mechanism, include the database and resume directory from the same point in time, restrict backup access, and perform a restore test. Do not restore only one of these: the database stores references to resume files. Keep the existing Railway volume attached; never substitute an empty volume during a rollback.

After explicit approval, merge through a reviewed pull request only after CI, database backup, Railway environment-variable review, and manual browser checks pass. Roll back by redeploying the previously approved image while preserving the database and resume volume. Do not delete the new table, idempotency column, or uploaded files during rollback; the previous application can ignore additive schema elements, and removing them would risk data loss. Back up both data stores before any manual schema or volume operation.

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
