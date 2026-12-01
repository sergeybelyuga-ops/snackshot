import type { NextFunction, Request, Response } from "express";
import { logger } from "firebase-functions";
import type { Deps } from "../app.ts";
import { forbidden, unauthenticated } from "./errors.ts";

/** The verified caller: an anonymous Firebase user of the Snackshot app. */
export type Caller = { uid: string };

/** A verified admin of the console: a Google sign-in with the `admin: true` custom claim. */
export type Admin = { uid: string };

declare module "express-serve-static-core" {
  interface Request {
    caller?: Caller;
    admin?: Admin;
  }
}

async function verifyAppCheck(deps: Deps, req: Request) {
  if (!deps.config.appCheckRequired) return;
  const appCheckToken = req.header("X-Firebase-AppCheck");
  if (!appCheckToken) throw unauthenticated("An App Check token is required");
  await deps.appCheck.verifyToken(appCheckToken).catch(() => {
    throw unauthenticated("Invalid App Check token");
  });
}

function bearer(req: Request): string {
  const header = req.header("Authorization") ?? "";
  const idToken = header.startsWith("Bearer ") ? header.slice(7) : "";
  if (!idToken) throw unauthenticated();
  return idToken;
}

/**
 * Every app endpoint requires an anonymous Firebase ID token and, outside the emulator, an
 * App Check token (doc 11 §8). No endpoint asks for personal data.
 */
export function requireAppCaller(deps: Deps) {
  return async (req: Request, _res: Response, next: NextFunction) => {
    try {
      await verifyAppCheck(deps, req);
      const decoded = await deps.auth.verifyIdToken(bearer(req)).catch(() => {
        throw unauthenticated("Invalid or expired Firebase ID token");
      });
      // The app signs in anonymously only; other providers are the admin console's.
      if (decoded.firebase?.sign_in_provider !== "anonymous") throw forbidden("anonymous_only", "Only the app's anonymous identity may call this endpoint");
      req.caller = { uid: decoded.uid };
      next();
    } catch (error) {
      next(error);
    }
  };
}

export function callerOf(req: Request): Caller {
  if (!req.caller) throw unauthenticated();
  return req.caller;
}

/**
 * Every admin function (doc 11 §8.1): App Check like the app, then a Firebase ID token whose
 * `admin` custom claim is true (set once by `scripts/set-admin.ts`). The ID token is checked for
 * revocation, so removing the claim and revoking takes effect at once.
 */
export function requireAdmin(deps: Deps) {
  return async (req: Request, _res: Response, next: NextFunction) => {
    try {
      await verifyAppCheck(deps, req);
      const decoded = await deps.auth.verifyIdToken(bearer(req), true).catch((error: { code?: string }) => {
        // The code only, never the token: tells an expired token from a missing IAM role.
        logger.warn("Admin ID token rejected", { code: error.code ?? "unknown" });
        throw unauthenticated("Invalid, expired or revoked Firebase ID token");
      });
      if (decoded.firebase?.sign_in_provider === "anonymous" || decoded.admin !== true) throw forbidden("admin_only", "Only Snackshot admins may call this function");
      req.admin = { uid: decoded.uid };
      next();
    } catch (error) {
      next(error);
    }
  };
}

export function adminOf(req: Request): Admin {
  if (!req.admin) throw unauthenticated();
  return req.admin;
}
