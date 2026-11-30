import { useCallback, useEffect, useState } from "react";

// Same shape as the gateway's PendingAction record (GET /api/approvals)
export type ActionStatus = "PENDING" | "APPROVED" | "REJECTED";
export type PendingAction = {
    id: number;
    tool: string;
    ticketId: number;
    ticketSubject: string;
    customerName: string;
    customerEmail: string;
    body: string;
    requestedBy: string;
    agent: string | null;
    status: ActionStatus;
    createdAt: string;
    decidedBy: string | null;
    decidedAt: string | null;
};
type Filter = ActionStatus | "ALL";
type Load =
    | { state: "loading" }
    | { state: "ok"; items: PendingAction[] }
    | { state: "error"; message: string };

const FILTERS: Filter[] = ["PENDING", "APPROVED", "REJECTED", "ALL"];

/** The approval queue: replies the agent wants to send wait here until a human decides. */
export function Approvals({ gatewayUrl, token, username, onExpired }: {
    gatewayUrl: string;
    token: string;
    username: string;
    onExpired: () => void;
}) {
    const [filter, setFilter] = useState<Filter>("PENDING");
    const [load, setLoad] = useState<Load>({ state: "loading" });
    const [working, setWorking] = useState<number | null>(null);
    const [notice, setNotice] = useState("");

    // Turns a gateway reply into a message a person can act on
    const failure = useCallback(async (res: Response): Promise<string> => {
        if (res.status === 401) { onExpired(); return "Your session expired. Sign in again."; }
        if (res.status === 403) {
            const body = await res.json().catch(() => null) as { message?: string } | null;
            return body?.message && body.message !== "Forbidden"
                ? body.message
                : "Only an admin can see and decide on queued replies. Sign in as admin.";
        }
        if (res.status === 409) {
            const body = await res.json().catch(() => null) as { message?: string } | null;
            return body?.message ?? "Someone already decided on this reply.";
        }
        return `The gateway answered HTTP ${res.status}.`;
    }, [onExpired]);

    const refresh = useCallback(async () => {
        setLoad({ state: "loading" });
        try {
            const res = await fetch(`${gatewayUrl}/api/approvals?status=${filter}`, {
                headers: { Authorization: `Bearer ${token}` },
            });
            if (!res.ok) { setLoad({ state: "error", message: await failure(res) }); return; }
            setLoad({ state: "ok", items: (await res.json()) as PendingAction[] });
        } catch {
            setLoad({ state: "error", message: "The gateway is not reachable on port 8080." });
        }
    }, [gatewayUrl, token, filter, failure]);

    useEffect(() => { void refresh(); }, [refresh]);

    async function decide(id: number, decision: "approve" | "reject") {
        setWorking(id);
        setNotice("");
        try {
            const res = await fetch(`${gatewayUrl}/api/approvals/${id}/${decision}`, {
                method: "POST",
                headers: { Authorization: `Bearer ${token}` },
            });
            if (!res.ok) { setNotice(await failure(res)); return; }
            const done = (await res.json()) as PendingAction;
            setNotice(decision === "approve"
                ? `Reply #${done.id} approved and sent to ${done.customerName}.`
                : `Reply #${done.id} rejected. Nothing was sent.`);
            await refresh();
        } catch {
            setNotice("The gateway is not reachable on port 8080.");
        } finally {
            setWorking(null);
        }
    }

    return (
        <div className="approvals">
            <div className="approvals-head">
                <p>
                    The agent can only <em>propose</em> replies. Read each one before approving it: a reply can
                    carry customer data out of the company.
                </p>
                <div className="filters" role="group" aria-label="Show">
                    {FILTERS.map((f) => (
                        <button key={f} type="button" aria-pressed={filter === f}
                                className={filter === f ? "on" : ""} onClick={() => setFilter(f)}>
                            {f.charAt(0) + f.slice(1).toLowerCase()}
                        </button>
                    ))}
                    <button type="button" onClick={() => void refresh()}>Refresh</button>
                </div>
            </div>

            {notice && <p className="notice" role="status">{notice}</p>}
            {load.state === "loading" && <p className="muted">Loading…</p>}
            {load.state === "error" && <p className="login-error" role="alert">{load.message}</p>}
            {load.state === "ok" && load.items.length === 0 && (
                <p className="muted">{filter === "PENDING" ? "No replies are waiting. " : ""}Nothing to show.</p>
            )}

            {load.state === "ok" && load.items.map((a) => {
                const own = a.requestedBy === username;
                return (
                    <article key={a.id} className={`action ${a.status.toLowerCase()}`}>
                        <header>
                            <strong>#{a.id} · Reply to ticket {a.ticketId}</strong>
                            <span className={`status ${a.status.toLowerCase()}`}>{a.status}</span>
                        </header>
                        <dl>
                            <dt>Goes to</dt><dd>{a.customerName} &lt;{a.customerEmail}&gt;</dd>
                            <dt>Ticket</dt><dd>{a.ticketSubject}</dd>
                            <dt>Asked by</dt><dd>{a.requestedBy}{a.agent ? ` via ${a.agent}` : ""} · {new Date(a.createdAt).toLocaleString()}</dd>
                            {a.decidedBy && (
                                <><dt>Decided by</dt><dd>{a.decidedBy} · {a.decidedAt && new Date(a.decidedAt).toLocaleString()}</dd></>
                            )}
                        </dl>
                        {/* Plain text on purpose: the reply was written by the model and must never run as HTML. */}
                        <pre className="body">{a.body}</pre>
                        {a.status === "PENDING" && (
                            <div className="decide">
                                {own && <small>You asked for this reply, so someone else must decide.</small>}
                                <button type="button" className="reject" disabled={own || working !== null}
                                        onClick={() => void decide(a.id, "reject")}>Reject</button>
                                <button type="button" className="approve" disabled={own || working !== null}
                                        onClick={() => void decide(a.id, "approve")}>
                                    {working === a.id ? "Working…" : "Approve and send"}
                                </button>
                            </div>
                        )}
                    </article>
                );
            })}
        </div>
    );
}