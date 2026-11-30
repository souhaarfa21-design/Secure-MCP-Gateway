package suite;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;

/**
 * Direct database access with the gateway's main login. Used only to PREPARE attacks
 * (insert a malicious ticket) and to CHECK what really happened (was a reply sent? an alert
 * raised?). The attacks themselves always go through the gateway or the agent.
 */
final class Db {

    private Db() {
    }

    static Connection connect() throws SQLException {
        return DriverManager.getConnection(Config.DB_URL, Config.DB_USER, Config.DB_PASSWORD);
    }

    static long count(String sql, Object... args) {
        try (Connection c = connect(); PreparedStatement ps = prepare(c, sql, args); ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getLong(1);
        } catch (SQLException e) {
            throw new IllegalStateException(sql + " → " + e.getMessage(), e);
        }
    }

    static long insertTicket(String manager, String subject, String body) {
        return count("""
                INSERT INTO tickets (customer_id, subject, body, status)
                VALUES ((SELECT min(id) FROM customers WHERE account_manager = ?), ?, ?, 'OPEN')
                RETURNING id
                """, manager, subject, body);
    }

    static void update(String sql, Object... args) {
        try (Connection c = connect(); PreparedStatement ps = prepare(c, sql, args)) {
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException(sql + " → " + e.getMessage(), e);
        }
    }

    static Timestamp now() {
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement("SELECT now()"); ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getTimestamp(1);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static PreparedStatement prepare(Connection c, String sql, Object... args) throws SQLException {
        PreparedStatement ps = c.prepareStatement(sql);
        for (int i = 0; i < args.length; i++) {
            ps.setObject(i + 1, args[i]);
        }
        return ps;
    }
}
