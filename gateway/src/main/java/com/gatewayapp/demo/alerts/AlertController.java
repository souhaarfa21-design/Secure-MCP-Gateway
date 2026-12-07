package com.gatewayapp.demo.alerts;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.gatewayapp.demo.security.CurrentCaller;

/**
 * REST API for the React alerts page. ADMIN only (SecurityConfig: /api/admin/**).
 *
 *   GET  /api/admin/alerts?open=true     list (open = not yet acknowledged)
 *   POST /api/admin/alerts/{id}/ack      "I have seen it"
 */
@RestController
@RequestMapping("/api/admin/alerts")
public class AlertController {

    private final AlertService alerts;

    public AlertController(AlertService alerts) {
        this.alerts = alerts;
    }

    @GetMapping
    public List<Alert> list(@RequestParam(defaultValue = "true") boolean open) {
        return alerts.list(open);
    }

    @PostMapping("/{id}/ack")
    public Alert acknowledge(@PathVariable long id) {
        return alerts.acknowledge(id, CurrentCaller.get().username());
    }
}
