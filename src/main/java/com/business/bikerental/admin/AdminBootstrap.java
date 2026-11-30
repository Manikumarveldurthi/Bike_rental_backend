package com.business.bikerental.admin;

import com.business.bikerental.user.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Creates the first owner account from environment variables, only when no ADMIN exists. The password is never logged. */
@Component
public class AdminBootstrap implements ApplicationRunner {
    @ConfigurationProperties(prefix = "app.bootstrap")
    public record Props(String adminEmail, String adminPassword, String adminPhone) {}

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);
    private final Props props;
    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder encoder;

    public AdminBootstrap(Props props, JdbcTemplate jdbc, UserRepository users, RoleRepository roles, PasswordEncoder encoder) {
        this.props = props;
        this.jdbc = jdbc;
        this.users = users;
        this.roles = roles;
        this.encoder = encoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (props.adminEmail() == null || props.adminEmail().isBlank()) return;
        Integer existing = jdbc.queryForObject("SELECT COUNT(*) FROM user_roles ur JOIN roles r ON r.id = ur.role_id WHERE r.name = 'ADMIN'", Integer.class);
        if (existing != null && existing > 0) return;
        if (props.adminPassword() == null || props.adminPassword().length() < 12
                || props.adminPhone() == null || !props.adminPhone().matches("^[6-9][0-9]{9}$")) {
            log.warn("ADMIN_EMAIL set but ADMIN_PASSWORD (min 12 chars) or ADMIN_PHONE (10 digits) is invalid; owner account NOT created");
            return;
        }
        User admin = new User(props.adminEmail().trim().toLowerCase(), props.adminPhone(), "Owner", encoder.encode(props.adminPassword()));
        admin.getRoles().add(roles.findByName("ADMIN").orElseThrow());
        users.save(admin);
        log.info("Owner account created for {}", props.adminEmail());
    }
}
