package com.agis.workflow.connection;

import com.agis.common.entity.ConnectionEntity;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/connections")
public class ConnectionController {

    private final ConnectionService service;

    public ConnectionController(ConnectionService service) {
        this.service = service;
    }

    public record CreateConnectionRequest(String name, String type, JsonNode config) {
    }

    @PostMapping
    public ResponseEntity<ConnectionEntity> create(@RequestBody CreateConnectionRequest request) {
        ConnectionEntity created = service.create(request.name(), request.type(), request.config());
        return ResponseEntity.status(HttpStatus.CREATED).body(ConnectionService.redacted(created));
    }

    @GetMapping
    public List<ConnectionEntity> list() {
        return service.listRedacted();
    }

    @DeleteMapping("/{name}")
    public ResponseEntity<Void> delete(@PathVariable String name) {
        service.delete(name);
        return ResponseEntity.noContent().build();
    }
}
