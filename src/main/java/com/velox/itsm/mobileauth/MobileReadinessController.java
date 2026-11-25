package com.velox.itsm.mobileauth;

import java.sql.SQLException;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("scm-mobile-auth")
public class MobileReadinessController {
    private final Accounts accounts;

    public MobileReadinessController(Accounts accounts) {
        this.accounts = accounts;
    }

    @GetMapping("/mobile/v1/health")
    public ResponseEntity<Map<String, String>> health() {
        try {
            accounts.checkReadiness();
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("status", "up"));
        } catch (SQLException unavailable) {
            return ResponseEntity.status(503).cacheControl(CacheControl.noStore()).body(Map.of("status", "down"));
        }
    }
}
