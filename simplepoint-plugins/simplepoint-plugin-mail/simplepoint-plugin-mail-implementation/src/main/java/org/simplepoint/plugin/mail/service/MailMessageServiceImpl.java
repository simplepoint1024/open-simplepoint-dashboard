package org.simplepoint.plugin.mail.service;

import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.simplepoint.data.jpa.ProjectionQuery;
import org.simplepoint.plugin.mail.api.MailException;
import org.simplepoint.plugin.mail.api.entity.MailAccountEntity;
import org.simplepoint.plugin.mail.api.entity.MailMessageEntity;
import org.simplepoint.plugin.mail.api.entity.MailTemplateEntity;
import org.simplepoint.plugin.mail.api.model.MailContentType;
import org.simplepoint.plugin.mail.api.model.MailMessageStatus;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAttachmentSpec;
import org.simplepoint.plugin.mail.api.model.MailModels.MailMessagePageView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailMessageView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailPreviewRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailPreviewResponse;
import org.simplepoint.plugin.mail.api.model.MailModels.MailSendRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailSendResult;
import org.simplepoint.plugin.mail.api.model.MailModels.MailStatisticsView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateVariableSpec;
import org.simplepoint.plugin.mail.api.model.MailModels.SystemMailDispatchRequest;
import org.simplepoint.plugin.mail.api.model.MailPriority;
import org.simplepoint.plugin.mail.api.model.MailScopeType;
import org.simplepoint.plugin.mail.api.model.MailSendSource;
import org.simplepoint.plugin.mail.api.service.MailMessageService;
import org.simplepoint.plugin.mail.repository.MailAccountRepository;
import org.simplepoint.plugin.mail.repository.MailMessageRepository;
import org.simplepoint.plugin.mail.repository.MailTemplateRepository;
import org.simplepoint.plugin.mail.service.MailActorAccess.ActorScope;
import org.simplepoint.plugin.mail.service.MailTemplateRenderer.RenderedMailContent;
import org.simplepoint.plugin.mail.service.SmtpMailTransport.MailTransportAttachment;
import org.simplepoint.plugin.mail.service.SmtpMailTransport.MailTransportPayload;
import org.simplepoint.plugin.storage.api.model.ObjectStorageSourceContent;
import org.simplepoint.plugin.storage.api.service.ObjectStorageSourceService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

/**
 * Orchestrates interactive manual sends, automated system mail dispatches, attachment loading via
 * object storage, daily quota checks, live previews, resend retries, and scope-isolated history.
 */
@Service
public class MailMessageServiceImpl implements MailMessageService {

  private static final int DEFAULT_PAGE_SIZE = 50;
  private static final int MAX_PAGE_SIZE = 500;

  private static final List<String> QUOTA_COUNTED_STATUSES =
      List.of(
          MailMessageStatus.PENDING.name(),
          MailMessageStatus.SENDING.name(),
          MailMessageStatus.SENT.name());

  private final MailMessageRepository messageRepository;
  private final MailAccountRepository accountRepository;
  private final MailTemplateRepository templateRepository;
  private final MailBuiltInTemplates builtInTemplates;
  private final MailCredentialCipher credentialCipher;
  private final SmtpMailTransport smtpTransport;
  private final MailTemplateRenderer renderer;
  private final MailJsonSupport jsonSupport;
  private final MailProperties properties;
  private final MailActorAccess actorAccess;
  private final ObjectStorageSourceService storageSourceService;
  private final Clock clock;

  /** Creates the mail message service with module-bound optional object storage support. */
  @Autowired
  public MailMessageServiceImpl(
      final MailMessageRepository messageRepository,
      final MailAccountRepository accountRepository,
      final MailTemplateRepository templateRepository,
      final MailBuiltInTemplates builtInTemplates,
      final MailCredentialCipher credentialCipher,
      final SmtpMailTransport smtpTransport,
      final MailTemplateRenderer renderer,
      final MailJsonSupport jsonSupport,
      final MailProperties properties,
      final MailActorAccess actorAccess,
      final ObjectProvider<ObjectStorageSourceService> storageSourceProvider) {
    this(
        messageRepository,
        accountRepository,
        templateRepository,
        builtInTemplates,
        credentialCipher,
        smtpTransport,
        renderer,
        jsonSupport,
        properties,
        actorAccess,
        storageSourceProvider == null ? null : storageSourceProvider.getIfAvailable(),
        Clock.systemUTC());
  }

  MailMessageServiceImpl(
      final MailMessageRepository messageRepository,
      final MailAccountRepository accountRepository,
      final MailTemplateRepository templateRepository,
      final MailBuiltInTemplates builtInTemplates,
      final MailCredentialCipher credentialCipher,
      final SmtpMailTransport smtpTransport,
      final MailTemplateRenderer renderer,
      final MailJsonSupport jsonSupport,
      final MailProperties properties,
      final MailActorAccess actorAccess,
      final ObjectStorageSourceService storageSourceService,
      final Clock clock) {
    this.messageRepository = messageRepository;
    this.accountRepository = accountRepository;
    this.templateRepository = templateRepository;
    this.builtInTemplates = builtInTemplates;
    this.credentialCipher = credentialCipher;
    this.smtpTransport = smtpTransport;
    this.renderer = renderer;
    this.jsonSupport = jsonSupport;
    this.properties = properties;
    this.actorAccess = actorAccess;
    this.storageSourceService = storageSourceService;
    this.clock = clock;
  }

  @Override
  public MailMessagePageView listMessages(
      final int page,
      final int size,
      final MailScopeType scopeType,
      final MailSendSource sendSource,
      final MailMessageStatus status,
      final String accountCode,
      final String keyword) {
    ActorScope actor = actorAccess.requireMessageViewAccess();
    int normalizedPage = Math.max(page, 0);
    int normalizedSize =
        size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);

    if (actor.scopeType() == MailScopeType.PLATFORM
        && scopeType != null
        && scopeType != MailScopeType.PLATFORM) {
      return new MailMessagePageView(List.of(), normalizedPage, normalizedSize, 0L, 0);
    }
    if (actor.scopeType() == MailScopeType.TENANT
        && scopeType != null
        && scopeType != MailScopeType.TENANT) {
      return new MailMessagePageView(List.of(), normalizedPage, normalizedSize, 0L, 0);
    }

    Specification<MailMessageEntity> spec =
        buildFilterSpecification(actor, scopeType, sendSource, status, accountCode, keyword);
    PageRequest pageable =
        PageRequest.of(
            normalizedPage,
            normalizedSize,
            Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
    Page<MailMessageEntity> slice = messageRepository.findAll(spec, pageable);
    return new MailMessagePageView(
        slice.getContent().stream().map(this::toView).toList(),
        slice.getNumber(),
        slice.getSize(),
        slice.getTotalElements(),
        slice.getTotalPages());
  }

  @Override
  public Page<MailMessageView> queryPage(
      final Map<String, String> filters, final Pageable pageable) {
    ActorScope actor = actorAccess.requireMessageViewAccess();
    Pageable normalized = pageable == null ? PageRequest.of(0, DEFAULT_PAGE_SIZE) : pageable;
    ProjectionQuery prepared =
        ProjectionQuery.prepare(
            MailMessageView.class, filters == null ? Map.of() : filters, normalized);
    Sort effectiveSort =
        normalized.getSort().isSorted()
            ? normalized.getSort().and(Sort.by(Sort.Order.desc("id")))
            : Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
    Pageable effectivePageable =
        PageRequest.of(normalized.getPageNumber(), normalized.getPageSize(), effectiveSort);
    Specification<MailMessageEntity> spec =
        scopeSpecification(actor, null)
            .and((root, query, cb) -> prepared.predicate(cb, messageQueryExpressions(root)));
    return messageRepository.findAll(spec, effectivePageable).map(this::toView);
  }

  @Override
  public Map<String, Boolean> capabilities() {
    ActorScope actor = actorAccess.requireMessageViewAccess();
    return Map.of(
        "view", actorAccess.canViewMessages(actor),
        "send", actorAccess.canSendMessages(actor));
  }

  @Override
  public MailStatisticsView statistics() {
    ActorScope actor = actorAccess.requireMessageViewAccess();
    Specification<MailMessageEntity> scopeSpec = scopeSpecification(actor, null);

    long total = messageRepository.count(scopeSpec);
    long sent =
        messageRepository.count(scopeSpec.and(statusEquals(MailMessageStatus.SENT)));
    long failed =
        messageRepository.count(scopeSpec.and(statusEquals(MailMessageStatus.FAILED)));
    long pending =
        messageRepository.count(
            scopeSpec.and(
                statusIn(List.of(MailMessageStatus.PENDING, MailMessageStatus.SENDING))));
    long systemCount =
        messageRepository.count(scopeSpec.and(sendSourceEquals(MailSendSource.SYSTEM)));
    long manualCount =
        messageRepository.count(scopeSpec.and(sendSourceEquals(MailSendSource.MANUAL)));

    long enabledAccountCount = accountRepository.countActiveEnabled();
    List<MailAccountEntity> defaults = accountRepository.findActiveEnabledDefaults();
    String defaultCode = defaults.isEmpty() ? null : defaults.get(0).getCode();
    return new MailStatisticsView(
        total,
        sent,
        failed,
        pending,
        systemCount,
        manualCount,
        enabledAccountCount,
        defaultCode,
        enabledAccountCount > 0);
  }

  @Override
  public MailMessageView getMessage(final String id) {
    ActorScope actor = actorAccess.requireMessageViewAccess();
    MailMessageEntity entity = requireMessage(id);
    enforceVisibility(actor, entity);
    return toView(entity);
  }

  @Override
  public MailPreviewResponse preview(final MailPreviewRequest request) {
    ActorScope actor = actorAccess.requireMessageViewAccess();
    if (request == null) {
      throw badRequest(
          "MAIL_PREVIEW_REQUEST_REQUIRED", "mail.error.previewRequestRequired", "预览请求不能为空");
    }
    MailTemplateEntity template =
        resolveOptionalTemplate(request.templateCode(), actor.scopeType(), actor.tenantId());
    RenderedMailContent rendered =
        renderEmailContent(
            template,
            request.subject(),
            request.htmlBody(),
            request.textBody(),
            request.contentType(),
            request.templateVariables());

    List<String> warnings = new ArrayList<>(rendered.warnings());
    MailAccountEntity resolvedAccount =
        resolvePreviewAccount(
            request.accountCode(),
            template == null ? null : template.getPreferredAccountCode(),
            warnings);

    return new MailPreviewResponse(
        rendered.subject(),
        rendered.htmlBody(),
        rendered.textBody(),
        rendered.contentType(),
        resolvedAccount == null ? null : resolvedAccount.getCode(),
        resolvedAccount == null ? null : resolvedAccount.getName(),
        resolvedAccount == null ? null : resolvedAccount.getFromAddress(),
        resolvedAccount == null ? null : resolvedAccount.getFromName(),
        rendered.unresolvedVariables(),
        List.copyOf(warnings));
  }

  @Override
  public MailMessageView sendManual(final MailSendRequest request) {
    ActorScope actor = actorAccess.requireMessageSendAccess();
    if (request == null) {
      throw badRequest(
          "MAIL_SEND_REQUEST_REQUIRED", "mail.error.sendRequestRequired", "发送请求不能为空");
    }

    final List<String> to = renderer.validateEmailList(request.to(), "收件人", true);
    final List<String> cc = renderer.validateEmailList(request.cc(), "抄送人", false);
    final List<String> bcc = renderer.validateEmailList(request.bcc(), "密送人", false);
    String replyTo = MailActorAccess.trimToNull(request.replyTo());
    if (replyTo != null) {
      replyTo = renderer.validateEmailAddress(replyTo, "回复地址");
    }
    final Map<String, String> customHeaders =
        renderer.validateCustomHeaders(request.customHeaders());

    MailTemplateEntity template =
        resolveOptionalTemplate(request.templateCode(), actor.scopeType(), actor.tenantId());
    RenderedMailContent rendered =
        renderEmailContent(
            template,
            request.subject(),
            request.htmlBody(),
            request.textBody(),
            request.contentType(),
            request.templateVariables());
    validateRenderedPayload(rendered);

    MailAccountEntity account =
        resolveSendingAccount(
            request.accountCode(), template == null ? null : template.getPreferredAccountCode());
    enforceDailyLimit(account);

    String storageTenantId = resolveStorageTenantId(actor.scopeType(), actor.tenantId());
    ResolvedAttachments resolvedAttachments =
        resolveAttachments(request.attachments(), storageTenantId);

    Instant now = clock.instant();
    MailPriority priority = request.priority() == null ? MailPriority.NORMAL : request.priority();
    String effectiveReplyTo = replyTo != null ? replyTo : account.getReplyTo();

    MailMessageEntity entity = new MailMessageEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setScopeType(actor.scopeType().name());
    entity.setTenantId(actor.tenantId());
    entity.setAccountId(account.getId());
    entity.setAccountCode(account.getCode());
    entity.setAccountName(account.getName());
    entity.setSendSource(MailSendSource.MANUAL.name());
    entity.setTriggerKey(trimMax(request.triggerKey(), 100));
    entity.setTemplateCode(template == null ? null : template.getCode());
    entity.setFromAddress(account.getFromAddress());
    entity.setFromName(account.getFromName());
    entity.setToRecipientsJson(jsonSupport.toJson(to));
    entity.setCcRecipientsJson(jsonSupport.toJson(cc));
    entity.setBccRecipientsJson(jsonSupport.toJson(bcc));
    entity.setReplyTo(effectiveReplyTo);
    entity.setSubject(rendered.subject());
    entity.setHtmlBody(rendered.htmlBody());
    entity.setTextBody(rendered.textBody());
    entity.setContentType(rendered.contentType().name());
    entity.setAttachmentsJson(jsonSupport.toJson(resolvedAttachments.normalizedSpecs()));
    entity.setCustomHeadersJson(jsonSupport.toJson(customHeaders));
    entity.setPriority(priority.name());
    entity.setStatus(MailMessageStatus.SENDING.name());
    entity.setRetryCount(0);
    entity.setOperatorId(actor.userId());
    entity.setOperatorName(actor.operatorName());
    entity.setCorrelationId(trimMax(request.correlationId(), 128));
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);

    MailMessageEntity persisted =
        dispatchAndRecord(
            entity,
            account,
            to,
            cc,
            bcc,
            effectiveReplyTo,
            rendered.contentType(),
            priority,
            customHeaders,
            resolvedAttachments.payloads());
    return toView(persisted);
  }

  @Override
  public MailSendResult sendSystem(final SystemMailDispatchRequest request) {
    if (request == null) {
      throw badRequest(
          "MAIL_SEND_REQUEST_REQUIRED", "mail.error.sendRequestRequired", "系统邮件发送请求不能为空");
    }

    final List<String> to = renderer.validateEmailList(request.to(), "收件人", true);
    final List<String> cc = renderer.validateEmailList(request.cc(), "抄送人", false);
    final List<String> bcc = renderer.validateEmailList(request.bcc(), "密送人", false);
    String replyTo = MailActorAccess.trimToNull(request.replyTo());
    if (replyTo != null) {
      replyTo = renderer.validateEmailAddress(replyTo, "回复地址");
    }

    String tenantId = MailActorAccess.trimToNull(request.tenantId());
    MailScopeType scopeType = tenantId == null ? MailScopeType.SYSTEM : MailScopeType.TENANT;

    MailTemplateEntity template =
        resolveOptionalTemplate(request.templateCode(), scopeType, tenantId);
    RenderedMailContent rendered =
        renderEmailContent(
            template,
            request.subject(),
            request.htmlBody(),
            request.textBody(),
            request.contentType(),
            request.templateVariables());
    validateRenderedPayload(rendered);

    MailAccountEntity account =
        resolveSendingAccount(
            request.accountCode(), template == null ? null : template.getPreferredAccountCode());
    enforceDailyLimit(account);

    Instant now = clock.instant();
    MailPriority priority = request.priority() == null ? MailPriority.NORMAL : request.priority();
    String effectiveReplyTo = replyTo != null ? replyTo : account.getReplyTo();

    MailMessageEntity entity = new MailMessageEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setScopeType(scopeType.name());
    entity.setTenantId(tenantId);
    entity.setAccountId(account.getId());
    entity.setAccountCode(account.getCode());
    entity.setAccountName(account.getName());
    entity.setSendSource(MailSendSource.SYSTEM.name());
    entity.setTriggerKey(trimMax(request.triggerKey(), 100));
    entity.setTemplateCode(template == null ? null : template.getCode());
    entity.setFromAddress(account.getFromAddress());
    entity.setFromName(account.getFromName());
    entity.setToRecipientsJson(jsonSupport.toJson(to));
    entity.setCcRecipientsJson(jsonSupport.toJson(cc));
    entity.setBccRecipientsJson(jsonSupport.toJson(bcc));
    entity.setReplyTo(effectiveReplyTo);
    entity.setSubject(rendered.subject());
    entity.setHtmlBody(rendered.htmlBody());
    entity.setTextBody(rendered.textBody());
    entity.setContentType(rendered.contentType().name());
    entity.setAttachmentsJson(jsonSupport.toJson(List.of()));
    entity.setCustomHeadersJson(jsonSupport.toJson(Map.of()));
    entity.setPriority(priority.name());
    entity.setStatus(MailMessageStatus.SENDING.name());
    entity.setRetryCount(0);
    entity.setOperatorId("system");
    entity.setOperatorName("System");
    entity.setCorrelationId(trimMax(request.correlationId(), 128));
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);

    MailMessageEntity persisted =
        dispatchAndRecord(
            entity,
            account,
            to,
            cc,
            bcc,
            effectiveReplyTo,
            rendered.contentType(),
            priority,
            Map.of(),
            List.of());
    return new MailSendResult(
        persisted.getId(),
        MailMessageStatus.valueOf(persisted.getStatus()),
        persisted.getAccountCode(),
        persisted.getProviderMessageId(),
        persisted.getErrorCode(),
        persisted.getErrorMessage(),
        persisted.getSentAt());
  }

  @Override
  public MailMessageView resend(final String id) {
    ActorScope actor = actorAccess.requireMessageSendAccess();
    MailMessageEntity entity = requireMessage(id);
    enforceVisibility(actor, entity);

    MailAccountEntity account = resolveAccountForResend(entity.getAccountCode());
    enforceDailyLimit(account);

    List<String> to = jsonSupport.parseStringList(entity.getToRecipientsJson());
    List<String> cc = jsonSupport.parseStringList(entity.getCcRecipientsJson());
    List<String> bcc = jsonSupport.parseStringList(entity.getBccRecipientsJson());
    Map<String, String> customHeaders = jsonSupport.parseStringMap(entity.getCustomHeadersJson());
    List<MailAttachmentSpec> storedAttachments =
        jsonSupport.parseAttachments(entity.getAttachmentsJson());
    MailScopeType msgScope = MailScopeType.valueOf(entity.getScopeType());
    String storageTenantId = resolveStorageTenantId(msgScope, entity.getTenantId());
    ResolvedAttachments resolvedAttachments =
        resolveAttachments(storedAttachments, storageTenantId);

    MailContentType contentType = parseContentType(entity.getContentType());
    MailPriority priority = parsePriority(entity.getPriority());
    String effectiveReplyTo =
        entity.getReplyTo() != null ? entity.getReplyTo() : account.getReplyTo();

    Instant now = clock.instant();
    entity.setAccountId(account.getId());
    entity.setAccountCode(account.getCode());
    entity.setAccountName(account.getName());
    entity.setFromAddress(account.getFromAddress());
    entity.setFromName(account.getFromName());
    entity.setReplyTo(effectiveReplyTo);
    entity.setRetryCount(entity.getRetryCount() + 1);
    entity.setStatus(MailMessageStatus.SENDING.name());
    entity.setErrorCode(null);
    entity.setErrorMessage(null);
    entity.setUpdatedAt(now);

    MailMessageEntity persisted =
        dispatchAndRecord(
            entity,
            account,
            to,
            cc,
            bcc,
            effectiveReplyTo,
            contentType,
            priority,
            customHeaders,
            resolvedAttachments.payloads());
    return toView(persisted);
  }

  private MailMessageEntity dispatchAndRecord(
      final MailMessageEntity entity,
      final MailAccountEntity account,
      final List<String> to,
      final List<String> cc,
      final List<String> bcc,
      final String replyTo,
      final MailContentType contentType,
      final MailPriority priority,
      final Map<String, String> customHeaders,
      final List<MailTransportAttachment> attachments) {
    MailMessageEntity saved = messageRepository.save(entity);
    String decryptedPassword = credentialCipher.decrypt(account.getEncryptedPassword());

    MailTransportPayload payload =
        new MailTransportPayload(
            account.getFromAddress(),
            account.getFromName(),
            to,
            cc,
            bcc,
            replyTo,
            saved.getSubject(),
            saved.getHtmlBody(),
            saved.getTextBody(),
            contentType,
            priority,
            customHeaders,
            attachments);

    try {
      String providerMessageId = smtpTransport.send(account, decryptedPassword, payload);
      Instant sentAt = clock.instant();
      saved.setStatus(MailMessageStatus.SENT.name());
      saved.setProviderMessageId(providerMessageId);
      saved.setErrorCode(null);
      saved.setErrorMessage(null);
      saved.setSentAt(sentAt);
      saved.setUpdatedAt(sentAt);
      return messageRepository.save(saved);
    } catch (RuntimeException ex) {
      Instant failedAt = clock.instant();
      String errorCode =
          ex instanceof MailException mailEx ? mailEx.code() : "MAIL_SMTP_SEND_FAILED";
      String errorMsg = truncate(safeErrorMessage(ex), 2000);
      saved.setStatus(MailMessageStatus.FAILED.name());
      saved.setErrorCode(errorCode);
      saved.setErrorMessage(errorMsg);
      saved.setUpdatedAt(failedAt);
      return messageRepository.save(saved);
    }
  }

  private MailTemplateEntity resolveOptionalTemplate(
      final String templateCode, final MailScopeType scopeType, final String tenantId) {
    String normalized = MailActorAccess.trimToNull(templateCode);
    if (normalized == null) {
      return null;
    }
    builtInTemplates.ensureSeeded();
    if (scopeType == MailScopeType.TENANT && tenantId != null) {
      Optional<MailTemplateEntity> tenantTpl =
          templateRepository
              .findActiveByScopeTenantAndCode(MailScopeType.TENANT.name(), tenantId, normalized)
              .filter(MailTemplateEntity::isEnabled);
      if (tenantTpl.isPresent()) {
        return tenantTpl.get();
      }
    } else if (scopeType == MailScopeType.PLATFORM) {
      Optional<MailTemplateEntity> platformTpl =
          templateRepository
              .findActiveGlobalByScopeAndCode(MailScopeType.PLATFORM.name(), normalized)
              .filter(MailTemplateEntity::isEnabled);
      if (platformTpl.isPresent()) {
        return platformTpl.get();
      }
    }
    return templateRepository
        .findActiveGlobalByScopeAndCode(MailScopeType.SYSTEM.name(), normalized)
        .filter(MailTemplateEntity::isEnabled)
        .orElseThrow(
            () ->
                new MailException(
                    404,
                    "MAIL_TEMPLATE_NOT_FOUND",
                    "mail.error.templateNotFound",
                    "未找到可用的邮件模板: " + normalized));
  }

  private RenderedMailContent renderEmailContent(
      final MailTemplateEntity template,
      final String inlineSubject,
      final String inlineHtml,
      final String inlineText,
      final MailContentType requestedContentType,
      final Map<String, Object> variables) {
    String subjectTpl =
        firstNonBlank(inlineSubject, template == null ? null : template.getSubjectTemplate());
    String htmlTpl =
        firstNonBlank(inlineHtml, template == null ? null : template.getHtmlBodyTemplate());
    String textTpl =
        firstNonBlank(inlineText, template == null ? null : template.getTextBodyTemplate());
    MailContentType effectiveType =
        requestedContentType != null
            ? requestedContentType
            : (template == null ? null : parseContentType(template.getContentType()));
    List<MailTemplateVariableSpec> specs =
        template == null ? List.of() : jsonSupport.parseVariableSpecs(template.getVariablesJson());
    return renderer.render(subjectTpl, htmlTpl, textTpl, effectiveType, specs, variables);
  }

  private void validateRenderedPayload(final RenderedMailContent rendered) {
    if (rendered.subject() == null || rendered.subject().isBlank()) {
      throw badRequest(
          "MAIL_SUBJECT_REQUIRED", "mail.error.subjectRequired", "邮件主题不能为空");
    }
    boolean hasHtml = rendered.htmlBody() != null && !rendered.htmlBody().isBlank();
    boolean hasText = rendered.textBody() != null && !rendered.textBody().isBlank();
    if (!hasHtml && !hasText) {
      throw badRequest(
          "MAIL_BODY_REQUIRED", "mail.error.bodyRequired", "邮件正文不能为空");
    }
  }

  private MailAccountEntity resolveSendingAccount(
      final String requestedCode, final String templatePreferredCode) {
    String explicit = MailActorAccess.trimToNull(requestedCode);
    if (explicit != null) {
      MailAccountEntity found =
          accountRepository
              .findActiveByCode(explicit)
              .orElseThrow(
                  () ->
                      new MailException(
                          404,
                          "MAIL_ACCOUNT_NOT_FOUND",
                          "mail.error.accountNotFound",
                          "发信账号不存在: " + explicit));
      if (!found.isEnabled()) {
        throw badRequest(
            "MAIL_ACCOUNT_DISABLED",
            "mail.error.accountDisabled",
            "指定的发信账号已禁用: " + explicit);
      }
      return found;
    }

    String preferred = MailActorAccess.trimToNull(templatePreferredCode);
    if (preferred != null) {
      Optional<MailAccountEntity> found =
          accountRepository.findActiveByCode(preferred).filter(MailAccountEntity::isEnabled);
      if (found.isPresent()) {
        return found.get();
      }
    }

    return resolveDefaultAccountOrThrow();
  }

  private MailAccountEntity resolveAccountForResend(final String originalAccountCode) {
    String code = MailActorAccess.trimToNull(originalAccountCode);
    if (code != null) {
      Optional<MailAccountEntity> found =
          accountRepository.findActiveByCode(code).filter(MailAccountEntity::isEnabled);
      if (found.isPresent()) {
        return found.get();
      }
    }
    return resolveDefaultAccountOrThrow();
  }

  private MailAccountEntity resolveDefaultAccountOrThrow() {
    List<MailAccountEntity> defaults = accountRepository.findActiveEnabledDefaults();
    if (!defaults.isEmpty()) {
      return defaults.get(0);
    }
    List<MailAccountEntity> enabled = accountRepository.findActiveEnabled();
    if (!enabled.isEmpty()) {
      return enabled.get(0);
    }
    throw badRequest(
        "MAIL_NOT_CONFIGURED", "mail.error.notConfigured", "尚未配置可用的默认发信账号");
  }

  private MailAccountEntity resolvePreviewAccount(
      final String requestedCode, final String preferredCode, final List<String> warnings) {
    String explicit = MailActorAccess.trimToNull(requestedCode);
    if (explicit != null) {
      Optional<MailAccountEntity> found = accountRepository.findActiveByCode(explicit);
      if (found.isEmpty()) {
        warnings.add("指定的发信账号不存在: " + explicit);
      } else if (!found.get().isEnabled()) {
        warnings.add("指定的发信账号已禁用: " + explicit);
      } else {
        return found.get();
      }
    }
    String preferred = MailActorAccess.trimToNull(preferredCode);
    if (preferred != null) {
      Optional<MailAccountEntity> found =
          accountRepository.findActiveByCode(preferred).filter(MailAccountEntity::isEnabled);
      if (found.isPresent()) {
        return found.get();
      }
    }
    List<MailAccountEntity> defaults = accountRepository.findActiveEnabledDefaults();
    if (!defaults.isEmpty()) {
      return defaults.get(0);
    }
    List<MailAccountEntity> enabled = accountRepository.findActiveEnabled();
    if (!enabled.isEmpty()) {
      return enabled.get(0);
    }
    warnings.add("当前尚未配置可用的默认发信账号");
    return null;
  }

  private void enforceDailyLimit(final MailAccountEntity account) {
    if (account.getDailyLimit() <= 0) {
      return;
    }
    Instant now = clock.instant();
    Instant startOfDay = LocalDate.ofInstant(now, ZoneOffset.UTC).atStartOfDay().toInstant(ZoneOffset.UTC);
    Instant nextDay = startOfDay.plus(1, ChronoUnit.DAYS);
    long usedToday =
        messageRepository.countForDailyQuota(
            account.getCode(), startOfDay, nextDay, QUOTA_COUNTED_STATUSES);
    if (usedToday >= account.getDailyLimit()) {
      throw new MailException(
          429,
          "MAIL_DAILY_LIMIT_EXCEEDED",
          "mail.error.dailyLimitExceeded",
          "发信账号 " + account.getCode() + " 今日发送量已达上限 (" + account.getDailyLimit() + ")");
    }
  }

  private ResolvedAttachments resolveAttachments(
      final List<MailAttachmentSpec> specs, final String storageTenantId) {
    if (specs == null || specs.isEmpty()) {
      return new ResolvedAttachments(List.of(), List.of());
    }
    if (storageSourceService == null) {
      throw new MailException(
          503,
          "MAIL_ATTACHMENT_STORAGE_UNAVAILABLE",
          "mail.error.attachmentStorageUnavailable",
          "对象存储服务不可用，无法加载邮件附件");
    }

    long maxTotalBytes = properties.getMaxTotalAttachmentBytes();
    long totalBytes = 0L;
    List<MailAttachmentSpec> normalizedSpecs = new ArrayList<>(specs.size());
    List<MailTransportAttachment> payloads = new ArrayList<>(specs.size());
    String sourceServiceName = properties.getAttachmentSourceServiceName();

    for (MailAttachmentSpec spec : specs) {
      if (spec == null || MailActorAccess.trimToNull(spec.storageObjectId()) == null) {
        throw badRequest(
            "MAIL_ATTACHMENT_INVALID", "mail.error.attachmentInvalid", "附件对象 ID 不能为空");
      }
      long remaining = maxTotalBytes - totalBytes;
      if (remaining <= 0L) {
        throw badRequest(
            "MAIL_ATTACHMENT_TOO_LARGE",
            "mail.error.attachmentTooLarge",
            "邮件附件总大小超过上限");
      }
      ObjectStorageSourceContent downloaded;
      try {
        downloaded =
            storageSourceService.downloadSource(
                spec.storageObjectId().trim(), storageTenantId, sourceServiceName, remaining);
      } catch (RuntimeException ex) {
        throw badRequest(
            "MAIL_ATTACHMENT_LOAD_FAILED",
            "mail.error.attachmentLoadFailed",
            "加载邮件附件失败: " + safeErrorMessage(ex));
      }
      if (downloaded == null || downloaded.content() == null) {
        throw badRequest(
            "MAIL_ATTACHMENT_LOAD_FAILED",
            "mail.error.attachmentLoadFailed",
            "附件内容为空: " + spec.storageObjectId());
      }
      long actualLength = downloaded.content().length;
      if (totalBytes + actualLength > maxTotalBytes) {
        throw badRequest(
            "MAIL_ATTACHMENT_TOO_LARGE",
            "mail.error.attachmentTooLarge",
            "邮件附件总大小超过上限");
      }
      totalBytes += actualLength;

      String fileName =
          firstNonBlank(
              MailActorAccess.trimToNull(spec.fileName()),
              MailActorAccess.trimToNull(downloaded.fileName()));
      if (fileName == null) {
        fileName = "attachment-" + (payloads.size() + 1);
      }
      renderer.rejectControlChars(fileName, "附件名称");

      String contentType =
          firstNonBlank(
              MailActorAccess.trimToNull(downloaded.contentType()),
              MailActorAccess.trimToNull(spec.contentType()));
      if (contentType == null) {
        contentType = "application/octet-stream";
      }

      normalizedSpecs.add(
          new MailAttachmentSpec(spec.storageObjectId().trim(), fileName, contentType, actualLength));
      payloads.add(new MailTransportAttachment(fileName, contentType, downloaded.content()));
    }
    return new ResolvedAttachments(List.copyOf(normalizedSpecs), List.copyOf(payloads));
  }

  private Specification<MailMessageEntity> buildFilterSpecification(
      final ActorScope actor,
      final MailScopeType requestedScope,
      final MailSendSource sendSource,
      final MailMessageStatus status,
      final String accountCode,
      final String keyword) {
    Specification<MailMessageEntity> spec = scopeSpecification(actor, requestedScope);
    if (sendSource != null) {
      spec = spec.and(sendSourceEquals(sendSource));
    }
    if (status != null) {
      spec = spec.and(statusEquals(status));
    }
    String normAccount = MailActorAccess.trimToNull(accountCode);
    if (normAccount != null) {
      spec =
          spec.and(
              (root, query, cb) ->
                  cb.equal(cb.lower(root.get("accountCode")), normAccount.toLowerCase(Locale.ROOT)));
    }
    String normKeyword = MailActorAccess.trimToNull(keyword);
    if (normKeyword != null) {
      String pattern = "%" + normKeyword.toLowerCase(Locale.ROOT) + "%";
      spec =
          spec.and(
              (root, query, cb) ->
                  cb.or(
                      cb.like(cb.lower(root.get("subject")), pattern),
                      cb.like(cb.lower(root.get("toRecipientsJson")), pattern),
                      cb.like(cb.lower(cb.coalesce(root.get("templateCode"), "")), pattern),
                      cb.like(cb.lower(cb.coalesce(root.get("triggerKey"), "")), pattern),
                      cb.like(cb.lower(cb.coalesce(root.get("correlationId"), "")), pattern)));
    }
    return spec;
  }

  private Specification<MailMessageEntity> scopeSpecification(
      final ActorScope actor, final MailScopeType requestedScope) {
    return (root, query, cb) -> {
      List<Predicate> predicates = new ArrayList<>();
      if (actor.scopeType() == MailScopeType.SYSTEM) {
        if (requestedScope != null) {
          predicates.add(cb.equal(root.get("scopeType"), requestedScope.name()));
        }
      } else if (actor.scopeType() == MailScopeType.PLATFORM) {
        predicates.add(cb.equal(root.get("scopeType"), MailScopeType.PLATFORM.name()));
      } else {
        predicates.add(cb.equal(root.get("scopeType"), MailScopeType.TENANT.name()));
        predicates.add(cb.equal(root.get("tenantId"), actor.tenantId()));
      }
      return cb.and(predicates.toArray(Predicate[]::new));
    };
  }

  private static Map<String, Expression<?>> messageQueryExpressions(
      final Root<MailMessageEntity> root) {
    Map<String, Expression<?>> expressions = new LinkedHashMap<>();
    expressions.put("sendSource", root.get("sendSource"));
    expressions.put("status", root.get("status"));
    expressions.put("subject", root.get("subject"));
    expressions.put("accountCode", root.get("accountCode"));
    expressions.put("fromAddress", root.get("fromAddress"));
    expressions.put("templateCode", root.get("templateCode"));
    expressions.put("scopeType", root.get("scopeType"));
    expressions.put("operatorName", root.get("operatorName"));
    expressions.put("triggerKey", root.get("triggerKey"));
    expressions.put("sentAt", root.get("sentAt"));
    expressions.put("createdAt", root.get("createdAt"));
    return expressions;
  }

  private static Specification<MailMessageEntity> statusEquals(final MailMessageStatus status) {
    return (root, query, cb) -> cb.equal(root.get("status"), status.name());
  }

  private static Specification<MailMessageEntity> statusIn(final List<MailMessageStatus> statuses) {
    List<String> names = statuses.stream().map(Enum::name).toList();
    return (root, query, cb) -> root.get("status").in(names);
  }

  private static Specification<MailMessageEntity> sendSourceEquals(final MailSendSource source) {
    return (root, query, cb) -> cb.equal(root.get("sendSource"), source.name());
  }

  private void enforceVisibility(final ActorScope actor, final MailMessageEntity entity) {
    if (actor.scopeType() == MailScopeType.SYSTEM) {
      return;
    }
    MailScopeType msgScope = MailScopeType.valueOf(entity.getScopeType());
    if (actor.scopeType() == MailScopeType.PLATFORM && msgScope == MailScopeType.PLATFORM) {
      return;
    }
    if (actor.scopeType() == MailScopeType.TENANT
        && msgScope == MailScopeType.TENANT
        && Objects.equals(actor.tenantId(), entity.getTenantId())) {
      return;
    }
    throw new MailException(
        403, "MAIL_MESSAGE_FORBIDDEN", "mail.error.messageForbidden", "无权访问该邮件发送记录");
  }

  private MailMessageEntity requireMessage(final String id) {
    String normalizedId = MailActorAccess.trimToNull(id);
    if (normalizedId == null) {
      throw notFound();
    }
    return messageRepository.findById(normalizedId).orElseThrow(this::notFound);
  }

  private MailMessageView toView(final MailMessageEntity entity) {
    return new MailMessageView(
        entity.getId(),
        MailScopeType.valueOf(entity.getScopeType()),
        entity.getTenantId(),
        entity.getAccountId(),
        entity.getAccountCode(),
        entity.getAccountName(),
        MailSendSource.valueOf(entity.getSendSource()),
        entity.getTriggerKey(),
        entity.getTemplateCode(),
        entity.getFromAddress(),
        entity.getFromName(),
        jsonSupport.parseStringList(entity.getToRecipientsJson()),
        jsonSupport.parseStringList(entity.getCcRecipientsJson()),
        jsonSupport.parseStringList(entity.getBccRecipientsJson()),
        entity.getReplyTo(),
        entity.getSubject(),
        entity.getHtmlBody(),
        entity.getTextBody(),
        parseContentType(entity.getContentType()),
        jsonSupport.parseAttachments(entity.getAttachmentsJson()),
        jsonSupport.parseStringMap(entity.getCustomHeadersJson()),
        parsePriority(entity.getPriority()),
        MailMessageStatus.valueOf(entity.getStatus()),
        entity.getRetryCount(),
        entity.getProviderMessageId(),
        entity.getErrorCode(),
        entity.getErrorMessage(),
        entity.getSentAt(),
        entity.getOperatorId(),
        entity.getOperatorName(),
        entity.getCorrelationId(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }

  private static String resolveStorageTenantId(
      final MailScopeType scopeType, final String tenantId) {
    if (tenantId != null && !tenantId.isBlank()) {
      return tenantId;
    }
    return scopeType == MailScopeType.PLATFORM ? "__platform__" : "__system__";
  }

  private static MailContentType parseContentType(final String raw) {
    if (raw == null || raw.isBlank()) {
      return MailContentType.HTML;
    }
    try {
      return MailContentType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      return MailContentType.HTML;
    }
  }

  private static MailPriority parsePriority(final String raw) {
    if (raw == null || raw.isBlank()) {
      return MailPriority.NORMAL;
    }
    try {
      return MailPriority.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      return MailPriority.NORMAL;
    }
  }

  private static String firstNonBlank(final String primary, final String fallback) {
    if (primary != null && !primary.isBlank()) {
      return primary;
    }
    return fallback;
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
    return new MailException(
        404, "MAIL_MESSAGE_NOT_FOUND", "mail.error.messageNotFound", "邮件发送记录不存在");
  }

  private static MailException badRequest(
      final String code, final String messageKey, final String message) {
    return new MailException(400, code, messageKey, message);
  }

  private record ResolvedAttachments(
      List<MailAttachmentSpec> normalizedSpecs, List<MailTransportAttachment> payloads) {}
}
