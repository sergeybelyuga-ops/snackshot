import { Timestamp } from "firebase-admin/firestore";
import type { Deps } from "../app.ts";
import { badRequest } from "../http/errors.ts";
import type { StoredReport } from "../metrics/report.ts";
import { Collections } from "../store/model.ts";

/** What the aggregation reads from `metrics_daily` (WBS §6.3); older reports lack `savedValuesChanged`. */
export type DailyMetrics = Omit<StoredReport, "expireAt" | "savedValuesChanged" | "appVersion" | "locale" | "schema"> & {
  savedValuesChanged?: number;
  appVersion?: string;
  locale?: string;
  schema?: number;
};

/**
 * Pilot-level sums for a day or a week, enough to merge periods without the raw reports.
 * Percentiles can't be merged exactly from per-device values; they are kept as sums weighted by
 * each device's sample count (photos for latency, meals for time-to-log), which is good enough
 * for a 5-user pilot.
 */
export type Sums = {
  reports: number;
  photoRecognitions: number;
  recognitionFailures: number;
  highConfidence: number;
  /** LogMeal's confidence in whole percent, summed over `confidenceResults` recognitions. */
  confidencePctSum: number;
  confidenceResults: number;
  savedZeroEdit: number;
  /** Every saved AI result: zero-edit + grams + name + values edited. */
  savedAi: number;
  quickAdds: number;
  mealsLogged: number;
  /** Reports with 4 or more days with 2+ meals in the last 7. */
  habitReports: number;
  latency: Weighted;
  timeToLog: Weighted;
};

type Weighted = { weight: number; p50: number; p95: number };

/** Pilot-level values for one day or one week (WBS §6.4). Null where there is nothing to divide by. */
export type MetricsRow = {
  period: string;
  reports: number;
  photoRecognitions: number;
  mealsLogged: number;
  recognitionSuccessRate: number | null;
  highConfidenceRate: number | null;
  /** North star: the average LogMeal confidence of the recognized pictures, 0..1. */
  recognitionQuality: number | null;
  zeroEditRate: number | null;
  latencyMs: { p50: number; p95: number } | null;
  habitShare: number | null;
  timeToLogSec: { p50: number; p95: number } | null;
  quickAddShare: number | null;
};

const DAY = /^\d{4}-\d{2}-\d{2}$/;
const MAX_DAYS = 120;
const HABIT_DAYS = 4;

const EMPTY: Sums = {
  reports: 0,
  photoRecognitions: 0,
  recognitionFailures: 0,
  highConfidence: 0,
  confidencePctSum: 0,
  confidenceResults: 0,
  savedZeroEdit: 0,
  savedAi: 0,
  quickAdds: 0,
  mealsLogged: 0,
  habitReports: 0,
  latency: { weight: 0, p50: 0, p95: 0 },
  timeToLog: { weight: 0, p50: 0, p95: 0 },
};

function weighted(value: { p50: number; p95: number } | undefined, weight: number): Weighted {
  return value && weight > 0 ? { weight, p50: value.p50 * weight, p95: value.p95 * weight } : { weight: 0, p50: 0, p95: 0 };
}

export function sumsOf(m: DailyMetrics): Sums {
  return {
    reports: 1,
    photoRecognitions: m.photoRecognitions,
    recognitionFailures: m.recognitionFailures,
    highConfidence: m.highConfidence,
    confidencePctSum: m.confidencePctSum ?? 0,
    confidenceResults: m.confidenceResults ?? 0,
    savedZeroEdit: m.savedZeroEdit,
    savedAi: m.savedZeroEdit + m.savedGramsEdited + m.savedNameChanged + (m.savedValuesChanged ?? 0),
    quickAdds: m.quickAdds,
    mealsLogged: m.mealsLogged,
    habitReports: m.daysWith2PlusMealsLast7 >= HABIT_DAYS ? 1 : 0,
    latency: weighted(m.recognitionLatencyMs, m.photoRecognitions - m.recognitionFailures),
    timeToLog: weighted(m.timeToLogSec, m.mealsLogged),
  };
}

const addWeighted = (a: Weighted, b: Weighted): Weighted => ({ weight: a.weight + b.weight, p50: a.p50 + b.p50, p95: a.p95 + b.p95 });

export function merge(a: Sums, b: Sums): Sums {
  return {
    reports: a.reports + b.reports,
    photoRecognitions: a.photoRecognitions + b.photoRecognitions,
    recognitionFailures: a.recognitionFailures + b.recognitionFailures,
    highConfidence: a.highConfidence + b.highConfidence,
    // Aggregates stored before the field existed have no sums.
    confidencePctSum: (a.confidencePctSum ?? 0) + (b.confidencePctSum ?? 0),
    confidenceResults: (a.confidenceResults ?? 0) + (b.confidenceResults ?? 0),
    savedZeroEdit: a.savedZeroEdit + b.savedZeroEdit,
    savedAi: a.savedAi + b.savedAi,
    quickAdds: a.quickAdds + b.quickAdds,
    mealsLogged: a.mealsLogged + b.mealsLogged,
    habitReports: a.habitReports + b.habitReports,
    latency: addWeighted(a.latency, b.latency),
    timeToLog: addWeighted(a.timeToLog, b.timeToLog),
  };
}

const total = (list: Sums[]) => list.reduce(merge, EMPTY);
const ratio = (part: number, whole: number) => (whole > 0 ? part / whole : null);
const mean = (w: Weighted) => (w.weight > 0 ? { p50: Math.round(w.p50 / w.weight), p95: Math.round(w.p95 / w.weight) } : null);

export function rowOf(period: string, s: Sums): MetricsRow {
  return {
    period,
    reports: s.reports,
    photoRecognitions: s.photoRecognitions,
    mealsLogged: s.mealsLogged,
    recognitionSuccessRate: ratio(s.photoRecognitions - s.recognitionFailures, s.photoRecognitions),
    highConfidenceRate: ratio(s.highConfidence, s.photoRecognitions),
    recognitionQuality: s.confidenceResults > 0 ? (s.confidencePctSum ?? 0) / 100 / s.confidenceResults : null,
    zeroEditRate: ratio(s.savedZeroEdit, s.savedAi),
    latencyMs: mean(s.latency),
    habitShare: ratio(s.habitReports, s.reports),
    timeToLogSec: mean(s.timeToLog),
    quickAddShare: ratio(s.quickAdds, s.mealsLogged),
  };
}

/** One period straight from raw reports. */
export const aggregate = (period: string, records: DailyMetrics[]) => rowOf(period, total(records.map(sumsOf)));

/** The Monday of the ISO week of [day], as `YYYY-MM-DD`. */
export function weekOf(day: string): string {
  const d = new Date(`${day}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() - ((d.getUTCDay() + 6) % 7));
  return d.toISOString().slice(0, 10);
}

/** `metrics_aggregates/{day}`: one day's sums, for the pilot only and with test devices. */
export type DayAggregate = { day: string; pilot: Sums; all: Sums; pilotReports: number; testReports: number; updatedAt: Timestamp };

function aggregateDay(day: string, records: DailyMetrics[], now: Date): DayAggregate {
  const pilot = records.filter((m) => m.test !== true);
  return {
    day,
    pilot: total(pilot.map(sumsOf)),
    all: total(records.map(sumsOf)),
    pilotReports: pilot.length,
    testReports: records.length - pilot.length,
    updatedAt: Timestamp.fromDate(now),
  };
}

const isoDay = (d: Date) => d.toISOString().slice(0, 10);
const addDays = (day: string, n: number) => isoDay(new Date(Date.parse(`${day}T00:00:00Z`) + n * 86_400_000));

/** Raw reports grouped by day, for `from`..`to` inclusive. */
async function rawByDay(deps: Deps, from: string, to: string): Promise<Map<string, DailyMetrics[]>> {
  const snap = await deps.db.collection(Collections.metricsDaily).where("day", ">=", from).where("day", "<=", to).get();
  const byDay = new Map<string, DailyMetrics[]>();
  for (const doc of snap.docs) {
    const m = doc.data() as DailyMetrics;
    byDay.set(m.day, [...(byDay.get(m.day) ?? []), m]);
  }
  return byDay;
}

/**
 * The scheduled `aggregateMetrics` (WBS 10.4): recomputes the last [days] days into
 * `metrics_aggregates`. Late reports (a device offline for days) land in the right day the next
 * time the job runs, so the last week is always recomputed.
 */
export async function aggregateRecentDays(deps: Deps, days = 8): Promise<number> {
  const to = addDays(isoDay(deps.now()), -1);
  const from = addDays(to, -(days - 1));
  const raw = await rawByDay(deps, from, to);
  const batch = deps.db.batch();
  for (let day = from; day <= to; day = addDays(day, 1)) {
    const ref = deps.db.collection(Collections.metricsAggregates).doc(day);
    const records = raw.get(day);
    if (records) batch.set(ref, aggregateDay(day, records, deps.now()));
    else batch.delete(ref);
  }
  await batch.commit();
  return raw.size;
}

/**
 * `adminGetMetrics`: per day and per week between [from] and [to], test devices shown or hidden.
 * Days the job has aggregated come from `metrics_aggregates`; newer days (today, or before the
 * first run) are computed from the raw reports.
 */
export async function getMetrics(deps: Deps, query: { from: string; to: string; includeTest: boolean }) {
  if (!DAY.test(query.from) || !DAY.test(query.to)) throw badRequest("from and to must be YYYY-MM-DD");
  const span = (Date.parse(query.to) - Date.parse(query.from)) / 86_400_000;
  if (!(span >= 0) || span > MAX_DAYS) throw badRequest(`from must be on or before to, at most ${MAX_DAYS} days apart`);

  const stored = await deps.db.collection(Collections.metricsAggregates).where("day", ">=", query.from).where("day", "<=", query.to).get();
  const byDay = new Map(stored.docs.map((d) => [d.id, d.data() as DayAggregate]));
  const lastAggregated = [...byDay.keys()].sort().at(-1);
  const rawFrom = lastAggregated ? addDays(lastAggregated, 1) : query.from;
  if (rawFrom <= query.to) {
    for (const [day, records] of await rawByDay(deps, rawFrom, query.to)) byDay.set(day, aggregateDay(day, records, deps.now()));
  }

  const days = [...byDay.values()].sort((a, b) => a.day.localeCompare(b.day));
  const pick = (a: DayAggregate) => (query.includeTest ? a.all : a.pilot);
  const shown = days.filter((a) => pick(a).reports > 0);
  const weeks = new Map<string, Sums[]>();
  for (const a of shown) weeks.set(weekOf(a.day), [...(weeks.get(weekOf(a.day)) ?? []), pick(a)]);
  return {
    from: query.from,
    to: query.to,
    includeTest: query.includeTest,
    testReportsHidden: query.includeTest ? 0 : days.reduce((n, a) => n + a.testReports, 0),
    days: shown.map((a) => rowOf(a.day, pick(a))),
    weeks: [...weeks.entries()].sort(([a], [b]) => a.localeCompare(b)).map(([week, list]) => rowOf(week, total(list))),
    total: rowOf(`${query.from}..${query.to}`, total(shown.map(pick))),
  };
}
