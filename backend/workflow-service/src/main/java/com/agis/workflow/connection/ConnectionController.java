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
    private final ConnectionTester tester;

    public ConnectionController(ConnectionService service, ConnectionTester tester) {
        this.service = service;
        this.tester = tester;
    }

    public record CreateConnectionRequest(String name, String type, JsonNode config) {
    }

    public record TestConnectionRequest(String type, JsonNode config) {
    }

    /** Live-checks a connection config without saving it. */
    @PostMapping("/test")
    public ConnectionTester.TestResult test(@RequestBody TestConnectionRequest request) {
        return tester.test(request.type(), request.config());
    }

    /** Re-tests an already saved connection using its stored (unredacted) config. */
    @PostMapping("/{name}/test")
    public ConnectionTester.TestResult testExisting(@PathVariable String name) {
        ConnectionEntity entity = service.getByName(name);
        return tester.test(entity.getType(), entity.getConfig());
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
