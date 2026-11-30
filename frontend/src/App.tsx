
import { useEffect, useRef, useState, type FormEvent } from "react";
import "./App.css";
import { Approvals } from "./Approvals";

const AGENT_URL =
    import.meta.env.VITE_AGENT_URL ?? "http://localhost:8081";

const CHAT_PATH = "/api/chat";

const GATEWAY_URL =
    import.meta.env.VITE_GATEWAY_URL ?? "http://localhost:8080";

const AGENT_NAME = "support-agent";

type TokenResponse = {
  access_token: string;
  token_type: string;
  expires_in: number;
};

type Session = {
  username: string;
  role: string;
  token: string;
  expiresAt: number;
};

type View = "chat" | "approvals";
type Role = "user" | "agent" | "error";
type Turn = { id: number; role: Role; text: string };
type Link = "unknown" | "up" | "down";

// Extract the role from the JWT payload.
// This is for display only, NOT authorization.
function roleOf(token: string): string {
  try {
    const part = token.split(".")[1];

    if (!part) return "?";

    const base64 = part
        .replace(/-/g, "+")
        .replace(/_/g, "/");

    const padded = base64.padEnd(
        Math.ceil(base64.length / 4) * 4,
        "="
    );

    const bytes = Uint8Array.from(
        atob(padded),
        (c) => c.charCodeAt(0)
    );

    const claims = JSON.parse(
        new TextDecoder().decode(bytes)
    ) as { role?: unknown };

    return typeof claims.role === "string"
        ? claims.role
        : "?";
  } catch {
    return "?";
  }
}

const SUGGESTIONS = [
  "How many customers are on the PRO plan?",
  "Which tables can you read?",
  "Summarise the latest open ticket",
];

// Accept different possible response field names.
function pickAnswer(data: unknown): string {
  if (data && typeof data === "object") {
    const d = data as Record<string, unknown>;

    for (const key of [
      "answer",
      "reply",
      "response",
      "message",
    ]) {
      if (typeof d[key] === "string") {
        return d[key];
      }
    }
  }

  if (typeof data === "string") {
    return data;
  }

  return JSON.stringify(data) ?? String(data);
}

// Handle both JSON and plain-text responses.
async function readResponse(res: Response): Promise<unknown> {
  const text = await res.text();

  if (!text) return {};

  try {
    return JSON.parse(text);
  } catch {
    return text;
  }
}

export default function App() {
  const [turns, setTurns] = useState<Turn[]>([]);
  const [input, setInput] = useState("");
  const [busy, setBusy] = useState(false);
  const [link, setLink] = useState<Link>("unknown");
  const [session, setSession] = useState<Session | null>(null);
  const [view, setView] = useState<View>("chat");

  const endRef = useRef<HTMLDivElement>(null);
  const nextId = useRef(1);

  // Automatically scroll to the latest message.
  useEffect(() => {
    endRef.current?.scrollIntoView({
      behavior: "smooth",
      block: "end",
    });
  }, [turns, busy]);

  const add = (role: Role, text: string) => {
    setTurns((previous) => [
      ...previous,
      {
        id: nextId.current++,
        role,
        text,
      },
    ]);
  };

  // Automatically sign out when the token expires.
  useEffect(() => {
    if (!session) return;

    const remaining = session.expiresAt - Date.now();

    const timer = window.setTimeout(() => {
      setSession(null);
      setInput("");
      add(
          "error",
          "Your session has expired. Please sign in again."
      );
    }, Math.max(0, remaining));

    return () => window.clearTimeout(timer);
  }, [session]);

  // Send a message to the agent.
  async function send(text: string) {
    const message = text.trim();

    if (!message || busy || !session) return;

    add("user", message);
    setInput("");
    setBusy(true);

    let reachedServer = false;

    try {
      const res = await fetch(
          `${AGENT_URL}${CHAT_PATH}`,
          {
            method: "POST",
            headers: {
              "Content-Type": "application/json",

              // Forward the authenticated user's token.
              Authorization: `Bearer ${session.token}`,
            },
            body: JSON.stringify({ message }),
          }
      );

      reachedServer = true;

      const data = await readResponse(res);

      if (res.status === 401) {
        setSession(null);
        throw new Error(
            "The agent answered HTTP 401. Please sign in again."
        );
      }

      if (!res.ok) {
        throw new Error(
            `The agent answered HTTP ${res.status}. Check the agent terminal for details.`
        );
      }

      add("agent", pickAnswer(data));
      setLink("up");

    } catch (error) {
      setLink(reachedServer ? "up" : "down");

      const message =
          error instanceof Error
              ? error.message
              : "An unexpected error occurred.";

      add(
          "error",
          message.startsWith("The agent")
              ? message
              : "The agent is not reachable. Check that it is running on port 8081 and that CORS allows this frontend."
      );

    } finally {
      setBusy(false);
    }
  }

  const linkLabel = {
    unknown: "Not contacted yet",
    up: "Agent reachable",
    down: "Agent not reachable",
  }[link];

  return (
      <div className="shell">

        {/* SIDEBAR */}
        <aside className="rail">

          <div className="brand">
            <span className="mark" aria-hidden="true" />

            <div>
              <strong>Gateway</strong>
              <small>Secure MCP console</small>
            </div>
          </div>

          <nav className="nav" aria-label="Sections">

            <button
                type="button"
                className={view === "chat" ? "active" : ""}
                aria-current={
                  view === "chat" ? "page" : undefined
                }
                onClick={() => setView("chat")}
            >
              Conversation
            </button>

            <button
                type="button"
                className={view === "approvals" ? "active" : ""}
                aria-current={
                  view === "approvals" ? "page" : undefined
                }
                onClick={() => setView("approvals")}
            >
              Approvals <em>admin</em>
            </button>

            <a className="soon" aria-disabled="true">
              Audit dashboard <em>soon</em>
            </a>

          </nav>

          <section className="path">
            <h2>How an answer is made</h2>

            <ol>
              <li>Your question goes to the agent.</li>
              <li>The agent asks the gateway for a tool.</li>
              <li>The gateway runs it and logs the call.</li>
            </ol>
          </section>

        </aside>

        {/* MAIN CONTENT */}
        <main className="main">

          <header className="bar">

            <h1>
              {view === "chat"
                  ? "Support assistant"
                  : "Approvals"}
            </h1>

            <div className="bar-right">

            <span className={`pill ${link}`}>
              <i />
              {linkLabel}
            </span>

              {session && (
                  <span className="who">

                Signed in as{" "}
                    <strong>{session.username}</strong>{" "}
                    ({session.role.toLowerCase()})

                <button
                    type="button"
                    onClick={() => {
                      setSession(null);
                      setInput("");
                    }}
                >
                  Sign out
                </button>

              </span>
              )}

            </div>

          </header>

          {/* APPROVALS */}
          {session && view === "approvals" && (
              <div className="thread">

                <Approvals
                    gatewayUrl={GATEWAY_URL}
                    token={session.token}
                    username={session.username}
                    onExpired={() => setSession(null)}
                />

              </div>
          )}

          {/* CHAT */}
          <div
              className="thread"
              role="log"
              aria-live="polite"
              hidden={!!session && view !== "chat"}
          >

            {!session && (
                <LoginCard onSignedIn={setSession} />
            )}

            {session && turns.length === 0 && (
                <div className="empty">

                  <p>
                    Ask about customers and tickets.
                    The agent can only read data through
                    the gateway's tools.
                  </p>

                  <div className="chips">

                    {SUGGESTIONS.map((suggestion) => (
                        <button
                            key={suggestion}
                            type="button"
                            disabled={busy}
                            onClick={() => send(suggestion)}
                        >
                          {suggestion}
                        </button>
                    ))}

                  </div>

                </div>
            )}

            {turns.map((turn) => (
                <div
                    key={turn.id}
                    className={`turn ${turn.role}`}
                >

                  {turn.role === "agent" && (
                      <span
                          className="avatar"
                          aria-hidden="true"
                      >
                  A
                </span>
                  )}

                  {/* Never inject model output as HTML. */}
                  <p>{turn.text}</p>

                </div>
            ))}

            {busy && (
                <div
                    className="turn agent"
                    aria-label="The agent is working"
                >

              <span className="avatar" aria-hidden="true">
                A
              </span>

                  <p className="dots">
                    <i />
                    <i />
                    <i />
                  </p>

                </div>
            )}

            <div ref={endRef} />

          </div>

          {/* MESSAGE COMPOSER */}
          <div
              className="composer"
              hidden={view !== "chat"}
          >

          <textarea
              rows={1}
              value={input}
              placeholder={
                session
                    ? "Ask a question"
                    : "Sign in to ask a question"
              }
              disabled={!session || busy}
              onChange={(e) => setInput(e.target.value)}
              onKeyDown={(e) => {
                if (
                    e.key === "Enter" &&
                    !e.shiftKey
                ) {
                  e.preventDefault();
                  send(input);
                }
              }}
          />

            <button
                type="button"
                onClick={() => send(input)}
                disabled={
                    busy || !session || !input.trim()
                }
            >
              Send question
            </button>

          </div>

        </main>

      </div>
  );
}

/** Login form: asks the GATEWAY for a token (POST /token). */
function LoginCard({
                     onSignedIn,
                   }: {
  onSignedIn: (session: Session) => void;
}) {
  const [username, setUsername] = useState("alice");
  const [password, setPassword] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function signIn(e: FormEvent) {
    e.preventDefault();

    if (busy || !password) return;

    setBusy(true);
    setError("");

    try {
      const res = await fetch(
          `${GATEWAY_URL}/token`,
          {
            method: "POST",
            headers: {
              "Content-Type": "application/json",
            },
            body: JSON.stringify({
              username,
              password,
              agent: AGENT_NAME,
            }),
          }
      );

      if (res.status === 401) {
        throw new Error("Wrong username or password.");
      }

      if (!res.ok) {
        throw new Error(
            `The gateway answered HTTP ${res.status}.`
        );
      }

      const data = (await res.json()) as Partial<TokenResponse>;

      // Validate the response before creating a session.
      if (
          typeof data.access_token !== "string" ||
          !data.access_token ||
          typeof data.expires_in !== "number" ||
          !Number.isFinite(data.expires_in) ||
          data.expires_in <= 0
      ) {
        throw new Error(
            "The gateway returned an invalid token response."
        );
      }

      const newSession: Session = {
        username,
        role: roleOf(data.access_token),
        token: data.access_token,
        expiresAt:
            Date.now() + data.expires_in * 1000,
      };

      onSignedIn(newSession);

    } catch (err) {
      const message =
          err instanceof Error
              ? err.message
              : "";

      setError(
          message.startsWith("Wrong") ||
          message.startsWith("The gateway") ||
          message.startsWith("The gateway returned")
              ? message
              : "The gateway is not reachable on port 8080. Check that it is running and that CORS allows this frontend."
      );

    } finally {
      setBusy(false);
    }
  }

  return (
      <form className="login" onSubmit={signIn}>

        <h2>Sign in</h2>

        <p>
          The gateway gives you a token.
          Every tool call the agent makes is then
          done as you.
        </p>

        <label>
          Username

          <select
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              disabled={busy}
          >
            <option value="alice">alice (support)</option>
            <option value="bob">bob (support)</option>
            <option value="carol">carol (support)</option>
            <option value="admin">admin</option>
          </select>

        </label>

        <label>
          Password

          <input
              type="password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              autoComplete="current-password"
              required
              autoFocus
              disabled={busy}
          />

        </label>

        {error && (
            <p className="login-error" role="alert">
              {error}
            </p>
        )}

        <button
            type="submit"
            disabled={busy || !password}
        >
          {busy ? "Signing in..." : "Sign in"}
        </button>

      </form>
  );
}
