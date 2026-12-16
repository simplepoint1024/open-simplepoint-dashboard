package org.simplepoint.plugin.mail.api.model;

/** Transport-layer encryption mode used for outbound SMTP connections. */
public enum MailSecurityMode {
  NONE,
  STARTTLS,
  SSL
}
