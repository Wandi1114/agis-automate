package com.agis.workflow.connection;

import com.agis.common.entity.ConnectionEntity;
import com.agis.common.repo.ConnectionRepository;
import com.agis.common.repo.WorkflowRepository;
import com.agis.workflow.api.ApiExceptionHandler.ConflictException;
import com.agis.workflow.api.ApiExceptionHandler.NotFoundException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;

import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class ConnectionService {

    private static final Set<String> VALID_TYPES = Set.of("SMTP", "IMAP", "JIRA", "HTTP");
    private static final Set<String> SECRET_FIELDS = Set.of("password", "apiToken");

    private final ConnectionRepository connections;
    private final WorkflowRepository workflows;

    public ConnectionService(ConnectionRepository connections, WorkflowRepository workflows) {
        this.connections = connections;
        this.workflows = workflows;
    }

    public ConnectionEntity create(String name, String type, JsonNode config) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Connection name is required");
        }
        if (type == null || !VALID_TYPES.contains(type)) {
            throw new IllegalArgumentException("Connection type must be one of " + VALID_TYPES);
        }
        if (config == null || !config.isObject()) {
            throw new IllegalArgumentException("Connection config must be a JSON object");
        }
        if (connections.existsByName(name)) {
            throw new ConflictException("Connection '" + name + "' already exists");
        }
        ConnectionEntity entity = new ConnectionEntity();
        entity.setId(UUID.randomUUID());
        entity.setName(name);
        entity.setType(type);
        entity.setConfig(config);
        return connections.save(entity);
    }

    public List<ConnectionEntity> listRedacted() {
        return connections.findAll().stream().map(ConnectionService::redacted).toList();
    }

    /** The stored entity with its full (unredacted) config — server-side use only. */
    public ConnectionEntity getByName(String name) {
        return connections.findByName(name)
                .orElseThrow(() -> new NotFoundException("Connection '" + name + "' not found"));
    }

    public void delete(String name) {
        ConnectionEntity entity = connections.findByName(name)
                .orElseThrow(() -> new NotFoundException("Connection '" + name + "' not found"));
        if (isReferenced(name)) {
            throw new ConflictException("Connection '" + name + "' is referenced by a workflow");
        }
        connections.delete(entity);
    }

    private boolean isReferenced(String name) {
        return workflows.findAll().stream()
                .anyMatch(wf -> referencesConnection(wf.getDefinition(), name));
    }

    static boolean referencesConnection(JsonNode node, String name) {
        if (node == null) {
            return false;
        }
        if (node.isObject()) {
            JsonNode conn = node.get("connection");
            if (conn != null && conn.isTextual() && conn.asText().equals(name)) {
                return true;
            }
            for (Iterator<JsonNode> it = node.elements(); it.hasNext(); ) {
                if (referencesConnection(it.next(), name)) {
                    return true;
                }
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                if (referencesConnection(child, name)) {
                    return true;
                }
            }
        }
        return false;
    }

    static ConnectionEntity redacted(ConnectionEntity entity) {
        ConnectionEntity copy = new ConnectionEntity();
        copy.setId(entity.getId());
        copy.setName(entity.getName());
        copy.setType(entity.getType());
        copy.setCreatedAt(entity.getCreatedAt());
        ObjectNode config = entity.getConfig().deepCopy();
        for (String field : SECRET_FIELDS) {
            if (config.has(field)) {
                config.put(field, "***");
            }
        }
        copy.setConfig(config);
        return copy;
    }
}
