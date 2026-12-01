// Owner-only. Deploys the built admin console (admin/dist) to Firebase Hosting through the
// Hosting REST API, with the owner's gcloud credentials (`--configuration=snackshot`), so the
// Firebase CLI needs no separate login. Rewrites and headers come from broker/firebase.json.
// The access token stays in memory.
//
//   cd admin; npx vite build --mode snackshot-dev-app
//   node broker/scripts/deploy-admin.ts --project snackshot-dev-app
import { createHash } from "node:crypto";
import { readdirSync, readFileSync, statSync } from "node:fs";
import { dirname, join, relative, sep } from "node:path";
import { fileURLToPath } from "node:url";
import { gzipSync } from "node:zlib";
import { arg, gcloud } from "./gcloud.ts";

const PROJECTS = ["snackshot-dev-app", "snackshot-prod"];
const project = arg("project");
if (!PROJECTS.includes(project)) throw new Error(`--project must be one of ${PROJECTS.join(", ")}`);

const brokerDir = join(dirname(fileURLToPath(import.meta.url)), "..");
const hosting = JSON.parse(readFileSync(join(brokerDir, "firebase.json"), "utf8")).hosting;
const publicDir = join(brokerDir, hosting.public);
const token = gcloud(["auth", "print-access-token"]).trim();
const API = "https://firebasehosting.googleapis.com/v1beta1";

async function api(method: string, url: string, body?: unknown): Promise<any> {
  const res = await fetch(url.startsWith("http") ? url : `${API}/${url}`, {
    method,
    headers: { Authorization: `Bearer ${token}`, "x-goog-user-project": project, "Content-Type": "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await res.text();
  if (!res.ok) throw new Error(`${method} ${url} → HTTP ${res.status}: ${text.slice(0, 400)}`);
  return text ? JSON.parse(text) : {};
}

function files(dir: string): string[] {
  return readdirSync(dir).flatMap((name) => {
    const path = join(dir, name);
    return statSync(path).isDirectory() ? files(path) : [path];
  });
}

// firebase.json → the REST ServingConfig.
type Rewrite = { source: string; destination?: string; function?: { functionId: string; region: string } };
const config = {
  rewrites: (hosting.rewrites as Rewrite[]).map((r) =>
    r.function ? { glob: r.source, function: r.function.functionId, functionRegion: r.function.region } : { glob: r.source, path: r.destination },
  ),
  headers: (hosting.headers as { source: string; headers: { key: string; value: string }[] }[]).map((h) => ({
    glob: h.source,
    headers: Object.fromEntries(h.headers.map(({ key, value }) => [key, value])),
  })),
};

const site = `sites/${project}`;
const version = await api("POST", `${site}/versions`, { config });

const byHash = new Map<string, Buffer>();
const manifest: Record<string, string> = {};
for (const path of files(publicDir)) {
  const gz = gzipSync(readFileSync(path), { level: 9 });
  const hash = createHash("sha256").update(gz).digest("hex");
  manifest[`/${relative(publicDir, path).split(sep).join("/")}`] = hash;
  byHash.set(hash, gz);
}
if (!manifest["/index.html"]) throw new Error(`No index.html in ${publicDir}: build the console first`);

const populated = await api("POST", `${version.name}:populateFiles`, { files: manifest });
for (const hash of populated.uploadRequiredHashes ?? []) {
  const res = await fetch(`${populated.uploadUrl}/${hash}`, {
    method: "POST",
    headers: { Authorization: `Bearer ${token}`, "x-goog-user-project": project, "Content-Type": "application/octet-stream" },
    body: byHash.get(hash),
  });
  if (!res.ok) throw new Error(`Upload of ${hash.slice(0, 12)} failed: HTTP ${res.status}`);
}

await api("PATCH", `${version.name}?updateMask=status`, { status: "FINALIZED" });
await api("POST", `${site}/releases?versionName=${encodeURIComponent(version.name)}`, { message: "admin console (deploy-admin.ts)" });
console.log(`Deployed ${Object.keys(manifest).length} files to https://${project}.web.app`);
