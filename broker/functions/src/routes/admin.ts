import { Router, type Request } from "express";
import type { Deps } from "../app.ts";
import { ADMIN_TARGETS, approveWaitlist, deleteClient, getClient, grantPictures, listClients, setStatus, setTest } from "../admin/clients.ts";
import { getMetrics } from "../admin/metrics.ts";
import type { TargetStatus } from "../clients/state-machine.ts";
import { adminOf, requireAdmin } from "../http/auth.ts";
import { badRequest } from "../http/errors.ts";
import { objectBody } from "../http/validate.ts";
import type { ClientStatus } from "../store/model.ts";

const CLIENT_ID = /^[A-Za-z0-9_-]{1,64}$/;
const STATUSES: ClientStatus[] = ["provisioning", "trial", "trial_ended", "active", "paused", "suspended", "cancelled", "waitlisted"];

const clientId = (body: Record<string, unknown>) => {
  const id = body.clientId;
  if (typeof id !== "string" || !CLIENT_ID.test(id)) throw badRequest("clientId is required");
  return id;
};

/** Every change names why; the reason is stored in the audit record (doc 11 §8.1). */
function action(req: Request, body: Record<string, unknown>) {
  const reason = typeof body.reason === "string" ? body.reason.trim() : "";
  if (reason.length < 3 || reason.length > 200) throw badRequest("reason must be 3–200 characters");
  return { actor: `admin:${adminOf(req).uid}`, reason };
}

/**
 * `/v1/admin/<function>` (doc 11 §8.1): one POST per admin function, JSON in and out. The console
 * reaches them through the Hosting rewrite `/api/**`, so it needs no CORS.
 */
export function adminRoutes(deps: Deps): Router {
  const router = Router();
  router.use(requireAdmin(deps));
  router.use((_req, res, next) => {
    res.setHeader("Cache-Control", "no-store");
    next();
  });

  router.post("/adminListClients", async (req, res) => {
    const body = objectBody(req.body ?? {});
    const status = body.status;
    if (status !== undefined && !STATUSES.includes(status as ClientStatus)) throw badRequest("Unknown status");
    res.json(await listClients(deps, { status: status as ClientStatus | undefined }));
  });

  router.post("/adminGetClient", async (req, res) => {
    res.json(await getClient(deps, clientId(objectBody(req.body))));
  });

  router.post("/adminSetStatus", async (req, res) => {
    const body = objectBody(req.body);
    if (!ADMIN_TARGETS.includes(body.status as TargetStatus)) throw badRequest(`status must be one of ${ADMIN_TARGETS.join(", ")}`);
    res.json(await setStatus(deps, clientId(body), body.status as TargetStatus, action(req, body)));
  });

  router.post("/adminSetTest", async (req, res) => {
    const body = objectBody(req.body);
    if (typeof body.isTest !== "boolean") throw badRequest("isTest must be true or false");
    res.json(await setTest(deps, clientId(body), body.isTest, action(req, body)));
  });

  router.post("/adminGrantPictures", async (req, res) => {
    const body = objectBody(req.body);
    const extra = body.extra ?? 0;
    if (typeof extra !== "number") throw badRequest("extra must be a number");
    if (body.reset !== undefined && typeof body.reset !== "boolean") throw badRequest("reset must be true or false");
    res.json(await grantPictures(deps, clientId(body), { extra, reset: body.reset === true }, action(req, body)));
  });

  router.post("/adminApproveWaitlist", async (req, res) => {
    const body = objectBody(req.body);
    res.json(await approveWaitlist(deps, clientId(body), action(req, body)));
  });

  router.post("/adminDeleteClient", async (req, res) => {
    const body = objectBody(req.body);
    await deleteClient(deps, clientId(body), action(req, body));
    res.status(204).end();
  });

  router.post("/adminGetMetrics", async (req, res) => {
    const body = objectBody(req.body);
    if (typeof body.from !== "string" || typeof body.to !== "string") throw badRequest("from and to are required");
    res.json(await getMetrics(deps, { from: body.from, to: body.to, includeTest: body.includeTest === true }));
  });

  return router;
}
