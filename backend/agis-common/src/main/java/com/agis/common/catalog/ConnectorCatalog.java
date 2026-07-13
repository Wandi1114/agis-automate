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

    /** One field of a step's output, referenced in expressions as {@code {{steps.<id>.<path>}}}. */
    public record OutputField(String path, String description) {
    }

    /**
     * @param outputs    known fields of the step's output; a path of "" is the whole output
     * @param itemsPath  when the output contains an array usable in a foreach: the path of that
     *                   array within the output ("" when the output itself is the array), else null
     * @param itemFields known fields of one array element, referenced as {@code {{item.<field>}}}
     */
    public record ConnectorInfo(String type, String description, String connectionType,
                                List<String> inputs, List<OutputField> outputs,
                                String itemsPath, List<String> itemFields) {
    }

    public static final List<ConnectorInfo> CONNECTORS = List.of(
            new ConnectorInfo("http.request", "Perform an HTTP request; returns {status, headers, body}",
                    null, List.of("method", "url", "headers", "body"),
                    List.of(new OutputField("status", "HTTP status code (number)"),
                            new OutputField("headers", "Response headers (object)"),
                            new OutputField("body", "Response body — parsed JSON when the response is JSON")),
                    null, List.of()),
            new ConnectorInfo("email.send", "Send an email over SMTP",
                    "SMTP", List.of("to", "cc", "subject", "body", "html"),
                    List.of(new OutputField("sent", "true when the mail was accepted"),
                            new OutputField("to", "Recipient address"),
                            new OutputField("subject", "Subject that was sent")),
                    null, List.of()),
            new ConnectorInfo("email.readInbox", "Read messages from an IMAP mailbox; returns an array of {from, subject, body, date}",
                    "IMAP", List.of("folder", "limit", "unreadOnly"),
                    List.of(new OutputField("", "All messages (array)")),
                    "", List.of("from", "subject", "body", "date")),
            new ConnectorInfo("jira.createIssue", "Create a Jira issue; returns the created issue key",
                    "JIRA", List.of("project", "issueType", "summary", "description"),
                    List.of(new OutputField("key", "Created issue key (e.g. OPS-123)"),
                            new OutputField("id", "Internal issue id"),
                            new OutputField("self", "API URL of the created issue")),
                    null, List.of()),
            new ConnectorInfo("jira.searchIssues", "Search Jira issues with JQL; returns {issues: [...]}",
                    "JIRA", List.of("jql", "maxResults"),
                    List.of(new OutputField("issues", "Array of matching issues")),
                    "issues", List.of("key", "fields.summary", "fields.status.name", "fields.created")),
            new ConnectorInfo("jira.addComment", "Add a comment to a Jira issue",
                    "JIRA", List.of("issueKey", "body"),
                    List.of(new OutputField("id", "Created comment id")),
                    null, List.of()),
            new ConnectorInfo("json.parse", "Parse unknown JSON (string or object) into a typed value; the parsed value is the step output",
                    null, List.of("content", "schema"),
                    List.of(new OutputField("", "The parsed value — reference any field as {{steps.<id>.<path>}}")),
                    null, List.of()),
            new ConnectorInfo("control.if", "Branch on a condition; executes 'then' or 'else' steps",
                    null, List.of("condition", "then", "else"),
                    List.of(), null, List.of()),
            new ConnectorInfo("control.foreach", "Iterate child steps over an array; exposes {{item}} and {{index}}",
                    null, List.of("items", "steps"),
                    List.of(), null, List.of()),
            new ConnectorInfo("control.setVariable", "Assign a new value to a declared workflow variable ({{vars.<name>}})",
                    null, List.of("name", "value"),
                    List.of(), null, List.of())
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
