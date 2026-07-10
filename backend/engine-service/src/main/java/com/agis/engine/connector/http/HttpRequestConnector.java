package com.agis.engine.connector.http;

import com.agis.common.entity.ConnectionEntity;
import com.agis.engine.connector.Connector;
import com.agis.engine.connector.ConnectorException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Iterator;
import java.util.Map;

/**
 * Generic HTTP action. A non-2xx status is data, not an error — workflows branch
 * on {{steps.x.status}}. An optional HTTP connection supplies a base URL and
 * default headers.
 */
@Component
public class HttpRequestConnector implements Connector {

    private final ObjectMapper mapper;

    public HttpRequestConnector(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public String type() {
        return "http.request";
    }

    @Override
    public JsonNode execute(JsonNode inputs, ConnectionEntity connection) throws ConnectorException {
        String method = inputs.path("method").asText("GET").toUpperCase();
        String url = inputs.path("url").asText(null);

        String baseUrl = connection != null ? connection.getConfig().path("baseUrl").asText("") : "";
        if (url == null && baseUrl.isEmpty()) {
            throw new ConnectorException("http.request requires 'url'");
        }
        String fullUrl = url == null ? baseUrl : (url.startsWith("http") ? url : baseUrl + url);

        try {
            RestClient.RequestBodySpec request = RestClient.create()
                    .method(HttpMethod.valueOf(method))
                    .uri(fullUrl);

            if (connection != null && connection.getConfig().has("headers")) {
                applyHeaders(request, connection.getConfig().get("headers"));
            }
            if (inputs.has("headers")) {
                applyHeaders(request, inputs.get("headers"));
            }
            if (inputs.has("body") && !inputs.get("body").isNull()) {
                request.contentType(MediaType.APPLICATION_JSON);
                request.body(inputs.get("body").toString());
            }

            return request.exchange((req, res) -> {
                ObjectNode result = JsonNodeFactory.instance.objectNode();
                result.put("status", res.getStatusCode().value());
                ObjectNode headers = result.putObject("headers");
                res.getHeaders().forEach((name, values) -> headers.put(name, values.get(0)));
                String bodyText = new String(res.getBody().readAllBytes());
                result.set("body", parseBody(bodyText));
                return result;
            });
        } catch (Exception e) {
            throw new ConnectorException("HTTP request to " + fullUrl + " failed: " + e.getMessage(), e);
        }
    }

    private void applyHeaders(RestClient.RequestBodySpec request, JsonNode headers) {
        for (Iterator<Map.Entry<String, JsonNode>> it = headers.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> header = it.next();
            request.header(header.getKey(), header.getValue().asText());
        }
    }

    private JsonNode parseBody(String bodyText) {
        if (bodyText == null || bodyText.isBlank()) {
            return JsonNodeFactory.instance.nullNode();
        }
        try {
            return mapper.readTree(bodyText);
        } catch (Exception notJson) {
            return JsonNodeFactory.instance.textNode(bodyText);
        }
    }
}
