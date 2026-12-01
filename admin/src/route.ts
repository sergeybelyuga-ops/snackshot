import { useEffect, useState } from "react";

/** Hash routes: `#/clients`, `#/clients/<id>`, `#/waitlist`, `#/metrics`. Hosting serves index.html for all. */
export type Route = { page: "clients" } | { page: "client"; id: string } | { page: "waitlist" } | { page: "metrics" };

export function parse(hash: string): Route {
  const [, page, id] = hash.replace(/^#/, "").split("/");
  if (page === "clients" && id) return { page: "client", id: decodeURIComponent(id) };
  if (page === "waitlist") return { page: "waitlist" };
  if (page === "metrics") return { page: "metrics" };
  return { page: "clients" };
}

export const href = (route: Route) => (route.page === "client" ? `#/clients/${encodeURIComponent(route.id)}` : `#/${route.page}`);

export function useRoute(): Route {
  const [route, setRoute] = useState(() => parse(location.hash));
  useEffect(() => {
    const onChange = () => setRoute(parse(location.hash));
    window.addEventListener("hashchange", onChange);
    return () => window.removeEventListener("hashchange", onChange);
  }, []);
  return route;
}
