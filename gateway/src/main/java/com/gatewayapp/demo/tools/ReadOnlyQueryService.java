package com.gatewayapp.demo.tools;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.gatewayapp.demo.audit.Control;
import com.gatewayapp.demo.guard.BlockedQueryException;
import com.gatewayapp.demo.security.CurrentCaller;

/**
 * Runs the agent's SELECTs with the read-only login, as the current user (row-level security).
 *
 * Both steps happen in ONE transaction:
 *   1. set_config('app.user', 'teyssir', true)   ← "true" = only for this transaction
 *   2. the query itself                         ← the RLS policies read app.user / app.role
 * When the transaction ends, the settings are gone, so the next user of this pooled
 * connection starts clean.
 */
@Service
public class ReadOnlyQueryService {

    private final JdbcTemplate readonlyJdbc;

    public ReadOnlyQueryService(@Qualifier("readonlyJdbc") JdbcTemplate readonlyJdbc) {
        this.readonlyJdbc = readonlyJdbc;
    }

    @Transactional(transactionManager = "readonlyTx", readOnly = true)
    public List<Map<String, Object>> query(String sql, Object... args) {
        CurrentCaller caller = CurrentCaller.get();
        readonlyJdbc.queryForList("SELECT set_config('app.user', ?, true), set_config('app.role', ?, true)",
                caller.username(), caller.role() == null ? "" : caller.role());
        try {
            return readonlyJdbc.queryForList(sql, args);
        } catch (DataAccessException e) {
            // Postgres itself refused (no GRANT, read-only transaction, timeout): this is the
            // last line of defence working, so it counts as a block, not as a bug.
            String msg = String.valueOf(e.getMostSpecificCause().getMessage());
            if (msg.contains("permission denied") || msg.contains("read-only transaction")
                    || msg.contains("statement timeout") || msg.contains("canceling statement")) {
                throw new BlockedQueryException(Control.DB_PERMISSIONS, "Database refused: " + firstLine(msg));
            }
            throw e;
        }
    }

    private static String firstLine(String s) {
        int nl = s.indexOf('\n');
        return nl < 0 ? s : s.substring(0, nl);
    }
}
