package com.agis.engine.connector.jira;

import com.agis.common.entity.ConnectionEntity;
import com.agis.engine.connector.Connector;
import com.agis.engine.connector.ConnectorException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

/**
 * Creates a Jira issue. Inputs: {project, issueType?="Task", summary, description?}.
 * Returns Jira's response: {id, key, self}.
 */
@Component
public class JiraCreateIssueConnector implements Connector {

    private final JiraClient client;

    public JiraCreateIssueConnector(JiraClient client) {
        this.client = client;
    }

    @Override
    public String type() {
        return "jira.createIssue";
    }

    @Override
    public JsonNode execute(JsonNode inputs, ConnectionEntity connection) throws ConnectorException {
        String project = inputs.path("project").asText(null);
        String summary = inputs.path("summary").asText(null);
        if (project == null || summary == null) {
            throw new ConnectorException("jira.createIssue requires 'project' and 'summary'");
        }

        ObjectNode fields = JsonNodeFactory.instance.objectNode();
        fields.putObject("project").put("key", project);
        fields.putObject("issuetype").put("name", inputs.path("issueType").asText("Task"));
        fields.put("summary", summary);
        if (inputs.hasNonNull("description")) {
            fields.set("description", adfParagraph(inputs.get("description").asText()));
        }

        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.set("fields", fields);
        return client.post(connection, "/rest/api/3/issue", body);
    }

    /** Jira Cloud v3 requires descriptions in Atlassian Document Format. */
    static JsonNode adfParagraph(String text) {
        ObjectNode doc = JsonNodeFactory.instance.objectNode();
        doc.put("type", "doc");
        doc.put("version", 1);
        ObjectNode paragraph = doc.putArray("content").addObject();
        paragraph.put("type", "paragraph");
        ObjectNode textNode = paragraph.putArray("content").addObject();
        textNode.put("type", "text");
        textNode.put("text", text);
        return doc;
    }
}
