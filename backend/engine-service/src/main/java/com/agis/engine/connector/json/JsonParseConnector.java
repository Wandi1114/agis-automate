package com.agis.engine.connector.json;

import com.agis.common.entity.ConnectionEntity;
import com.agis.engine.connector.Connector;
import com.agis.engine.connector.ConnectorException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Parses unknown JSON into a typed value the rest of the workflow can reference
 * (the Power-Automate "Parse JSON" action). 'content' may be a JSON string or an
 * already-structured value ({{steps.x.body}}, {{trigger}}, …); the optional
 * 'schema' (JSON-Schema subset: type / properties / items / required) is checked
 * against the parsed value so downstream references fail here, with a clear
 * message, instead of deep inside a later step. The parsed value itself is the
 * step output: {{steps.<id>.<path>}}.
 */
@Component
public class JsonParseConnector implements Connector {

    private final ObjectMapper mapper;

    public JsonParseConnector(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public String type() {
        return "json.parse";
    }

    @Override
    public JsonNode execute(JsonNode inputs, ConnectionEntity connection) throws ConnectorException {
        JsonNode content = inputs.get("content");
        if (content == null || content.isNull() || content.isMissingNode()) {
            throw new ConnectorException("json.parse requires 'content'");
        }

        JsonNode parsed = content;
        if (content.isTextual()) {
            String text = content.asText();
            if (text.isBlank()) {
                throw new ConnectorException("json.parse 'content' is an empty string");
            }
            try {
                parsed = mapper.readTree(text);
            } catch (Exception e) {
                throw new ConnectorException("json.parse 'content' is not valid JSON: " + e.getMessage(), e);
            }
        }

        JsonNode schema = inputs.get("schema");
        if (schema != null && schema.isObject() && !schema.isEmpty()) {
            List<String> violations = new ArrayList<>();
            validate(parsed, schema, "$", violations);
            if (!violations.isEmpty()) {
                throw new ConnectorException("json.parse: content does not match schema — "
                        + String.join("; ", violations));
            }
        }
        return parsed;
    }

    private void validate(JsonNode value, JsonNode schema, String path, List<String> violations) {
        String expected = schema.path("type").asText("");
        if (!expected.isEmpty() && !matchesType(value, expected)) {
            violations.add(path + ": expected " + expected + " but got " + typeName(value));
            return;
        }

        if (value.isObject()) {
            for (JsonNode required : schema.path("required")) {
                if (!value.has(required.asText())) {
                    violations.add(path + ": missing required property '" + required.asText() + "'");
                }
            }
            JsonNode properties = schema.path("properties");
            properties.fieldNames().forEachRemaining(name -> {
                if (value.has(name)) {
                    validate(value.get(name), properties.get(name), path + "." + name, violations);
                }
            });
        }

        if (value.isArray() && schema.path("items").isObject()) {
            for (int i = 0; i < value.size(); i++) {
                validate(value.get(i), schema.get("items"), path + "[" + i + "]", violations);
            }
        }
    }

    private boolean matchesType(JsonNode value, String expected) {
        return switch (expected) {
            case "object" -> value.isObject();
            case "array" -> value.isArray();
            case "string" -> value.isTextual();
            case "integer" -> value.isIntegralNumber();
            case "number" -> value.isNumber();
            case "boolean" -> value.isBoolean();
            case "null" -> value.isNull();
            default -> true; // unknown type keyword: don't block the run
        };
    }

    private String typeName(JsonNode value) {
        if (value.isObject()) return "object";
        if (value.isArray()) return "array";
        if (value.isTextual()) return "string";
        if (value.isIntegralNumber()) return "integer";
        if (value.isNumber()) return "number";
        if (value.isBoolean()) return "boolean";
        if (value.isNull()) return "null";
        return value.getNodeType().name().toLowerCase();
    }
}
