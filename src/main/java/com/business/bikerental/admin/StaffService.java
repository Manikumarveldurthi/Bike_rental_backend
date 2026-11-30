package com.business.bikerental.admin;

import com.business.bikerental.audit.AuditService;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.user.*;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StaffService {
    public record StaffRow(long id, String fullName, String email, String phone, boolean enabled) {}

    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder encoder;
    private final AuditService audit;

    public StaffService(JdbcTemplate jdbc, UserRepository users, RoleRepository roles, PasswordEncoder encoder, AuditService audit) {
        this.jdbc = jdbc;
        this.users = users;
        this.roles = roles;
        this.encoder = encoder;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<StaffRow> list() {
        return jdbc.query("""
                SELECT u.id, u.full_name, u.email, u.phone, u.enabled FROM users u JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id WHERE r.name = 'STAFF' ORDER BY u.full_name""",
                (rs, i) -> new StaffRow(rs.getLong("id"), rs.getString("full_name"), rs.getString("email"), rs.getString("phone"), rs.getBoolean("enabled")));
    }

    @Transactional
    public long create(Long adminId, String fullName, String email, String phone, String password) {
        String e = email.trim().toLowerCase();
        if (users.existsByEmail(e)) throw new ApiException(HttpStatus.CONFLICT, "EMAIL_TAKEN", "Email already in use");
        if (users.existsByPhone(phone)) throw new ApiException(HttpStatus.CONFLICT, "PHONE_TAKEN", "Mobile number already in use");
        User u = new User(e, phone, fullName.trim(), encoder.encode(password));
        u.getRoles().add(roles.findByName("STAFF").orElseThrow());
        long id = users.save(u).getId();
        audit.log(adminId, "STAFF_CREATED", "USER", String.valueOf(id), Map.of("email", e));
        return id;
    }

    /** Takes effect for new logins/refreshes immediately; an access token already issued lives out its 15 minutes. */
    @Transactional
    public void setActive(Long adminId, long staffId, boolean active) {
        int n = jdbc.update("""
                UPDATE users SET enabled = ? WHERE id = ? AND id IN (SELECT ur.user_id FROM user_roles ur JOIN roles r ON r.id = ur.role_id WHERE r.name = 'STAFF')""",
                active, staffId);
        if (n == 0) throw new ApiException(HttpStatus.NOT_FOUND, "STAFF_NOT_FOUND", "Staff member not found");
        audit.log(adminId, active ? "STAFF_ACTIVATED" : "STAFF_DEACTIVATED", "USER", String.valueOf(staffId), null);
    }
}
