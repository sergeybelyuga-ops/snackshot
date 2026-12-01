import { initializeApp } from "firebase/app";
import { type AppCheck, getToken, initializeAppCheck, ReCaptchaEnterpriseProvider } from "firebase/app-check";
import { type Auth, connectAuthEmulator, getAuth } from "firebase/auth";

export type Firebase = {
  auth: Auth;
  /** Null on the emulators, where the broker doesn't ask for App Check. */
  appCheck: AppCheck | null;
  /** `demo-snackshot` locally, otherwise the Hosting project. */
  projectId: string;
  local: boolean;
};

/**
 * Firebase for the console. Deployed, the web config comes from Hosting's reserved
 * `/__/firebase/init.json`, so nothing project-specific is in the repo. Locally (Vite dev server
 * or the Hosting emulator) it is the `demo-snackshot` emulator project.
 */
export async function startFirebase(): Promise<Firebase> {
  const local = import.meta.env.DEV || ["127.0.0.1", "localhost"].includes(location.hostname);
  const config = local
    ? { apiKey: "fake-api-key", authDomain: "127.0.0.1", projectId: "demo-snackshot", appId: "demo-admin" }
    : ((await (await fetch("/__/firebase/init.json")).json()) as Record<string, string>);
  const app = initializeApp(config);
  const auth = getAuth(app);
  if (local) connectAuthEmulator(auth, "http://127.0.0.1:9099", { disableWarnings: true });

  // App Check is enforced by the broker in the cloud projects (doc 11 §8.1). The reCAPTCHA
  // Enterprise site key is public; it is set per project at build time (`.env.<mode>`).
  const siteKey = import.meta.env.VITE_RECAPTCHA_ENTERPRISE_SITE_KEY as string | undefined;
  const appCheck = !local && siteKey ? initializeAppCheck(app, { provider: new ReCaptchaEnterpriseProvider(siteKey), isTokenAutoRefreshEnabled: true }) : null;
  return { auth, appCheck, projectId: config.projectId ?? "unknown", local };
}

export async function appCheckToken(firebase: Firebase): Promise<string | null> {
  if (!firebase.appCheck) return null;
  return (await getToken(firebase.appCheck)).token;
}
