import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

// `npm run dev` talks to the local emulators (broker `npm run dev`): the broker's admin functions
// through the same `/api` path that Firebase Hosting rewrites to the `api` function.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      "/api": { target: "http://127.0.0.1:5001", rewrite: (path) => `/demo-snackshot/europe-west3/api${path}` },
    },
  },
  build: { outDir: "dist", sourcemap: false },
});
