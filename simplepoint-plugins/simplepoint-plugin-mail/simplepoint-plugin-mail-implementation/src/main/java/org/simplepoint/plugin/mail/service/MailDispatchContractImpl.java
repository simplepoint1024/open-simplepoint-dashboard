package org.simplepoint.plugin.mail.service;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.mail.api.entity.MailAccountEntity;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAvailabilityView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailSendResult;
import org.simplepoint.plugin.mail.api.model.MailModels.SystemMailDispatchRequest;
import org.simplepoint.plugin.mail.api.service.MailDispatchContract;
import org.simplepoint.plugin.mail.api.service.MailMessageService;
import org.simplepoint.plugin.mail.repository.MailAccountRepository;
import org.springframework.stereotype.Service;

/**
 * Sole provider implementation of {@link MailDispatchContract} inside the {@code mail} module.
 */
@Service
public class MailDispatchContractImpl implements MailDispatchContract {

  private final MailAccountRepository accountRepository;
  private final MailMessageService messageService;

  /**
   * Creates the remote mail dispatch provider.
   *
   * @param accountRepository SMTP account repository
   * @param messageService mail message domain service
   */
  public MailDispatchContractImpl(
      final MailAccountRepository accountRepository, final MailMessageService messageService) {
    this.accountRepository = accountRepository;
    this.messageService = messageService;
  }

  @Override
  public boolean isMailConfigured() {
    return accountRepository.countActiveEnabled() > 0L;
  }

  @Override
  public MailAvailabilityView checkAvailability(final String accountCode) {
    String normalizedCode = MailActorAccess.trimToNull(accountCode);
    if (normalizedCode != null) {
      Optional<MailAccountEntity> found = accountRepository.findActiveByCode(normalizedCode);
      if (found.isEmpty()) {
        return new MailAvailabilityView(false, normalizedCode, null, null, "ACCOUNT_NOT_FOUND");
      }
      MailAccountEntity account = found.get();
      if (!account.isEnabled()) {
        return new MailAvailabilityView(
            false,
            account.getCode(),
            account.getName(),
            account.getFromAddress(),
            "ACCOUNT_DISABLED");
      }
      return new MailAvailabilityView(
          true, account.getCode(), account.getName(), account.getFromAddress(), null);
    }

    List<MailAccountEntity> defaults = accountRepository.findActiveEnabledDefaults();
    MailAccountEntity resolved = defaults.isEmpty() ? null : defaults.get(0);
    if (resolved == null) {
      List<MailAccountEntity> enabled = accountRepository.findActiveEnabled();
      resolved = enabled.isEmpty() ? null : enabled.get(0);
    }
    if (resolved == null) {
      return new MailAvailabilityView(false, null, null, null, "NO_ENABLED_ACCOUNT");
    }
    return new MailAvailabilityView(
        true, resolved.getCode(), resolved.getName(), resolved.getFromAddress(), null);
  }

  @Override
  public MailSendResult sendSystemMail(final SystemMailDispatchRequest request) {
    return messageService.sendSystem(request);
  }
}
