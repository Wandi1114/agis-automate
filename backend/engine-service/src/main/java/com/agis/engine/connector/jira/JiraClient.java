package com.agis.engine.connector.jira;

import com.agis.common.entity.ConnectionEntity;
import com.agis.engine.connector.ConnectorException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Shared plumbing for Jira Cloud REST v3 calls: base URL + Basic auth from a
 * JIRA connection {siteUrl, email, apiToken}. Non-2xx responses become
 * ConnectorExceptions carrying Jira's error body.
 */
@Component
public class JiraClient {

    private final ObjectMapper mapper;

    public JiraClient(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public JsonNode post(ConnectionEntity connection, String path, JsonNode body) throws ConnectorException {
        if (connection == null) {
            throw new ConnectorException("Jira steps require a JIRA connection");
        }
        JsonNode config = connection.getConfig();
        String siteUrl = config.path("siteUrl").asText("");
        String email = config.path("email").asText("");
        String apiToken = config.path("apiToken").asText("");
        if (siteUrl.isEmpty() || email.isEmpty() || apiToken.isEmpty()) {
            throw new ConnectorException("JIRA connection needs siteUrl, email and apiToken");
        }
        String auth = Base64.getEncoder()
                .encodeToString((email + ":" + apiToken).getBytes(StandardCharsets.UTF_8));

        try {
            return RestClient.create()
                    .post()
                    .uri(siteUrl.replaceAll("/$", "") + path)
                    .header("Authorization", "Basic " + auth)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body.toString())
                    .exchange((req, res) -> {
                        String responseBody = new String(res.getBody().readAllBytes());
                        if (!res.getStatusCode().is2xxSuccessful()) {
                            throw new RuntimeException("Jira returned " + res.getStatusCode().value()
                                    + ": " + responseBody);
                        }
                        if (responseBody.isBlank()) {
                            return JsonNodeFactory.instance.objectNode();
                        }
                        try {
                            return mapper.readTree(responseBody);
                        } catch (Exception e) {
                            return JsonNodeFactory.instance.textNode(responseBody);
                        }
                    });
        } catch (Exception e) {
            throw new ConnectorException("Jira call " + path + " failed: " + e.getMessage(), e);
        }
    }
}
