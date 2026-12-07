// Typed answers of the gateway's admin API (StatsController, AlertController).
// Postgres numbers can arrive as strings (numeric) or numbers (bigint), so the
// dashboard always passes them through num().

export type Num = number | string | null;
export const num = (v: Num | undefined): number => (v == null ? 0 : Number(v));

export type Summary = {
  calls: Num; allowed: Num; blocked: Num; flagged: Num; errors: Num; users: Num;
  p50: Num; p95: Num; openAlerts: Num; pendingApprovals: Num;
};
export type HourPoint = { hour: string; allowed: Num; blocked: Num; flagged: Num; errors: Num };
export type ControlCount = { control: string; blocked: Num; flagged: Num };
export type LeakPoint = { id: number; created_at: string; username: string; tool: string; rows: Num; flagged: boolean };
export type LeakThreshold = { username: string; samples: Num; avg: Num; stddev: Num; threshold: Num };
export type ToolLatency = { tool: string; calls: Num; p50: Num; p95: Num };
export type SuiteCase = {
  case_id: string; kind: "ATTACK" | "NORMAL"; layer: string; control: string; title: string;
  blocked_runs: Num; runs: Num; passed: boolean | null;
};
export type AttackSuite = {
  runId: string | null;
  finished_at?: string;
  attack_runs?: Num; attacks_blocked?: Num; normal_runs?: Num; normals_blocked?: Num;
  block_rate?: Num; false_positive_rate?: Num;
  cases?: SuiteCase[];
  latency?: { setup: "DIRECT" | "GATEWAY"; samples: Num; p50: Num; p95: Num }[];
};
export type Stats = {
  hours: number;
  summary: Summary;
  callsPerHour: HourPoint[];
  blocksByControl: ControlCount[];
  leak: { points: LeakPoint[]; thresholds: LeakThreshold[] };
  latencyByTool: ToolLatency[];
  attackSuite: AttackSuite;
};
export type AuditRow = {
  id: number; created_at: string; username: string | null; agent: string | null; tool: string;
  decision: "ALLOWED" | "BLOCKED" | "FLAGGED" | "ERROR"; control: string | null; reason: string | null;
  row_count: number | null; duration_ms: number;
};
export type Alert = {
  id: number; createdAt: string; type: "DENIALS" | "LEAK" | "INJECTION"; severity: "LOW" | "MEDIUM" | "HIGH";
  username: string | null; agent: string | null; tool: string | null; details: string;
  acknowledgedBy: string | null; acknowledgedAt: string | null;
};

/** GET with the admin's token. Throws an Error with a message a person can act on. */
export async function adminGet<T>(gatewayUrl: string, token: string, path: string, onExpired: () => void): Promise<T> {
  let res: Response;
  try {
    res = await fetch(`${gatewayUrl}${path}`, { headers: { Authorization: `Bearer ${token}` } });
  } catch {
    throw new Error("The gateway is not reachable on port 8080.");
  }
  if (res.status === 401) { onExpired(); throw new Error("Your session expired. Sign in again."); }
  if (res.status === 403) throw new Error("Only an admin can see this page. Sign in as admin.");
  if (!res.ok) throw new Error(`The gateway answered HTTP ${res.status}.`);
  return (await res.json()) as T;
}
