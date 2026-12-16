package org.simplepoint.plugin.mail.api.service;

import org.simplepoint.plugin.mail.api.model.MailModels.MailAvailabilityView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailSendResult;
import org.simplepoint.plugin.mail.api.model.MailModels.SystemMailDispatchRequest;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Transport-neutral remote contract allowing other platform modules to query mail readiness and
 * dispatch automated system emails.
 */
@RemoteContract(name = "mail.dispatch", version = "1")
public interface MailDispatchContract {

  /** Returns whether at least one enabled outbound mail account is configured. */
  @RemoteOperation(idempotent = true)
  boolean isMailConfigured();

  /** Checks readiness for the specified account code or the default account when null/blank. */
  @RemoteOperation(idempotent = true)
  MailAvailabilityView checkAvailability(String accountCode);

  /** Dispatches an automated system email and records its delivery outcome. */
  @RemoteOperation(idempotent = false)
  MailSendResult sendSystemMail(SystemMailDispatchRequest request);
}
