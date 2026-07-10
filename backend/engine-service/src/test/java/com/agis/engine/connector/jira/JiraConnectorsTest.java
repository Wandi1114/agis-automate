package com.agis.engine.connector.jira;

import com.agis.common.entity.ConnectionEntity;
import com.agis.engine.connector.ConnectorException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JiraConnectorsTest {

    static WireMockServer server;
    final ObjectMapper mapper = new ObjectMapper();
    final JiraClient client = new JiraClient(new ObjectMapper());

    @BeforeAll
    static void startServer() {
        server = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
        server.start();
    }

    @AfterAll
    static void stopServer() {
        server.stop();
    }

    private ConnectionEntity jiraConnection() throws Exception {
        ConnectionEntity connection = new ConnectionEntity();
        connection.setName("my-jira");
        connection.setType("JIRA");
        connection.setConfig(mapper.readTree("""
                {"siteUrl": "%s", "email": "me@agis.com", "apiToken": "tok"}
                """.formatted(server.baseUrl())));
        return connection;
    }

    @Test
    void createIssueSendsAdfAndBasicAuth() throws Exception {
        server.stubFor(post(urlEqualTo("/rest/api/3/issue"))
                .withHeader("Authorization", containing("Basic "))
                .withRequestBody(matchingJsonPath("$.fields.project.key", containing("OPS")))
                .withRequestBody(matchingJsonPath("$.fields.description.type", containing("doc")))
                .willReturn(aResponse().withStatus(201)
                        .withBody("{\"id\": \"1\", \"key\": \"OPS-1\"}")));

        JiraCreateIssueConnector connector = new JiraCreateIssueConnector(client);
        JsonNode result = connector.execute(mapper.readTree("""
                {"project": "OPS", "summary": "It broke", "description": "boom"}
                """), jiraConnection());

        assertThat(result.get("key").asText()).isEqualTo("OPS-1");
    }

    @Test
    void searchIssuesPostsJql() throws Exception {
        server.stubFor(post(urlEqualTo("/rest/api/3/search/jql"))
                .withRequestBody(matchingJsonPath("$.jql", containing("project = OPS")))
                .willReturn(aResponse().withStatus(200)
                        .withBody("{\"issues\": [{\"key\": \"OPS-7\"}]}")));

        JiraSearchIssuesConnector connector = new JiraSearchIssuesConnector(client);
        JsonNode result = connector.execute(mapper.readTree(
                "{\"jql\": \"project = OPS\"}"), jiraConnection());

        assertThat(result.get("issues").get(0).get("key").asText()).isEqualTo("OPS-7");
    }

    @Test
    void jiraErrorBodySurfacesInException() throws Exception {
        server.stubFor(post(urlEqualTo("/rest/api/3/issue/OPS-1/comment"))
                .willReturn(aResponse().withStatus(401)
                        .withBody("{\"errorMessages\": [\"bad token\"]}")));

        JiraAddCommentConnector connector = new JiraAddCommentConnector(client);
        assertThatThrownBy(() -> connector.execute(mapper.readTree(
                "{\"issueKey\": \"OPS-1\", \"body\": \"hi\"}"), jiraConnection()))
                .isInstanceOf(ConnectorException.class)
                .hasMessageContaining("401")
                .hasMessageContaining("bad token");
    }
}
