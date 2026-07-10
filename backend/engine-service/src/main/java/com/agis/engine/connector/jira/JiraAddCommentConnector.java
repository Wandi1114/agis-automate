package com.agis.engine.connector.jira;

import com.agis.common.entity.ConnectionEntity;
import com.agis.engine.connector.Connector;
import com.agis.engine.connector.ConnectorException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

/** Adds a comment to an issue. Inputs: {issueKey, body}. */
@Component
public class JiraAddCommentConnector implements Connector {

    private final JiraClient client;

    public JiraAddCommentConnector(JiraClient client) {
        this.client = client;
    }

    @Override
    public String type() {
        return "jira.addComment";
    }

    @Override
    public JsonNode execute(JsonNode inputs, ConnectionEntity connection) throws ConnectorException {
        String issueKey = inputs.path("issueKey").asText(null);
        String text = inputs.path("body").asText(null);
        if (issueKey == null || text == null) {
            throw new ConnectorException("jira.addComment requires 'issueKey' and 'body'");
        }
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.set("body", JiraCreateIssueConnector.adfParagraph(text));
        return client.post(connection, "/rest/api/3/issue/" + issueKey + "/comment", body);
    }
}
