import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { App } from "./App.tsx";
import { startFirebase } from "./firebase.ts";
import "./styles.css";

const root = createRoot(document.getElementById("root")!);
startFirebase()
  .then((firebase) =>
    root.render(
      <StrictMode>
        <App firebase={firebase} />
      </StrictMode>,
    ),
  )
  .catch(() => root.render(<p className="page">The console couldn't load its Firebase configuration.</p>));
