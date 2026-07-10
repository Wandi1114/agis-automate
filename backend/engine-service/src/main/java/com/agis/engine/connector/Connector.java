package com.agis.engine.connector;

import com.agis.common.entity.ConnectionEntity;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * A single executable action (e.g. "jira.createIssue"). Inputs arrive with all
 * expressions already resolved; the returned JSON becomes {@code steps.<id>} in
 * the run context for later steps to reference.
 */
public interface Connector {

    String type();

    JsonNode execute(JsonNode inputs, ConnectionEntity connection) throws ConnectorException;
}
