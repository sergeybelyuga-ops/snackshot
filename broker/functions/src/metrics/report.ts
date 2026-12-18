import { Timestamp } from "firebase-admin/firestore";
import type { Deps } from "../app.ts";
import { badRequest } from "../http/errors.ts";
import { objectBody } from "../http/validate.ts";
import { Collections } from "../store/model.ts";

/**
 * `POST /v1/metrics` (WBS 10.3, §6): one anonymous daily report. Only the allow-listed fields
 * below are kept; anything else is dropped. The caller's identity is verified (anonymous ID token
 * and App Check, like every app endpoint) but never stored or logged with the report.
 */

/** As stored in `metrics_daily/{reportId}`. */
export type StoredReport = {
  schema: 1;
  day: string;
  appVersion: string;
  locale: string;
  test: boolean;
  photoRecognitions: number;
  recognitionFailures: number;
  quickAdds: number;
  highConfidence: number;
  savedZeroEdit: number;
  savedGramsEdited: number;
  savedNameChanged: number;
  savedValuesChanged: number;
  /**
   * Recognition quality (north-star, December 2026): LogMeal's confidence in whole percent summed
   * over `confidenceResults` successful recognitions. Absent in reports from older apps.
   */
  confidencePctSum?: number;
  confidenceResults?: number;
  recognitionLatencyMs?: { p50: number; p95: number };
  timeToLogSec?: { p50: number; p95: number };
  mealsLogged: number;
  daysWith2PlusMealsLast7: number;
  /** Firestore TTL: reports are deleted after a year (the console shows at most 120 days). */
  expireAt: Timestamp;
};

/** SHA-256 hex of an on-device secret and the day: the same report sent twice is stored once. */
const REPORT_ID = /^[0-9a-f]{64}$/;
const DAY = /^\d{4}-\d{2}-\d{2}$/;
const APP_VERSION = /^[0-9A-Za-z.+_-]{1,32}$/;
const LOCALE = /^([a-z]{3}-[A-Z]{2}|und)$/;
const MAX_COUNT = 10_000;
const MAX_LATENCY_MS = 600_000;
const MAX_TIME_TO_LOG_SEC = 3_600;
/** Reports for a day this long ago or older are refused: a device offline for weeks sends nothing stale. */
const MAX_AGE_DAYS = 31;
const TTL_DAYS = 400;
const EARLIEST_END_DAYS = 10 / 24;

const COUNTS = ["photoRecognitions", "recognitionFailures", "quickAdds", "highConfidence", "savedZeroEdit", "savedGramsEdited", "savedNameChanged", "mealsLogged"] as const;

function count(body: Record<string, unknown>, field: string, optional = false): number {
  const value = body[field];
  if (value === undefined && optional) return 0;
  if (typeof value !== "number" || !Number.isInteger(value) || value < 0 || value > MAX_COUNT) throw badRequest(`${field} must be an integer from 0 to ${MAX_COUNT}`);
  return value;
}

function percentiles(body: Record<string, unknown>, field: string, max: number, step: number) {
  const value = body[field];
  if (value === undefined || value === null) return undefined;
  if (typeof value !== "object" || Array.isArray(value)) throw badRequest(`${field} must be { p50, p95 }`);
  const { p50, p95 } = value as Record<string, unknown>;
  for (const v of [p50, p95]) {
    if (typeof v !== "number" || !Number.isInteger(v) || v < 0 || v > max) throw badRequest(`${field} values must be integers from 0 to ${max}`);
  }
  if ((p50 as number) > (p95 as number)) throw badRequest(`${field}.p50 must not exceed p95`);
  // Coarse buckets again on the server, whatever the app sent (§6.3).
  const round = (v: number) => Math.round(v / step) * step;
  return { p50: round(p50 as number), p95: round(p95 as number) };
}

export function validateReport(raw: unknown, now: Date, forceTest: boolean): { id: string; report: StoredReport } {
  const body = objectBody(raw);
  const id = body.reportId;
  if (typeof id !== "string" || !REPORT_ID.test(id)) throw badRequest("reportId must be 64 lowercase hex characters");
  if (body.schema !== 1) throw badRequest("schema must be 1");
  const day = body.day;
  if (typeof day !== "string" || !DAY.test(day) || Number.isNaN(Date.parse(`${day}T00:00:00Z`))) throw badRequest("day must be YYYY-MM-DD");
  const age = (now.getTime() - Date.parse(`${day}T00:00:00Z`)) / 86_400_000;
  // The earliest a day ends anywhere is in UTC+14, 10 h after its UTC midnight; nothing sends an unfinished day.
  if (age < EARLIEST_END_DAYS || age > MAX_AGE_DAYS) throw badRequest("day must be a finished day of the last month");
  if (typeof body.appVersion !== "string" || !APP_VERSION.test(body.appVersion)) throw badRequest("appVersion is invalid");
  if (typeof body.locale !== "string" || !LOCALE.test(body.locale)) throw badRequest("locale must look like eng-GB");
  if (typeof body.test !== "boolean") throw badRequest("test must be true or false");
  const habit = body.daysWith2PlusMealsLast7;
  if (typeof habit !== "number" || !Number.isInteger(habit) || habit < 0 || habit > 7) throw badRequest("daysWith2PlusMealsLast7 must be 0 to 7");

  const counts = Object.fromEntries(COUNTS.map((f) => [f, count(body, f)])) as Record<(typeof COUNTS)[number], number>;
  if (counts.recognitionFailures > counts.photoRecognitions || counts.highConfidence > counts.photoRecognitions) {
    throw badRequest("failures and high-confidence results can't exceed photoRecognitions");
  }
  const report: StoredReport = {
    schema: 1,
    day,
    appVersion: body.appVersion,
    locale: body.locale,
    // Dev and local brokers only see test clients, whatever a build says.
    test: body.test || forceTest,
    ...counts,
    savedValuesChanged: count(body, "savedValuesChanged", true),
    daysWith2PlusMealsLast7: habit,
    expireAt: Timestamp.fromMillis(now.getTime() + TTL_DAYS * 86_400_000),
  };
  if (body.confidenceResults !== undefined || body.confidencePctSum !== undefined) {
    const results = count(body, "confidenceResults", true);
    const sum = body.confidencePctSum ?? 0;
    if (typeof sum !== "number" || !Number.isInteger(sum) || sum < 0 || sum > results * 100) {
      throw badRequest("confidencePctSum must be an integer from 0 to 100 × confidenceResults");
    }
    if (results > counts.photoRecognitions) throw badRequest("confidenceResults can't exceed photoRecognitions");
    report.confidencePctSum = sum;
    report.confidenceResults = results;
  }
  const latency = percentiles(body, "recognitionLatencyMs", MAX_LATENCY_MS, 100);
  const timeToLog = percentiles(body, "timeToLogSec", MAX_TIME_TO_LOG_SEC, 1);
  if (latency) report.recognitionLatencyMs = latency;
  if (timeToLog) report.timeToLogSec = timeToLog;
  return { id, report };
}

/** Stores the report once; sending the same report again changes nothing. */
export async function storeReport(deps: Deps, raw: unknown): Promise<void> {
  const { id, report } = validateReport(raw, deps.now(), deps.config.mode !== "company");
  try {
    await deps.db.collection(Collections.metricsDaily).doc(id).create(report);
  } catch (error) {
    // 6 = ALREADY_EXISTS: a retry after a lost response.
    if ((error as { code?: number }).code !== 6) throw error;
  }
}
