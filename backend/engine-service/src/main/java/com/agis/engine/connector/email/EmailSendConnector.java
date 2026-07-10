package com.agis.engine.connector.email;

import com.agis.common.entity.ConnectionEntity;
import com.agis.engine.connector.Connector;
import com.agis.engine.connector.ConnectorException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.stereotype.Component;

import java.util.Properties;

/**
 * Sends mail over SMTP using an SMTP connection:
 * config {host, port, username?, password?, tls?, from?}.
 * Inputs: {to, cc?, subject, body, html?}.
 */
@Component
public class EmailSendConnector implements Connector {

    @Override
    public String type() {
        return "email.send";
    }

    @Override
    public JsonNode execute(JsonNode inputs, ConnectionEntity connection) throws ConnectorException {
        if (connection == null) {
            throw new ConnectorException("email.send requires an SMTP connection");
        }
        JsonNode config = connection.getConfig();
        String to = inputs.path("to").asText(null);
        String subject = inputs.path("subject").asText("");
        String body = inputs.path("body").asText("");
        if (to == null || to.isBlank()) {
            throw new ConnectorException("email.send requires 'to'");
        }

        Properties props = new Properties();
        props.put("mail.smtp.host", config.path("host").asText("localhost"));
        props.put("mail.smtp.port", String.valueOf(config.path("port").asInt(25)));
        boolean auth = config.hasNonNull("username") && !config.path("username").asText().isEmpty();
        props.put("mail.smtp.auth", String.valueOf(auth));
        if (config.path("tls").asBoolean(false)) {
            props.put("mail.smtp.starttls.enable", "true");
        }

        try {
            Session session = Session.getInstance(props);
            MimeMessage message = new MimeMessage(session);
            String from = config.path("from").asText(
                    config.path("username").asText("agis-automate@localhost"));
            message.setFrom(new InternetAddress(from));
            message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(to));
            if (inputs.hasNonNull("cc") && !inputs.path("cc").asText().isBlank()) {
                message.setRecipients(Message.RecipientType.CC, InternetAddress.parse(inputs.get("cc").asText()));
            }
            message.setSubject(subject);
            if (inputs.path("html").asBoolean(false)) {
                message.setContent(body, "text/html; charset=utf-8");
            } else {
                message.setText(body);
            }

            if (auth) {
                try (Transport transport = session.getTransport("smtp")) {
                    transport.connect(config.path("username").asText(), config.path("password").asText());
                    transport.sendMessage(message, message.getAllRecipients());
                }
            } else {
                Transport.send(message);
            }

            ObjectNode result = JsonNodeFactory.instance.objectNode();
            result.put("sent", true);
            result.put("to", to);
            result.put("subject", subject);
            return result;
        } catch (Exception e) {
            throw new ConnectorException("Sending email failed: " + e.getMessage(), e);
        }
    }
}
