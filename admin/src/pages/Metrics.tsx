import { useState } from "react";
import type { AdminApi, MetricsRow, Percentiles } from "../api.ts";
import { ErrorNote, useLoad } from "../ui.tsx";

const isoDay = (d: Date) => d.toISOString().slice(0, 10);
const daysAgo = (n: number) => isoDay(new Date(Date.now() - n * 86_400_000));

const pct = (v: number | null) => (v === null ? "—" : `${Math.round(v * 100)} %`);
const ms = (v: Percentiles | null) => (v ? `${(v.p50 / 1000).toFixed(1)} s / ${(v.p95 / 1000).toFixed(1)} s` : "—");
const sec = (v: Percentiles | null) => (v ? `${v.p50} s / ${v.p95} s` : "—");

/**
 * Metrics (WBS §6.4): pilot totals per day or week, never per record. Test devices are hidden
 * unless asked for. The app starts sending daily reports with WBS 10.
 */
export function MetricsPage({ api }: { api: AdminApi }) {
  const [from, setFrom] = useState(daysAgo(27));
  const [to, setTo] = useState(daysAgo(0));
  const [includeTest, setIncludeTest] = useState(false);
  const [by, setBy] = useState<"days" | "weeks">("days");
  const { data, error, reload } = useLoad(() => api.getMetrics(from, to, includeTest), [from, to, includeTest]);
  const rows = data ? data[by] : [];

  return (
    <section>
      <div className="page-head">
        <h1>Metrics</h1>
        <span className="spacer" />
        <button className="button" onClick={reload}>
          Refresh
        </button>
      </div>
      <div className="toolbar">
        <label className="field-inline">
          <span>From</span>
          <input type="date" value={from} max={to} onChange={(e) => e.target.value && setFrom(e.target.value)} />
        </label>
        <label className="field-inline">
          <span>To</span>
          <input type="date" value={to} min={from} onChange={(e) => e.target.value && setTo(e.target.value)} />
        </label>
        <div className="segmented" role="group" aria-label="Group by">
          <button aria-pressed={by === "days"} onClick={() => setBy("days")}>
            Per day
          </button>
          <button aria-pressed={by === "weeks"} onClick={() => setBy("weeks")}>
            Per week
          </button>
        </div>
        <label className="check">
          <input type="checkbox" checked={includeTest} onChange={(e) => setIncludeTest(e.target.checked)} />
          Show test devices
        </label>
      </div>
      <ErrorNote error={error} />
      {!data && !error && <p className="muted">Loading…</p>}
      {data && (
        <>
          <div className="tiles">
            <Tile label="Recognition quality (avg confidence)" value={pct(data.total.recognitionQuality)} />
            <Tile label="Recognition success" value={pct(data.total.recognitionSuccessRate)} />
            <Tile label="Latency p50 / p95" value={ms(data.total.latencyMs)} />
            <Tile label="Zero-Edit rate" value={pct(data.total.zeroEditRate)} />
            <Tile label="4+ habit days" value={pct(data.total.habitShare)} />
            <Tile label="Time-to-log p50 / p95" value={sec(data.total.timeToLogSec)} />
            <Tile label="Quick add share" value={pct(data.total.quickAddShare)} />
          </div>
          <p className="muted small">
            {data.total.reports} daily reports · {data.total.photoRecognitions} photo recognitions · {data.total.mealsLogged} meals
            {!includeTest && data.testReportsHidden > 0 ? ` · ${data.testReportsHidden} test reports hidden` : ""}
          </p>
          {rows.length === 0 ? (
            <p className="muted">No reports in this period. The app sends one anonymous report per day once product metrics ship (WBS 10).</p>
          ) : (
            <MetricsTable rows={rows} weeks={by === "weeks"} />
          )}
        </>
      )}
    </section>
  );
}

function Tile({ label, value }: { label: string; value: string }) {
  return (
    <div className="tile">
      <div className="muted small">{label}</div>
      <div className="tile-value">{value}</div>
    </div>
  );
}

function MetricsTable({ rows, weeks }: { rows: MetricsRow[]; weeks: boolean }) {
  return (
    <div className="table-wrap">
      <table>
        <thead>
          <tr>
            <th>{weeks ? "Week of" : "Day"}</th>
            <th className="num">Reports</th>
            <th className="num">Photos</th>
            <th className="num">Quality</th>
            <th className="num">Success</th>
            <th className="num">Latency p50 / p95</th>
            <th className="num">Zero-Edit</th>
            <th className="num">4+ habit days</th>
            <th className="num">Time-to-log</th>
            <th className="num">Quick add</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r.period}>
              <td>{r.period}</td>
              <td className="num">{r.reports}</td>
              <td className="num">{r.photoRecognitions}</td>
              <td className="num">{pct(r.recognitionQuality)}</td>
              <td className="num">{pct(r.recognitionSuccessRate)}</td>
              <td className="num">{ms(r.latencyMs)}</td>
              <td className="num">{pct(r.zeroEditRate)}</td>
              <td className="num">{pct(r.habitShare)}</td>
              <td className="num">{sec(r.timeToLogSec)}</td>
              <td className="num">{pct(r.quickAddShare)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
