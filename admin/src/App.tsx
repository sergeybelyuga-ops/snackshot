import { GoogleAuthProvider, onIdTokenChanged, signInWithEmailAndPassword, signInWithPopup, signOut, type User } from "firebase/auth";
import { useEffect, useMemo, useState } from "react";
import { adminApi } from "./api.ts";
import type { Firebase } from "./firebase.ts";
import { ClientDetailPage } from "./pages/ClientDetail.tsx";
import { ClientsPage } from "./pages/Clients.tsx";
import { MetricsPage } from "./pages/Metrics.tsx";
import { WaitlistPage } from "./pages/Waitlist.tsx";
import { href, useRoute } from "./route.ts";
import { ErrorNote } from "./ui.tsx";

type Session = { user: User; admin: boolean } | null | undefined;

/** The console: Google sign-in for admins only (custom claim `admin: true`, doc 11 §8.1). */
export function App({ firebase }: { firebase: Firebase }) {
  const [session, setSession] = useState<Session>(undefined);
  const api = useMemo(() => adminApi(firebase), [firebase]);
  const route = useRoute();

  useEffect(
    () =>
      onIdTokenChanged(firebase.auth, async (user) => {
        if (!user) return setSession(null);
        const token = await user.getIdTokenResult();
        setSession({ user, admin: token.claims.admin === true });
      }),
    [firebase],
  );

  if (session === undefined) return <p className="page muted">Loading…</p>;
  if (session === null) return <SignIn firebase={firebase} />;

  const env = firebase.local ? "Local emulators" : firebase.projectId === "snackshot-prod" ? "Production" : firebase.projectId;
  return (
    <>
      <header className="topbar">
        <strong className="brand">Snackshot admin</strong>
        <span className={`env ${firebase.projectId === "snackshot-prod" ? "env-prod" : ""}`}>{env}</span>
        {session.admin && (
          <nav aria-label="Sections">
            <a href={href({ page: "clients" })} aria-current={route.page === "clients" || route.page === "client" ? "page" : undefined}>
              Clients
            </a>
            <a href={href({ page: "waitlist" })} aria-current={route.page === "waitlist" ? "page" : undefined}>
              Waitlist
            </a>
            <a href={href({ page: "metrics" })} aria-current={route.page === "metrics" ? "page" : undefined}>
              Metrics
            </a>
          </nav>
        )}
        <span className="spacer" />
        <span className="muted user">{session.user.email}</span>
        <button className="button" onClick={() => signOut(firebase.auth)}>
          Sign out
        </button>
      </header>
      <main className="page">
        {!session.admin ? (
          <NotAdmin email={session.user.email} onRetry={() => session.user.getIdToken(true)} />
        ) : route.page === "client" ? (
          <ClientDetailPage api={api} clientId={route.id} />
        ) : route.page === "waitlist" ? (
          <WaitlistPage api={api} />
        ) : route.page === "metrics" ? (
          <MetricsPage api={api} />
        ) : (
          <ClientsPage api={api} />
        )}
      </main>
    </>
  );
}

function SignIn({ firebase }: { firebase: Firebase }) {
  const [error, setError] = useState<unknown>(null);
  const [email, setEmail] = useState("admin@example.com");
  const [password, setPassword] = useState("admin-password");
  return (
    <main className="signin">
      <h1>Snackshot admin</h1>
      <p className="muted">For the Snackshot owner only. Users are anonymous; this console never shows names, e-mails or LogMeal tokens.</p>
      <button className="button button-primary" onClick={() => signInWithPopup(firebase.auth, new GoogleAuthProvider()).catch(setError)}>
        Sign in with Google
      </button>
      {firebase.local && (
        // The seed admin of the emulators (`npm run seed`); there is no password sign-in in the cloud.
        <form
          className="local-signin"
          onSubmit={(e) => {
            e.preventDefault();
            signInWithEmailAndPassword(firebase.auth, email, password).catch(setError);
          }}
        >
          <p className="muted">Emulator only: the seed admin.</p>
          <input aria-label="E-mail" value={email} onChange={(e) => setEmail(e.target.value)} />
          <input aria-label="Password" type="password" value={password} onChange={(e) => setPassword(e.target.value)} />
          <button className="button">Sign in</button>
        </form>
      )}
      <ErrorNote error={error} />
    </main>
  );
}

function NotAdmin({ email, onRetry }: { email: string | null; onRetry: () => void }) {
  return (
    <section className="card">
      <h1>This account isn't an admin</h1>
      <p>
        {email} is signed in but has no admin access. The owner grants it once with
        <code> node broker/scripts/set-admin.ts --project &lt;project&gt; --email &lt;address&gt;</code>.
      </p>
      <button className="button" onClick={onRetry}>
        Check again
      </button>
    </section>
  );
}
