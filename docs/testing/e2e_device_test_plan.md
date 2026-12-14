# End-to-end device test plan (WBS 11.3)

**Snackshot MVP, before the pilot release**

**Date:** 3 December 2026

WBS 11.3 asks for a full test pass on the physical phone, the emulator set (API 28, 34, latest) and Firebase Test Lab devices ([12](../Architecture/12_dev-and-test-environment.md) §6). The pass is split into two parts:

- **Automated smoke** on the emulators: `tools/e2e/smoke.py`, against the local broker and the fake LogMeal. It never makes a LogMeal call, so it can run as often as needed.
- **Manual pass** on the phone: the dev build, with the real camera, the LogMeal test user, Health Connect and the dev broker. These are the parts an emulator can't show honestly.

WBS 9 has its own detailed scenarios in [wbs9_manual_test_scenarios.md](wbs9_manual_test_scenarios.md); this plan refers to them instead of repeating them.

## 1. Automated smoke (emulators)

```powershell
cd broker; npm run dev       # emulators + fake LogMeal
cd broker; npm run seed
cd android; ./gradlew assembleLocalDebug
python tools/e2e/smoke.py --serial emulator-5554
```

| # | Scenario | Checks |
| --- | --- | --- |
| E1 | Fresh install | Welcome, then an empty Home |
| E2 | Quick add | Save, the S-10 Health Connect sheet (Keep on device only), Home totals |
| E3 | History and Dashboard | The meal row with its TalkBack description ("fat not entered", never "0 grams"), the day total |
| E4 | Photo recognition | The trial counter on the camera; recognition through the fake LogMeal; save from review |
| E5 | Offline | Quick add saves with airplane mode on |
| E6 | Settings | Theme and Image retention open |
| E7 | Delete all data | Restart at Welcome; after the next AI action the used pictures are still counted (the device counter) |

Results on 2 and 3 December 2026:

| Emulator | E1 | E2 | E3 | E4 | E5 | E6 | E7 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| API 37 (`snackshot_api37_play`) | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| API 34 (`snackshot_api34_ci`) | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| API 28 (`snackshot_api28_play`) | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |

**Emulator notes**
- **API 28:** start it with `-gpu swiftshader_indirect`. With the default host GPU, this PC's emulator crashes (a segmentation fault in its OpenGL translation) as soon as the app draws.
- **Android 9's UI Automator** can't read a screen that never goes idle: the live camera preview, or a focused field's blinking cursor. The smoke test then taps the shutter and Save by position, and reads the picture counter in Settings instead of on the camera.
- **The first start after an install** can take over 12 s on an emulator, while Android compiles the app, so the test waits up to 45 s.

The UI tests also check, on every screen reachable from the tabs, that each action has a TalkBack label and a 48 dp touch target (WBS 11.2).

## 2. Manual pass on the phone (dev build)

Install the dev build over USB (Claude can do it). Each step lists where it is described in detail, or the expected result.

| # | Area | Steps | Expected | Result |
| --- | --- | --- | --- | --- |
| M1 | Photo recognition | Take a photo of a real meal; review; save. | A dish name and grams, kcal and macros; low confidence is marked; the counter goes down by 1. | |
| M2 | Gallery | Gallery → pick a food photo → review → save. | As M1; the gallery original is untouched. | |
| M3 | Failed recognition | Photo of something that isn't food. | "No food found", with Retake and Quick add. | |
| M4 | Quick add | Manual add with name, kcal and macros. | Saved; Home, History and Dashboard update at once. | |
| M5 | Edit and delete | History → open a meal → change grams → Save changes; then delete with Undo. | Values rescale; Undo brings it back. | |
| M6 | Dashboard and goals | Set calorie and macro goals; open D, W, M, 3M, Y. | The target band and macro progress appear; totals and daily averages are right. | |
| M7 | Offline | Airplane mode: Quick add, then Take a photo. | Quick add saves; the photo flow says it can't reach AI and offers Quick add with the photo kept. | |
| M8 | Health Connect connect | Settings → Google Health Connect → Connect → allow. | Meals appear in Health Connect; the chip says synced. | |
| M9 | Health Connect denied and revoked | Connect and deny; then allow, and revoke in the Health Connect app. | Denied keeps local mode; revoked shows "Access turned off" without losing a meal. | |
| M10 | Pull to refresh | Pull down on Home. | Health Connect syncs; the AI status updates at once (WBS 9 feedback). | |
| M11 | Reinstall | Uninstall, install, Take a photo. | The same picture count comes back (device counter). | |
| M12 | Trial end and paywall | [WBS 9 A3](wbs9_manual_test_scenarios.md). | S-19. | |
| M13 | Waitlist | [WBS 9 A5](wbs9_manual_test_scenarios.md). | S-20, then AI after approval. | |
| M14 | Settings | Theme (Dark), Image retention (30 days), language and region, product metrics off and on. | Each applies; the shorter retention asks first. | |
| M15 | Large text | Android font size and display size at maximum; go through Home, Quick add, History, Dashboard, Settings, S-10. | Nothing cut off; every button reachable (WBS 11.2). | |
| M16 | TalkBack | Turn on TalkBack; log a Quick add meal; open History. | Every control is read with a name; meal rows read the values. | |
| M17 | Product metrics | Use the app one day, open it the next day online. | The admin console Metrics page (Show test devices) has the report the day after. | |
| M18 | Delete all data | Settings → Delete all data → Delete. | Welcome; meals and goals gone; meals already in Health Connect stay; Snackshot no longer syncs (its access is removed in Health Connect, not by the app). | |

## 3. Firebase Test Lab

[12](../Architecture/12_dev-and-test-environment.md) §6 adds Firebase Test Lab devices: a Robo test of the dev build on a few physical device models. It runs in the owner's Google Cloud project and is billed beyond the free daily quota, so it runs only with the owner's go-ahead.

```powershell
gcloud firebase test android run --type robo --app android/app/build/outputs/apk/dev/debug/app-dev-debug.apk `
  --device model=<model>,version=<api> --timeout 5m --project snackshot-dev-app --configuration=snackshot
```

The dev build talks to the dev broker. A Robo run never gets past App Check (its debug token is not registered), so Robo covers start-up, Welcome, Quick add, History, Dashboard and Settings, not AI recognition.
