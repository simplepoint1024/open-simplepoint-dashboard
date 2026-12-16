package org.simplepoint.plugin.mail.api.model;

/** Distinguishes automated system-triggered mail dispatches from interactive manual sends. */
public enum MailSendSource {
  SYSTEM,
  MANUAL
}
