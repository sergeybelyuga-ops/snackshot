import { useState } from "react";
import { type AdminApi, type ClientStatus, type ClientSummary, STATUS_LABEL } from "../api.ts";
import { href } from "../route.ts";
import { dateTime, ErrorNote, StatusBadge, useLoad } from "../ui.tsx";

const FILTERS: (ClientStatus | "all")[] = ["all", "trial", "trial_ended", "active", "paused", "suspended", "waitlisted", "cancelled"];

/** Clients (doc 11 §8.1): anonymous, so the table shows IDs and the hashed device only. */
export function ClientsPage({ api }: { api: AdminApi }) {
  const [filter, setFilter] = useState<ClientStatus | "all">("all");
  const [search, setSearch] = useState("");
  const { data, error, reload } = useLoad(() => api.listClients(filter === "all" ? undefined : filter), [filter]);
  const q = search.trim().toLowerCase();
  const rows = (data?.clients ?? []).filter((c) => !q || c.id.toLowerCase().includes(q) || c.device.includes(q) || String(c.logmealUserId ?? "").includes(q));

  return (
    <section>
      <div className="page-head">
        <h1>Clients</h1>
        {data && (
          <span className="pill" title="Clients holding a pilot place; test clients don't count">
            Pilot places: {data.pilot.used} of {data.pilot.max}
          </span>
        )}
        <span className="spacer" />
        <button className="button" onClick={reload}>
          Refresh
        </button>
      </div>
      <div className="toolbar">
        <label className="field-inline">
          <span>Status</span>
          <select value={filter} onChange={(e) => setFilter(e.target.value as ClientStatus | "all")}>
            {FILTERS.map((f) => (
              <option key={f} value={f}>
                {f === "all" ? "All" : STATUS_LABEL[f]}
              </option>
            ))}
          </select>
        </label>
        <input className="search" type="search" placeholder="Client ID, device or LogMeal user" value={search} onChange={(e) => setSearch(e.target.value)} />
      </div>
      <ErrorNote error={error} />
      {!data && !error && <p className="muted">Loading…</p>}
      {data && rows.length === 0 && <p className="muted">No clients{filter === "all" ? " yet" : " with this status"}.</p>}
      {rows.length > 0 && <ClientTable rows={rows} />}
    </section>
  );
}

function ClientTable({ rows }: { rows: ClientSummary[] }) {
  return (
    <div className="table-wrap">
      <table>
        <thead>
          <tr>
            <th>Client</th>
            <th>Status</th>
            <th className="num">Pictures</th>
            <th>Device</th>
            <th>LogMeal user</th>
            <th>Locale</th>
            <th>Created</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((c) => (
            <tr key={c.id}>
              <td>
                <a href={href({ page: "client", id: c.id })} className="mono">
                  {c.id}
                </a>
                {c.isTest && <span className="tag">test</span>}
              </td>
              <td>
                <StatusBadge status={c.status} />
                <div className="muted small">{c.statusReason}</div>
                {c.logmealPending && <div className="warn small">LogMeal change pending</div>}
              </td>
              <td className="num">
                {c.picturesUsed} / {c.pictureAllowance}
              </td>
              <td className="mono small">{c.device}…</td>
              <td className="mono small">{c.logmealUserId ?? "—"}</td>
              <td className="small">
                {c.language} · {c.country}
              </td>
              <td className="small">{dateTime(c.createdAt)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
