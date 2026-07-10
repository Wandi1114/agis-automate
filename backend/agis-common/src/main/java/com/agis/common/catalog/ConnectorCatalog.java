package com.agis.common.catalog;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Static catalog of every step type the platform understands. Drives definition
 * validation in workflow-service and the self-documenting GET /api/connectors endpoint.
 * Connector implementations live in engine-service and must cover every non-control type here.
 */
public final class ConnectorCatalog {

    public record ConnectorInfo(String type, String description, String connectionType, List<String> inputs) {
    }

    public static final List<ConnectorInfo> CONNECTORS = List.of(
            new ConnectorInfo("http.request", "Perform an HTTP request; returns {status, headers, body}",
                    null, List.of("method", "url", "headers", "body")),
            new ConnectorInfo("email.send", "Send an email over SMTP",
                    "SMTP", List.of("to", "cc", "subject", "body", "html")),
            new ConnectorInfo("email.readInbox", "Read messages from an IMAP mailbox; returns an array of {from, subject, body, date}",
                    "IMAP", List.of("folder", "limit", "unreadOnly")),
            new ConnectorInfo("jira.createIssue", "Create a Jira issue; returns the created issue key",
                    "JIRA", List.of("project", "issueType", "summary", "description")),
            new ConnectorInfo("jira.searchIssues", "Search Jira issues with JQL; returns {issues: [...]}",
                    "JIRA", List.of("jql", "maxResults")),
            new ConnectorInfo("jira.addComment", "Add a comment to a Jira issue",
                    "JIRA", List.of("issueKey", "body")),
            new ConnectorInfo("control.if", "Branch on a condition; executes 'then' or 'else' steps",
                    null, List.of("condition", "then", "else")),
            new ConnectorInfo("control.foreach", "Iterate child steps over an array; exposes {{item}} and {{index}}",
                    null, List.of("items", "steps"))
    );

    public static final Set<String> TYPES = CONNECTORS.stream()
            .map(ConnectorInfo::type)
            .collect(Collectors.toUnmodifiableSet());

    private ConnectorCatalog() {
    }

    public static boolean isKnownType(String type) {
        return type != null && TYPES.contains(type);
    }
}
