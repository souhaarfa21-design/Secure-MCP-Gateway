import { useCallback, useEffect, useState } from "react";
import { adminGet, type Alert } from "./adminApi";

type Load = { state: "loading" } | { state: "ok"; items: Alert[] } | { state: "error"; message: string };

const TYPE_LABEL: Record<Alert["type"], string> = {
  DENIALS: "Repeated denials",
  LEAK: "Large data read",
  INJECTION: "Prompt injection",
};

/**
 * Alerts page (week 3 Tue, Person B). Refreshes every 15 s, so a burst of denials
 * shows up here within ~45 s (the gateway's check runs every 30 s).
 */
export function Alerts({ gatewayUrl, token, onExpired }: { gatewayUrl: string; token: string; onExpired: () => void }) {
  const [openOnly, setOpenOnly] = useState(true);
  const [load, setLoad] = useState<Load>({ state: "loading" });
  const [notice, setNotice] = useState("");

  const refresh = useCallback(async () => {
    try {
      setLoad({ state: "ok", items: await adminGet<Alert[]>(gatewayUrl, token, `/api/admin/alerts?open=${openOnly}`, onExpired) });
    } catch (e) {
      setLoad({ state: "error", message: e instanceof Error ? e.message : "Could not load alerts." });
    }
  }, [gatewayUrl, token, openOnly, onExpired]);

  useEffect(() => {
    void refresh();
    const t = setInterval(() => void refresh(), 15_000);
    return () => clearInterval(t);
  }, [refresh]);

  async function acknowledge(id: number) {
    setNotice("");
    try {
      const res = await fetch(`${gatewayUrl}/api/admin/alerts/${id}/ack`, { method: "POST", headers: { Authorization: `Bearer ${token}` } });
      if (res.status === 401) { onExpired(); return; }
      if (!res.ok) { setNotice(`The gateway answered HTTP ${res.status}.`); return; }
      setNotice(`Alert #${id} acknowledged.`);
      await refresh();
    } catch {
      setNotice("The gateway is not reachable on port 8080.");
    }
  }

  return (
      <div className="approvals">
        <div className="approvals-head">
          <p>Things a human should look at: someone probing for permissions, a suspiciously large read, or a ticket that tries to give the agent orders.</p>
          <div className="filters" role="group" aria-label="Show">
            <button type="button" className={openOnly ? "on" : ""} aria-pressed={openOnly} onClick={() => setOpenOnly(true)}>Open</button>
            <button type="button" className={!openOnly ? "on" : ""} aria-pressed={!openOnly} onClick={() => setOpenOnly(false)}>All</button>
            <button type="button" onClick={() => void refresh()}>Refresh</button>
          </div>
        </div>
        {notice && <p className="notice" role="status">{notice}</p>}
        {load.state === "loading" && <p className="muted">Loading…</p>}
        {load.state === "error" && <p className="login-error" role="alert">{load.message}</p>}
        {load.state === "ok" && load.items.length === 0 && <p className="muted">No {openOnly ? "open " : ""}alerts.</p>}
        {load.state === "ok" && load.items.map((a) => (
            <article key={a.id} className={`action alert-${a.severity.toLowerCase()}`}>
              <header>
                <strong>#{a.id} · {TYPE_LABEL[a.type]}</strong>
                <span className={`status sev-${a.severity.toLowerCase()}`}>{a.severity === "HIGH" ? "▲ " : "● "}{a.severity}</span>
              </header>
              <dl>
                <dt>When</dt><dd>{new Date(a.createdAt).toLocaleString()}</dd>
                {a.username && <><dt>User</dt><dd>{a.username}{a.agent ? ` via ${a.agent}` : ""}</dd></>}
                {a.tool && <><dt>Tool</dt><dd>{a.tool}</dd></>}
                {a.acknowledgedBy && <><dt>Seen by</dt><dd>{a.acknowledgedBy} · {a.acknowledgedAt && new Date(a.acknowledgedAt).toLocaleString()}</dd></>}
              </dl>
              {/* plain text: details may quote attacker-written ticket text */}
              <pre className="body">{a.details}</pre>
              {!a.acknowledgedAt && (
                  <div className="decide">
                    <button type="button" className="approve" onClick={() => void acknowledge(a.id)}>Mark as seen</button>
                  </div>
              )}
            </article>
        ))}
      </div>
  );
}
