package org.simplepoint.plugin.mail.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import org.simplepoint.plugin.mail.api.MailException;
import org.simplepoint.plugin.mail.api.entity.MailAccountEntity;
import org.simplepoint.plugin.mail.api.model.MailContentType;
import org.simplepoint.plugin.mail.api.model.MailPriority;
import org.simplepoint.plugin.mail.api.model.MailSecurityMode;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/**
 * {@link SmtpMailTransport} implementation backed by Spring's {@link JavaMailSenderImpl} and
 * Jakarta Mail / Angus Mail with per-account connection, security, timeout, and MIME settings.
 */
@Component
public class JavaMailSmtpTransport implements SmtpMailTransport {

  private final MailJsonSupport jsonSupport;

  /**
   * Creates the JavaMail SMTP transport.
   *
   * @param jsonSupport JSON helper for decoding extra JavaMail properties
   */
  public JavaMailSmtpTransport(final MailJsonSupport jsonSupport) {
    this.jsonSupport = jsonSupport;
  }

  @Override
  public void testConnection(final MailAccountEntity account, final String decryptedPassword) {
    JavaMailSenderImpl sender = buildMailSender(account, decryptedPassword);
    try {
      verifyConnection(sender);
    } catch (MessagingException ex) {
      throw new MailException(
          400,
          "MAIL_CONNECTION_FAILED",
          "mail.error.connectionFailed",
          "SMTP 服务器连通性测试失败: " + safeMessage(ex),
          ex);
    }
  }

  @Override
  public String send(
      final MailAccountEntity account,
      final String decryptedPassword,
      final MailTransportPayload payload) {
    JavaMailSenderImpl sender = buildMailSender(account, decryptedPassword);
    try {
      MimeMessage mimeMessage = buildMimeMessage(sender, payload);
      deliver(sender, mimeMessage);
      return mimeMessage.getMessageID();
    } catch (MailAuthenticationException ex) {
      throw new MailException(
          502,
          "MAIL_SMTP_AUTH_FAILED",
          "mail.error.smtpAuthFailed",
          "SMTP 身份认证失败: " + safeMessage(ex),
          ex);
    } catch (MailSendException ex) {
      throw new MailException(
          502,
          "MAIL_SMTP_SEND_FAILED",
          "mail.error.smtpSendFailed",
          "SMTP 邮件投递失败: " + safeMessage(ex),
          ex);
    } catch (MessagingException | UnsupportedEncodingException ex) {
      throw new MailException(
          500,
          "MAIL_MIME_BUILD_FAILED",
          "mail.error.mimeBuildFailed",
          "构建 MIME 邮件内容失败: " + safeMessage(ex),
          ex);
    }
  }

  void verifyConnection(final JavaMailSenderImpl sender) throws MessagingException {
    sender.testConnection();
  }

  void deliver(final JavaMailSenderImpl sender, final MimeMessage mimeMessage) {
    sender.send(mimeMessage);
  }

  JavaMailSenderImpl buildMailSender(
      final MailAccountEntity account, final String decryptedPassword) {
    JavaMailSenderImpl sender = new JavaMailSenderImpl();
    String protocol =
        account.getProtocol() == null || account.getProtocol().isBlank()
            ? "smtp"
            : account.getProtocol().trim().toLowerCase(Locale.ROOT);
    sender.setProtocol(protocol);
    sender.setHost(account.getHost());
    sender.setPort(account.getPort());
    sender.setDefaultEncoding(StandardCharsets.UTF_8.name());
    if (account.isAuthEnabled()) {
      sender.setUsername(account.getUsername());
      sender.setPassword(decryptedPassword);
    }

    Properties props = sender.getJavaMailProperties();
    String propPrefix = "mail." + protocol + ".";
    props.put("mail.transport.protocol", protocol);
    props.put(propPrefix + "auth", String.valueOf(account.isAuthEnabled()));
    props.put(propPrefix + "connectiontimeout", String.valueOf(account.getConnectionTimeoutMs()));
    props.put(propPrefix + "timeout", String.valueOf(account.getReadTimeoutMs()));
    props.put(propPrefix + "writetimeout", String.valueOf(account.getWriteTimeoutMs()));

    MailSecurityMode securityMode = parseSecurityMode(account.getSecurityMode());
    switch (securityMode) {
      case STARTTLS -> {
        props.put(propPrefix + "starttls.enable", "true");
        props.put(propPrefix + "starttls.required", "true");
        props.put(propPrefix + "ssl.enable", "false");
      }
      case SSL -> {
        props.put(propPrefix + "ssl.enable", "true");
        props.put(propPrefix + "ssl.checkserveridentity", "true");
        props.put(propPrefix + "starttls.enable", "false");
      }
      case NONE -> {
        props.put(propPrefix + "starttls.enable", "false");
        props.put(propPrefix + "ssl.enable", "false");
      }
      default -> {
        props.put(propPrefix + "starttls.enable", "true");
        props.put(propPrefix + "starttls.required", "true");
      }
    }

    Map<String, String> extraProps = jsonSupport.parseStringMap(account.getExtraPropertiesJson());
    extraProps.forEach(
        (key, value) -> {
          if (key != null && !key.isBlank() && value != null) {
            props.put(key.trim(), value.trim());
          }
        });
    return sender;
  }

  MimeMessage buildMimeMessage(
      final JavaMailSenderImpl sender, final MailTransportPayload payload)
      throws MessagingException, UnsupportedEncodingException {
    MimeMessage mimeMessage = sender.createMimeMessage();
    boolean multipart =
        payload.contentType() == MailContentType.MULTIPART || !payload.attachments().isEmpty();
    MimeMessageHelper helper =
        new MimeMessageHelper(mimeMessage, multipart, StandardCharsets.UTF_8.name());

    if (payload.fromName() != null && !payload.fromName().isBlank()) {
      helper.setFrom(payload.fromAddress(), payload.fromName());
    } else {
      helper.setFrom(payload.fromAddress());
    }
    helper.setTo(payload.to().toArray(String[]::new));
    if (!payload.cc().isEmpty()) {
      helper.setCc(payload.cc().toArray(String[]::new));
    }
    if (!payload.bcc().isEmpty()) {
      helper.setBcc(payload.bcc().toArray(String[]::new));
    }
    if (payload.replyTo() != null && !payload.replyTo().isBlank()) {
      helper.setReplyTo(payload.replyTo());
    }
    helper.setSubject(payload.subject());

    int priorityValue = mapPriority(payload.priority());
    helper.setPriority(priorityValue);
    mimeMessage.setHeader("X-Priority", String.valueOf(priorityValue));

    for (Map.Entry<String, String> header : payload.customHeaders().entrySet()) {
      mimeMessage.addHeader(header.getKey(), header.getValue());
    }

    applyBody(helper, payload);

    for (MailTransportAttachment attachment : payload.attachments()) {
      String contentType =
          attachment.contentType() == null || attachment.contentType().isBlank()
              ? "application/octet-stream"
              : attachment.contentType();
      helper.addAttachment(
          attachment.fileName(), new ByteArrayResource(attachment.bytes()), contentType);
    }

    mimeMessage.saveChanges();
    return mimeMessage;
  }

  private static void applyBody(
      final MimeMessageHelper helper, final MailTransportPayload payload)
      throws MessagingException {
    MailContentType contentType =
        payload.contentType() == null ? MailContentType.HTML : payload.contentType();
    String htmlBody = payload.htmlBody() == null ? "" : payload.htmlBody();
    String textBody = payload.textBody() == null ? "" : payload.textBody();
    switch (contentType) {
      case TEXT -> helper.setText(textBody, false);
      case MULTIPART -> helper.setText(textBody, htmlBody);
      case HTML -> helper.setText(htmlBody, true);
      default -> helper.setText(htmlBody, true);
    }
  }

  private static int mapPriority(final MailPriority priority) {
    if (priority == null) {
      return 3;
    }
    return switch (priority) {
      case HIGH -> 1;
      case LOW -> 5;
      case NORMAL -> 3;
    };
  }

  private static MailSecurityMode parseSecurityMode(final String raw) {
    if (raw == null || raw.isBlank()) {
      return MailSecurityMode.STARTTLS;
    }
    try {
      return MailSecurityMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      return MailSecurityMode.STARTTLS;
    }
  }

  private static String safeMessage(final Exception ex) {
    String msg = ex.getMessage();
    return msg == null || msg.isBlank() ? ex.getClass().getSimpleName() : msg;
  }
}
