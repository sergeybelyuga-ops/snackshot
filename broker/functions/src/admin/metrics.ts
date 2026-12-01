import type { Deps } from "../app.ts";
import { badRequest } from "../http/errors.ts";
import { Collections } from "../store/model.ts";

/**
 * `metrics_daily/{autoId}`: one anonymous record per device and day (WBS §6.3). Written by the
 * `metrics` endpoint (WBS 10.3); until then the collection is empty and the page says so.
 */
export type DailyMetrics = {
  schema: number;
  day: string;
  test: boolean;
  photoRecognitions: number;
  recognitionFailures: number;
  quickAdds: number;
  highConfidence: number;
  savedZeroEdit: number;
  savedGramsEdited: number;
  savedNameChanged: number;
  recognitionLatencyMs: { p50: number; p95: number };
  timeToLogSec: { p50: number; p95: number };
  mealsLogged: number;
  daysWith2PlusMealsLast7: number;
};

/** Pilot-level values for one day or one week (WBS §6.4). Null where there is nothing to divide by. */
export type MetricsRow = {
  period: string;
  reports: number;
  photoRecognitions: number;
  mealsLogged: number;
  recognitionSuccessRate: number | null;
  highConfidenceRate: number | null;
  zeroEditRate: number | null;
  latencyMs: { p50: number; p95: number } | null;
  /** Share of reports with 4 or more days with 2+ meals in the last 7. */
  habitShare: number | null;
  timeToLogSec: { p50: number; p95: number } | null;
  quickAddShare: number | null;
};

const DAY = /^\d{4}-\d{2}-\d{2}$/;
const MAX_DAYS = 120;
const HABIT_DAYS = 4;

const ratio = (part: number, whole: number) => (whole > 0 ? part / whole : null);

/**
 * Percentiles can't be merged exactly from per-device values; the pilot value is the mean of the
 * devices' percentiles weighted by how many samples each had. Good enough for 5 users, and
 * replaced by the scheduled aggregation of WBS 10.4 if it isn't.
 */
function weighted(records: DailyMetrics[], pick: (m: DailyMetrics) => { p50: number; p95: number } | undefined, weight: (m: DailyMetrics) => number) {
  let total = 0;
  let p50 = 0;
  let p95 = 0;
  for (const m of records) {
    const value = pick(m);
    const w = weight(m);
    if (!value || w <= 0) continue;
    total += w;
    p50 += value.p50 * w;
    p95 += value.p95 * w;
  }
  return total > 0 ? { p50: Math.round(p50 / total), p95: Math.round(p95 / total) } : null;
}

export function aggregate(period: string, records: DailyMetrics[]): MetricsRow {
  const sum = (f: (m: DailyMetrics) => number) => records.reduce((s, m) => s + (f(m) || 0), 0);
  const photos = sum((m) => m.photoRecognitions);
  const saved = sum((m) => m.savedZeroEdit + m.savedGramsEdited + m.savedNameChanged);
  const meals = sum((m) => m.mealsLogged);
  return {
    period,
    reports: records.length,
    photoRecognitions: photos,
    mealsLogged: meals,
    recognitionSuccessRate: ratio(photos - sum((m) => m.recognitionFailures), photos),
    highConfidenceRate: ratio(sum((m) => m.highConfidence), photos),
    zeroEditRate: ratio(sum((m) => m.savedZeroEdit), saved),
    latencyMs: weighted(records, (m) => m.recognitionLatencyMs, (m) => m.photoRecognitions),
    habitShare: ratio(records.filter((m) => m.daysWith2PlusMealsLast7 >= HABIT_DAYS).length, records.length),
    timeToLogSec: weighted(records, (m) => m.timeToLogSec, (m) => m.mealsLogged),
    quickAddShare: ratio(sum((m) => m.quickAdds), meals),
  };
}

/** The Monday of the ISO week of [day], as `YYYY-MM-DD`. */
export function weekOf(day: string): string {
  const d = new Date(`${day}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() - ((d.getUTCDay() + 6) % 7));
  return d.toISOString().slice(0, 10);
}

/** `adminGetMetrics`: per day and per week between [from] and [to], test devices shown or hidden. */
export async function getMetrics(deps: Deps, query: { from: string; to: string; includeTest: boolean }) {
  if (!DAY.test(query.from) || !DAY.test(query.to)) throw badRequest("from and to must be YYYY-MM-DD");
  const span = (Date.parse(query.to) - Date.parse(query.from)) / 86_400_000;
  if (!(span >= 0) || span > MAX_DAYS) throw badRequest(`from must be on or before to, at most ${MAX_DAYS} days apart`);

  const snap = await deps.db.collection(Collections.metricsDaily).where("day", ">=", query.from).where("day", "<=", query.to).get();
  const all = snap.docs.map((d) => d.data() as DailyMetrics);
  const records = query.includeTest ? all : all.filter((m) => m.test !== true);

  const group = (key: (m: DailyMetrics) => string) => {
    const groups = new Map<string, DailyMetrics[]>();
    for (const m of records) groups.set(key(m), [...(groups.get(key(m)) ?? []), m]);
    return [...groups.entries()].sort(([a], [b]) => a.localeCompare(b)).map(([period, rows]) => aggregate(period, rows));
  };
  return {
    from: query.from,
    to: query.to,
    includeTest: query.includeTest,
    testReportsHidden: all.length - records.length,
    days: group((m) => m.day),
    weeks: group((m) => weekOf(m.day)),
    total: aggregate(`${query.from}..${query.to}`, records),
  };
}
