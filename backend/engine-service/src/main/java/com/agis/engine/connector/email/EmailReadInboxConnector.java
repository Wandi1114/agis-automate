package com.agis.engine.connector.email;

import com.agis.common.entity.ConnectionEntity;
import com.agis.engine.connector.Connector;
import com.agis.engine.connector.ConnectorException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.mail.Flags;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.search.FlagTerm;
import org.springframework.stereotype.Component;

import java.util.Properties;

/**
 * Reads a mailbox over IMAP using an IMAP connection:
 * config {host, port, username, password, ssl?}.
 * Inputs: {folder?="INBOX", limit?=10, unreadOnly?=true}.
 * Returns an array of {from, subject, body, date} — pairs well with control.foreach.
 */
@Component
public class EmailReadInboxConnector implements Connector {

    @Override
    public String type() {
        return "email.readInbox";
    }

    @Override
    public JsonNode execute(JsonNode inputs, ConnectionEntity connection) throws ConnectorException {
        if (connection == null) {
            throw new ConnectorException("email.readInbox requires an IMAP connection");
        }
        JsonNode config = connection.getConfig();
        String folderName = inputs.path("folder").asText("INBOX");
        int limit = inputs.path("limit").asInt(10);
        boolean unreadOnly = inputs.path("unreadOnly").asBoolean(true);
        boolean ssl = config.path("ssl").asBoolean(false);

        Properties props = new Properties();
        String protocol = ssl ? "imaps" : "imap";
        props.put("mail." + protocol + ".host", config.path("host").asText("localhost"));
        props.put("mail." + protocol + ".port", String.valueOf(config.path("port").asInt(ssl ? 993 : 143)));

        try {
            Session session = Session.getInstance(props);
            try (Store store = session.getStore(protocol)) {
                store.connect(config.path("host").asText("localhost"),
                        config.path("username").asText(), config.path("password").asText());
                Folder folder = store.getFolder(folderName);
                folder.open(Folder.READ_ONLY);
                try {
                    Message[] messages = unreadOnly
                            ? folder.search(new FlagTerm(new Flags(Flags.Flag.SEEN), false))
                            : folder.getMessages();

                    ArrayNode result = JsonNodeFactory.instance.arrayNode();
                    // newest first
                    for (int i = messages.length - 1; i >= 0 && result.size() < limit; i--) {
                        Message message = messages[i];
                        ObjectNode mail = result.addObject();
                        mail.put("from", message.getFrom() != null && message.getFrom().length > 0
                                ? message.getFrom()[0].toString() : "");
                        mail.put("subject", message.getSubject() == null ? "" : message.getSubject());
                        mail.put("body", extractText(message));
                        mail.put("date", message.getSentDate() == null ? "" : message.getSentDate().toString());
                    }
                    return result;
                } finally {
                    folder.close(false);
                }
            }
        } catch (Exception e) {
            throw new ConnectorException("Reading inbox failed: " + e.getMessage(), e);
        }
    }

    private String extractText(Message message) {
        try {
            Object content = message.getContent();
            if (content instanceof String text) {
                return text;
            }
            if (content instanceof MimeMultipart multipart) {
                for (int i = 0; i < multipart.getCount(); i++) {
                    var part = multipart.getBodyPart(i);
                    if (part.isMimeType("text/plain")) {
                        return String.valueOf(part.getContent());
                    }
                }
                if (multipart.getCount() > 0) {
                    return String.valueOf(multipart.getBodyPart(0).getContent());
                }
            }
            return "";
        } catch (Exception e) {
            return "";
        }
    }
}
