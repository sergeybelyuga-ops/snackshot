# Broker Admin Console

The owner's console for the LogMeal Access Broker (doc 11 §8.1, F-33, WBS 9.3). It's a React and Vite single-page app on Firebase Hosting. Hosting config lives in `broker/firebase.json`, so `/api/**` goes to the broker's `api` function on the same origin.

| Page | What |
| --- | --- |
| Clients | All clients, newest first. Filter by status, search by client ID, device or LogMeal user. Shows how many pilot places are used. |
| Client detail | The record and its audit history. Actions: Pause, Resume, Suspend, Grant pictures or reset the trial, Mark or unmark as test, Cancel access, and Delete. Each action asks for a reason, which is kept in the audit log. |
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

These steps happen in the Firebase console and nothing here does them automatically:

1. **Register a web app**, so that Hosting's `/__/firebase/init.json` has the config. The console reads it at start, so no project config is in the repo.
2. **Turn on the Google sign-in provider** in Authentication.
3. **App Check for the web app:**
   - Create a reCAPTCHA Enterprise key for the Hosting domain and register it in App Check.
   - Put the key in `admin/.env.<projectId>` as `VITE_RECAPTCHA_ENTERPRISE_SITE_KEY` (the site key is public).
   - Build with `npx vite build --mode <projectId>`.
   - The broker enforces App Check in the cloud projects, so admin calls fail without this.
4. **Sign in to the console once** with your Google account. It will say the account isn't an admin.
5. **Grant the claim:** `node broker/scripts/set-admin.ts --project <projectId> --email <address>`, then sign out and in again. `--revoke` takes the claim away and signs the account out everywhere.

Deploy: `cd broker; npx firebase deploy --project dev --only hosting`. The Hosting predeploy builds the console. CI (`admin-ci`) type-checks and builds it on every change; it doesn't deploy it yet.
