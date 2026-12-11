# ATG — Accurate Trading Group

Trading education, signals and VIP membership platform with a Flutter client and Spring Boot API.
Firebase Authentication, Firestore and Cloud Messaging remain in use. Uploaded media is stored on the API server's persistent VPS filesystem.

## VPS file storage

Set `ATG_UPLOAD_DIR` to a directory on a persistent filesystem mounted on the API server (the Render blueprint uses `/var/lib/atg/uploads`). Keep the directory writable by the API process and back it up. Files are served under `/uploads/**`; the API returns absolute URLs based on `ATG_BASE_URL`/`RENDER_EXTERNAL_URL`.

The API stores application data in Firebase Firestore and continues using Firebase credentials for Firestore and FCM. Firebase Storage is not used for new uploads. Existing Firebase Storage asset URLs stored in Firestore remain as-is and continue to be served by Firebase until migrated or removed.

## Run the API

```bash
cd backend
gradle bootRun
```

Configure `GOOGLE_APPLICATION_CREDENTIALS` for Firebase Admin, `ATG_UPLOAD_DIR` for persistent uploads, and `ATG_BASE_URL` to the public HTTPS API origin when running outside Render.
The API root (`GET /`) serves the public ATG company website. The public API health check is
available at `GET /api/health`; protected API routes still require authentication.

## In-app EcoCash checkout

Paid courses, VIP memberships, and Weltrade deposits use Dischub's non-redirect EcoCash flow. The
customer enters the number that should receive the EcoCash prompt, approves it on their phone, and
stays in the app while checkout polls the API. For deposits, the customer must then upload an
EcoCash payment screenshot; only then is a pending deposit request created for administrator review.
Gateway payment confirmation does not approve or credit a deposit. The API verifies payment directly
with Dischub before recording purchases or deposits; browser responses and callbacks do not settle payments.

Configure `DISCHUB_BASE_URL`, `DISCHUB_API_KEY`, `DISCHUB_RECIPIENT`, and
`DISCHUB_RECIPIENT_NAME` as backend environment variables. Keep the API key and Firebase
credentials in the server's environment or secret manager, never in the app or repository.
Dischub's non-redirect API does not support a test mode or `callback_url`; the app polls the
provider from the backend, which verifies the amount and currency before settling the purchase.
Production checkout tests send real payment prompts.

Admins set Deriv VIP and Weltrade VIP prices in the admin Settings screen. Course prices are set
when an admin creates a course. The API uses these server-stored prices for purchases; client
screens only display them.
