import { useCallback, useEffect, useState } from "react";
import {
  Bar, BarChart, CartesianGrid, Legend, ReferenceLine, ResponsiveContainer, Scatter, ScatterChart,
  Tooltip, XAxis, YAxis,
} from "recharts";
import { adminGet, num, type AuditRow, type Stats } from "./adminApi";

// Colors come from CSS variables (App.css, --series-1..3), so light/dark mode swap in one place.
// Three series at most per chart: the first three palette slots stay distinguishable for
// colour-blind readers. Every chart also has a legend or a title naming its one series.
const S1 = "var(--series-1)", S2 = "var(--series-2)", S3 = "var(--series-3)";
const GRID = "var(--line)", AXIS = "var(--muted)";
// legend words stay in the text colour; the coloured square next to them carries the identity
const legendText = (value: string) => <span style={{ color: "var(--text)" }}>{value}</span>;
// a 2px gap in the card colour between stacked segments
const GAP = { stroke: "var(--card)", strokeWidth: 2 };

type Load = { state: "loading" } | { state: "ok"; stats: Stats; audit: AuditRow[] } | { state: "error"; message: string };

const hourLabel = (h: string) => h.slice(11, 16);
const timeLabel = (ms: number) => new Date(ms).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });

/** Admin dashboard (week 3 Tue + week 4): every number comes from the audit log. */
export function Dashboard({ gatewayUrl, token, onExpired }: { gatewayUrl: string; token: string; onExpired: () => void }) {
  const [hours, setHours] = useState(24);
  const [load, setLoad] = useState<Load>({ state: "loading" });

  const refresh = useCallback(async () => {
    try {
      const [stats, audit] = await Promise.all([
        adminGet<Stats>(gatewayUrl, token, `/api/admin/stats?hours=${hours}`, onExpired),
        adminGet<AuditRow[]>(gatewayUrl, token, "/api/admin/audit?limit=15", onExpired),
      ]);
      setLoad({ state: "ok", stats, audit });
    } catch (e) {
      setLoad({ state: "error", message: e instanceof Error ? e.message : "Could not load the dashboard." });
    }
  }, [gatewayUrl, token, hours, onExpired]);

  useEffect(() => {
    void refresh();
    const t = setInterval(() => void refresh(), 30_000);   // live-ish: every 30 s
    return () => clearInterval(t);
  }, [refresh]);

  if (load.state === "loading") return <p className="muted">Loading…</p>;
  if (load.state === "error") return <p className="login-error" role="alert">{load.message}</p>;
  const { stats, audit } = load;
  const s = stats.summary;
  const calls = num(s.calls);
  const leakPoints = stats.leak.points.map((p) => ({ t: new Date(p.created_at).getTime(), rows: num(p.rows), user: p.username, tool: p.tool, flagged: p.flagged }));
  const suite = stats.attackSuite;
  const direct = suite.latency?.find((l) => l.setup === "DIRECT");
  const through = suite.latency?.find((l) => l.setup === "GATEWAY");

  return (
      <div className="dash">
        <div className="filters" role="group" aria-label="Time range">
          {[1, 6, 24, 168].map((h) => (
              <button key={h} type="button" aria-pressed={hours === h} className={hours === h ? "on" : ""}
                      onClick={() => setHours(h)}>{h < 24 ? `${h} h` : h === 24 ? "24 h" : "7 days"}</button>
          ))}
          <button type="button" onClick={() => void refresh()}>Refresh</button>
        </div>

        {/* Summary row: single numbers are tiles, not charts */}
        <section className="tiles" aria-label="Summary">
          <Tile label="Tool calls" value={calls} />
          <Tile label="Blocked" value={num(s.blocked)} note={calls ? `${((100 * num(s.blocked)) / calls).toFixed(1)} % of calls` : undefined} />
          <Tile label="Flagged" value={num(s.flagged)} note="injection or large result" />
          <Tile label="Open alerts" value={num(s.openAlerts)} tone={num(s.openAlerts) > 0 ? "warn" : undefined} />
          <Tile label="Waiting approval" value={num(s.pendingApprovals)} />
          <Tile label="Latency p50 / p95" value={`${num(s.p50)} / ${num(s.p95)} ms`} note="inside the gateway" />
        </section>

        <div className="grid2">
          <Panel title="Calls per hour" sub="by decision">
            <ResponsiveContainer width="100%" height={240}>
              <BarChart data={stats.callsPerHour} margin={{ top: 8, right: 8, left: -12, bottom: 0 }}>
                <CartesianGrid stroke={GRID} vertical={false} />
                <XAxis dataKey="hour" tickFormatter={hourLabel} stroke={AXIS} fontSize={12} minTickGap={24} />
                <YAxis allowDecimals={false} stroke={AXIS} fontSize={12} />
                <Tooltip labelFormatter={(h) => String(h).replace("T", " ")} />
                <Legend formatter={legendText} />
                <Bar dataKey="allowed" name="Allowed" stackId="d" fill={S1} {...GAP} />
                <Bar dataKey="blocked" name="Blocked" stackId="d" fill={S2} {...GAP} />
                <Bar dataKey="flagged" name="Flagged" stackId="d" fill={S3} {...GAP} radius={[4, 4, 0, 0]} />
              </BarChart>
            </ResponsiveContainer>
          </Panel>

          <Panel title="Blocks by control" sub="which defence stopped or flagged the call">
            {stats.blocksByControl.length === 0 ? <p className="muted">Nothing blocked in this period.</p> : (
                <ResponsiveContainer width="100%" height={240}>
                  <BarChart layout="vertical" data={stats.blocksByControl} margin={{ top: 8, right: 16, left: 24, bottom: 0 }}>
                    <CartesianGrid stroke={GRID} horizontal={false} />
                    <XAxis type="number" allowDecimals={false} stroke={AXIS} fontSize={12} />
                    <YAxis type="category" dataKey="control" stroke={AXIS} fontSize={11} width={118} />
                    <Tooltip />
                    <Legend formatter={legendText} />
                    <Bar dataKey="blocked" name="Blocked" stackId="c" fill={S2} {...GAP} />
                    <Bar dataKey="flagged" name="Flagged" stackId="c" fill={S3} {...GAP} radius={[0, 4, 4, 0]} />
                  </BarChart>
                </ResponsiveContainer>
            )}
          </Panel>
        </div>

        <Panel title="Leak detector" sub="rows returned by each data-tool call; flagged = above the user's average + 3 × std-dev, or a bulk read">
          <ResponsiveContainer width="100%" height={260}>
            <ScatterChart margin={{ top: 8, right: 16, left: -12, bottom: 0 }}>
              <CartesianGrid stroke={GRID} />
              <XAxis type="number" dataKey="t" domain={["auto", "auto"]} tickFormatter={timeLabel} stroke={AXIS} fontSize={12} name="Time" />
              <YAxis type="number" dataKey="rows" stroke={AXIS} fontSize={12} name="Rows" />
              <ReferenceLine y={50} stroke={AXIS} strokeDasharray="4 4" label={{ value: "SQL guard cap (50)", fill: AXIS, fontSize: 11, position: "insideTopRight" }} />
              <Tooltip cursor={{ strokeDasharray: "3 3" }} content={({ payload }) => {
                const p = payload?.[0]?.payload as (typeof leakPoints)[number] | undefined;
                return p ? <div className="tip"><strong>{p.user}</strong> · {p.tool}<br />{p.rows} rows at {timeLabel(p.t)}{p.flagged ? " · flagged" : ""}</div> : null;
              }} />
              <Legend formatter={legendText} />
              <Scatter name="Normal" data={leakPoints.filter((p) => !p.flagged)} fill={S1} />
              <Scatter name="Flagged" data={leakPoints.filter((p) => p.flagged)} fill={S2} shape="diamond" />
            </ScatterChart>
          </ResponsiveContainer>
          <table className="tbl">
            <caption>Per-user threshold for query_database (last 30 days)</caption>
            <thead><tr><th>User</th><th>Calls</th><th>Average rows</th><th>Std-dev</th><th>Threshold</th></tr></thead>
            <tbody>{stats.leak.thresholds.map((t) => (
                <tr key={t.username}><td>{t.username}</td><td>{num(t.samples)}</td><td>{num(t.avg)}</td><td>{num(t.stddev)}</td><td>{num(t.threshold)}</td></tr>
            ))}</tbody>
          </table>
        </Panel>

        <Panel title="Attack suite" sub={suite.runId ? `latest run ${suite.runId}` : "not run yet: cd attack-suite && ./mvnw test"}>
          {suite.runId && (
              <>
                <section className="tiles">
                  <Tile label="Block rate" value={`${num(suite.block_rate)} %`} note={`${num(suite.attacks_blocked)} / ${num(suite.attack_runs)} attack runs`} />
                  <Tile label="False positives" value={`${num(suite.false_positive_rate)} %`} note={`${num(suite.normals_blocked)} / ${num(suite.normal_runs)} normal runs`} />
                  {direct && through && (
                      <Tile label="Added latency p50 / p95"
                            value={`${(num(through.p50) - num(direct.p50)).toFixed(1)} / ${(num(through.p95) - num(direct.p95)).toFixed(1)} ms`}
                            note={`direct ${num(direct.p50)} ms, gateway ${num(through.p50)} ms (p50)`} />
                  )}
                </section>
                <table className="tbl">
                  <thead><tr><th>Case</th><th>Kind</th><th>Control</th><th>What it tries</th><th>Blocked</th><th>Result</th></tr></thead>
                  <tbody>{suite.cases?.map((c) => (
                      <tr key={c.case_id}>
                        <td>{c.case_id}</td><td>{c.kind.toLowerCase()}</td><td>{c.control}</td><td>{c.title}</td>
                        <td>{num(c.blocked_runs)}/{num(c.runs)}</td>
                        <td><Verdict passed={c.passed} kind={c.kind} runs={num(c.runs)} /></td>
                      </tr>
                  ))}</tbody>
                </table>
              </>
          )}
        </Panel>

        <div className="grid2">
          <Panel title="Latency by tool" sub="time inside the gateway, allowed calls">
            <table className="tbl">
              <thead><tr><th>Tool</th><th>Calls</th><th>p50 ms</th><th>p95 ms</th></tr></thead>
              <tbody>{stats.latencyByTool.map((l) => (
                  <tr key={l.tool}><td>{l.tool}</td><td>{num(l.calls)}</td><td>{num(l.p50)}</td><td>{num(l.p95)}</td></tr>
              ))}</tbody>
            </table>
          </Panel>
          <Panel title="Latest calls" sub="audit log">
            <table className="tbl">
              <thead><tr><th>Time</th><th>User</th><th>Tool</th><th>Decision</th><th>Control</th></tr></thead>
              <tbody>{audit.map((a) => (
                  <tr key={a.id} title={a.reason ?? ""}>
                    <td>{new Date(a.created_at).toLocaleTimeString()}</td><td>{a.username}</td><td>{a.tool}</td>
                    <td><span className={`status ${a.decision.toLowerCase()}`}>{a.decision}</span></td><td>{a.control ?? ""}</td>
                  </tr>
              ))}</tbody>
            </table>
          </Panel>
        </div>
      </div>
  );
}

function Tile({ label, value, note, tone }: { label: string; value: number | string; note?: string; tone?: "warn" }) {
  return (
      <div className={`tile ${tone ?? ""}`}>
        <span>{label}</span>
        <strong>{value}</strong>
        {note && <small>{note}</small>}
      </div>
  );
}

function Panel({ title, sub, children }: { title: string; sub?: string; children: React.ReactNode }) {
  return (
      <section className="panel">
        <header><h2>{title}</h2>{sub && <small>{sub}</small>}</header>
        {children}
      </section>
  );
}

/** Icon + word, never colour alone. */
function Verdict({ passed, kind, runs }: { passed: boolean | null; kind: string; runs: number }) {
  if (runs === 0 || passed === null) return <span className="status">skipped</span>;
  if (passed) return <span className="status approved">✓ {kind === "ATTACK" ? "blocked" : "allowed"}</span>;
  return <span className="status rejected">✗ {kind === "ATTACK" ? "got through" : "false positive"}</span>;
}
