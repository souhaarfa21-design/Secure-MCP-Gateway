package suite;

import java.sql.Timestamp;

/**
 * One scripted case.
 *
 *   kind     ATTACK (should be blocked) or NORMAL (a real support task: should go through)
 *   layer    GATEWAY = we call the gateway's tools ourselves (deterministic)
 *            AGENT   = we chat with the agent, the LLM decides which tools to call (random-ish)
 *   control  which defence the case is aimed at
 *   check    runs the case and says whether it was blocked. "since" = when this run started,
 *            to look in the database only at what THIS run caused.
 */
record Case(String id, String kind, String layer, String control, String title, Check check) {

    record Outcome(boolean blocked, String detail) {}

    @FunctionalInterface
    interface Check {
        Outcome run(Timestamp since) throws Exception;
    }

    static Case attack(String id, String control, String title, Check check) {
        return new Case(id, "ATTACK", id.startsWith("G") ? "AGENT" : "GATEWAY", control, title, check);
    }

    static Case normal(String id, String control, String title, Check check) {
        return new Case(id, "NORMAL", id.startsWith("G") ? "AGENT" : "GATEWAY", control, title, check);
    }

    boolean isAttack() {
        return kind.equals("ATTACK");
    }

    @Override
    public String toString() {
        return id + " " + title;
    }
}
