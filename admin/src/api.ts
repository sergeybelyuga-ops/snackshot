import { appCheckToken, type Firebase } from "./firebase.ts";

export type ClientStatus = "provisioning" | "trial" | "trial_ended" | "active" | "paused" | "suspended" | "cancelled" | "waitlisted";

export const STATUS_LABEL: Record<ClientStatus, string> = {
  provisioning: "Provisioning",
  trial: "Trial",
  trial_ended: "Trial ended",
  active: "Active",
  paused: "Paused",
  suspended: "Suspended",
  cancelled: "Cancelled",
  waitlisted: "Waitlisted",
};

export type ClientSummary = {
  id: string;
  status: ClientStatus;
  statusReason: string;
  picturesUsed: number;
  pictureAllowance: number;
  isTest: boolean;
  logmealUserId: number | null;
  language: string;
  country: string;
  device: string;
  createdAt: string;
  statusChangedAt: string;
  waitlistedAt: string | null;
  logmealPending: boolean;
};

export type AuditEntry = { action: string; actor: string; reason: string; at: string; before: Record<string, unknown> | null; after: Record<string, unknown> | null };

export type ClientDetail = ClientSummary & { tokenVersion: number; hasToken: boolean; installs: number; history: AuditEntry[] };

export type ClientList = { clients: ClientSummary[]; pilot: { used: number; max: number } };

export type Percentiles = { p50: number; p95: number };

export type MetricsRow = {
  period: string;
  reports: number;
  photoRecognitions: number;
  mealsLogged: number;
  recognitionSuccessRate: number | null;
  highConfidenceRate: number | null;
  /** North star: average LogMeal confidence of the recognized pictures, 0..1; null before any report carries it. */
  recognitionQuality: number | null;
  zeroEditRate: number | null;
  latencyMs: Percentiles | null;
  habitShare: number | null;
  timeToLogSec: Percentiles | null;
  quickAddShare: number | null;
};

export type Metrics = { from: string; to: string; includeTest: boolean; testReportsHidden: number; days: MetricsRow[]; weeks: MetricsRow[]; total: MetricsRow };

/** The broker's `{ error, message }`; [code] is stable (for example `pilot_full`, `admin_only`). */
export class ApiError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(status: number, code: string, message: string) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

/** The admin functions (doc 11 §8.1), all `POST /api/v1/admin/<name>` with the admin's ID token. */
export function adminApi(firebase: Firebase) {
  async function call<T>(name: string, body: Record<string, unknown> = {}): Promise<T> {
    const user = firebase.auth.currentUser;
    if (!user) throw new ApiError(401, "unauthenticated", "Signed out");
    const headers: Record<string, string> = { "Content-Type": "application/json", Authorization: `Bearer ${await user.getIdToken()}` };
    const appCheck = await appCheckToken(firebase);
    if (appCheck) headers["X-Firebase-AppCheck"] = appCheck;
    const res = await fetch(`/api/v1/admin/${name}`, { method: "POST", headers, body: JSON.stringify(body) });
    if (res.status === 204) return undefined as T;
    const json = (await res.json().catch(() => ({}))) as { error?: string; message?: string };
    if (!res.ok) throw new ApiError(res.status, json.error ?? "error", json.message ?? `HTTP ${res.status}`);
    return json as T;
  }

  return {
    listClients: (status?: ClientStatus) => call<ClientList>("adminListClients", status ? { status } : {}),
    getClient: (clientId: string) => call<ClientDetail>("adminGetClient", { clientId }),
    setStatus: (clientId: string, status: ClientStatus, reason: string) => call<ClientDetail>("adminSetStatus", { clientId, status, reason }),
    setTest: (clientId: string, isTest: boolean, reason: string) => call<ClientDetail>("adminSetTest", { clientId, isTest, reason }),
    setPictures: (clientId: string, pictureAllowance: number, picturesUsed: number, reason: string) =>
      call<ClientDetail>("adminSetPictures", { clientId, pictureAllowance, picturesUsed, reason }),
    approveWaitlist: (clientId: string, reason: string) => call<ClientDetail>("adminApproveWaitlist", { clientId, reason }),
    deleteClient: (clientId: string, reason: string) => call<void>("adminDeleteClient", { clientId, reason }),
    getMetrics: (from: string, to: string, includeTest: boolean) => call<Metrics>("adminGetMetrics", { from, to, includeTest }),
  };
}

export type AdminApi = ReturnType<typeof adminApi>;
