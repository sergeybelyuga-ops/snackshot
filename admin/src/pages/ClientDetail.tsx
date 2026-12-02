import { type ReactNode, useState } from "react";
import { type AdminApi, type ClientDetail, type ClientStatus, STATUS_LABEL } from "../api.ts";
import { href } from "../route.ts";
import { ActionDialog, dateTime, ErrorNote, StatusBadge, useLoad } from "../ui.tsx";

type Action =
  | { kind: "status"; to: ClientStatus; label: string; danger?: boolean; text: string }
  | { kind: "test" }
  | { kind: "pictures" }
  | { kind: "delete" };

/** Client detail (doc 11 §8.1): the record, its audit history and the admin actions. */
export function ClientDetailPage({ api, clientId }: { api: AdminApi; clientId: string }) {
  const { data: client, error, setData } = useLoad(() => api.getClient(clientId), [clientId]);
  const [action, setAction] = useState<Action | null>(null);
  const [deleted, setDeleted] = useState(false);

  if (deleted) {
    return (
      <section className="card">
        <h1>Client deleted</h1>
        <p>The APIUser and the record are gone and the pilot place is free. The device keeps its picture count.</p>
        <a className="button" href={href({ page: "clients" })}>
          Back to Clients
        </a>
      </section>
    );
  }
  if (error) {
    return (
      <section>
        <a href={href({ page: "clients" })}>← Clients</a>
        <ErrorNote error={error} />
      </section>
    );
  }
  if (!client) return <p className="muted">Loading…</p>;

  const open = client.status !== "cancelled" && client.status !== "provisioning";
  const left = client.pictureAllowance - client.picturesUsed;
  const enabled = client.status === "trial" || client.status === "active";

  return (
    <section>
      <a href={href({ page: "clients" })}>← Clients</a>
      <div className="page-head">
        <h1 className="mono">{client.id}</h1>
        <StatusBadge status={client.status} />
        {client.isTest && <span className="tag">test</span>}
      </div>

      <div className="grid">
        <div className="card">
          <h2>Client</h2>
          <dl>
            <Row label="Status reason">{client.statusReason}</Row>
            <Row label="Status since">{dateTime(client.statusChangedAt)}</Row>
            <Row label="Pictures">
              {client.picturesUsed} of {client.pictureAllowance} used · {Math.max(left, 0)} left
            </Row>
            <Row label="LogMeal user">{client.logmealUserId ?? "none"}</Row>
            <Row label="Token">
              {client.hasToken ? "stored" : "none"} · version {client.tokenVersion}
            </Row>
            <Row label="Device (hashed)">
              <span className="mono">{client.device}…</span> · {client.installs} {client.installs === 1 ? "install" : "installs"}
            </Row>
            <Row label="Locale">
              {client.language} · {client.country}
            </Row>
            <Row label="Created">{dateTime(client.createdAt)}</Row>
            {client.waitlistedAt && <Row label="Waitlisted">{dateTime(client.waitlistedAt)}</Row>}
          </dl>
          {client.logmealPending && <p className="warn">A LogMeal change is pending; the hourly job retries it.</p>}
        </div>

        <div className="card">
          <h2>Actions</h2>
          {!open ? (
            <p className="muted">A {STATUS_LABEL[client.status].toLowerCase()} client can't be changed.</p>
          ) : (
            <div className="action-list">
              {enabled && (
                <button className="button" onClick={() => setAction({ kind: "status", to: "paused", label: "Pause", text: "AI recognition stops for this client: the APIUser is disabled in LogMeal. Quick add keeps working." })}>
                  Pause
                </button>
              )}
              {(client.status === "paused" || client.status === "suspended") && (
                <button
                  className="button"
                  disabled={left <= 0}
                  title={left <= 0 ? "No free pictures left: change pictures first" : undefined}
                  onClick={() => setAction({ kind: "status", to: "trial", label: "Resume", text: "The client goes back to the free trial and the APIUser is enabled again." })}
                >
                  Resume
                </button>
              )}
              {client.status === "waitlisted" && (
                <button className="button button-primary" onClick={() => setAction({ kind: "status", to: "trial", label: "Approve", text: "The client gets a LogMeal APIUser and starts the free trial, if a pilot place is free." })}>
                  Approve from waitlist
                </button>
              )}
              {client.status !== "suspended" && client.status !== "waitlisted" && (
                <button className="button" onClick={() => setAction({ kind: "status", to: "suspended", label: "Suspend", text: "For abuse or review: the APIUser is disabled until an admin resumes it." })}>
                  Suspend
                </button>
              )}
              {client.status !== "waitlisted" && (
                <button className="button" onClick={() => setAction({ kind: "pictures" })}>
                  Change pictures
                </button>
              )}
              <button className="button" onClick={() => setAction({ kind: "test" })}>
                {client.isTest ? "Unmark as test" : "Mark as test"}
              </button>
              {client.status !== "waitlisted" && (
                <button
                  className="button button-danger"
                  onClick={() => setAction({ kind: "status", to: "cancelled", label: "Cancel access", danger: true, text: "Final: the LogMeal APIUser is deleted and the token wiped. The record stays for the audit log." })}
                >
                  Cancel access
                </button>
              )}
              <button className="button button-danger" onClick={() => setAction({ kind: "delete" })}>
                Delete client
              </button>
            </div>
          )}
          {!open && (
            <div className="action-list">
              <button className="button button-danger" onClick={() => setAction({ kind: "delete" })}>
                Delete record
              </button>
            </div>
          )}
        </div>
      </div>

      <div className="card">
        <h2>History</h2>
        {client.history.length === 0 ? (
          <p className="muted">No audit records.</p>
        ) : (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>When</th>
                  <th>Action</th>
                  <th>By</th>
                  <th>Reason</th>
                  <th>Change</th>
                </tr>
              </thead>
              <tbody>
                {client.history.map((h, i) => (
                  <tr key={i}>
                    <td className="small">{dateTime(h.at)}</td>
                    <td>{h.action.replaceAll("_", " ")}</td>
                    <td className="mono small">{h.actor}</td>
                    <td className="small">{h.reason}</td>
                    <td className="small">{change(h.before, h.after)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {action && <Dialog api={api} client={client} action={action} onDone={setData} onDeleted={() => setDeleted(true)} onClose={() => setAction(null)} />}
    </section>
  );
}

function Row({ label, children }: { label: string; children: ReactNode }) {
  return (
    <>
      <dt>{label}</dt>
      <dd>{children}</dd>
    </>
  );
}

/** "status: trial → paused · picturesUsed: 3 → 0" for the audit fields that changed. */
function change(before: Record<string, unknown> | null, after: Record<string, unknown> | null): string {
  if (!before) return "created";
  if (!after) return "deleted";
  const keys = new Set([...Object.keys(before), ...Object.keys(after)]);
  return [...keys]
    .filter((k) => k !== "statusReason" && JSON.stringify(before[k]) !== JSON.stringify(after[k]))
    .map((k) => `${k}: ${String(before[k] ?? "—")} → ${String(after[k] ?? "—")}`)
    .join(" · ");
}

function Dialog(props: { api: AdminApi; client: ClientDetail; action: Action; onDone: (c: ClientDetail) => void; onDeleted: () => void; onClose: () => void }) {
  const { api, client, action } = props;
  const [allowance, setAllowance] = useState(client.pictureAllowance);
  const [used, setUsed] = useState(client.picturesUsed);
  const count = (value: string) => Math.min(10_000, Math.max(0, Math.floor(Number(value) || 0)));
  const id = <code>{client.id}</code>;

  switch (action.kind) {
    case "status":
      return (
        <ActionDialog
          title={`${action.label} ${client.id}?`}
          description={<p>{action.text}</p>}
          confirmLabel={action.label}
          danger={action.danger}
          onConfirm={async (reason) => props.onDone(await api.setStatus(client.id, action.to, reason))}
          onClose={props.onClose}
        />
      );
    case "test":
      return (
        <ActionDialog
          title={client.isTest ? "Unmark as test?" : "Mark as test?"}
          description={
            <p>
              {client.isTest
                ? <>Client {id} will count in the pilot again and its metrics won't be marked as test.</>
                : <>Client {id} stops taking a pilot place and its metrics are marked as test. For the test APIUser and the owner's devices.</>}
            </p>
          }
          confirmLabel={client.isTest ? "Unmark" : "Mark as test"}
          onConfirm={async (reason) => props.onDone(await api.setTest(client.id, !client.isTest, reason))}
          onClose={props.onClose}
        />
      );
    case "pictures": {
      const left = allowance - used;
      const changed = allowance !== client.pictureAllowance || used !== client.picturesUsed;
      return (
        <ActionDialog
          title="Change pictures"
          description={
            <p>
              Sets the free-picture limit and the pictures used to these values. The device keeps the used count, so a reinstall gets the same number. With pictures left an ended trial goes back to
              Trial; with none left the trial ends.
            </p>
          }
          confirmLabel="Save"
          disabled={!changed}
          onConfirm={async (reason) => props.onDone(await api.setPictures(client.id, allowance, used, reason))}
          onClose={props.onClose}
        >
          <div className="field-row">
            <label className="field">
              <span>Picture limit</span>
              <input type="number" min={0} max={10000} value={allowance} onChange={(e) => setAllowance(count(e.target.value))} />
            </label>
            <label className="field">
              <span>Pictures used</span>
              <input type="number" min={0} max={10000} value={used} onChange={(e) => setUsed(count(e.target.value))} />
            </label>
          </div>
          <p className={left > 0 ? "muted" : "warn"}>{left > 0 ? `${left} pictures left after saving.` : "No pictures left after saving: the trial ends."}</p>
        </ActionDialog>
      );
    }
    case "delete":
      return (
        <ActionDialog
          title={`Delete ${client.id}?`}
          description={<p>The LogMeal APIUser and the client record are deleted, which frees a pilot place. The device keeps its picture count, so a reinstall doesn't get a new trial.</p>}
          confirmLabel="Delete"
          danger
          onConfirm={async (reason) => {
            await api.deleteClient(client.id, reason);
            props.onDeleted();
          }}
          onClose={props.onClose}
        />
      );
  }
}
