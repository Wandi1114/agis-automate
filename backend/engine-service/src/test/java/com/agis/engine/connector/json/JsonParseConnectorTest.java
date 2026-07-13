package com.agis.engine.connector.json;

import com.agis.engine.connector.ConnectorException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JsonParseConnectorTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final JsonParseConnector connector = new JsonParseConnector(mapper);

    @Test
    void parsesJsonStringContent() throws Exception {
        JsonNode result = connector.execute(mapper.readTree("""
                {"content": "{\\"customer\\": {\\"name\\": \\"Ada\\", \\"vip\\": true}, \\"total\\": 42.5}"}
                """), null);

        assertThat(result.at("/customer/name").asText()).isEqualTo("Ada");
        assertThat(result.at("/customer/vip").asBoolean()).isTrue();
        assertThat(result.at("/total").asDouble()).isEqualTo(42.5);
    }

    @Test
    void passesThroughAlreadyStructuredContent() throws Exception {
        JsonNode result = connector.execute(mapper.readTree("""
                {"content": {"items": [1, 2, 3]}}
                """), null);

        assertThat(result.at("/items/2").asInt()).isEqualTo(3);
    }

    @Test
    void rejectsInvalidJsonString() throws Exception {
        JsonNode inputs = mapper.readTree("""
                {"content": "{not json"}
                """);

        assertThatThrownBy(() -> connector.execute(inputs, null))
                .isInstanceOf(ConnectorException.class)
                .hasMessageContaining("not valid JSON");
    }

    @Test
    void rejectsMissingContent() throws Exception {
        JsonNode inputs = mapper.readTree("{}");

        assertThatThrownBy(() -> connector.execute(inputs, null))
                .isInstanceOf(ConnectorException.class)
                .hasMessageContaining("requires 'content'");
    }

    @Test
    void acceptsContentMatchingSchema() throws Exception {
        JsonNode result = connector.execute(mapper.readTree("""
                {
                  "content": {"orders": [{"id": 1, "state": "OPEN"}], "count": 1},
                  "schema": {
                    "type": "object",
                    "required": ["orders"],
                    "properties": {
                      "count": {"type": "integer"},
                      "orders": {
                        "type": "array",
                        "items": {
                          "type": "object",
                          "properties": {"id": {"type": "integer"}, "state": {"type": "string"}}
                        }
                      }
                    }
                  }
                }
                """), null);

        assertThat(result.at("/orders/0/state").asText()).isEqualTo("OPEN");
    }

    @Test
    void reportsSchemaViolationsWithPaths() throws Exception {
        JsonNode inputs = mapper.readTree("""
                {
                  "content": {"orders": [{"id": "one"}]},
                  "schema": {
                    "type": "object",
                    "required": ["orders", "count"],
                    "properties": {
                      "orders": {"type": "array", "items": {"type": "object",
                        "properties": {"id": {"type": "integer"}}}}
                    }
                  }
                }
                """);

        assertThatThrownBy(() -> connector.execute(inputs, null))
                .isInstanceOf(ConnectorException.class)
                .hasMessageContaining("missing required property 'count'")
                .hasMessageContaining("$.orders[0].id: expected integer but got string");
    }
}
