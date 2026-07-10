package com.agis.engine.connector.jira;

import com.agis.common.entity.ConnectionEntity;
import com.agis.engine.connector.Connector;
import com.agis.engine.connector.ConnectorException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

/**
 * JQL search. Inputs: {jql, maxResults?=50}. Returns Jira's response,
 * whose {issues} array pairs well with control.foreach.
 */
@Component
public class JiraSearchIssuesConnector implements Connector {

    private final JiraClient client;

    public JiraSearchIssuesConnector(JiraClient client) {
        this.client = client;
    }

    @Override
    public String type() {
        return "jira.searchIssues";
    }

    @Override
    public JsonNode execute(JsonNode inputs, ConnectionEntity connection) throws ConnectorException {
        String jql = inputs.path("jql").asText(null);
        if (jql == null) {
            throw new ConnectorException("jira.searchIssues requires 'jql'");
        }
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.put("jql", jql);
        body.put("maxResults", inputs.path("maxResults").asInt(50));
        body.putArray("fields").add("summary").add("status").add("assignee").add("created");
        return client.post(connection, "/rest/api/3/search/jql", body);
    }
}
