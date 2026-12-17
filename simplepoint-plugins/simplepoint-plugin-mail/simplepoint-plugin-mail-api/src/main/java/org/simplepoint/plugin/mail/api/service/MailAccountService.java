package org.simplepoint.plugin.mail.api.service;

import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountOption;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountTestRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountTestResult;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountUpsertRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Domain service managing outbound SMTP accounts and enforcing the unique default account invariant. */
public interface MailAccountService {

  /** Lists all active SMTP accounts (SYSTEM administrator only). */
  List<MailAccountView> listAccounts();

  /** Queries paginated SMTP accounts using the platform table-query contract. */
  Page<MailAccountView> queryPage(Map<String, String> filters, Pageable pageable);

  /** Returns the caller's effective mail-account capabilities after enforcing view access. */
  default Map<String, Boolean> capabilities() {
    return Map.of();
  }

  /** Lists safe enabled sender options without credentials for authorized scopes. */
  List<MailAccountOption> listAccountOptions();

  /** Retrieves one active SMTP account by id (SYSTEM administrator only). */
  MailAccountView getAccount(String id);

  /** Creates a new SMTP account (SYSTEM administrator only). */
  MailAccountView createAccount(MailAccountUpsertRequest request);

  /** Updates an existing SMTP account (SYSTEM administrator only). */
  MailAccountView updateAccount(String id, MailAccountUpsertRequest request);

  /** Soft-deletes an SMTP account and promotes a fallback default if needed (SYSTEM administrator only). */
  void deleteAccount(String id);

  /** Atomically designates the given enabled account as the unique default sender. */
  MailAccountView setDefault(String id);

  /** Tests SMTP connectivity and optionally dispatches a verification email. */
  MailAccountTestResult testAccount(String id, MailAccountTestRequest request);
}
