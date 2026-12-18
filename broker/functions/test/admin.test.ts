import assert from "node:assert/strict";
import { after, before, beforeEach, describe, it } from "node:test";
import { getFirestore } from "firebase-admin/firestore";
import { aggregate, weekOf, type DailyMetrics } from "../src/admin/metrics.ts";
import { refs, type ClientDoc, type DeviceDoc } from "../src/store/model.ts";
import { adminIdToken, anonymousIdToken, call, clearEmulators, deviceId, emailIdToken, startBroker, type TestBroker } from "./harness.ts";

const clientDoc = async (id: string) => (await refs(getFirestore()).client(id).get()).data() as ClientDoc;

describe("admin functions", () => {
  let broker: TestBroker;
  let admin: string;

  before(async () => {
    broker = await startBroker();
  });
  after(() => broker.close());
  beforeEach(async () => {
    broker.setNow(new Date("2026-11-26T12:00:00Z"));
    await clearEmulators();
    broker.fake.users.clear();
    admin = (await adminIdToken()).idToken;
  });

  const rpc = (name: string, body: unknown, idToken = admin) => call(broker, "POST", `/v1/admin/${name}`, { idToken, body });

  async function provisioned(device: string) {
    const { idToken } = await anonymousIdToken();
    const res = await call(broker, "POST", "/v1/logmeal/provision", { idToken, body: { deviceId: deviceId(device), language: "eng", country: "RS" } });
    const doc = (await getFirestore().collection("clients").where("deviceId", "==", deviceId(device)).get()).docs[0]!;
    return { idToken, clientId: doc.id, status: res.body?.status as string };
  }

  it("only accounts with the admin claim may call them", async () => {
    const { idToken: anonymous } = await anonymousIdToken();
    const notAdmin = await emailIdToken("someone@example.com");
    const almost = (await adminIdToken("almost@example.com", { admin: "yes" })).idToken;

    assert.equal((await rpc("adminListClients", {}, "")).status, 401);
    assert.equal((await rpc("adminListClients", {}, "not-a-token")).status, 401);
    for (const token of [anonymous, notAdmin, almost]) {
      const res = await rpc("adminListClients", {}, token);
      assert.equal(res.status, 403);
      assert.equal(res.body?.error, "admin_only");
    }
    assert.equal((await rpc("adminListClients", {})).status, 200);
    // The same API through the Hosting rewrite.
    assert.equal((await call(broker, "POST", "/api/v1/admin/adminListClients", { idToken: admin, body: {} })).status, 200);
  });

  it("lists clients newest first with the pilot cap, and never a token", async () => {
    await provisioned("phone-1");
    broker.setNow(new Date("2026-11-26T13:00:00Z"));
    const second = await provisioned("phone-2");

    const res = await rpc("adminListClients", {});
    assert.equal(res.status, 200);
    assert.deepEqual(res.body?.pilot, { used: 2, max: 5 });
    assert.equal(res.body?.clients.length, 2);
    assert.equal(res.body?.clients[0].id, second.clientId);
    assert.equal(res.body?.clients[0].device, deviceId("phone-2").slice(0, 12));
    assert.doesNotMatch(JSON.stringify(res.body), /token|ciphertext/i);

    const filtered = await rpc("adminListClients", { status: "waitlisted" });
    assert.equal(filtered.body?.clients.length, 0);
    assert.equal((await rpc("adminListClients", { status: "nope" })).status, 400);
  });

  it("Client detail shows the history but only whether a token exists", async () => {
    const { clientId } = await provisioned("phone-1");
    const res = await rpc("adminGetClient", { clientId });
    assert.equal(res.status, 200);
    assert.equal(res.body?.hasToken, true);
    assert.equal(res.body?.installs, 1);
    assert.doesNotMatch(JSON.stringify(res.body), /tokenCiphertext|"token"/);
    assert.equal((await rpc("adminGetClient", { clientId: "missing" })).status, 404);
  });

  it("pause and resume need a reason, change LogMeal and write audit with the admin as actor", async () => {
    const { clientId } = await provisioned("phone-1");
    const userId = (await clientDoc(clientId)).logmealUserId!;

    assert.equal((await rpc("adminSetStatus", { clientId, status: "paused" })).status, 400, "no reason");
    assert.equal((await rpc("adminSetStatus", { clientId, status: "waitlisted", reason: "nope" })).status, 400);

    broker.setNow(new Date("2026-11-26T13:00:00Z")); // after the provisioning record
    const paused = await rpc("adminSetStatus", { clientId, status: "paused", reason: "support request" });
    assert.equal(paused.status, 200);
    assert.equal(paused.body?.status, "paused");
    assert.equal(broker.fake.users.get(userId)?.enabled, false);
    assert.equal(paused.body?.history[0].action, "status_paused");
    assert.equal(paused.body?.history[0].reason, "support request");
    assert.match(paused.body?.history[0].actor, /^admin:/);

    broker.setNow(new Date("2026-11-26T14:00:00Z"));
    const resumed = await rpc("adminSetStatus", { clientId, status: "trial", reason: "resolved" });
    assert.equal(resumed.body?.status, "trial");
    assert.equal(broker.fake.users.get(userId)?.enabled, true);
  });

  it("Mark as test frees a pilot slot without touching LogMeal", async () => {
    const { clientId } = await provisioned("phone-1");
    const calls = broker.fake.calls.length;
    broker.setNow(new Date("2026-11-26T13:00:00Z"));
    const res = await rpc("adminSetTest", { clientId, isTest: true, reason: "owner's phone" });
    assert.equal(res.body?.isTest, true);
    assert.equal(res.body?.history[0].action, "marked_test");
    assert.equal(broker.fake.calls.length, calls);
    assert.deepEqual((await rpc("adminListClients", {})).body?.pilot, { used: 0, max: 5 });
  });

  it("the picture limit and the used count can be set; the status follows", async () => {
    const { clientId, idToken } = await provisioned("phone-1");
    await getFirestore().collection("clients").doc(clientId).update({ picturesUsed: 89 });
    await call(broker, "POST", "/v1/logmeal/picture", { idToken, body: { requestId: "request-0001" } });
    assert.equal((await clientDoc(clientId)).status, "trial_ended");
    const userId = (await clientDoc(clientId)).logmealUserId!;
    assert.equal(broker.fake.users.get(userId)?.enabled, false);

    assert.equal((await rpc("adminSetPictures", { clientId, pictureAllowance: 100, picturesUsed: 90 })).status, 400, "a reason is required");
    assert.equal((await rpc("adminSetPictures", { clientId, pictureAllowance: -1, picturesUsed: 0, reason: "nope" })).status, 400);
    assert.equal((await rpc("adminSetPictures", { clientId, pictureAllowance: 1.5, picturesUsed: 0, reason: "nope" })).status, 400);

    // More pictures than used: the ended trial reopens and the APIUser is enabled again.
    const raised = await rpc("adminSetPictures", { clientId, pictureAllowance: 100, picturesUsed: 90, reason: "pilot feedback" });
    assert.equal(raised.body?.status, "trial");
    assert.equal(raised.body?.pictureAllowance, 100);
    assert.equal(broker.fake.users.get(userId)?.enabled, true);
    assert.equal(raised.body?.history.find((h: { action: string }) => h.action === "pictures_set")?.reason, "pilot feedback");

    // The used count goes down, also on the device, so a reinstall doesn't bring it back.
    const reset = await rpc("adminSetPictures", { clientId, pictureAllowance: 90, picturesUsed: 0, reason: "new pilot round" });
    assert.equal(reset.body?.picturesUsed, 0);
    const device = (await refs(getFirestore()).device(deviceId("phone-1")).get()).data() as DeviceDoc;
    assert.equal(device.picturesUsed, 0);

    // No pictures left: the running trial ends and the APIUser is disabled.
    const ended = await rpc("adminSetPictures", { clientId, pictureAllowance: 5, picturesUsed: 5, reason: "end it" });
    assert.equal(ended.body?.status, "trial_ended");
    assert.equal(broker.fake.users.get(userId)?.enabled, false);
  });

  it("approving the waitlist needs a free slot; delete frees one", async () => {
    const pilot: string[] = [];
    for (let i = 1; i <= 5; i++) pilot.push((await provisioned(`phone-${i}`)).clientId);
    const waiting = await provisioned("phone-6");
    assert.equal(waiting.status, "waitlisted");

    const full = await rpc("adminApproveWaitlist", { clientId: waiting.clientId, reason: "let in" });
    assert.equal(full.status, 409);
    assert.equal(full.body?.error, "pilot_full");
    assert.equal((await rpc("adminApproveWaitlist", { clientId: pilot[0], reason: "let in" })).body?.error, "not_waitlisted");

    const userId = (await clientDoc(pilot[0]!)).logmealUserId!;
    assert.equal((await rpc("adminDeleteClient", { clientId: pilot[0], reason: "left the pilot" })).status, 204);
    assert.equal(await clientDoc(pilot[0]!), undefined);
    assert.equal(broker.fake.users.has(userId), false, "APIUser deleted");

    const approved = await rpc("adminApproveWaitlist", { clientId: waiting.clientId, reason: "slot free" });
    assert.equal(approved.status, 200);
    assert.equal(approved.body?.status, "trial");
    assert.equal(approved.body?.hasToken, true);
  });

  it("a waitlisted client without free pictures comes off the waitlist as Trial ended", async () => {
    const settings = getFirestore().collection("settings").doc("broker");
    await settings.set({ maxClients: 0 }, { merge: true });
    const waiting = await provisioned("phone-1");
    assert.equal(waiting.status, "waitlisted");
    await getFirestore().collection("clients").doc(waiting.clientId).update({ picturesUsed: 90 });

    // Approved by an admin: Trial ended at once, and no APIUser is created for it.
    await settings.set({ maxClients: 5 }, { merge: true });
    const approved = await rpc("adminApproveWaitlist", { clientId: waiting.clientId, reason: "slot free" });
    assert.equal(approved.body?.status, "trial_ended");
    assert.equal(approved.body?.logmealUserId, null);
    assert.equal(broker.fake.users.size, 0);

    // Raising the limit then reopens the trial with an APIUser.
    const granted = await rpc("adminSetPictures", { clientId: waiting.clientId, pictureAllowance: 95, picturesUsed: 90, reason: "pilot" });
    assert.equal(granted.body?.status, "trial");
    assert.equal(granted.body?.hasToken, true);
  });

  it("the automatic promotion of a waitlisted device without pictures also ends its trial", async () => {
    const settings = getFirestore().collection("settings").doc("broker");
    await settings.set({ maxClients: 0 }, { merge: true });
    const waiting = await provisioned("phone-1");
    await getFirestore().collection("clients").doc(waiting.clientId).update({ picturesUsed: 90 });
    await settings.set({ maxClients: 5 }, { merge: true });

    const again = await call(broker, "POST", "/v1/logmeal/provision", { idToken: waiting.idToken, body: { deviceId: deviceId("phone-1"), language: "eng", country: "RS" } });
    assert.equal(again.body?.status, "trial_ended");
    assert.deepEqual(again.body?.pictures, { used: 90, limit: 90 });
    assert.equal(broker.fake.users.get((await clientDoc(waiting.clientId)).logmealUserId!)?.enabled, false);
  });

  it("rejecting from the waitlist deletes the record but keeps the device counter", async () => {
    await getFirestore().collection("settings").doc("broker").set({ maxClients: 0 }, { merge: true });
    const waiting = await provisioned("phone-1");
    assert.equal(waiting.status, "waitlisted");
    assert.equal((await rpc("adminDeleteClient", { clientId: waiting.clientId, reason: "not in the pilot" })).status, 204);
    const audit = await getFirestore().collection("audit").where("clientId", "==", waiting.clientId).get();
    assert.ok(audit.docs.some((d) => d.get("action") === "waitlist_rejected"));
  });

  it("metrics are pilot totals per day and week, with test devices hidden or shown", async () => {
    const day = (d: string, test: boolean, extra: Partial<DailyMetrics> = {}): DailyMetrics => ({
      schema: 1,
      day: d,
      test,
      photoRecognitions: 4,
      recognitionFailures: 1,
      quickAdds: 2,
      highConfidence: 3,
      savedZeroEdit: 3,
      savedGramsEdited: 1,
      savedNameChanged: 0,
      recognitionLatencyMs: { p50: 1800, p95: 2900 },
      timeToLogSec: { p50: 14, p95: 41 },
      mealsLogged: 5,
      daysWith2PlusMealsLast7: 5,
      ...extra,
    });
    const db = getFirestore();
    await db.collection("metrics_daily").add(day("2026-11-23", false));
    await db.collection("metrics_daily").add(day("2026-11-24", false, { photoRecognitions: 0, recognitionFailures: 0, highConfidence: 0, daysWith2PlusMealsLast7: 1 }));
    await db.collection("metrics_daily").add(day("2026-11-24", true));
    await db.collection("metrics_daily").add(day("2026-12-01", false));

    const res = await rpc("adminGetMetrics", { from: "2026-11-23", to: "2026-11-30" });
    assert.equal(res.status, 200);
    assert.equal(res.body?.testReportsHidden, 1);
    assert.deepEqual(res.body?.days.map((d: { period: string }) => d.period), ["2026-11-23", "2026-11-24"]);
    assert.equal(res.body?.days[0].recognitionSuccessRate, 0.75);
    assert.equal(res.body?.days[1].recognitionSuccessRate, null, "no photos that day");
    assert.equal(res.body?.weeks.length, 1);
    assert.equal(res.body?.total.habitShare, 0.5);

    const withTest = await rpc("adminGetMetrics", { from: "2026-11-23", to: "2026-11-30", includeTest: true });
    assert.equal(withTest.body?.total.reports, 3);
    assert.equal((await rpc("adminGetMetrics", { from: "2026-12-01", to: "2026-11-01" })).status, 400);
  });

  it("aggregates weight percentiles by sample count and weeks start on Monday", () => {
    const base = { schema: 1, day: "2026-11-25", test: false, quickAdds: 0, highConfidence: 0, savedZeroEdit: 0, savedGramsEdited: 0, savedNameChanged: 0, timeToLogSec: { p50: 10, p95: 20 }, mealsLogged: 1, daysWith2PlusMealsLast7: 0, recognitionFailures: 0 };
    const row = aggregate("x", [
      { ...base, photoRecognitions: 1, recognitionLatencyMs: { p50: 1000, p95: 2000 } },
      { ...base, photoRecognitions: 3, recognitionLatencyMs: { p50: 2000, p95: 4000 } },
    ]);
    assert.deepEqual(row.latencyMs, { p50: 1750, p95: 3500 });
    assert.equal(row.zeroEditRate, null);
    assert.equal(row.recognitionQuality, null, "older reports carry no confidence");
    const quality = aggregate("q", [
      { ...base, photoRecognitions: 2, confidencePctSum: 170, confidenceResults: 2 },
      { ...base, photoRecognitions: 1, confidencePctSum: 50, confidenceResults: 1 },
    ]);
    assert.ok(Math.abs((quality.recognitionQuality ?? 0) - 0.7333) < 0.001, "averaged over all pictures, not per report");
    assert.equal(weekOf("2026-11-29"), "2026-11-23");
    assert.equal(weekOf("2026-11-23"), "2026-11-23");
  });
});
