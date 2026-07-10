package com.agis.workflow.connection;

import com.agis.common.entity.ConnectionEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ConnectionServiceTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void redactsSecretsButKeepsOtherFields() throws Exception {
        ConnectionEntity entity = new ConnectionEntity();
        entity.setName("my-jira");
        entity.setType("JIRA");
        entity.setConfig(mapper.readTree("""
                {"siteUrl": "https://x.atlassian.net", "email": "a@b.c", "apiToken": "supersecret"}
                """));

        ConnectionEntity redacted = ConnectionService.redacted(entity);

        assertThat(redacted.getConfig().get("apiToken").asText()).isEqualTo("***");
        assertThat(redacted.getConfig().get("siteUrl").asText()).isEqualTo("https://x.atlassian.net");
        // original untouched
        assertThat(entity.getConfig().get("apiToken").asText()).isEqualTo("supersecret");
    }

    @Test
    void detectsConnectionReferencesDeepInDefinitions() throws Exception {
        var definition = mapper.readTree("""
                { "steps": [ { "id": "if1", "type": "control.if", "condition": "x",
                    "then": [ { "id": "s", "type": "email.send", "connection": "team-mail" } ] } ] }
                """);
        assertThat(ConnectionService.referencesConnection(definition, "team-mail")).isTrue();
        assertThat(ConnectionService.referencesConnection(definition, "other")).isFalse();
    }
}
