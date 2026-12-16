package org.simplepoint.plugin.mail.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.mail.api.MailException;
import org.simplepoint.plugin.mail.api.entity.MailAccountEntity;
import org.simplepoint.plugin.mail.api.model.MailContentType;
import org.simplepoint.plugin.mail.api.model.MailPriority;
import org.simplepoint.plugin.mail.service.SmtpMailTransport.MailTransportAttachment;
import org.simplepoint.plugin.mail.service.SmtpMailTransport.MailTransportPayload;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

class JavaMailSmtpTransportTest {

  private final MailJsonSupport jsonSupport = new MailJsonSupport();

  @Test
  void buildsJavaMailSenderForStarttlsSslNoneAndExtraProperties() {
    JavaMailSmtpTransport transport = new JavaMailSmtpTransport(jsonSupport);

    MailAccountEntity starttls = sampleAccount("STARTTLS", 587, true);
    starttls.setExtraPropertiesJson("{\"mail.smtp.localhost\":\"mail.internal\"}");
    JavaMailSenderImpl sender1 = transport.buildMailSender(starttls, "secret-pass");
    final Properties props1 = sender1.getJavaMailProperties();
    assertEquals("smtp.example.com", sender1.getHost());
    assertEquals(587, sender1.getPort());
    assertEquals("noreply@example.com", sender1.getUsername());
    assertEquals("secret-pass", sender1.getPassword());
    assertEquals("true", props1.getProperty("mail.smtp.starttls.enable"));
    assertEquals("true", props1.getProperty("mail.smtp.starttls.required"));
    assertEquals("false", props1.getProperty("mail.smtp.ssl.enable"));
    assertEquals("mail.internal", props1.getProperty("mail.smtp.localhost"));

    MailAccountEntity ssl = sampleAccount("SSL", 465, true);
    JavaMailSenderImpl sender2 = transport.buildMailSender(ssl, "secret-pass");
    Properties props2 = sender2.getJavaMailProperties();
    assertEquals("true", props2.getProperty("mail.smtp.ssl.enable"));
    assertEquals("true", props2.getProperty("mail.smtp.ssl.checkserveridentity"));
    assertEquals("false", props2.getProperty("mail.smtp.starttls.enable"));

    MailAccountEntity none = sampleAccount("NONE", 25, false);
    JavaMailSenderImpl sender3 = transport.buildMailSender(none, "ignored");
    Properties props3 = sender3.getJavaMailProperties();
    assertEquals("false", props3.getProperty("mail.smtp.auth"));
    assertEquals("false", props3.getProperty("mail.smtp.starttls.enable"));
    assertEquals("false", props3.getProperty("mail.smtp.ssl.enable"));
  }

  @Test
  void buildsMimeMessageForMultipartAttachmentsHeadersAndPriorities() throws Exception {
    JavaMailSmtpTransport transport = new JavaMailSmtpTransport(jsonSupport);
    MailAccountEntity account = sampleAccount("STARTTLS", 587, true);
    JavaMailSenderImpl sender = transport.buildMailSender(account, "pass");

    MailTransportPayload multipartPayload =
        new MailTransportPayload(
            "noreply@example.com",
            "SimplePoint Mailer",
            List.of("to@example.com"),
            List.of("cc@example.com"),
            List.of("bcc@example.com"),
            "reply@example.com",
            "Monthly Report",
            "<p>Report Ready</p>",
            "Report Ready",
            MailContentType.MULTIPART,
            MailPriority.HIGH,
            Map.of("X-Correlation-Id", "corr-99"),
            List.of(
                new MailTransportAttachment(
                    "report.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8))));

    MimeMessage message = transport.buildMimeMessage(sender, multipartPayload);
    assertEquals("Monthly Report", message.getSubject());
    assertEquals(1, message.getRecipients(Message.RecipientType.TO).length);
    assertEquals(1, message.getRecipients(Message.RecipientType.CC).length);
    assertEquals(1, message.getRecipients(Message.RecipientType.BCC).length);
    assertEquals("1", message.getHeader("X-Priority", null));
    assertEquals("corr-99", message.getHeader("X-Correlation-Id", null));
    assertNotNull(message.getMessageID());

    MailTransportPayload textPayload =
        new MailTransportPayload(
            "noreply@example.com",
            null,
            List.of("to@example.com"),
            List.of(),
            List.of(),
            null,
            "Plain Subject",
            null,
            "Plain Body",
            MailContentType.TEXT,
            MailPriority.LOW,
            Map.of(),
            List.of());
    MimeMessage textMsg = transport.buildMimeMessage(sender, textPayload);
    assertEquals("5", textMsg.getHeader("X-Priority", null));
    assertEquals("Plain Body", textMsg.getContent());

    MailTransportPayload htmlPayload =
        new MailTransportPayload(
            "noreply@example.com",
            "Sender",
            List.of("to@example.com"),
            List.of(),
            List.of(),
            null,
            "Html Subject",
            "<p>Hello</p>",
            null,
            MailContentType.HTML,
            MailPriority.NORMAL,
            Map.of(),
            List.of());
    MimeMessage htmlMsg = transport.buildMimeMessage(sender, htmlPayload);
    assertEquals("3", htmlMsg.getHeader("X-Priority", null));
  }

  @Test
  void testConnectionAndSendDelegateAndTranslateExceptions() {
    AtomicReference<MimeMessage> delivered = new AtomicReference<>();
    JavaMailSmtpTransport okTransport =
        new JavaMailSmtpTransport(jsonSupport) {
          @Override
          void verifyConnection(final JavaMailSenderImpl sender) {
            // simulate success
          }

          @Override
          void deliver(final JavaMailSenderImpl sender, final MimeMessage mimeMessage) {
            delivered.set(mimeMessage);
          }
        };

    MailAccountEntity account = sampleAccount("STARTTLS", 587, true);
    okTransport.testConnection(account, "pass");
    String messageId =
        okTransport.send(
            account,
            "pass",
            new MailTransportPayload(
                "noreply@example.com",
                "SimplePoint",
                List.of("user@example.com"),
                List.of(),
                List.of(),
                null,
                "Hello",
                "<p>Hi</p>",
                null,
                MailContentType.HTML,
                MailPriority.NORMAL,
                Map.of(),
                List.of()));
    assertNotNull(messageId);
    assertNotNull(delivered.get());

    JavaMailSmtpTransport connFailTransport =
        new JavaMailSmtpTransport(jsonSupport) {
          @Override
          void verifyConnection(final JavaMailSenderImpl sender) throws MessagingException {
            throw new MessagingException("Connection refused");
          }
        };
    MailException connEx =
        assertThrows(MailException.class, () -> connFailTransport.testConnection(account, "pass"));
    assertEquals("MAIL_CONNECTION_FAILED", connEx.code());
    assertTrue(connEx.getMessage().contains("Connection refused"));

    JavaMailSmtpTransport authFailTransport =
        new JavaMailSmtpTransport(jsonSupport) {
          @Override
          void deliver(final JavaMailSenderImpl sender, final MimeMessage mimeMessage) {
            throw new MailAuthenticationException("535 auth failed");
          }
        };
    MailException authEx =
        assertThrows(
            MailException.class,
            () ->
                authFailTransport.send(
                    account,
                    "wrong",
                    new MailTransportPayload(
                        "noreply@example.com",
                        null,
                        List.of("u@ex.com"),
                        List.of(),
                        List.of(),
                        null,
                        "Sub",
                        "<p>Hi</p>",
                        null,
                        MailContentType.HTML,
                        MailPriority.NORMAL,
                        Map.of(),
                        List.of())));
    assertEquals("MAIL_SMTP_AUTH_FAILED", authEx.code());

    JavaMailSmtpTransport sendFailTransport =
        new JavaMailSmtpTransport(jsonSupport) {
          @Override
          void deliver(final JavaMailSenderImpl sender, final MimeMessage mimeMessage) {
            throw new MailSendException("SMTP timeout");
          }
        };
    MailException sendEx =
        assertThrows(
            MailException.class,
            () ->
                sendFailTransport.send(
                    account,
                    "pass",
                    new MailTransportPayload(
                        "noreply@example.com",
                        null,
                        List.of("u@ex.com"),
                        List.of(),
                        List.of(),
                        null,
                        "Sub",
                        "<p>Hi</p>",
                        null,
                        MailContentType.HTML,
                        MailPriority.NORMAL,
                        Map.of(),
                        List.of())));
    assertEquals("MAIL_SMTP_SEND_FAILED", sendEx.code());
  }

  private static MailAccountEntity sampleAccount(
      final String securityMode, final int port, final boolean authEnabled) {
    MailAccountEntity entity = new MailAccountEntity();
    entity.setId("acc-1");
    entity.setCode("primary");
    entity.setName("Primary");
    entity.setProtocol("SMTP");
    entity.setHost("smtp.example.com");
    entity.setPort(port);
    entity.setUsername("noreply@example.com");
    entity.setFromAddress("noreply@example.com");
    entity.setFromName("SimplePoint");
    entity.setSecurityMode(securityMode);
    entity.setAuthEnabled(authEnabled);
    entity.setConnectionTimeoutMs(10000);
    entity.setReadTimeoutMs(15000);
    entity.setWriteTimeoutMs(15000);
    return entity;
  }
}
