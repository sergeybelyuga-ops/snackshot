# WBS 9 manual test scenarios

**Snackshot: free AI trial, paywall, admin console (WBS 9.1–9.3)**

**Date:** 2 December 2026

These scenarios check the main features of WBS 9 by hand:

- **9.1:** the free-picture counter, the heads-up at 10 left, S-19 paywall, S-20 waitlist, and the Settings AI row.
- **9.2 and 9.3:** the broker admin console.

Dev and prod are tested separately, because they behave differently:

| | Dev (`snackshot-dev-app`) | Prod (`snackshot-prod`) |
| --- | --- | --- |
| App | `app.snackshot.dev`, debug build over USB | `app.snackshot`, only from Google Play (WBS 11.4, not yet) |
| LogMeal | One shared **test APIUser**. Pause, delete and so on are logged and skipped in LogMeal. | One APIUser per client, real company credits |
| Pilot cap | Every dev client is a **test client**, so the cap never applies | 5 real places |
| Console | https://snackshot-dev-app.web.app | https://snackshot-prod.web.app |
| Firestore | [dev data](https://console.firebase.google.com/project/snackshot-dev-app/firestore/databases/-default-/data/~2Fclients) | [prod data](https://console.firebase.google.com/project/snackshot-prod/firestore/databases/-default-/data/~2Fclients) |

> **Costs.** On dev, every photo is a real recognition with the test APIUser: one credit of the shared 200 per month, at most 20 per day. Part A needs about 4 photos.

> **The app caches its AI status for about an hour** (doc 11 §8). A change made only in the console or Firestore reaches the phone:
> - at the next picture report, which happens after each successful photo;
> - after an hour; or
> - when the app's storage is cleared and AI is used again. The device keeps its picture count, so the same client comes back.
>
> Steps that depend on this say so.

> **Dev: clearing storage needs a new App Check debug token.** The dev build uses App Check's debug provider. Its token lives in the app's storage, so clearing storage creates a new one, which Firebase rejects until it is registered. Until then, every AI action shows "Couldn't check AI access".
>
> After each clear storage:
> 1. Open the app once, so it creates the new token.
> 2. Register it. Either ask Claude, or run `adb logcat -d | findstr "Debug token was rejected"`, copy the ID, and add it in the Firebase console: **App Check** → **Apps** → the Android app → ⋮ → **Manage debug tokens**.
> 3. Force-stop the app and open it again.

Mark each row ✅ or ❌, and note what you saw for any ❌.

---

## Part A. Dev

### A0. Before you start

| # | Step | Expected | Result |
| --- | --- | --- | --- |
| A0.1 | Install the latest dev build (`main` with #39) on the phone. Claude can do this over USB. | The app opens on Home. | |
| A0.2 | Open the dev console and sign in with your Google account. | Clients, Waitlist and Metrics are in the header. The badge reads `snackshot-dev-app`. | |
| A0.3 | In the app, tap **Take a photo** once if AI was never used on this install, then close the camera. | The camera shows "N of 90 free pictures left". | |
| A0.4 | In the console, open **Clients**, find the phone's client (newest, tagged `test`), and open it. Write down its **client ID** and **pictures used**. | Detail shows Trial, a stored token (never its value), and history. | |

### A1. Free-picture counter (9.1)

| # | Step | Expected | Result |
| --- | --- | --- | --- |
| A1.1 | Look at Home. | A grey chip under the title: "N of 90 free pictures left", the same N as the console. | |
| A1.2 | Open **Settings**. | The first row, **AI recognition**, reads "N of 90 free pictures left · no registration needed", with no chevron. Tapping it does nothing. | |
| A1.3 | Take a photo of food and save it. | After the save, Home shows N − 1. The console (Refresh) shows pictures used + 1. | |

### A2. Heads-up at 10 left (9.1)

| # | Step | Expected | Result |
| --- | --- | --- | --- |
| A2.1 | In Firestore, open `clients/<client ID>` and set **`pictureAllowance`** to *picturesUsed* + 11 (for example used 5 → 16). | — | |
| A2.2 | In the app, take a photo and save it. Close the Health Connect sheet if it appears. | Home's chip turns **amber** and reads "Only 10 of 16 free pictures left". A snackbar appears once: "Only 10 free AI pictures left. Quick add is always free." | |
| A2.3 | Open **Take a photo**. | The camera counter is amber: "Only 10 of 16 free pictures left". Close the camera. | |
| A2.4 | Take one more photo and save it. | The chip reads 9. **No** snackbar this time, because it's shown only once. | |

### A3. Trial ends, S-19 paywall (9.1)

| # | Step | Expected | Result |
| --- | --- | --- | --- |
| A3.1 | In Firestore, set **`pictureAllowance`** to *picturesUsed* + 1. | — | |
| A3.2 | Take a photo and save it. | The save works, because a started recognition always completes. Home's chip disappears. The console shows **Trial ended · trial_allowance_used**, and history has "trial ended". | |
| A3.3 | On Home, tap **Take a photo**. | **S-19** opens: "You've used your N free AI pictures", "N of N free pictures used", three always-free items, **Quick add** and **Close**. The camera does **not** open. | |
| A3.4 | Tap **Quick add**. | S-09 Quick add opens. Go back. | |
| A3.5 | Tap **Gallery** (swipe the entry button). | S-19 again, and the photo picker doesn't open. Tap **Close**. | |
| A3.6 | Open **Settings**. | The AI row reads "Free pictures used — subscriptions coming soon", with a chevron. Tapping it shows "Checking AI access…" briefly, then S-19. | |
| A3.7 | With S-19 open, turn on TalkBack (optional). | The title is announced. | |

### A4. Grant pictures from the console (9.2, 9.3)

| # | Step | Expected | Result |
| --- | --- | --- | --- |
| A4.1 | In the console, open the client and click **Grant pictures / reset trial**. Set Extra = 5 and leave reset off. Confirm **without** a reason. | Apply stays disabled until the reason has 3 or more characters. | |
| A4.2 | Enter the reason "manual test" and click **Apply**. | Status goes back to **Trial**, the allowance is +5, and history shows "pictures granted" and "status trial" with your `admin:…` actor and the reason. | |
| A4.3 | In the app, tap **Take a photo**. | Because of the status cache, S-19 can still appear for up to an hour. To skip the wait, clear storage (Android Settings → Apps → Snackshot dev → Storage → Clear storage; meals on this test phone are deleted), then pass Welcome, register the new App Check debug token (see the note at the top), force-stop the app, and tap **Take a photo**. The camera opens with "5 of N free pictures left": the same client and the same count. | |

### A5. Waitlist, S-20 and approval (9.1, 9.2, 9.3)

Dev never fills the pilot, so the waitlist is set by hand. When a place is free, the broker promotes a waitlisted client automatically at its next AI action ("AI will turn on automatically when a place frees up"). On dev a place is always free, so the pilot cap is set to 0 for this part.

| # | Step | Expected | Result |
| --- | --- | --- | --- |
| A5.1 | In Firestore:<br>1. In `settings/broker`, add or set **`maxClients`** = `0` (number).<br>2. In `clients/<client ID>`, set **`status`** = `waitlisted`, **`statusReason`** = `pilot_full`, and add **`waitlistedAt`** = now (timestamp).<br>3. Make sure the client has pictures left (`pictureAllowance` > `picturesUsed`). | — | |
| A5.2 | In the app, clear storage as in A4.3 (with the debug token step), or ask Claude to reset only the app's settings file. Pass Welcome and tap **Take a photo**. | **S-20** opens: "AI recognition is in a closed pilot", "On the waitlist", **Quick add** and **Close**. | |
| A5.3 | Open **Settings**. | The AI row reads "On the waitlist"; tapping it opens S-20. | |
| A5.4 | In the console, open **Waitlist**. | The client is #1 with the time it started waiting. The pilot pill shows the places used. | |
| A5.5 | Click **Approve**, enter a reason, then **Approve**. | The client leaves the list. Its detail shows **Trial**, and history has "status trial" with your reason. | |
| A5.6 | In the app, after resetting the status cache again (or waiting an hour), tap **Take a photo**. | The camera opens. AI is on again. | |
| A5.7 | In Firestore, set `settings/broker` **`maxClients`** back to `5`. | — | |

### A6. Other console actions on dev (9.2, 9.3)

On dev, LogMeal isn't changed by these actions (test APIUser), so check the console and its history.

| # | Step | Expected | Result |
| --- | --- | --- | --- |
| A6.1 | **Pause** with a reason. | Status **Paused**; **Resume** is offered. | |
| A6.2 | **Resume** with a reason. | Back to **Trial**. | |
| A6.3 | **Suspend**, then **Resume**. | Suspended, then Trial; each step is in history. | |
| A6.4 | **Unmark as test**, then **Mark as test**. | The `test` tag goes and comes back; history shows both. | |
| A6.5 | On **Clients**, use the **Status** filter and the search box (part of the client ID). | Only matching rows show. | |
| A6.6 | Open **Metrics**. | The tiles read "—". "No reports in this period…" appears, because the app starts sending reports with WBS 10. **Per week** and **Show test devices** work without errors. | |
| A6.7 | **Delete client** with a reason. Then, in the app, clear storage (with the debug token step) and tap **Take a photo**. | The console says "Client deleted". The app gets a **new** client ID in the console, with the **same pictures used** as before: the device kept its count. | |

### A7. Clean up dev

| # | Step | Expected | Result |
| --- | --- | --- | --- |
| A7.1 | On the phone's client, **Grant pictures / reset trial**: tick **Reset**, and enter Extra = 90 − the current allowance. | Pictures 0 of 90, status Trial. | |

---

## Part B. Prod

Prod uses real LogMeal company credits and real pilot places. The prod app isn't installable until it's on Google Play (WBS 11.4), so this part covers the console and its access control.

### B1. Sign-in and access

| # | Step | Expected | Result |
| --- | --- | --- | --- |
| B1.1 | Open https://snackshot-prod.web.app and sign in with your Google account. | The header shows a red **Production** badge and Clients, Waitlist and Metrics. | |
| B1.2 | Sign out. In a private window, sign in with **another** Google account (if you have one). | "This account isn't an admin", and none of the pages are shown. | |
| B1.3 | In that window, remove `#/…` from the address and open `#/clients` by hand. | Still "isn't an admin". The broker refuses every call (`admin_only`). | |
| B1.4 | Optional: in a terminal, run `curl -X POST https://snackshot-prod.web.app/api/v1/admin/adminListClients`. | `{"error":"unauthenticated","message":"An App Check token is required"}` | |

### B2. Pages with an empty pilot

| # | Step | Expected | Result |
| --- | --- | --- | --- |
| B2.1 | Open **Clients**. | "No clients yet." (or only real ones) and **Pilot places: 0 of 5**. | |
| B2.2 | Open **Waitlist**. | "Nobody is waiting." and **Pilot places: 0 of 5**, with no error. | |
| B2.3 | Open **Metrics**, then switch **Per week** and **Show test devices**. | Empty state, no error. | |
| B2.4 | Reload the page on `#/waitlist`. | The same page opens again; you stay signed in. | |

### B3. Later, once the prod app is on Google Play (WBS 11.4)

Repeat A1–A3 and A5 on a prod install, with these differences:

- **Your own phone:** in the console, **Mark as test** first, so it doesn't take a pilot place. The device counts for real, and a photo costs real credits.
- **Waitlist (A5):** it happens on its own with the 6th non-test client, so no Firestore edit is needed.
- **Pause, Suspend, Delete:** these really disable or delete the client's APIUser in LogMeal. Use them only on your own test client.

---

## Known limits found while writing this

- **Approval reaches the phone late.** After a waitlist approval or a console change, the app can show the old state for up to an hour (the status cache). For pilot users, that means AI turns on within the hour, not immediately. Possible follow-up: a shorter cache for Waitlisted and Trial ended, or a "Check again" action on S-20.
- **Clearing storage on dev breaks AI until the new App Check debug token is registered.** This affects only debug builds; prod uses Play Integrity.
- **Fixed in #44:** a waitlisted client whose pictures were used up came off the waitlist as Trial with 0 left, and the camera opened. It now becomes Trial ended.
- **Dev cannot fill the pilot.** On dev, the waitlist can only be set by hand, because every dev client is a test client.
