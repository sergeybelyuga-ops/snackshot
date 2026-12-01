import { useState } from "react";
import type { AdminApi, ClientSummary } from "../api.ts";
import { href } from "../route.ts";
import { ActionDialog, dateTime, ErrorNote, useLoad } from "../ui.tsx";

/** Waitlist (doc 11 §8.1): devices waiting for a pilot place, first AI attempt first. */
export function WaitlistPage({ api }: { api: AdminApi }) {
  const { data, error, reload } = useLoad(() => api.listClients("waitlisted"), []);
  const [dialog, setDialog] = useState<{ client: ClientSummary; approve: boolean } | null>(null);
  const waiting = [...(data?.clients ?? [])].sort((a, b) => (a.waitlistedAt ?? "").localeCompare(b.waitlistedAt ?? ""));
  const full = data ? data.pilot.used >= data.pilot.max : false;

  return (
    <section>
      <div className="page-head">
        <h1>Waitlist</h1>
        {data && (
          <span className={`pill ${full ? "pill-warn" : ""}`}>
            Pilot places: {data.pilot.used} of {data.pilot.max}
            {full ? " · full" : ""}
          </span>
        )}
        <span className="spacer" />
        <button className="button" onClick={reload}>
          Refresh
        </button>
      </div>
      <ErrorNote error={error} />
      {!data && !error && <p className="muted">Loading…</p>}
      {data && waiting.length === 0 && <p className="muted">Nobody is waiting.</p>}
      {waiting.length > 0 && (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th className="num">#</th>
                <th>Client</th>
                <th>Device</th>
                <th>Waiting since</th>
                <th>Locale</th>
                <th aria-label="Actions" />
              </tr>
            </thead>
            <tbody>
              {waiting.map((c, i) => (
                <tr key={c.id}>
                  <td className="num">{i + 1}</td>
                  <td>
                    <a href={href({ page: "client", id: c.id })} className="mono">
                      {c.id}
                    </a>
                  </td>
                  <td className="mono small">{c.device}…</td>
                  <td className="small">{dateTime(c.waitlistedAt)}</td>
                  <td className="small">
                    {c.language} · {c.country}
                  </td>
                  <td className="actions">
                    <button className="button button-primary" disabled={full} title={full ? "No pilot place is free" : undefined} onClick={() => setDialog({ client: c, approve: true })}>
                      Approve
                    </button>
                    <button className="button button-danger" onClick={() => setDialog({ client: c, approve: false })}>
                      Reject
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {dialog && (
        <ActionDialog
          title={dialog.approve ? "Approve from the waitlist?" : "Reject from the waitlist?"}
          description={
            dialog.approve ? (
              <p>
                Client <code>{dialog.client.id}</code> gets a LogMeal APIUser and starts the free trial. The app turns AI on at its next status check.
              </p>
            ) : (
              <p>
                The waitlist entry of <code>{dialog.client.id}</code> is deleted. The device keeps its picture count; if the app tries AI again it joins the waitlist anew.
              </p>
            )
          }
          confirmLabel={dialog.approve ? "Approve" : "Reject"}
          danger={!dialog.approve}
          onConfirm={async (reason) => {
            if (dialog.approve) await api.approveWaitlist(dialog.client.id, reason);
            else await api.deleteClient(dialog.client.id, reason);
            reload();
          }}
          onClose={() => setDialog(null)}
        />
      )}
    </section>
  );
}
