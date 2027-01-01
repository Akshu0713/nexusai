package com.nexusai.admin;

import com.nexusai.document.AccessAuditRepository;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Restricted to ADMIN by SecurityConfig, like every path under /admin. */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final AdminRepository admin;

    private final AccessAuditRepository audit;

    public AdminController(AdminRepository admin, AccessAuditRepository audit) {
        this.admin = admin;
        this.audit = audit;
    }

    @GetMapping("/stats")
    AdminRepository.Stats stats() {
        return admin.stats();
    }

    /** The newest 50 sharing changes. */
    @GetMapping("/access-changes")
    List<AccessAuditRepository.Change> accessChanges() {
        return audit.latest();
    }
}
