package com.agis.engine.connector.http;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

class HttpRequestConnectorTest {

    static WireMockServer server;
    final ObjectMapper mapper = new ObjectMapper();
    final HttpRequestConnector connector = new HttpRequestConnector(new ObjectMapper());

    @BeforeAll
    static void startServer() {
        server = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
        server.start();
    }

    @AfterAll
    static void stopServer() {
        server.stop();
    }

    @Test
    void getRequestParsesJsonBody() throws Exception {
        server.stubFor(get(urlEqualTo("/errors"))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"count\": 2}")));

        JsonNode inputs = mapper.readTree(
                "{\"method\": \"GET\", \"url\": \"" + server.baseUrl() + "/errors\"}");
        JsonNode result = connector.execute(inputs, null);

        assertThat(result.get("status").asInt()).isEqualTo(200);
        assertThat(result.get("body").get("count").asInt()).isEqualTo(2);
    }

    @Test
    void postSendsBodyAndHeaders() throws Exception {
        server.stubFor(post(urlEqualTo("/things"))
                .withHeader("X-Api-Key", equalTo("k1"))
                .withRequestBody(equalToJson("{\"name\": \"agis\"}"))
                .willReturn(aResponse().withStatus(201).withBody("{\"id\": 9}")));

        JsonNode inputs = mapper.readTree("""
                {"method": "POST", "url": "%s/things",
                 "headers": {"X-Api-Key": "k1"},
                 "body": {"name": "agis"}}
                """.formatted(server.baseUrl()));
        JsonNode result = connector.execute(inputs, null);

        assertThat(result.get("status").asInt()).isEqualTo(201);
        assertThat(result.get("body").get("id").asInt()).isEqualTo(9);
    }

    @Test
    void non2xxStatusIsDataNotError() throws Exception {
        server.stubFor(get(urlEqualTo("/missing"))
                .willReturn(aResponse().withStatus(404).withBody("nope")));

        JsonNode inputs = mapper.readTree(
                "{\"method\": \"GET\", \"url\": \"" + server.baseUrl() + "/missing\"}");
        JsonNode result = connector.execute(inputs, null);

        assertThat(result.get("status").asInt()).isEqualTo(404);
        assertThat(result.get("body").asText()).isEqualTo("nope");
    }
}
