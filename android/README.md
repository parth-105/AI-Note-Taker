# LecturePulse — Android App (Pure Java)

Native Android frontend for **Collective Lecture Intelligence**, built in **100% pure Java 17 + XML Views + ViewBinding** with **Material 3 Expressive (`material:1.14.0`)**. Zero Kotlin, zero Compose, zero Flutter, zero Google Sign-In.

## Quick Start

1. Open `e:\5th-year\android` in **Android Studio** (or build via Gradle wrapper below).
2. Ensure the backend is running in `e:\5th-year\backend` (`npm run dev` on port `4000`).
3. **Connecting to the Backend:**
   - **Android Emulator:** Uses `http://10.0.2.2:4000/` by default (`BuildConfig.API_BASE_URL`).
   - **Physical USB Device:** Run `adb reverse tcp:4000 tcp:4000`, then tap **Server Connection** on the Login screen (or **Settings → Change URL**) and enter `http://localhost:4000`.
   - **Physical Wi-Fi Device (debug builds only):** Enter your PC's local Wi-Fi IP, e.g. `http://192.168.1.10:4000`, and tap **Test /health** in Settings to verify MongoDB connectivity (`GET /health/ready`).
   - *Release builds enforce HTTPS-only (`cleartextTrafficPermitted="false"`).*

## Build, Test & Lint Commands

```powershell
cd e:\5th-year\android
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:lintDebug
```

## Security Architecture

- **Hardware-backed JWT Storage:** `SecureSessionStore` uses **Google Tink (`AES256_GCM` AEAD)** with `AndroidKeysetManager` and Android Keystore (`android-keystore://cli_master_key`).
- **No Token Leakage:** `AuthInterceptor` and `AuthenticatedGlideModule` compare exact `(scheme, host, port)` against the configured backend origin before attaching `Authorization: Bearer <jwt>`, so third-party Cloudinary URLs never receive the backend token.
- **Evidence-Only Policy:** All AI answers, collective notes, and learning gap profiles display `"Evidence only. Notes do not prove understanding."` / `understandingClaim: not-assessed`.

## Feature & Screen Map

| Flow | Screens | Mapped Backend APIs & Socket Events |
| :--- | :--- | :--- |
| **Auth & Settings** | `SplashActivity`, `LoginFragment`, `RegisterFragment`, `SettingsFragment`, `ServerUrlDialog` | `POST /api/auth/register`, `POST /api/auth/login`, `GET /api/auth/me`, `GET /health/ready` |
| **Student** | `StudentHomeFragment`, `StudentLectureActivity` (`Feed`, `Slides`, `Ask AI`, `Notes`, `My Gaps`), `ImageZoomActivity` | `GET /api/lectures`, `POST /api/lectures/join`, `GET /api/lectures/:id`, `POST /api/observations` (JSON + multipart `image` + UUID `idempotencyKey`), `GET /api/observations/lectures/:id`, `GET /api/lectures/:id/materials`, `GET .../file`, `POST /api/ai/query`, `GET /api/lectures/:id/notes`, `GET /api/students/me/learning-gaps`, Socket: `lecture:join`, `lecture:leave`, `participant:ping`, `observation:new`, `lecture:started`, `lecture:ended` |
| **Faculty** | `FacultyHomeFragment`, `LectureFormBottomSheet`, `ProjectorCodeActivity`, `FacultyLectureActivity` (`Overview`, `Clusters`, `Slides`, `Notes & AI`, `Students`), `StudentEvidenceBottomSheet` | `POST /api/lectures`, `PATCH /api/lectures/:id`, `DELETE /api/lectures/:id`, `POST /:id/start`, `POST /:id/end`, `POST /:id/archive`, `GET /:id/analytics`, `GET /:id/timeline`, `GET /api/clusters/:id/clusters`, `GET /api/clusters/:id/insights`, `POST/GET/DELETE .../materials`, `POST /api/lectures/:id/notes/synthesize`, `GET /:id/participants`, `GET /api/students/:studentId/learning-gaps`, Socket: `faculty:counts`, `cluster:updated`, `insight:new`, `student:joined`, `observation:new` |

## Seeded Demo Accounts

Run `cd backend; node scripts/seed-demo-data.js` to populate sample faculty and student accounts (see `backend/README.md` for configured demo credentials).
