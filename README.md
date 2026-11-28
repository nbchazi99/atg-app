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
