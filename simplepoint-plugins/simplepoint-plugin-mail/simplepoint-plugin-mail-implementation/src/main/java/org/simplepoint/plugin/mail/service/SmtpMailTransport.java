package org.simplepoint.plugin.mail.service;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.mail.api.entity.MailAccountEntity;
import org.simplepoint.plugin.mail.api.model.MailContentType;
import org.simplepoint.plugin.mail.api.model.MailPriority;

/** Outbound SMTP transport abstraction separating mail domain orchestration from JavaMail I/O. */
public interface SmtpMailTransport {

  /**
   * Verifies network connectivity and authentication against the configured SMTP server.
   *
   * @param account SMTP account entity
   * @param decryptedPassword plaintext password or null when auth disabled/empty
   */
  void testConnection(MailAccountEntity account, String decryptedPassword);

  /**
   * Dispatches one rendered email message over SMTP and returns the provider {@code Message-ID}.
   *
   * @param account SMTP account entity
   * @param decryptedPassword plaintext password or null
   * @param payload rendered email payload
   * @return provider message id
   */
  String send(MailAccountEntity account, String decryptedPassword, MailTransportPayload payload);

  /**
   * Binary attachment payload ready for MIME packaging.
   *
   * @param fileName attachment filename
   * @param contentType MIME content type
   * @param bytes raw file bytes
   */
  record MailTransportAttachment(String fileName, String contentType, byte[] bytes) {

    /** Creates an immutable defensive copy of attachment bytes. */
    public MailTransportAttachment {
      bytes = bytes == null ? new byte[0] : Arrays.copyOf(bytes, bytes.length);
    }

    @Override
    public byte[] bytes() {
      return Arrays.copyOf(bytes, bytes.length);
    }
  }

  /**
   * Fully rendered outbound email payload handed to the SMTP transport.
   *
   * @param fromAddress sender email address
   * @param fromName sender display name
   * @param to primary recipients
   * @param cc carbon-copy recipients
   * @param bcc blind carbon-copy recipients
   * @param replyTo optional reply-to address
   * @param subject rendered single-line subject
   * @param htmlBody rendered HTML body
   * @param textBody rendered plain-text body
   * @param contentType body representation mode
   * @param priority delivery priority
   * @param customHeaders validated custom SMTP headers
   * @param attachments resolved binary attachments
   */
  record MailTransportPayload(
      String fromAddress,
      String fromName,
      List<String> to,
      List<String> cc,
      List<String> bcc,
      String replyTo,
      String subject,
      String htmlBody,
      String textBody,
      MailContentType contentType,
      MailPriority priority,
      Map<String, String> customHeaders,
      List<MailTransportAttachment> attachments) {

    /** Normalizes collections and maps. */
    public MailTransportPayload {
      to = to == null ? List.of() : List.copyOf(to);
      cc = cc == null ? List.of() : List.copyOf(cc);
      bcc = bcc == null ? List.of() : List.copyOf(bcc);
      customHeaders = customHeaders == null ? Map.of() : Map.copyOf(customHeaders);
      attachments = attachments == null ? List.of() : List.copyOf(attachments);
    }
  }
}
