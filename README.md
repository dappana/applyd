# Job & Resume Version Tracker (MCP Server)

A remote [Model Context Protocol](https://modelcontextprotocol.io) server that lets you log job applications from
ChatGPT or Claude and save the exact tailored resume (and cover letter) from the chat into **your own Google Drive**.

**Bring Your Own Storage:** the server never stores resumes or application data. Everything lives in your Drive:

```
My Drive/
└── Job Tracker/
    ├── Job Applications Tracker                 (Google Sheet: one row per application)
    └── <Company> - <Position> (<YYYY-MM-DD>)/
        ├── Resume_<Company>_<YYYY-MM-DD>        (Google Doc)
        └── CoverLetter_<Company>_<YYYY-MM-DD>   (Google Doc, optional)
```

PostgreSQL holds the `users` table (your encrypted Google refresh token and the IDs of the folder and sheet), plus
Spring's standard OAuth tables for connected ChatGPT/Claude clients and the tokens issued to them. No resumes or
application data are stored.

## MCP tools

| Tool | What it does |
|---|---|
| `log_application` | Creates the application folder, saves the resume/cover letter as Google Docs, appends a row to the sheet |
| `search_applications` | Lists applications filtered by company and/or status (20 most recent if unfiltered) |
| `get_application_resume` | Returns the plain text of the resume used for a past application |
| `update_application_status` | Sets the status to `SAVED`, `APPLIED`, `INTERVIEWING`, `OFFER` or `REJECTED` |

## How sign-in works

1. ChatGPT/Claude discovers the server via `/.well-known/oauth-protected-resource` and
   `/.well-known/oauth-authorization-server`, then registers itself (RFC 7591 dynamic client registration).
2. It sends you to `/oauth2/authorize` (OAuth 2.1 + PKCE); you sign in with Google and grant `drive.file` access.
3. On first sign-in the server creates the **Job Tracker** folder and **Job Applications Tracker** sheet.
4. The server issues its own JWT access token (with a `user_id` claim) plus a rotating refresh token. On each `/mcp`
   call it exchanges your stored Google refresh token for a short-lived Google access token, cached for about 50 minutes.

The `drive.file` scope means the app can only see files it created, never the rest of your Drive.

## Setup

### 1. Google Cloud project

1. In the [Google Cloud Console](https://console.cloud.google.com/), create a project and enable the
   **Google Drive API** and **Google Sheets API**.
2. Configure the **OAuth consent screen** and add the scopes `openid`, `email`, `profile` and
   `https://www.googleapis.com/auth/drive.file`. While the app is in "Testing", add yourself as a test user.
3. Create an **OAuth client ID** of type *Web application* with the authorized redirect URI
   `<APP_BASE_URL>/login/oauth2/code/google` (for example `http://localhost:8080/login/oauth2/code/google`).

### 2. PostgreSQL

```bash
createdb jobtracker
```

Flyway creates the tables on startup (`src/main/resources/db/migration`).

### 3. Environment variables

| Variable | Example |
|---|---|
| `DATABASE_URL` | `jdbc:postgresql://localhost:5432/jobtracker` (must be a JDBC URL) |
| `DATABASE_USERNAME` / `DATABASE_PASSWORD` | database credentials |
| `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET` | from step 1 |
| `TOKEN_ENCRYPTION_KEY` | `openssl rand -base64 32` (keep it safe: losing it means everyone must reconnect) |
| `APP_BASE_URL` | `http://localhost:8080` locally, your public `https://` URL in production |
| `JWT_SIGNING_KEY` | optional locally; in production `openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -outform DER \| base64` |

### 4. Run

Requires **Java 25**.

```bash
./gradlew bootRun
./gradlew test     # unit + integration tests (embedded PostgreSQL, Google APIs mocked)
```

### 5. Connect a client

The MCP endpoint is `<APP_BASE_URL>/mcp`. ChatGPT and Claude need a public HTTPS URL. For local testing, use a tunnel
such as `ngrok http 8080` and set `APP_BASE_URL` to the tunnel URL.

- **Claude:** Settings → Connectors → *Add custom connector* → paste the `/mcp` URL.
- **ChatGPT:** add it as a custom connector / app with OAuth authentication. Dynamic registration works out of the box.
  To use a fixed client instead, add it under `app.oauth.clients` in `application.yml`.
- **MCP Inspector:** `npx @modelcontextprotocol/inspector`. Loopback redirect URIs are allowed by default
  (`app.oauth.allow-loopback-redirect-uris`).

Dynamically registered clients may only use the redirect URIs listed in `app.oauth.allowed-redirect-uris`
(Claude's and ChatGPT's callbacks by default, plus loopback). Add more there if needed.

## Deploying (Cloud Run + Neon Postgres)

The app runs on Google Cloud Run, which provides the public HTTPS URL and scales to zero. The database is a free
[Neon](https://neon.tech) PostgreSQL project. Secrets live in Google Secret Manager. At personal-use volumes this
fits within the free tiers.

### 1. Neon

1. Create a project in an AWS US East region (closest to Cloud Run's `us-central1`).
2. From **Connect**, use the *direct* (non-pooled) connection details and turn them into a JDBC URL:
   `jdbc:postgresql://<host>/<database>?sslmode=require`, plus the username and password.

### 2. Google Cloud

```bash
PROJECT_ID=your-project-id
PROJECT_NUMBER=$(gcloud projects describe $PROJECT_ID --format='value(projectNumber)')
REGION=us-central1
SERVICE=job-tracker
SA=jobtracker-run@$PROJECT_ID.iam.gserviceaccount.com
APP_BASE_URL=https://$SERVICE-$PROJECT_NUMBER.$REGION.run.app   # Cloud Run's deterministic URL

gcloud services enable run.googleapis.com secretmanager.googleapis.com cloudbuild.googleapis.com \
  artifactregistry.googleapis.com drive.googleapis.com sheets.googleapis.com

# Secrets. For the two passwords, run without a pipe, paste the value, then press Ctrl-D.
gcloud secrets create db-password --data-file=-
gcloud secrets create google-client-secret --data-file=-
openssl rand -base64 32 | tr -d '\n' | gcloud secrets create token-encryption-key --data-file=-
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -outform DER | base64 | tr -d '\n' \
  | gcloud secrets create jwt-signing-key --data-file=-

# Runtime identity that may read the secrets
gcloud iam service-accounts create jobtracker-run --display-name="Job Tracker Cloud Run"
gcloud projects add-iam-policy-binding $PROJECT_ID --member=serviceAccount:$SA --role=roles/secretmanager.secretAccessor

# Build (Cloud Build, using the Dockerfile) and deploy
gcloud run deploy $SERVICE --source . --region=$REGION --service-account=$SA --allow-unauthenticated \
  --memory=1Gi --max-instances=2 --session-affinity --cpu-boost \
  --set-env-vars="APP_BASE_URL=$APP_BASE_URL,GOOGLE_CLIENT_ID=YOUR_GOOGLE_CLIENT_ID" \
  --set-env-vars="DATABASE_URL=jdbc:postgresql://<neon-host>/<database>?sslmode=require,DATABASE_USERNAME=<neon-user>" \
  --set-secrets="DATABASE_PASSWORD=db-password:latest,TOKEN_ENCRYPTION_KEY=token-encryption-key:latest,JWT_SIGNING_KEY=jwt-signing-key:latest,GOOGLE_CLIENT_SECRET=google-client-secret:latest"
```

`--allow-unauthenticated` only means Cloud Run doesn't require a Google identity token. Every `/mcp` request still
needs this server's OAuth access token.

Add `$APP_BASE_URL/login/oauth2/code/google` as an authorized redirect URI on the Google OAuth client, then
connect ChatGPT/Claude to `$APP_BASE_URL/mcp`.

## Notes

- Connected clients, tokens and the signing key are persisted, so restarts and Cloud Run scale-to-zero don't
  disconnect ChatGPT/Claude. Without `JWT_SIGNING_KEY` (local development) a temporary key is used and clients
  must reconnect after a restart.
- The Google sign-in step uses a short-lived HTTP session, so Cloud Run runs with `--session-affinity`.
- Google asks for consent on every sign-in (`prompt=consent`) so that a refresh token is always returned.

## Project layout

```
com.example.demo
├── auth     token encryption, signing keys, Google token refresh/caching, login handler, OAuth helpers
├── config   settings, security filter chains, authorization server beans
├── drive    Drive v3 client and Markdown → Google Doc conversion
├── sheets   Sheets v4 client and the tracker row model
├── mcp      the four @Tool methods
└── user     users table entity/repository and first-login provisioning
```
