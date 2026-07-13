package com.agis.workflow.connection;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.Folder;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.Transport;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Base64;
import java.util.Iterator;
import java.util.Map;
import java.util.Properties;

/**
 * Live-checks a connection config without saving it: connects to the actual
 * server with short timeouts and turns failures into plain-language messages
 * for non-technical users.
 */
@Service
public class ConnectionTester {

    private static final int TIMEOUT_MS = 6000;

    public record TestResult(boolean ok, String message) {
    }

    public TestResult test(String type, JsonNode config) {
        if (config == null || !config.isObject()) {
            return new TestResult(false, "The connection settings are incomplete.");
        }
        try {
            return switch (type == null ? "" : type) {
                case "SMTP" -> testSmtp(config);
                case "IMAP" -> testImap(config);
                case "JIRA" -> testJira(config);
                case "HTTP" -> testHttp(config);
                default -> new TestResult(false, "Unknown connection type: " + type);
            };
        } catch (Exception e) {
            return new TestResult(false, friendly(e, config));
        }
    }

    private TestResult testSmtp(JsonNode config) throws Exception {
        String host = config.path("host").asText("localhost");
        int port = config.path("port").asInt(25);
        String username = config.path("username").asText("");
        boolean auth = !username.isEmpty();

        Properties props = new Properties();
        props.put("mail.smtp.host", host);
        props.put("mail.smtp.port", String.valueOf(port));
        props.put("mail.smtp.auth", String.valueOf(auth));
        props.put("mail.smtp.connectiontimeout", String.valueOf(TIMEOUT_MS));
        props.put("mail.smtp.timeout", String.valueOf(TIMEOUT_MS));
        if (config.path("tls").asBoolean(false)) {
            props.put("mail.smtp.starttls.enable", "true");
        }

        Transport transport = Session.getInstance(props).getTransport("smtp");
        try {
            if (auth) {
                transport.connect(username, config.path("password").asText(""));
                return new TestResult(true, "Connected to " + host + ":" + port + " and signed in as " + username + ".");
            }
            transport.connect();
            return new TestResult(true, "Connected to the mail server at " + host + ":" + port + ".");
        } finally {
            try {
                transport.close();
            } catch (Exception ignored) {
            }
        }
    }

    private TestResult testImap(JsonNode config) throws Exception {
        boolean ssl = config.path("ssl").asBoolean(true);
        String protocol = ssl ? "imaps" : "imap";
        String host = config.path("host").asText("localhost");
        int port = config.path("port").asInt(ssl ? 993 : 143);

        Properties props = new Properties();
        props.put("mail." + protocol + ".host", host);
        props.put("mail." + protocol + ".port", String.valueOf(port));
        props.put("mail." + protocol + ".connectiontimeout", String.valueOf(TIMEOUT_MS));
        props.put("mail." + protocol + ".timeout", String.valueOf(TIMEOUT_MS));

        Store store = Session.getInstance(props).getStore(protocol);
        try {
            store.connect(host, port, config.path("username").asText(""), config.path("password").asText(""));
            Folder inbox = store.getFolder("INBOX");
            inbox.open(Folder.READ_ONLY);
            int count = inbox.getMessageCount();
            inbox.close(false);
            return new TestResult(true, "Signed in — the inbox currently holds " + count + " message" + (count == 1 ? "" : "s") + ".");
        } finally {
            try {
                store.close();
            } catch (Exception ignored) {
            }
        }
    }

    private TestResult testJira(JsonNode config) {
        String siteUrl = config.path("siteUrl").asText("").replaceAll("/+$", "");
        String email = config.path("email").asText("");
        String apiToken = config.path("apiToken").asText("");
        if (siteUrl.isEmpty()) {
            return new TestResult(false, "Please fill in the Jira site URL first.");
        }

        String basic = Base64.getEncoder().encodeToString((email + ":" + apiToken).getBytes());
        var response = restClient()
                .get()
                .uri(siteUrl + "/rest/api/3/myself")
                .header("Authorization", "Basic " + basic)
                .header("Accept", "application/json")
                .retrieve()
                .onStatus(s -> true, (req, res) -> {
                })
                .toEntity(JsonNode.class);

        int status = response.getStatusCode().value();
        if (status == 200 && response.getBody() != null) {
            String who = response.getBody().path("displayName").asText(email);
            return new TestResult(true, "Signed in to Jira as " + who + ".");
        }
        if (status == 401 || status == 403) {
            return new TestResult(false, "Jira rejected the sign-in — check the email address and API token.");
        }
        return new TestResult(false, "Jira answered with an unexpected status (" + status + ") — check the site URL.");
    }

    private TestResult testHttp(JsonNode config) {
        String baseUrl = config.path("baseUrl").asText("");
        if (baseUrl.isEmpty()) {
            return new TestResult(false, "Please fill in the base URL first.");
        }

        var request = restClient().get().uri(baseUrl);
        JsonNode headers = config.path("headers");
        if (headers.isObject()) {
            for (Iterator<Map.Entry<String, JsonNode>> it = headers.fields(); it.hasNext(); ) {
                Map.Entry<String, JsonNode> h = it.next();
                request = request.header(h.getKey(), h.getValue().asText());
            }
        }
        int status = request.retrieve()
                .onStatus(s -> true, (req, res) -> {
                })
                .toBodilessEntity()
                .getStatusCode()
                .value();

        if (status == 401 || status == 403) {
            return new TestResult(false, "The server answered " + status + " (not authorized) — check the headers/token.");
        }
        if (status >= 500) {
            return new TestResult(false, "The server answered with an error (status " + status + ").");
        }
        return new TestResult(true, "The server is reachable (answered with status " + status + ").");
    }

    private RestClient restClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(TIMEOUT_MS);
        factory.setReadTimeout(TIMEOUT_MS);
        return RestClient.builder().requestFactory(factory).build();
    }

    private static String friendly(Exception e, JsonNode config) {
        Throwable cause = e;
        while (cause != null) {
            if (cause instanceof AuthenticationFailedException) {
                return "Sign-in failed — check the username and password.";
            }
            if (cause instanceof UnknownHostException) {
                return "Host not found — check the server address for typos.";
            }
            if (cause instanceof ConnectException) {
                return "Could not reach " + config.path("host").asText(config.path("siteUrl").asText(config.path("baseUrl").asText("the server")))
                        + " — is the address and port correct?";
            }
            if (cause instanceof SocketTimeoutException) {
                return "The server did not answer in time — check the address, port and your network.";
            }
            cause = cause.getCause();
        }
        String msg = e.getMessage();
        return "Connection failed" + (msg == null || msg.isBlank() ? "." : ": " + msg);
    }
}
