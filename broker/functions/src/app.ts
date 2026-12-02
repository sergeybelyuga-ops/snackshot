import express, { type Express } from "express";
import type { AppCheck } from "firebase-admin/app-check";
import type { Auth } from "firebase-admin/auth";
import type { Firestore } from "firebase-admin/firestore";
import type { BrokerConfig } from "./config.ts";
import type { KillSwitch } from "./cost/kill-switch.ts";
import type { TokenCipher } from "./crypto/token-cipher.ts";
import { errorHandler, notFound } from "./http/errors.ts";
import type { LogMealCompany } from "./logmeal/client.ts";
import { adminRoutes } from "./routes/admin.ts";
import { accountRoutes, logmealRoutes } from "./routes/logmeal.ts";
import { metricsRoutes } from "./routes/metrics.ts";

/** Everything a request handler needs; tests build it against the emulators and the fake LogMeal. */
export type Deps = {
  config: BrokerConfig;
  db: Firestore;
  auth: Auth;
  appCheck: AppCheck;
  logmeal: LogMealCompany;
  cipher: TokenCipher;
  killSwitch: KillSwitch;
  now: () => Date;
};

/** The broker HTTP API under `/v1` (doc 11 §8, §8.1 admin functions), served by the `api` function. */
export function createApp(deps: Deps): Express {
  const app = express();
  app.disable("x-powered-by");
  app.set("trust proxy", true);
  app.use(express.json({ limit: "16kb" }));

  const v1 = express.Router();
  v1.use("/logmeal", logmealRoutes(deps));
  v1.use("/account", accountRoutes(deps));
  v1.use("/metrics", metricsRoutes(deps));
  v1.use("/admin", adminRoutes(deps));
  app.use("/v1", v1);
  // The admin console calls the same API through the Hosting rewrite `/api/**` (same origin).
  app.use("/api/v1", v1);

  app.use((_req, _res, next) => next(notFound()));
  app.use(errorHandler);
  return app;
}
