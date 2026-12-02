import { Timestamp } from "firebase-admin/firestore";
import type { Deps } from "../app.ts";
import { deleteClientRecord } from "../clients/pictures.ts";
import { type TargetStatus, transition } from "../clients/state-machine.ts";
import { badRequest, HttpError } from "../http/errors.ts";
import { writeAudit } from "../store/audit.ts";
import { withClientLease } from "../store/lease.ts";
import { type AuditDoc, type ClientDoc, type ClientStatus, type DeviceDoc, readSettings, refs, SLOT_STATUSES } from "../store/model.ts";

/**
 * Admin operations behind the console (doc 11 §8.1, WBS 9.2). They never return a token or its
 * ciphertext, and every change goes through the same state machine and audit log as the app.
 */

/** One row of the Clients table. Clients are anonymous: no name or e-mail exists. */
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
  /** The first 12 characters of the hashed device ID: enough to tell devices apart. */
  device: string;
  createdAt: string;
  statusChangedAt: string;
  waitlistedAt: string | null;
  /** A LogMeal change has not gone through yet (retried hourly). */
  logmealPending: boolean;
};

export type ClientDetail = ClientSummary & {
  tokenVersion: number;
  /** Whether a token is stored; the token itself is never shown. */
  hasToken: boolean;
  installs: number;
  history: AuditEntry[];
};

export type AuditEntry = { action: string; actor: string; reason: string; at: string; before: Partial<ClientDoc> | null; after: Partial<ClientDoc> | null };

/** Every admin action names a reason; it goes into the audit record. */
export type AdminAction = { actor: string; reason: string };

const iso = (t: Timestamp | null | undefined) => (t ? t.toDate().toISOString() : null);

export function summarize(id: string, c: ClientDoc): ClientSummary {
  return {
    id,
    status: c.status,
    statusReason: c.statusReason,
    picturesUsed: c.picturesUsed,
    pictureAllowance: c.pictureAllowance,
    isTest: c.isTest,
    logmealUserId: c.logmealUserId,
    language: c.language,
    country: c.country,
    device: c.deviceId.slice(0, 12),
    createdAt: iso(c.createdAt)!,
    statusChangedAt: iso(c.statusChangedAt)!,
    waitlistedAt: iso(c.waitlistedAt),
    logmealPending: c.logmealPending === true,
  };
}

const LIST_LIMIT = 200;

/** `adminListClients`: newest first, optionally one status; with the pilot cap for the header. */
export async function listClients(deps: Deps, filter: { status?: ClientStatus }) {
  let query = refs(deps.db).clients().orderBy("createdAt", "desc").limit(LIST_LIMIT);
  if (filter.status) query = refs(deps.db).clients().where("status", "==", filter.status).orderBy("createdAt", "desc").limit(LIST_LIMIT);
  const [snap, settings] = await Promise.all([query.get(), readSettings(deps.db)]);
  const clients = snap.docs.map((d) => summarize(d.id, d.data() as ClientDoc));
  const slots = await refs(deps.db).clients().where("isTest", "==", false).where("status", "in", SLOT_STATUSES).count().get();
  return { clients, pilot: { used: slots.data().count, max: settings.maxClients } };
}

/** `adminGetClient`: the record and its last 50 audit records, newest first. */
export async function getClient(deps: Deps, clientId: string): Promise<ClientDetail> {
  const snap = await refs(deps.db).client(clientId).get();
  if (!snap.exists) throw new HttpError(404, "client_not_found", "Client not found");
  const c = snap.data() as ClientDoc;
  const audit = await deps.db.collection("audit").where("clientId", "==", clientId).orderBy("at", "desc").limit(50).get();
  return {
    ...summarize(snap.id, c),
    tokenVersion: c.tokenVersion,
    hasToken: c.tokenCiphertext !== null,
    installs: c.authUids.length,
    history: audit.docs.map((d) => {
      const a = d.data() as AuditDoc;
      return { action: a.action, actor: a.actor, reason: a.reason, at: iso(a.at)!, before: a.before, after: a.after };
    }),
  };
}

/** Statuses an admin may set from Client detail. Waitlisted is only reached by the pilot cap. */
export const ADMIN_TARGETS: TargetStatus[] = ["trial", "trial_ended", "active", "paused", "suspended", "cancelled"];

/** `adminSetStatus`: Pause, Resume, Suspend, Cancel … through the state machine. */
export async function setStatus(deps: Deps, clientId: string, to: TargetStatus, action: AdminAction) {
  if (!ADMIN_TARGETS.includes(to)) throw badRequest(`status must be one of ${ADMIN_TARGETS.join(", ")}`);
  await transition(deps, clientId, to, { ...action, admin: true });
  return getClient(deps, clientId);
}

/** `adminApproveWaitlist`: a waitlisted client gets a trial, only into a free pilot slot. */
export async function approveWaitlist(deps: Deps, clientId: string, action: AdminAction) {
  const snap = await refs(deps.db).client(clientId).get();
  if (!snap.exists) throw new HttpError(404, "client_not_found", "Client not found");
  if ((snap.data() as ClientDoc).status !== "waitlisted") throw new HttpError(409, "not_waitlisted", "This client is not on the waitlist");
  await transition(deps, clientId, "trial", { ...action, admin: true });
  return getClient(deps, clientId);
}

/**
 * `adminSetTest` (Mark as test): test clients don't take a pilot place and their metrics carry
 * `test: true`. Nothing changes in LogMeal.
 */
export async function setTest(deps: Deps, clientId: string, isTest: boolean, action: AdminAction) {
  const ref = refs(deps.db).client(clientId);
  await withClientLease(deps.db, clientId, deps.now, () =>
    deps.db.runTransaction(async (tx) => {
      const client = (await tx.get(ref)).data() as ClientDoc;
      if (client.isTest === isTest) return;
      tx.update(ref, { isTest });
      writeAudit(deps.db, { clientId, action: isTest ? "marked_test" : "unmarked_test", ...action, before: client, after: { ...client, isTest } }, deps.now(), tx);
    }),
  );
  return getClient(deps, clientId);
}

const MAX_PICTURES = 10_000;

/**
 * `adminSetPictures`: sets the picture limit and the pictures used to exact values. The device
 * counter follows the used count, so a reinstall gets the same number back. With pictures left an
 * ended trial reopens; with none left a running trial ends.
 */
export async function setPictures(deps: Deps, clientId: string, values: { pictureAllowance: number; picturesUsed: number }, action: AdminAction) {
  for (const [name, value] of Object.entries(values)) {
    if (!Number.isInteger(value) || value < 0 || value > MAX_PICTURES) throw badRequest(`${name} must be an integer from 0 to ${MAX_PICTURES}`);
  }
  const r = refs(deps.db);
  const after = await withClientLease(deps.db, clientId, deps.now, () =>
    deps.db.runTransaction(async (tx) => {
      const client = (await tx.get(r.client(clientId))).data() as ClientDoc;
      const deviceSnap = await tx.get(r.device(client.deviceId));
      if (client.status === "cancelled") throw new HttpError(409, "invalid_transition", "A cancelled client cannot get pictures");
      const update: Partial<ClientDoc> = { pictureAllowance: values.pictureAllowance, picturesUsed: values.picturesUsed };
      const device = deviceSnap.data() as DeviceDoc | undefined;
      if (device) tx.set(r.device(client.deviceId), { ...device, picturesUsed: values.picturesUsed } satisfies DeviceDoc);
      tx.update(r.client(clientId), update);
      const next = { ...client, ...update };
      writeAudit(deps.db, { clientId, action: "pictures_set", ...action, before: client, after: next }, deps.now(), tx);
      return next;
    }),
  );
  const left = after.picturesUsed < after.pictureAllowance;
  if (after.status === "trial_ended" && left) await transition(deps, clientId, "trial", { ...action, admin: true });
  if (after.status === "trial" && !left) await transition(deps, clientId, "trial_ended", { ...action, admin: true });
  return getClient(deps, clientId);
}

/**
 * `adminDeleteClient` (also Reject on the Waitlist): deletes the APIUser and the record, which
 * frees a pilot slot. The device keeps its picture count, so a reinstall gets no new trial.
 */
export async function deleteClient(deps: Deps, clientId: string, action: AdminAction) {
  const snap = await refs(deps.db).client(clientId).get();
  if (!snap.exists) throw new HttpError(404, "client_not_found", "Client not found");
  const waitlisted = (snap.data() as ClientDoc).status === "waitlisted";
  await deleteClientRecord(deps, clientId, { actor: action.actor, action: waitlisted ? "waitlist_rejected" : "client_deleted", reason: action.reason });
}
