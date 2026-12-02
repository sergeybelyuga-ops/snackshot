import { type ReactNode, useEffect, useRef, useState } from "react";
import { ApiError, type ClientStatus, STATUS_LABEL } from "./api.ts";

export function StatusBadge({ status }: { status: ClientStatus }) {
  return <span className={`badge badge-${status}`}>{STATUS_LABEL[status]}</span>;
}

export const dateTime = (iso: string | null) => (iso ? new Date(iso).toLocaleString(undefined, { dateStyle: "medium", timeStyle: "short" }) : "—");

/** A readable message for a failed admin call. */
export function errorText(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.code === "pilot_full") return "No pilot place is free. Delete or mark a client as test first.";
    if (error.code === "client_busy") return "Another change to this client is finishing. Try again in a moment.";
    if (error.code === "logmeal_unavailable") return "LogMeal didn't answer. Nothing was changed; try again later.";
    return error.message;
  }
  return "Something went wrong. Check the connection and try again.";
}

export function ErrorNote({ error }: { error: unknown }) {
  if (!error) return null;
  return (
    <p className="error" role="alert">
      {errorText(error)}
    </p>
  );
}

/**
 * Every admin action asks for a reason and a confirmation (doc 11 §8.1). [onConfirm] gets the
 * reason; an error keeps the dialog open and shows why.
 */
export function ActionDialog(props: {
  title: string;
  description: ReactNode;
  confirmLabel: string;
  danger?: boolean;
  /** Keeps Confirm disabled, for example while nothing was changed. */
  disabled?: boolean;
  children?: ReactNode;
  onConfirm: (reason: string) => Promise<void>;
  onClose: () => void;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  useEffect(() => {
    ref.current?.showModal();
  }, []);
  const valid = reason.trim().length >= 3 && !props.disabled;

  return (
    <dialog ref={ref} className="dialog" onClose={props.onClose} aria-labelledby="dialog-title">
      <form
        method="dialog"
        onSubmit={async (e) => {
          e.preventDefault();
          if (!valid || busy) return;
          setBusy(true);
          setError(null);
          try {
            await props.onConfirm(reason.trim());
            ref.current?.close();
          } catch (err) {
            setError(err);
          } finally {
            setBusy(false);
          }
        }}
      >
        <h2 id="dialog-title">{props.title}</h2>
        <div className="dialog-text">{props.description}</div>
        {props.children}
        <label className="field">
          <span>Reason, required (kept in the audit log)</span>
          <input value={reason} onChange={(e) => setReason(e.target.value)} maxLength={200} required minLength={3} autoFocus />
        </label>
        <ErrorNote error={error} />
        <div className="dialog-actions">
          <button type="button" className="button" onClick={() => ref.current?.close()}>
            Cancel
          </button>
          <button type="submit" className={`button ${props.danger ? "button-danger" : "button-primary"}`} disabled={!valid || busy}>
            {busy ? "Working…" : props.confirmLabel}
          </button>
        </div>
      </form>
    </dialog>
  );
}

/** Loads with [load] when [deps] change; [reload] runs it again. */
export function useLoad<T>(load: () => Promise<T>, deps: unknown[]) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [version, setVersion] = useState(0);
  useEffect(() => {
    let live = true;
    setError(null);
    load().then(
      (value) => live && setData(value),
      (err) => live && setError(err),
    );
    return () => {
      live = false;
    };
  }, [...deps, version]);
  return { data, error, setData, reload: () => setVersion((v) => v + 1) };
}
