package org.simplepoint.plugin.mail.api.service;

import java.util.Map;
import org.simplepoint.plugin.mail.api.model.MailMessageStatus;
import org.simplepoint.plugin.mail.api.model.MailModels.MailMessagePageView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailMessageView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailPreviewRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailPreviewResponse;
import org.simplepoint.plugin.mail.api.model.MailModels.MailSendRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailSendResult;
import org.simplepoint.plugin.mail.api.model.MailModels.MailStatisticsView;
import org.simplepoint.plugin.mail.api.model.MailModels.SystemMailDispatchRequest;
import org.simplepoint.plugin.mail.api.model.MailScopeType;
import org.simplepoint.plugin.mail.api.model.MailSendSource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Domain service for manual/system mail dispatch, delivery history queries, previews, and retries. */
public interface MailMessageService {

  /** Lists paginated mail messages strictly bounded by the active authorization scope. */
  MailMessagePageView listMessages(
      int page,
      int size,
      MailScopeType scopeType,
      MailSendSource sendSource,
      MailMessageStatus status,
      String accountCode,
      String keyword);

  /** Queries paginated mail messages using the platform table-query contract. */
  Page<MailMessageView> queryPage(Map<String, String> filters, Pageable pageable);

  /** Returns the caller's effective mail-message capabilities after enforcing view access. */
  default Map<String, Boolean> capabilities() {
    return Map.of();
  }

  /** Returns delivery counts and outbound mail configuration readiness for the active scope. */
  MailStatisticsView statistics();

  /** Retrieves one message record if visible to the active authorization scope. */
  MailMessageView getMessage(String id);

  /** Renders a live sanitized preview of an interactive email compose request. */
  MailPreviewResponse preview(MailPreviewRequest request);

  /** Sends an interactive manual email and persists its delivery record. */
  MailMessageView sendManual(MailSendRequest request);

  /** Sends an automated system-triggered email without requiring an interactive user session. */
  MailSendResult sendSystem(SystemMailDispatchRequest request);

  /** Retries sending a previously recorded message visible in the active scope. */
  MailMessageView resend(String id);
}
