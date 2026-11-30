package com.business.bikerental.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Append-only record of who did what. Joins the caller's transaction so an action and its audit row commit together. */
@Service
public class AuditService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public AuditService(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public void log(Long actorUserId, String action, String entityType, String entityId, Map<String, ?> details) {
        String json = null;
        try {
            json = details == null ? null : mapper.writeValueAsString(details);
        } catch (JsonProcessingException ignored) { /* audit must never break the action */ }
        jdbc.update("INSERT INTO audit_logs (actor_user_id, action, entity_type, entity_id, details) VALUES (?,?,?,?,?)",
                actorUserId, action, entityType, entityId, json);
    }
}
