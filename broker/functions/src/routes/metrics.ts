import { Router } from "express";
import type { Deps } from "../app.ts";
import { requireAppCaller } from "../http/auth.ts";
import { storeReport } from "../metrics/report.ts";

/** `/v1/metrics` (WBS 10.3). The request is authenticated, the stored report is not linked to the caller. */
export function metricsRoutes(deps: Deps): Router {
  const router = Router();
  router.use(requireAppCaller(deps));
  router.post("/", async (req, res) => {
    await storeReport(deps, req.body);
    res.status(204).end();
  });
  return router;
}
