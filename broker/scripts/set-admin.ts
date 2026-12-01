// Owner-only, never in CI. Gives a Google account the `admin: true` custom claim for the broker
// admin console (docs/Architecture/11 §8.1, WBS 9.2), or takes it away.
//
// The account must have signed in to the console once (it is then refused), so that it exists
// in Firebase Auth. Runs with the owner's gcloud credentials (`--configuration=snackshot`); the
// access token stays in memory and is never printed.
//
//   node broker/scripts/set-admin.ts --project snackshot-dev-app --email <address>
//   node broker/scripts/set-admin.ts --project snackshot-prod --email <address> --revoke
//
// --revoke also signs the account out everywhere: the broker checks ID tokens for revocation.
import { arg, gcloud } from "./gcloud.ts";

const PROJECTS = ["snackshot-dev-app", "snackshot-prod"];
const project = arg("project");
const email = arg("email").trim().toLowerCase();
const revoke = process.argv.includes("--revoke");
if (!PROJECTS.includes(project)) throw new Error(`--project must be one of ${PROJECTS.join(", ")}`);
if (!/^[^@\s]+@[^@\s]+$/.test(email)) throw new Error("--email must be an e-mail address");

const token = gcloud(["auth", "print-access-token"]).trim();
const base = `https://identitytoolkit.googleapis.com/v1/projects/${project}`;

async function identityToolkit(path: string, body: unknown): Promise<any> {
  const res = await fetch(`${base}${path}`, {
    method: "POST",
    headers: { Authorization: `Bearer ${token}`, "x-goog-user-project": project, "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
  const text = await res.text();
  if (!res.ok) throw new Error(`${path} → HTTP ${res.status}: ${text.slice(0, 300)}`);
  return text ? JSON.parse(text) : {};
}

const found = await identityToolkit("/accounts:lookup", { email: [email] });
const user = found.users?.[0];
if (!user) throw new Error(`No Firebase Auth user ${email} in ${project}. Sign in to the admin console once first.`);

const claims = user.customAttributes ? JSON.parse(user.customAttributes) : {};
if (revoke) delete claims.admin;
else claims.admin = true;

const update: Record<string, unknown> = { localId: user.localId, customAttributes: JSON.stringify(claims) };
// Revoking: ID tokens issued before now stop working at the broker (verifyIdToken checkRevoked).
if (revoke) update.validSince = String(Math.floor(Date.now() / 1000));
await identityToolkit("/accounts:update", update);

console.log(revoke ? `Admin claim removed from ${email} in ${project}; signed out everywhere.` : `Admin claim set for ${email} in ${project}. Sign out of the console and in again.`);
