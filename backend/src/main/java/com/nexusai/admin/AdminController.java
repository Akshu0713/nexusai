package com.nexusai.admin;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Restricted to ADMIN by SecurityConfig, like every path under /admin. */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final AdminRepository admin;

    public AdminController(AdminRepository admin) {
        this.admin = admin;
    }

    @GetMapping("/stats")
    AdminRepository.Stats stats() {
        return admin.stats();
    }
}
