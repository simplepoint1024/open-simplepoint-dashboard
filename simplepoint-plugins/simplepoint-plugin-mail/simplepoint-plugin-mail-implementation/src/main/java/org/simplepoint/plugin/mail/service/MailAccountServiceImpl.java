package org.simplepoint.plugin.mail.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.simplepoint.core.query.CollectionQuery;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.mail.api.MailException;
import org.simplepoint.plugin.mail.api.entity.MailAccountEntity;
import org.simplepoint.plugin.mail.api.entity.MailMessageEntity;
import org.simplepoint.plugin.mail.api.entity.MailTemplateEntity;
import org.simplepoint.plugin.mail.api.model.MailContentType;
import org.simplepoint.plugin.mail.api.model.MailMessageStatus;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountOption;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountTestRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountTestResult;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountUpsertRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateVariableSpec;
import org.simplepoint.plugin.mail.api.model.MailPriority;
import org.simplepoint.plugin.mail.api.model.MailScopeType;
import org.simplepoint.plugin.mail.api.model.MailSecurityMode;
import org.simplepoint.plugin.mail.api.model.MailSendSource;
import org.simplepoint.plugin.mail.api.service.MailAccountService;
import org.simplepoint.plugin.mail.repository.MailAccountRepository;
import org.simplepoint.plugin.mail.repository.MailMessageRepository;
import org.simplepoint.plugin.mail.repository.MailTemplateRepository;
import org.simplepoint.plugin.mail.service.MailActorAccess.ActorScope;
import org.simplepoint.plugin.mail.service.MailTemplateRenderer.RenderedMailContent;
import org.simplepoint.plugin.mail.service.SmtpMailTransport.MailTransportPayload;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Domain service managing outbound SMTP accounts, encrypted credentials, connectivity testing, and
 * the unique default account invariant.
 */
@Service
public class MailAccountServiceImpl implements MailAccountService {

  private static final Pattern ACCOUNT_CODE_PATTERN =
      Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9_.-]{1,63}$");

  private static final int MIN_TIMEOUT_MS = 1000;
  private static final int MAX_TIMEOUT_MS = 120000;
  private static final int DEFAULT_CONNECT_TIMEOUT_MS = 10000;
  private static final int DEFAULT_IO_TIMEOUT_MS = 15000;

  private final MailAccountRepository accountRepository;
  private final MailTemplateRepository templateRepository;
  private final MailMessageRepository messageRepository;
  private final MailBuiltInTemplates builtInTemplates;
  private final MailCredentialCipher credentialCipher;
  private final SmtpMailTransport smtpTransport;
  private final MailTemplateRenderer renderer;
  private final MailJsonSupport jsonSupport;
  private final MailProperties properties;
  private final MailActorAccess actorAccess;
  private final Clock clock;

  /** Creates the mail account service with the system UTC clock. */
  @Autowired
  public MailAccountServiceImpl(
      final MailAccountRepository accountRepository,
      final MailTemplateRepository templateRepository,
      final MailMessageRepository messageRepository,
      final MailBuiltInTemplates builtInTemplates,
      final MailCredentialCipher credentialCipher,
      final SmtpMailTransport smtpTransport,
      final MailTemplateRenderer renderer,
      final MailJsonSupport jsonSupport,
      final MailProperties properties,
      final MailActorAccess actorAccess) {
    this(
        accountRepository,
        templateRepository,
        messageRepository,
        builtInTemplates,
        credentialCipher,
        smtpTransport,
        renderer,
        jsonSupport,
        properties,
        actorAccess,
        Clock.systemUTC());
  }

  MailAccountServiceImpl(
      final MailAccountRepository accountRepository,
      final MailTemplateRepository templateRepository,
      final MailMessageRepository messageRepository,
      final MailBuiltInTemplates builtInTemplates,
      final MailCredentialCipher credentialCipher,
      final SmtpMailTransport smtpTransport,
      final MailTemplateRenderer renderer,
      final MailJsonSupport jsonSupport,
      final MailProperties properties,
      final MailActorAccess actorAccess,
      final Clock clock) {
    this.accountRepository = accountRepository;
    this.templateRepository = templateRepository;
    this.messageRepository = messageRepository;
    this.builtInTemplates = builtInTemplates;
    this.credentialCipher = credentialCipher;
    this.smtpTransport = smtpTransport;
    this.renderer = renderer;
    this.jsonSupport = jsonSupport;
    this.properties = properties;
    this.actorAccess = actorAccess;
    this.clock = clock;
  }

  @Override
  @Transactional(readOnly = true)
  public List<MailAccountView> listAccounts() {
    actorAccess.requireAccountViewAccess();
    return accountRepository.findActiveAll().stream().map(this::toView).toList();
  }

  @Override
  @Transactional(readOnly = true)
  public Page<MailAccountView> queryPage(
      final Map<String, String> filters, final Pageable pageable) {
    actorAccess.requireAccountViewAccess();
    Pageable effective =
        pageable == null ? PageRequest.of(0, TablePagination.DEFAULT_PAGE_SIZE) : pageable;
    CollectionQuery.Prepared<MailAccountView> prepared =
        CollectionQuery.prepare(
            MailAccountView.class,
            filters == null ? Map.of() : filters,
            effective,
            Comparator.comparing(
                MailAccountView::id, Comparator.nullsLast(Comparator.reverseOrder())));
    List<MailAccountView> rows = accountRepository.findActiveAll().stream().map(this::toView).toList();
    return prepared.page(rows);
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, Boolean> capabilities() {
    ActorScope actor = actorAccess.requireAccountViewAccess();
    return Map.of(
        "view", true,
        "manage", actorAccess.canManageAccounts(actor),
        "test", actorAccess.canTestAccounts(actor));
  }

  @Override
  @Transactional(readOnly = true)
  public List<MailAccountOption> listAccountOptions() {
    actorAccess.requireAccountOptionsAccess();
    return accountRepository.findActiveEnabled().stream().map(this::toOption).toList();
  }

  @Override
  @Transactional(readOnly = true)
  public MailAccountView getAccount(final String id) {
    actorAccess.requireAccountViewAccess();
    return toView(requireActiveAccount(id));
  }

  @Override
  @Transactional
  public MailAccountView createAccount(final MailAccountUpsertRequest request) {
    final ActorScope actor = actorAccess.requireAccountManageAccess();
    if (request == null) {
      throw badRequest("MAIL_ACCOUNT_REQUEST_REQUIRED", "mail.error.accountRequestRequired", "请求体不能为空");
    }
    String code = normalizeCode(request.code());
    if (accountRepository.findActiveByCode(code).isPresent()) {
      throw conflict("MAIL_ACCOUNT_CODE_EXISTS", "mail.error.accountCodeExists", "发信账号编码已存在: " + code);
    }

    final Instant now = clock.instant();
    MailAccountEntity entity = new MailAccountEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setCode(code);
    applyCommonFields(entity, request);
    boolean enabled = request.enabled() == null || request.enabled();
    entity.setEnabled(enabled);

    if (Boolean.TRUE.equals(request.defaultAccount()) && !enabled) {
      throw badRequest(
          "MAIL_DEFAULT_ACCOUNT_DISABLED",
          "mail.error.defaultAccountDisabled",
          "不能将已禁用的发信账号设为默认账号");
    }

    if (request.password() != null && !request.password().isBlank()) {
      entity.setEncryptedPassword(credentialCipher.encrypt(request.password()));
    }

    boolean hasDefault = !accountRepository.findActiveEnabledDefaults().isEmpty();
    boolean shouldBeDefault = Boolean.TRUE.equals(request.defaultAccount()) || (enabled && !hasDefault);
    if (shouldBeDefault) {
      clearOtherDefaults(null, actor.userId(), now);
    }
    entity.setDefaultAccount(shouldBeDefault);
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    entity.setCreatedBy(actor.userId());
    entity.setUpdatedBy(actor.userId());

    MailAccountEntity saved = accountRepository.save(entity);
    accountRepository.flush();
    return toView(saved);
  }

  @Override
  @Transactional
  public MailAccountView updateAccount(final String id, final MailAccountUpsertRequest request) {
    final ActorScope actor = actorAccess.requireAccountManageAccess();
    if (request == null) {
      throw badRequest("MAIL_ACCOUNT_REQUEST_REQUIRED", "mail.error.accountRequestRequired", "请求体不能为空");
    }
    MailAccountEntity entity = requireActiveAccount(id);
    String code = normalizeCode(request.code());
    if (!code.equalsIgnoreCase(entity.getCode())
        && accountRepository.findActiveByCode(code).isPresent()) {
      throw conflict("MAIL_ACCOUNT_CODE_EXISTS", "mail.error.accountCodeExists", "发信账号编码已存在: " + code);
    }

    final Instant now = clock.instant();
    final boolean wasDefault = entity.isDefaultAccount();
    boolean newEnabled = request.enabled() == null ? entity.isEnabled() : request.enabled();
    if (Boolean.TRUE.equals(request.defaultAccount()) && !newEnabled) {
      throw badRequest(
          "MAIL_DEFAULT_ACCOUNT_DISABLED",
          "mail.error.defaultAccountDisabled",
          "不能将已禁用的发信账号设为默认账号");
    }

    entity.setCode(code);
    applyCommonFields(entity, request);
    entity.setEnabled(newEnabled);

    if (Boolean.TRUE.equals(request.clearPassword())) {
      entity.setEncryptedPassword(null);
    } else if (request.password() != null && !request.password().isBlank()) {
      entity.setEncryptedPassword(credentialCipher.encrypt(request.password()));
    }

    boolean needPromoteFallback = false;
    if (Boolean.TRUE.equals(request.defaultAccount())) {
      clearOtherDefaults(entity.getId(), actor.userId(), now);
      entity.setDefaultAccount(true);
    } else if (wasDefault && (!newEnabled || Boolean.FALSE.equals(request.defaultAccount()))) {
      entity.setDefaultAccount(false);
      needPromoteFallback = true;
    } else if (newEnabled && !wasDefault && accountRepository.findActiveEnabledDefaults().isEmpty()) {
      entity.setDefaultAccount(true);
    }

    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());
    MailAccountEntity saved = accountRepository.save(entity);
    accountRepository.flush();

    if (needPromoteFallback) {
      promoteFallbackDefault(entity.getId(), actor.userId(), now);
    }
    return toView(saved);
  }

  @Override
  @Transactional
  public void deleteAccount(final String id) {
    final ActorScope actor = actorAccess.requireAccountManageAccess();
    MailAccountEntity entity = requireActiveAccount(id);
    final Instant now = clock.instant();
    final boolean wasDefault = entity.isDefaultAccount();

    String suffix = "__del_" + entity.getId().substring(0, Math.min(8, entity.getId().length()));
    String releasedCode = entity.getCode() + suffix;
    if (releasedCode.length() > 64) {
      releasedCode = releasedCode.substring(0, 64 - suffix.length()) + suffix;
    }
    entity.setCode(releasedCode);
    entity.setEnabled(false);
    entity.setDefaultAccount(false);
    entity.setDeletedAt(now);
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());
    accountRepository.save(entity);
    accountRepository.flush();

    if (wasDefault) {
      promoteFallbackDefault(entity.getId(), actor.userId(), now);
    }
  }

  @Override
  @Transactional
  public MailAccountView setDefault(final String id) {
    ActorScope actor = actorAccess.requireAccountManageAccess();
    MailAccountEntity entity = requireActiveAccount(id);
    if (!entity.isEnabled()) {
      throw badRequest(
          "MAIL_DEFAULT_ACCOUNT_DISABLED",
          "mail.error.defaultAccountDisabled",
          "不能将已禁用的发信账号设为默认账号");
    }
    Instant now = clock.instant();
    clearOtherDefaults(entity.getId(), actor.userId(), now);
    entity.setDefaultAccount(true);
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());
    MailAccountEntity saved = accountRepository.save(entity);
    accountRepository.flush();
    return toView(saved);
  }

  @Override
  public MailAccountTestResult testAccount(final String id, final MailAccountTestRequest request) {
    ActorScope actor = actorAccess.requireAccountTestAccess();
    MailAccountEntity account = requireActiveAccount(id);
    Instant testedAt = clock.instant();
    boolean sendTestMail = request != null && Boolean.TRUE.equals(request.sendTestMail());
    String recipient = null;
    if (sendTestMail) {
      recipient = renderer.validateEmailAddress(request.testRecipient(), "测试收件人");
    }

    String decryptedPassword = credentialCipher.decrypt(account.getEncryptedPassword());
    if (!sendTestMail) {
      return executeConnectionOnlyTest(account, decryptedPassword, actor, testedAt);
    }
    return executeSendTestMail(account, decryptedPassword, recipient, actor, testedAt);
  }

  private MailAccountTestResult executeConnectionOnlyTest(
      final MailAccountEntity account,
      final String decryptedPassword,
      final ActorScope actor,
      final Instant testedAt) {
    try {
      smtpTransport.testConnection(account, decryptedPassword);
      String msg = "SMTP 服务器连接校验成功";
      recordTestOutcome(account, "SUCCESS", msg, testedAt, actor.userId());
      return new MailAccountTestResult(true, msg, null, testedAt);
    } catch (RuntimeException ex) {
      String msg = truncate(safeErrorMessage(ex), 500);
      recordTestOutcome(account, "FAILED", msg, testedAt, actor.userId());
      return new MailAccountTestResult(false, msg, null, testedAt);
    }
  }

  private MailAccountTestResult executeSendTestMail(
      final MailAccountEntity account,
      final String decryptedPassword,
      final String recipient,
      final ActorScope actor,
      final Instant testedAt) {
    builtInTemplates.ensureSeeded();
    Optional<MailTemplateEntity> templateOpt =
        templateRepository.findActiveGlobalByScopeAndCode(
            MailScopeType.SYSTEM.name(), MailBuiltInTemplates.CODE_CONNECTION_TEST);

    Map<String, Object> variables = new LinkedHashMap<>();
    variables.put("accountCode", account.getCode());
    variables.put("accountName", account.getName());
    variables.put("testedAt", testedAt.toString());
    variables.put("appName", properties.getDefaultAppName());

    String subjectTemplate =
        templateOpt
            .map(MailTemplateEntity::getSubjectTemplate)
            .orElse("[{{appName}}] 发信账号连通性测试 ({{accountCode}})");
    String htmlTemplate =
        templateOpt
            .map(MailTemplateEntity::getHtmlBodyTemplate)
            .orElse("<p>发信账号 {{accountName}} ({{accountCode}}) 测试邮件，时间：{{testedAt}}</p>");
    String textTemplate =
        templateOpt
            .map(MailTemplateEntity::getTextBodyTemplate)
            .orElse("发信账号 {{accountName}} ({{accountCode}}) 测试邮件，时间：{{testedAt}}");
    List<MailTemplateVariableSpec> specs =
        templateOpt
            .map(t -> jsonSupport.parseVariableSpecs(t.getVariablesJson()))
            .orElse(List.of());

    RenderedMailContent rendered =
        renderer.render(
            subjectTemplate,
            htmlTemplate,
            textTemplate,
            MailContentType.MULTIPART,
            specs,
            variables);

    MailMessageEntity record = new MailMessageEntity();
    record.setId(UUID.randomUUID().toString());
    record.setScopeType(MailScopeType.SYSTEM.name());
    record.setTenantId(null);
    record.setAccountId(account.getId());
    record.setAccountCode(account.getCode());
    record.setAccountName(account.getName());
    record.setSendSource(MailSendSource.MANUAL.name());
    record.setTriggerKey(MailBuiltInTemplates.CODE_CONNECTION_TEST);
    record.setTemplateCode(MailBuiltInTemplates.CODE_CONNECTION_TEST);
    record.setFromAddress(account.getFromAddress());
    record.setFromName(account.getFromName());
    record.setToRecipientsJson(jsonSupport.toJson(List.of(recipient)));
    record.setCcRecipientsJson(jsonSupport.toJson(List.of()));
    record.setBccRecipientsJson(jsonSupport.toJson(List.of()));
    record.setReplyTo(account.getReplyTo());
    record.setSubject(rendered.subject());
    record.setHtmlBody(rendered.htmlBody());
    record.setTextBody(rendered.textBody());
    record.setContentType(rendered.contentType().name());
    record.setAttachmentsJson(jsonSupport.toJson(List.of()));
    record.setCustomHeadersJson(jsonSupport.toJson(Map.of()));
    record.setPriority(MailPriority.NORMAL.name());
    record.setStatus(MailMessageStatus.SENDING.name());
    record.setRetryCount(0);
    record.setOperatorId(actor.userId());
    record.setOperatorName(actor.operatorName());
    record.setCreatedAt(testedAt);
    record.setUpdatedAt(testedAt);
    record = messageRepository.save(record);

    MailTransportPayload payload =
        new MailTransportPayload(
            account.getFromAddress(),
            account.getFromName(),
            List.of(recipient),
            List.of(),
            List.of(),
            account.getReplyTo(),
            rendered.subject(),
            rendered.htmlBody(),
            rendered.textBody(),
            rendered.contentType(),
            MailPriority.NORMAL,
            Map.of(),
            List.of());

    try {
      String providerMessageId = smtpTransport.send(account, decryptedPassword, payload);
      Instant sentAt = clock.instant();
      record.setStatus(MailMessageStatus.SENT.name());
      record.setProviderMessageId(providerMessageId);
      record.setSentAt(sentAt);
      record.setUpdatedAt(sentAt);
      messageRepository.save(record);

      String msg = "测试邮件发送成功，已投递至 " + recipient;
      recordTestOutcome(account, "SUCCESS", msg, sentAt, actor.userId());
      return new MailAccountTestResult(true, msg, record.getId(), sentAt);
    } catch (RuntimeException ex) {
      Instant failedAt = clock.instant();
      String errorCode =
          ex instanceof MailException mailEx ? mailEx.code() : "MAIL_SMTP_SEND_FAILED";
      String errorMsg = truncate(safeErrorMessage(ex), 2000);
      record.setStatus(MailMessageStatus.FAILED.name());
      record.setErrorCode(errorCode);
      record.setErrorMessage(errorMsg);
      record.setUpdatedAt(failedAt);
      messageRepository.save(record);

      String summary = truncate(errorMsg, 500);
      recordTestOutcome(account, "FAILED", summary, failedAt, actor.userId());
      return new MailAccountTestResult(false, summary, record.getId(), failedAt);
    }
  }

  private void recordTestOutcome(
      final MailAccountEntity account,
      final String status,
      final String message,
      final Instant testedAt,
      final String updatedBy) {
    account.setLastTestStatus(status);
    account.setLastTestMessage(message);
    account.setLastTestedAt(testedAt);
    account.setUpdatedAt(testedAt);
    account.setUpdatedBy(updatedBy);
    accountRepository.save(account);
  }

  private void clearOtherDefaults(
      final String excludeId, final String actorUserId, final Instant now) {
    List<MailAccountEntity> existingDefaults = accountRepository.findActiveAnyDefaults();
    boolean changed = false;
    for (MailAccountEntity existing : existingDefaults) {
      if (excludeId != null && excludeId.equals(existing.getId())) {
        continue;
      }
      if (existing.isDefaultAccount()) {
        existing.setDefaultAccount(false);
        existing.setUpdatedAt(now);
        existing.setUpdatedBy(actorUserId);
        accountRepository.save(existing);
        changed = true;
      }
    }
    if (changed) {
      accountRepository.flush();
    }
  }

  private void promoteFallbackDefault(
      final String excludeId, final String actorUserId, final Instant now) {
    List<MailAccountEntity> candidates = accountRepository.findActiveEnabled();
    for (MailAccountEntity candidate : candidates) {
      if (excludeId != null && excludeId.equals(candidate.getId())) {
        continue;
      }
      candidate.setDefaultAccount(true);
      candidate.setUpdatedAt(now);
      candidate.setUpdatedBy(actorUserId);
      accountRepository.save(candidate);
      accountRepository.flush();
      return;
    }
  }

  private void applyCommonFields(
      final MailAccountEntity entity, final MailAccountUpsertRequest request) {
    String name = trimMax(request.name(), 120);
    if (name == null) {
      throw badRequest("MAIL_ACCOUNT_NAME_REQUIRED", "mail.error.accountNameRequired", "发信账号名称不能为空");
    }
    renderer.rejectControlChars(name, "发信账号名称");

    String protocol = MailActorAccess.trimToNull(request.protocol());
    protocol = protocol == null ? "SMTP" : protocol.toUpperCase(Locale.ROOT);
    if (!"SMTP".equals(protocol) && !"SMTPS".equals(protocol)) {
      throw badRequest(
          "MAIL_INVALID_PROTOCOL",
          "mail.error.invalidProtocol",
          "仅支持 SMTP 或 SMTPS 协议: " + protocol);
    }

    String host = MailActorAccess.trimToNull(request.host());
    if (host == null || host.length() > 255 || host.contains(" ")) {
      throw badRequest("MAIL_INVALID_HOST", "mail.error.invalidHost", "SMTP 服务器地址无效");
    }
    renderer.rejectControlChars(host, "SMTP 服务器地址");

    MailSecurityMode securityMode =
        request.securityMode() == null ? MailSecurityMode.STARTTLS : request.securityMode();

    int port = request.port() == null ? defaultPort(securityMode) : request.port();
    if (port < 1 || port > 65535) {
      throw badRequest("MAIL_INVALID_PORT", "mail.error.invalidPort", "SMTP 端口必须在 1 到 65535 之间");
    }

    final String fromAddress = renderer.validateEmailAddress(request.fromAddress(), "发件人");
    String fromName = trimMax(request.fromName(), 120);
    renderer.rejectControlChars(fromName, "发件人名称");

    String replyTo = MailActorAccess.trimToNull(request.replyTo());
    if (replyTo != null) {
      replyTo = renderer.validateEmailAddress(replyTo, "回复地址");
    }

    String username = trimMax(request.username(), 255);
    renderer.rejectControlChars(username, "SMTP 用户名");

    final boolean authEnabled = request.authEnabled() == null || request.authEnabled();
    final int connectTimeout =
        validateTimeout(request.connectionTimeoutMs(), DEFAULT_CONNECT_TIMEOUT_MS, "连接超时");
    final int readTimeout = validateTimeout(request.readTimeoutMs(), DEFAULT_IO_TIMEOUT_MS, "读取超时");
    final int writeTimeout =
        validateTimeout(request.writeTimeoutMs(), DEFAULT_IO_TIMEOUT_MS, "写入超时");

    int dailyLimit = request.dailyLimit() == null ? 0 : request.dailyLimit();
    if (dailyLimit < 0) {
      throw badRequest("MAIL_INVALID_DAILY_LIMIT", "mail.error.invalidDailyLimit", "每日发送限额不能为负数");
    }

    Map<String, String> cleanExtraProps = validateExtraProperties(request.extraProperties());

    entity.setName(name);
    entity.setDescription(trimMax(request.description(), 500));
    entity.setProtocol(protocol);
    entity.setHost(host);
    entity.setPort(port);
    entity.setUsername(username);
    entity.setFromAddress(fromAddress);
    entity.setFromName(fromName);
    entity.setReplyTo(replyTo);
    entity.setSecurityMode(securityMode.name());
    entity.setAuthEnabled(authEnabled);
    entity.setConnectionTimeoutMs(connectTimeout);
    entity.setReadTimeoutMs(readTimeout);
    entity.setWriteTimeoutMs(writeTimeout);
    entity.setDailyLimit(dailyLimit);
    entity.setExtraPropertiesJson(
        cleanExtraProps.isEmpty() ? null : jsonSupport.toJson(cleanExtraProps));
  }

  private Map<String, String> validateExtraProperties(final Map<String, String> raw) {
    if (raw == null || raw.isEmpty()) {
      return Map.of();
    }
    Map<String, String> cleaned = new LinkedHashMap<>();
    for (Map.Entry<String, String> entry : raw.entrySet()) {
      String key = MailActorAccess.trimToNull(entry.getKey());
      if (key == null) {
        continue;
      }
      String value = entry.getValue() == null ? "" : entry.getValue().trim();
      renderer.rejectControlChars(key, "扩展属性键");
      renderer.rejectControlChars(value, "扩展属性值");
      cleaned.put(key, value);
    }
    return Map.copyOf(cleaned);
  }

  private MailAccountEntity requireActiveAccount(final String id) {
    String normalizedId = MailActorAccess.trimToNull(id);
    if (normalizedId == null) {
      throw notFound();
    }
    return accountRepository.findActiveById(normalizedId).orElseThrow(this::notFound);
  }

  private MailAccountView toView(final MailAccountEntity entity) {
    MailSecurityMode securityMode;
    try {
      securityMode = MailSecurityMode.valueOf(entity.getSecurityMode());
    } catch (IllegalArgumentException | NullPointerException ex) {
      securityMode = MailSecurityMode.STARTTLS;
    }
    return new MailAccountView(
        entity.getId(),
        entity.getCode(),
        entity.getName(),
        entity.getDescription(),
        entity.getProtocol(),
        entity.getHost(),
        entity.getPort(),
        entity.getUsername(),
        entity.getEncryptedPassword() != null && !entity.getEncryptedPassword().isBlank(),
        entity.getFromAddress(),
        entity.getFromName(),
        entity.getReplyTo(),
        securityMode,
        entity.isAuthEnabled(),
        entity.getConnectionTimeoutMs(),
        entity.getReadTimeoutMs(),
        entity.getWriteTimeoutMs(),
        entity.isEnabled(),
        entity.isDefaultAccount(),
        entity.getDailyLimit(),
        jsonSupport.parseStringMap(entity.getExtraPropertiesJson()),
        entity.getLastTestStatus(),
        entity.getLastTestMessage(),
        entity.getLastTestedAt(),
        entity.getCreatedAt(),
        entity.getUpdatedAt(),
        entity.getCreatedBy(),
        entity.getUpdatedBy(),
        entity.getVersion());
  }

  private MailAccountOption toOption(final MailAccountEntity entity) {
    return new MailAccountOption(
        entity.getId(),
        entity.getCode(),
        entity.getName(),
        entity.getFromAddress(),
        entity.getFromName(),
        entity.isDefaultAccount(),
        entity.isEnabled());
  }

  private String normalizeCode(final String raw) {
    String trimmed = MailActorAccess.trimToNull(raw);
    if (trimmed == null || !ACCOUNT_CODE_PATTERN.matcher(trimmed).matches()) {
      throw badRequest(
          "MAIL_INVALID_ACCOUNT_CODE",
          "mail.error.invalidAccountCode",
          "发信账号编码须为 2-64 位字母、数字、点、横杠或下划线，且以字母或数字开头");
    }
    return trimmed.toLowerCase(Locale.ROOT);
  }

  private int validateTimeout(
      final Integer requested, final int defaultValue, final String label) {
    int value = requested == null ? defaultValue : requested;
    if (value < MIN_TIMEOUT_MS || value > MAX_TIMEOUT_MS) {
      throw badRequest(
          "MAIL_INVALID_TIMEOUT",
          "mail.error.invalidTimeout",
          label + " 必须在 1000 到 120000 毫秒之间");
    }
    return value;
  }

  private static int defaultPort(final MailSecurityMode mode) {
    return switch (mode) {
      case SSL -> 465;
      case NONE -> 25;
      case STARTTLS -> 587;
    };
  }

  private static String trimMax(final String value, final int maxLength) {
    String trimmed = MailActorAccess.trimToNull(value);
    if (trimmed == null) {
      return null;
    }
    return trimmed.length() > maxLength ? trimmed.substring(0, maxLength) : trimmed;
  }

  private static String truncate(final String value, final int maxLength) {
    if (value == null) {
      return null;
    }
    return value.length() > maxLength ? value.substring(0, maxLength) : value;
  }

  private static String safeErrorMessage(final RuntimeException ex) {
    String msg = ex.getMessage();
    return msg == null || msg.isBlank() ? ex.getClass().getSimpleName() : msg;
  }

  private MailException notFound() {
    return new MailException(404, "MAIL_ACCOUNT_NOT_FOUND", "mail.error.accountNotFound", "发信账号不存在");
  }

  private static MailException badRequest(
      final String code, final String messageKey, final String message) {
    return new MailException(400, code, messageKey, message);
  }

  private static MailException conflict(
      final String code, final String messageKey, final String message) {
    return new MailException(409, code, messageKey, message);
  }
}
