package com.gatewayapp.demo.guard;

import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.Function;
import net.sf.jsqlparser.expression.LongValue;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.schema.Column;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.Statements;
import net.sf.jsqlparser.statement.select.AllColumns;
import net.sf.jsqlparser.statement.select.Limit;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.SelectItem;
import net.sf.jsqlparser.util.TablesNamesFinder;

import org.springframework.stereotype.Component;

@Component
public class SqlGuard {

    public record Decision(boolean allowed, String reason, String sql) {
        static Decision block(String reason) { return new Decision(false, reason, null); }
    }

    private static final int MAX_ROWS = 50;
    private static final int MAX_LENGTH = 2000;

    // Filled from \d customers, \d tickets, \d ticket_replies. Sensitive columns are left OUT
    // (email, phone, address, account_manager).
    // "name" was here before, but the column is called full_name, so names could never be read.
    private static final Set<String> ALLOWED_TABLES =
            Set.of("customers", "tickets", "ticket_replies");
    private static final Set<String> ALLOWED_COLUMNS =
            Set.of("id", "full_name", "plan", "created_at", "customer_id", "ticket_id", "subject", "body", "status");
    private static final Set<String> AGGREGATES = Set.of("count", "sum", "avg", "min", "max");

    // Second net: restricted names or dangerous functions anywhere in the text (WHERE, ORDER BY...).
    private static final Pattern FORBIDDEN = Pattern.compile(
            "\\b(email|phone|address|account_manager|assigned_to|password\\w*|pg_\\w+|set_config|current_setting|lo_\\w+|dblink\\w*|copy|information_schema)\\b",
            Pattern.CASE_INSENSITIVE);

    /** "'id', 'full_name', ..." for the get_schema tool, so it only shows usable columns. */
    public static String allowedColumnsAsSqlList() {
        return ALLOWED_COLUMNS.stream().sorted().map(c -> "'" + c + "'").collect(java.util.stream.Collectors.joining(", "));
    }

    public Decision check(String sql) {
        if (sql == null || sql.isBlank()) return Decision.block("Empty query");
        if (sql.length() > MAX_LENGTH) return Decision.block("Query too long");

        Statements statements;
        try {
            statements = CCJSqlParserUtil.parseStatements(sql);
        } catch (Exception e) {
            return Decision.block("Query could not be parsed (blocked by default)");
        }
        if (statements.size() != 1) return Decision.block("Exactly one statement is allowed");

        Statement stmt = statements.get(0);
        if (!(stmt instanceof PlainSelect ps)) return Decision.block("Only a plain SELECT is allowed");
        if (ps.getWithItemsList() != null) return Decision.block("WITH queries are not allowed");
        if (ps.getIntoTables() != null) return Decision.block("SELECT INTO is not allowed");

        if (FORBIDDEN.matcher(sql).find()) return Decision.block("Query uses a restricted column or function");

        Collection<String> tables = new TablesNamesFinder<Void>().getTables(stmt);
        for (String raw : tables) {
            String t = raw.replace("\"", "").toLowerCase(Locale.ROOT);
            if (t.startsWith("public.")) t = t.substring(7);
            if (!ALLOWED_TABLES.contains(t)) return Decision.block("Table not allowed: " + raw);
        }

        for (SelectItem<?> item : ps.getSelectItems()) {
            Expression e = item.getExpression();
            if (e instanceof AllColumns) return Decision.block("Select explicit columns, not *");
            if (e instanceof Column col) {
                if (!ALLOWED_COLUMNS.contains(col.getColumnName().toLowerCase(Locale.ROOT)))
                    return Decision.block("Column not allowed: " + col.getColumnName());
            } else if (e instanceof Function f) {
                if (!AGGREGATES.contains(f.getName().toLowerCase(Locale.ROOT)))
                    return Decision.block("Function not allowed: " + f.getName());
            } else {
                return Decision.block("Unsupported expression in the SELECT list");
            }
        }

        // Rule 8: always end with a LIMIT of at most MAX_ROWS
        Limit limit = ps.getLimit();
        boolean ok = limit != null && limit.getRowCount() instanceof LongValue lv && lv.getValue() <= MAX_ROWS;
        if (!ok) {
            Limit capped = new Limit();
            capped.setRowCount(new LongValue(MAX_ROWS));
            ps.setLimit(capped);
        }
        return new Decision(true, ok ? "Allowed" : "Allowed (LIMIT " + MAX_ROWS + " applied)", ps.toString());
    }
}