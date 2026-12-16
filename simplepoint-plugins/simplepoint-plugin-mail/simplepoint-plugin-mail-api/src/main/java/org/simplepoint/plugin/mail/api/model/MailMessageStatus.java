package org.simplepoint.plugin.mail.api.model;

/** Lifecycle delivery status of a persisted mail message record. */
public enum MailMessageStatus {
  PENDING,
  SENDING,
  SENT,
  FAILED,
  CANCELLED
}
