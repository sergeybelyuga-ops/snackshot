# Broker Admin Console

The owner's console for the LogMeal Access Broker (doc 11 §8.1, F-33, WBS 9.3). It's a React and Vite single-page app on Firebase Hosting. Hosting config lives in `broker/firebase.json`, so `/api/**` goes to the broker's `api` function on the same origin.

| Page | What |
| --- | --- |
| Clients | All clients, newest first. Filter by status, search by client ID, device or LogMeal user. Shows how many pilot places are used. |
| Client detail | The record and its audit history. Actions: Pause, Resume, Suspend, Change pictures (limit and used count), Mark or unmark as test, Cancel access, and Delete. Each action asks for a reason, which is kept in the audit log. |
| Waitlist | Waiting clients in order. Approve (only into a free pilot place) or Reject. |
| Metrics | Pilot totals per day or per week, with test devices shown or hidden. The app starts sending reports with WBS 10. |

Clients are anonymous, so the console shows client IDs and a hashed device prefix. It never shows tokens, names or e-mail addresses.

## Local

```powershell
cd broker; npm run dev        # emulators incl. Hosting :5000, fake LogMeal
cd broker; npm run seed       # admin@example.com with the admin claim, sample clients
cd admin; npm ci; npm run build   # then open http://127.0.0.1:5000
# or, with hot reload against the same emulators:
cd admin; npm run dev         # http://127.0.0.1:5173, /api proxied to the Functions emulator
```

On the emulators, the sign-in page also offers the seed admin's e-mail and password.

## Build tools on the dev PC

Smart App Control blocks unsigned native modules, so `package.json` swaps esbuild and Rollup for their WebAssembly builds (`esbuild-wasm`, `@rollup/wasm-node`). That's also why this uses Vite 7 rather than Vite 8, which is built on the native Rolldown.

## One-time setup per Firebase project (owner)

| Step | `snackshot-dev-app` | `snackshot-prod` |
| --- | --- | --- |
| Web app "Snackshot admin" registered (Hosting's `/__/firebase/init.json` serves its config) | done 1 Dec 2026 | done 1 Dec 2026 |
| Google sign-in provider, Hosting domains authorized | on | on |
| reCAPTCHA Enterprise key (score, `*.web.app` and `*.firebaseapp.com`) registered in App Check; site key in `.env.<projectId>` | done | done |
| Broker `api` function deployed | yes (CI on `main`) | **not yet:** run `deploy-broker` with `env: prod` |
| Admin claim for the owner | after the first sign-in | after the first sign-in |

The site keys in `.env.snackshot-dev-app` and `.env.snackshot-prod` are public, like the rest of the web config. The broker enforces App Check in the cloud projects, so admin calls without a token fail.

**Grant the claim:**
1. Sign in to the console once with your Google account. It will say the account isn't an admin.
2. Run `node broker/scripts/set-admin.ts --project <projectId> --email <address>`.
3. Click **Check again**, or sign out and in again.

`--revoke` takes the claim away and signs the account out everywhere.

## Deploy

```powershell
cd admin; npx vite build --mode snackshot-dev-app
node broker/scripts/deploy-admin.ts --project snackshot-dev-app
```

`deploy-admin.ts` publishes `admin/dist` through the Hosting REST API, with the rewrites and headers from `broker/firebase.json`. It runs on the `snackshot` gcloud configuration, so the Firebase CLI needs no login of its own.

`npx firebase deploy --only hosting` also works where the CLI is signed in. Its predeploy builds with `--mode <projectId>`.

CI (`admin-ci`) type-checks and builds the console on every change; it doesn't deploy it yet.
