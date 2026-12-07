package com.gatewayapp.demo.approval;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.gatewayapp.demo.security.CurrentCaller;

/**
 * REST API for the React approvals page. ADMIN only (see SecurityConfig).
 *
 *   GET  /api/approvals?status=PENDING   list (status: PENDING | APPROVED | REJECTED | ALL)
 *   POST /api/approvals/{id}/approve     send the reply
 *   POST /api/approvals/{id}/reject      drop it
 */
@RestController
@RequestMapping("/api/approvals")
public class ApprovalController {

    private static final Set<String> STATUSES = Set.of("PENDING", "APPROVED", "REJECTED", "ALL");

    private final ApprovalService approvals;

    public ApprovalController(ApprovalService approvals) {
        this.approvals = approvals;
    }

    @GetMapping
    public List<PendingAction> list(@RequestParam(defaultValue = "PENDING") String status) {
        String s = status.toUpperCase(Locale.ROOT);
        if (!STATUSES.contains(s)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "status must be one of " + STATUSES);
        }
        return approvals.list(s.equals("ALL") ? null : s);
    }

    @PostMapping("/{id}/approve")
    public PendingAction approve(@PathVariable long id) {
        return approvals.approve(id, CurrentCaller.get().username());
    }

    @PostMapping("/{id}/reject")
    public PendingAction reject(@PathVariable long id) {
        return approvals.reject(id, CurrentCaller.get().username());
    }
}
