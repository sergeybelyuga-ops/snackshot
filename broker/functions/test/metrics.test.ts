import assert from "node:assert/strict";
import { after, before, beforeEach, describe, it } from "node:test";
import { getFirestore } from "firebase-admin/firestore";
import { aggregateRecentDays } from "../src/admin/metrics.ts";
import { adminIdToken, anonymousIdToken, call, clearEmulators, startBroker, type TestBroker } from "./harness.ts";

const REPORT = {
  reportId: "a".repeat(64),
  schema: 1,
  day: "2026-11-25",
  appVersion: "1.0.0",
  locale: "eng-GB",
  test: false,
  photoRecognitions: 4,
  recognitionFailures: 1,
  quickAdds: 2,
  highConfidence: 3,
  savedZeroEdit: 2,
  savedGramsEdited: 1,
  savedNameChanged: 0,
  savedValuesChanged: 0,
  confidencePctSum: 241,
  confidenceResults: 3,
  recognitionLatencyMs: { p50: 1830, p95: 2870 },
  timeToLogSec: { p50: 14, p95: 41 },
  mealsLogged: 5,
  daysWith2PlusMealsLast7: 5,
};

describe("product metrics", () => {
  let broker: TestBroker;
  let idToken: string;

  before(async () => {
    broker = await startBroker();
  });
  after(() => broker.close());
  beforeEach(async () => {
    broker.setNow(new Date("2026-11-26T12:00:00Z"));
    await clearEmulators();
    idToken = (await anonymousIdToken()).idToken;
  });

  const send = (body: unknown, token: string | undefined = idToken) => call(broker, "POST", "/v1/metrics", { idToken: token, body });
  const stored = async () => (await getFirestore().collection("metrics_daily").get()).docs;

  it("needs the app's anonymous identity, like every endpoint", async () => {
    assert.equal((await send(REPORT, "")).status, 401);
    assert.equal((await send(REPORT, (await adminIdToken()).idToken)).status, 403);
  });

  it("stores the allow-listed fields only, without any identifier, once per report id", async () => {
    const res = await send({ ...REPORT, deviceId: "abc", uid: "someone", foodName: "Pizza" });
    assert.equal(res.status, 204);
    const docs = await stored();
    assert.equal(docs.length, 1);
    assert.equal(docs[0]!.id, REPORT.reportId);
    const data = docs[0]!.data();
    for (const forbidden of ["deviceId", "uid", "foodName", "reportId"]) assert.equal(data[forbidden], undefined, forbidden);
    assert.deepEqual(data.recognitionLatencyMs, { p50: 1800, p95: 2900 }, "rounded to 100 ms on the server too");
    assert.equal(data.test, false);
    assert.equal(data.confidencePctSum, 241);
    assert.equal(data.confidenceResults, 3);
    assert.ok(data.expireAt, "deleted by TTL after a year");

    assert.equal((await send(REPORT)).status, 204, "a retry is accepted");
    assert.equal((await stored()).length, 1, "and stored once");
  });

  it("refuses what doesn't fit the schema", async () => {
    const bad = [
      { ...REPORT, reportId: "short" },
      { ...REPORT, schema: 2 },
      { ...REPORT, day: "2026-11-27" }, // tomorrow: not finished
      { ...REPORT, day: "2026-09-01" }, // too old
      { ...REPORT, photoRecognitions: -1 },
      { ...REPORT, quickAdds: 2.5 },
      { ...REPORT, recognitionFailures: 9 },
      { ...REPORT, daysWith2PlusMealsLast7: 8 },
      { ...REPORT, locale: "English" },
      { ...REPORT, recognitionLatencyMs: { p50: 3000, p95: 1000 } },
      { ...REPORT, test: "no" },
      { ...REPORT, confidencePctSum: 301 }, // over 100 % on average
      { ...REPORT, confidenceResults: 5, confidencePctSum: 100 }, // more than the photos
      { ...REPORT, confidencePctSum: 12.5 },
    ];
    for (const body of bad) assert.equal((await send(body)).status, 400, JSON.stringify(body).slice(0, 80));
    assert.equal((await stored()).length, 0);
  });

  it("accepts reports from older apps without the confidence fields", async () => {
    const old: Record<string, unknown> = { ...REPORT };
    delete old.confidencePctSum;
    delete old.confidenceResults;
    assert.equal((await send(old)).status, 204);
    const data = (await stored())[0]!.data();
    assert.equal(data.confidencePctSum, undefined);
    assert.equal(data.confidenceResults, undefined);
  });

  it("a dev or local broker marks every report as test", async () => {
    const local = await startBroker({ mode: "fake" });
    try {
      const res = await call(local, "POST", "/v1/metrics", { idToken, body: REPORT });
      assert.equal(res.status, 204);
      assert.equal((await stored())[0]!.get("test"), true);
    } finally {
      await local.close();
    }
  });

  it("the nightly job stores day sums that the console reads, with late reports recounted", async () => {
    await send(REPORT);
    await send({ ...REPORT, reportId: "b".repeat(64), test: true });
    assert.equal(await aggregateRecentDays(broker.deps), 1);
    const day = (await getFirestore().collection("metrics_aggregates").doc("2026-11-25").get()).data()!;
    assert.equal(day.pilotReports, 1);
    assert.equal(day.testReports, 1);
    assert.equal(day.pilot.photoRecognitions, 4);
    assert.equal(day.all.photoRecognitions, 8);

    // A report that arrives late for an aggregated day is counted the next night.
    await send({ ...REPORT, reportId: "c".repeat(64) });
    await aggregateRecentDays(broker.deps);
    const admin = (await adminIdToken()).idToken;
    const res = await call(broker, "POST", "/v1/admin/adminGetMetrics", { idToken: admin, body: { from: "2026-11-20", to: "2026-11-26" } });
    assert.equal(res.status, 200);
    assert.equal(res.body?.days[0].reports, 2);
    assert.equal(res.body?.days[0].recognitionSuccessRate, 0.75);
    assert.equal(res.body?.days[0].zeroEditRate, 2 / 3);
    assert.equal(res.body?.testReportsHidden, 1);
    assert.deepEqual(res.body?.days[0].latencyMs, { p50: 1800, p95: 2900 });
  });
});
