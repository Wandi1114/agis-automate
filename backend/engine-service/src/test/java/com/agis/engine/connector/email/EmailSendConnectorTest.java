package com.agis.engine.connector.email;

import com.agis.common.entity.ConnectionEntity;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.ServerSetupTest;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;

class EmailSendConnectorTest {

    @RegisterExtension
    static GreenMailExtension greenMail = new GreenMailExtension(ServerSetupTest.SMTP);

    private final ObjectMapper mapper = new ObjectMapper();
    private final EmailSendConnector connector = new EmailSendConnector();

    @Test
    void sendsPlainTextEmail() throws Exception {
        ConnectionEntity connection = new ConnectionEntity();
        connection.setName("test-mail");
        connection.setType("SMTP");
        connection.setConfig(mapper.readTree("""
                {"host": "localhost", "port": %d, "from": "bot@agis.com"}
                """.formatted(greenMail.getSmtp().getPort())));

        JsonNode result = connector.execute(mapper.readTree("""
                {"to": "ops@agis.com", "subject": "3 new errors", "body": "See run history."}
                """), connection);

        assertThat(result.get("sent").asBoolean()).isTrue();
        MimeMessage[] received = greenMail.getReceivedMessages();
        assertThat(received).hasSize(1);
        assertThat(received[0].getSubject()).isEqualTo("3 new errors");
        assertThat(received[0].getAllRecipients()[0].toString()).isEqualTo("ops@agis.com");
    }
}
