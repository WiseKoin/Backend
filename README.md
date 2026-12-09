# WiseKoin Backend

Spring Boot REST API for the WiseKoin financial management application.

[![Tests](https://github.com/WiseKoin/Backend/actions/workflows/tests.yml/badge.svg)](https://github.com/WiseKoin/Backend/actions/workflows/tests.yml)
[![Lint and format](https://github.com/WiseKoin/Backend/actions/workflows/lint-and-format.yml/badge.svg)](https://github.com/WiseKoin/Backend/actions/workflows/lint-and-format.yml)
[![Docker image](https://github.com/WiseKoin/Backend/actions/workflows/docker-build-and-push.yml/badge.svg)](https://github.com/WiseKoin/Backend/actions/workflows/docker-build-and-push.yml)
[![Release](https://img.shields.io/github/v/release/WiseKoin/Backend?color=16684F)](https://github.com/WiseKoin/Backend/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-16684F.svg)](LICENSE)
![Java 21](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot 4.1](https://img.shields.io/badge/Spring%20Boot-4.1-6DB33F?logo=springboot&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-Neon-4169E1?logo=postgresql&logoColor=white)

## Project Title

**WiseKoin** — Financial Tracking and Planning Mobile Application

## Demo Video

[Demo Video](#) <!-- Replace with actual link -->

## Tech Stack

- **Framework:** Spring Boot 4.1.1 (Java 21)
- **Database:** PostgreSQL (Neon cloud-hosted)
- **Authentication:** JWT (jjwt 0.13.0) + Spring Security + BCrypt
- **ORM:** Spring Data JPA + Hibernate
- **AI Service:** Google Gemini 3.1 Flash Lite (via AI Studio)
- **API Docs:** SpringDoc OpenAPI 3.1.0 (Swagger UI)
- **Observability:** Sentry error monitoring and request tracing
- **Build Tool:** Maven

## REST API Endpoints

### Authentication
- `POST /api/auth/register` — Register and receive an access/refresh token pair
- `POST /api/auth/login` — Login and receive an access/refresh token pair
- `POST /api/auth/refresh` — Rotate a refresh token and receive a new token pair
- `POST /api/auth/logout` — Revoke a refresh token

### Users
- `GET /api/users/me` — Get current user profile
- `PUT /api/users/me` — Update current user profile
- `PUT /api/users/me/password` — Change password and revoke all refresh sessions
- `POST /api/users/me/otp/request` — Email a purpose-bound OTP (resend cooldown and hourly cap apply)
- `POST /api/users/me/otp/verify` — Verify the OTP and issue a short-lived, one-time verification token
- `PUT /api/users/me/base-currency` — Update the ISO 4217 base currency
- `DELETE /api/users/me` — Permanently delete the user and all owned data

### Wallets
- `GET /api/wallets` — List all wallets for current user
- `POST /api/wallets` — Create a new wallet
- `PUT/PATCH /api/wallets/{id}` — Update a wallet
- `DELETE /api/wallets/{id}` — Delete an unused wallet

### Categories
- `GET /api/categories` — List categories for current user
- `POST /api/categories` — Create a custom category
- `PUT/PATCH /api/categories/{id}` — Update a category
- `DELETE /api/categories/{id}` — Delete a category

### Transactions
- `GET /api/transactions` — List transactions (paginated, filterable)
- `POST /api/transactions` — Create a new transaction; accepts an optional `Idempotency-Key`
- `PUT/PATCH /api/transactions/{id}` — Update a transaction and recalculate linked balances
- `DELETE /api/transactions/{id}` — Delete a transaction and reverse its linked balances
- `GET /api/transactions/monthly?year={year}` — Get monthly income/expense stats

Wallet-to-wallet transfers use one `TRANSFER` transaction with the source in `walletId`
and the receiving wallet in `destinationWalletId`:

```json
{
  "walletId": 1,
  "destinationWalletId": 2,
  "amount": 250000,
  "type": "TRANSFER",
  "note": "Move cash to bank"
}
```

### Recurring Transactions

- `GET /api/recurring-transactions` — List monthly expense templates
- `GET /api/recurring-transactions/{id}` — Get one template
- `POST /api/recurring-transactions` — Schedule a monthly expense
- `PUT/PATCH /api/recurring-transactions/{id}` — Update, pause, or resume a template
- `DELETE /api/recurring-transactions/{id}` — Delete a template

The daily scheduler creates normal `EXPENSE` transactions for every due date,
so wallet balance listeners apply the same validation and updates as manual
transactions. A day such as `31` is clamped to the last day of shorter months.

```json
{
  "walletId": 1,
  "categoryId": 2,
  "amount": 149000,
  "note": "Netflix",
  "dayOfMonth": 12,
  "startDate": "2026-10-12",
  "active": true
}
```

### Debts
- `GET /api/debts` — List debts for current user
- `POST /api/debts` — Create a new debt (lend or borrow)
- `PUT/PATCH /api/debts/{id}` — Update a debt
- `DELETE /api/debts/{id}` — Delete a debt without repayment transactions
- `POST /api/debts/{id}/repay` — Repay part or all of a debt

### Goals
- `GET /api/goals` — List savings goals
- `POST /api/goals` — Create a new savings goal
- `PUT/PATCH /api/goals/{id}` — Update a savings goal
- `DELETE /api/goals/{id}` — Delete a goal without funding transactions
- `POST /api/goals/{id}/fund` — Add funds to a goal

### Receipts
- `POST /api/receipts/extract` — Upload a receipt image with optional `locale` and `time_zone` multipart fields; returns typed facts, ranked owned-category candidates, validation-derived confidence, provider/prompt metadata, and a traceable `extraction_id`. An unresolved category has a `null` ID and the display name `Unknown`.

### Voice
- `POST /api/voice/extract` — Upload an audio recording with optional `locale` and `time_zone` multipart fields; returns one transcript and a `transactions` array supporting multiple entries, stable owned wallet IDs, ranked categories, validation-derived confidence, and per-item `extraction_id` values. Compatibility fields at the response root mirror the first transaction.

When a transaction is created from an AI suggestion, send its `aiExtractionId` in the normal transaction request. Set `rememberAiCategory=true` only after an explicit user opt-in; this stores the confirmation feedback and updates that user's normalized merchant/category rule. Raw images, audio, transcripts, and provider payloads are not stored by the adaptive layer.

### AI suggestions

- `GET /api/ai/suggestions?status=PENDING&page=0&size=20` — List only the authenticated user's pending, confirmed, or rejected suggestions.
- `GET /api/ai/suggestions/{id}` — Read one owned suggestion and its lifecycle state.
- `PATCH /api/ai/suggestions/{id}/clarification` — Persist corrected typed fields without changing balances. Omitted fields remain unchanged; nullable category/date/wallet/merchant fields may be explicitly cleared. Set `acknowledgePossibleDuplicate=true` only after explicit review.
- `POST /api/ai/suggestions/{id}/confirmation` — Confirm the current suggestion and create a transaction through the normal transactional service. Request fields are optional overrides; a wallet and a resolved type/amount/category (or two wallets for a transfer) must be available after merging.
- `POST /api/ai/suggestions/{id}/rejection` — Reject a pending suggestion with `DUPLICATE`, `INCORRECT`, `NOT_RELEVANT`, `PRIVACY`, or `OTHER`.
- `POST /api/ai/suggestions/notifications` — Create or replay a pending, de-identified suggestion from an allowlisted Android parser. The request contains typed facts and a SHA-256 source reference, never notification text, account numbers, or balances.
- `POST /api/ai/suggestions/notifications/metrics` — Add bounded per-day parser counters for the authenticated user.
- `GET /api/ai/suggestions/notifications/metrics?from=2026-10-01&to=2026-10-14` — Read parser coverage, false-positive, duplicate, confirmation, and missed/parse-failure counters.

All suggestion lookups and referenced wallet/category IDs are user-scoped. Concurrent terminal actions are serialized by a database write lock. Clarification and rejection actions are append-only audit records and deliberately exclude media, transcripts, free-form notes, and provider payloads. Existing clients may continue confirming through `POST /api/transactions` with `aiExtractionId`; the dedicated confirmation endpoint is additive.

The notification pilot accepts only the versioned `VCB`, `MB`, `TECHCOMBANK`, and `MOMO` parser contracts. The Android client performs allowlist selection, parsing, and redaction before upload. `parse_failure_count` is the pilot's missed-event proxy; `rejected_false_positive_count` is derived from owned terminal suggestion actions. These metrics contain no notification content.

### Transaction idempotency

Android sends an `Idempotency-Key` for every transaction creation request. The server stores only its SHA-256 hash together with a canonical request hash under a per-user uniqueness constraint. Replaying the same key and semantically identical request returns the original transaction with `Idempotency-Replayed: true` and does not publish balance-changing events again. Reusing a key with different transaction data returns `409 IDEMPOTENCY_KEY_REUSED`.

The Vietnamese evaluation corpus and its privacy/metric rules live in [`evaluation/vietnamese-ai-corpus`](evaluation/vietnamese-ai-corpus). It contains deterministic receipt images, synthetic M4A speech with transcript sidecars, synthetic safety cases, and provenance-tagged, de-identified templates derived from public MB, Vietcombank, and Techcombank formats. Synthetic speech and public format evidence cannot by themselves satisfy representative release thresholds.

See [AI_FEATURE_AUDIT.md](AI_FEATURE_AUDIT.md) for the AI reliability audit, layered suggestion-engine design, and the notification/bank-integration roadmap.

## API Base URL

Production: `https://wisekoin-api.example.com` (replace with actual URL)  
Local: `http://localhost:8080`

Swagger UI is available at `http://localhost:8080/swagger-ui.html` when running locally.

## Environment Variables

Create a `.env` file in the project root with the following variables:

```
DB_URL=jdbc:postgresql://host:port/dbname?sslmode=require
DB_USERNAME=your_db_user
DB_PASSWORD=your_db_password
SENTRY_DSN=your_wisekoin_backend_project_dsn
SENTRY_ENVIRONMENT=production
SENTRY_RELEASE=wisekoin-backend@your-deploy-version
SENTRY_TRACES_SAMPLE_RATE=0.1
JWT_SECRET=your_jwt_secret_min_256_bits
JWT_EXPIRATION=900000
JWT_REFRESH_EXPIRATION=2592000000
VISION_LANGUAGE_API_KEY=your_gemini_api_key
GEMINI_MODEL=gemini-3.1-flash-lite
GEMINI_URL=https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite:generateContent
GEMINI_FALLBACK_URL=
GEMINI_FALLBACK_MODEL=
AI_PROVIDER_CONNECT_TIMEOUT=5s
AI_PROVIDER_RESPONSE_TIMEOUT=30s
AI_PROVIDER_RETRY_MAX_ATTEMPTS=3
AI_PROVIDER_RETRY_INITIAL_BACKOFF=200ms
AI_PROVIDER_RETRY_MAX_BACKOFF=2s
AI_PROVIDER_CIRCUIT_FAILURE_THRESHOLD=5
AI_PROVIDER_CIRCUIT_OPEN_DURATION=30s
AI_IMAGE_MAX_BYTES=5242880
AI_IMAGE_MAX_WIDTH=8192
AI_IMAGE_MAX_HEIGHT=8192
AI_IMAGE_MAX_PIXELS=20000000
AI_AUDIO_MAX_BYTES=5242880
AI_AUDIO_MAX_DURATION=60s
AI_INGESTION_PROCESSING_TIMEOUT=5m
AI_INGESTION_METADATA_RETENTION=30d
AI_INGESTION_CLEANUP_CRON=0 30 3 * * *
AI_DEFAULT_LOCALE=vi-VN
AI_RECEIPT_PROMPT_RESOURCE=classpath:ai/prompts/receipt-v2.txt
AI_RECEIPT_PROMPT_VERSION=receipt-v2
AI_VOICE_PROMPT_RESOURCE=classpath:ai/prompts/voice-v2.txt
AI_VOICE_PROMPT_VERSION=voice-v2
AI_CONFIDENCE_PROFILE=baseline-v1
AI_CONFIDENCE_CALIBRATED=false
AI_CONFIDENCE_HIGH_THRESHOLD=0.80
AI_CONFIDENCE_MEDIUM_THRESHOLD=0.55
APP_TIME_ZONE=Asia/Ho_Chi_Minh
FORWARD_HEADERS_STRATEGY=native
RECURRING_TRANSACTIONS_CRON=0 5 0 * * *
RATE_LIMIT_ENABLED=true
RATE_LIMIT_WINDOW_SECONDS=60
RATE_LIMIT_AI_REQUESTS=10
RATE_LIMIT_AUTH_REQUESTS=20
RATE_LIMIT_API_REQUESTS=120
MAIL_HOST=smtp.example.com
MAIL_PORT=587
MAIL_USERNAME=no-reply@example.com
MAIL_PASSWORD=your_smtp_password
MAIL_SMTP_AUTH=true
MAIL_STARTTLS_ENABLE=true
MAIL_STARTTLS_REQUIRED=true
OTP_FROM_EMAIL=no-reply@example.com
OTP_EXPIRATION_SECONDS=600
OTP_VERIFICATION_EXPIRATION_SECONDS=600
OTP_RESEND_COOLDOWN_SECONDS=60
OTP_MAX_SENDS_PER_HOUR=3
OTP_MAX_ATTEMPTS=5
```

Password changes and account deletion require a purpose-bound OTP. Request a code with
`CHANGE_PASSWORD` or `DELETE_ACCOUNT`, verify the six-digit code, then pass the returned
one-time `verificationToken` together with the current password to the sensitive endpoint.
Codes and verification tokens are hashed in the database and are never logged.

> **Note:** The `.env` file is not committed to version control. Copy `.env.example` if available.

### Sentry monitoring

The backend uses Sentry's Spring Boot 4 integration. It remains inactive when
`SENTRY_DSN` is unset. Use the DSN for the `wisekoin-backend` Sentry project and set a
unique `SENTRY_RELEASE` for each deployed image (for example, the Git commit SHA).
Development Compose captures all request traces by default; production defaults to a
10% trace sample rate. Error events remain sampled at Sentry's 100% default.

Because WiseKoin processes financial data, automatic collection of user identity,
cookies, request and response headers, HTTP bodies, query parameters, GraphQL data,
and file paths is disabled. Unexpected server errors and media-processing I/O failures
are reported explicitly; expected validation, authentication, rate-limit, and other
4xx responses are not reported as errors.

### AI media handling and retention

Receipt and voice extraction accept an optional `Idempotency-Key` header. The backend hashes that
value, fingerprints the uploaded media while streaming it, and rejects concurrent or repeated
same-day extraction of identical media with `409 AI_EXTRACTION_DUPLICATE`. Successful responses
include `request_id` and the existing traceable `extraction_id`.

The backend does not persist receipt images, audio, base64 content, transcripts, or provider
payloads. It retains only minimal ingestion metadata (hashed key, SHA-256 fingerprint, status, and
trace IDs) for 30 days by default, then removes it on the configured cleanup schedule. Account
deletion also removes this metadata through the user foreign-key cascade.

Receipt content must be JPEG, PNG, or WebP and must pass signature and dimension/pixel limits.
Voice content is limited to MP4/M4A generated by the Android recorder and must contain valid
duration metadata within the configured limit. Android cache files are deleted after processing,
on failure/reset, and when the owning ViewModel is cleared.

## Build and Run

```bash
# Build
mvn clean package

# Run
mvnw spring-boot:run
```

The server starts on port 8080 by default.

### Docker development with Neon Local

Copy `.env.development.example` to `.env.development`, provide the Neon API,
project, and parent branch values, then run:

```bash
docker compose --env-file .env.development up --build
```

Neon Local creates an ephemeral child branch and exposes its PostgreSQL proxy on
localhost port `5432`. The application connects to the proxy over the Compose
network. By default, the ephemeral branch is deleted when Neon Local stops.

### Docker production with Neon Cloud

Copy `.env.production.example` to `.env.production`, set the published Docker
Hub image and Neon cloud JDBC credentials, then run:

```bash
docker compose --env-file .env.production -f docker-compose.prod.yml up -d
```

The production configuration connects directly to Neon Cloud and does not run
the Neon Local proxy.

### AWS EC2 deployment

A low-cost production setup runs on one EC2 instance: Caddy terminates HTTPS and
proxies to the container, and the database stays on Neon Cloud. Avoid load
balancers, NAT gateways, and RDS on a small budget; Caddy and Neon cover those
roles. Use an x86 instance type (`t3.small`, or `t3.micro` with 2 GB swap),
because the published image is built for `linux/amd64`, and pick the AWS region
closest to the Neon project.

1. Launch Ubuntu 24.04 with a 20 GB gp3 volume and attach an Elastic IP.
   Allow inbound 80 and 443 from anywhere and 22 only from trusted addresses;
   do not expose 8080. Create an AWS budget alert before launching.
2. Point a DNS `A` record such as `api.example.com` at the Elastic IP.
3. Install Docker and Caddy on the host:

   ```bash
   curl -fsSL https://get.docker.com | sudo sh
   sudo usermod -aG docker ubuntu
   sudo apt install -y caddy
   ```

4. Create `~/wisekoin`, copy `docker-compose.prod.yml` and `deploy/deploy.sh`
   into it, and create `~/wisekoin/.env.production` from
   `.env.production.example`. Keep `APP_PORT=127.0.0.1:8080`,
   `JPA_DDL_AUTO=validate`, and generate `JWT_SECRET` with
   `openssl rand -base64 64`.
5. Copy `deploy/Caddyfile` to `/etc/caddy/Caddyfile`, replace the domain, and
   run `sudo systemctl reload caddy`. Caddy issues and renews the TLS
   certificate automatically.
6. Start the app with `bash ~/wisekoin/deploy.sh <image> <version>`, for example
   `bash ~/wisekoin/deploy.sh dockerhub-user/wisekoin:1.0.0 1.0.0`. The public
   HTTPS URL, ending in `/`, is the Android `WISEKOIN_API_BASE_URL`.

`deploy.sh` sets `DOCKER_IMAGE` and `SENTRY_RELEASE` in `.env.production`, pulls
and restarts the container, waits for the app to answer HTTP on
`127.0.0.1:8080`, and restores the previous image if it does not.

#### Automatic deployment on release

Publishing a GitHub Release with a `v`-prefixed tag builds the image, then the
`deploy` job in `docker-build-and-push.yml` uploads the compose file and
`deploy.sh` over SSH and deploys the image by digest. The job is skipped until
the repository variable `EC2_DEPLOY_ENABLED` is `true`. It requires these
repository secrets:

| Secret | Value |
| --- | --- |
| `EC2_HOST` | Elastic IP or DNS name of the instance |
| `EC2_USER` | SSH user, `ubuntu` on Ubuntu AMIs |
| `EC2_SSH_KEY` | Private key of a dedicated deploy key pair whose public key is in the host's `~/.ssh/authorized_keys` |
| `EC2_KNOWN_HOSTS` | Output of `ssh-keyscan -t ed25519 <EC2_HOST>`, so the runner verifies the host key |

The instance's security group must allow SSH from GitHub Actions runners for
this job. Because runner IP ranges are broad, use a dedicated deploy key and
keep password authentication disabled.

### Rate limits

Rate limits use authenticated user IDs where available and client IP addresses
for anonymous authentication requests. Defaults are 10 AI requests, 20 auth
requests, and 120 other API requests per 60-second window. Rejected calls return
HTTP `429` with structured JSON plus `Retry-After` and `X-RateLimit-*` headers.
The counters are held in-process; use a shared Redis-backed limiter if the API is
deployed with multiple application replicas.

### Android client sessions

Native Android networking is not subject to browser CORS. The API accepts
cross-origin bearer-token requests without credentialed browser cookies, so no
frontend origin allowlist is required. When testing from a physical device, use
the development machine's LAN address instead of `localhost`, for example
`http://192.168.1.10:8080`.

Login and registration return a short-lived access token and a rotating refresh
token:

```json
{
  "accessToken": "...",
  "refreshToken": "...",
  "tokenType": "Bearer",
  "expiresIn": 900
}
```

Store the refresh token in encrypted application storage backed by the Android
Keystore. Send it to `POST /api/auth/refresh` as
`{"refreshToken":"..."}` when the access token expires, and replace both local
tokens with the returned pair. Refresh tokens are stored as hashes by the API
and invalidated immediately when rotated or logged out.

The Docker publishing workflow requires repository secrets named
`DOCKER_USERNAME` and `DOCKER_PASSWORD`. Pushes to `main` publish `latest`,
`main`, and commit-SHA tags; `v*` Git tags also publish semantic-version tags.

## Database

Database schema changes are applied by Flyway from `src/main/resources/db/migration`, while Hibernate validates the resulting schema. Existing databases created before Flyway was enabled are baselined at version 7 so that pending migrations, including removal of the obsolete debt wallet column, run on startup.

## Testing

```bash
# Run all tests
mvn test

# Run specific test class
mvn test -Dtest=ReceiptServiceTest
```

## Formatting

```bash
# Check formatting (also runs during mvn verify)
mvn spotless:check

# Format Java sources
mvn spotless:apply
```

## Test Account

To create a test account, use the register endpoint:

```json
POST /api/auth/register
{
  "username": "testuser",
  "email": "test@wisekoin.com",
  "password": "Testpass123!",
  "phone": "0901234567"
}
```

## License

WiseKoin is released under the [MIT License](LICENSE). Copyright (c) 2026 WiseKoin.
