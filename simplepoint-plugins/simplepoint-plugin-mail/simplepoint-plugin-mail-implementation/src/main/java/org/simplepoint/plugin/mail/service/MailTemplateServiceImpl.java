package org.simplepoint.plugin.mail.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.simplepoint.core.query.CollectionQuery;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.mail.api.MailException;
import org.simplepoint.plugin.mail.api.entity.MailAccountEntity;
import org.simplepoint.plugin.mail.api.entity.MailTemplateEntity;
import org.simplepoint.plugin.mail.api.model.MailContentType;
import org.simplepoint.plugin.mail.api.model.MailModels.MailPreviewResponse;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplatePreviewRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateUpsertRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateVariableSpec;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateView;
import org.simplepoint.plugin.mail.api.model.MailScopeType;
import org.simplepoint.plugin.mail.api.service.MailTemplateService;
import org.simplepoint.plugin.mail.repository.MailAccountRepository;
import org.simplepoint.plugin.mail.repository.MailTemplateRepository;
import org.simplepoint.plugin.mail.service.MailActorAccess.ActorScope;
import org.simplepoint.plugin.mail.service.MailTemplateRenderer.RenderedMailContent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Scope-aware mail template service managing SYSTEM, PLATFORM, and TENANT templates with built-in
 * template protection, cross-tenant isolation, and live sanitized preview rendering.
 */
@Service
public class MailTemplateServiceImpl implements MailTemplateService {

  private static final Pattern TEMPLATE_CODE_PATTERN =
      Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9_.-]{1,79}$");

  private static final Pattern VARIABLE_NAME_PATTERN = Pattern.compile("^[A-Za-z0-9_.-]{1,64}$");

  private final MailTemplateRepository templateRepository;
  private final MailAccountRepository accountRepository;
  private final MailBuiltInTemplates builtInTemplates;
  private final MailTemplateRenderer renderer;
  private final MailJsonSupport jsonSupport;
  private final MailActorAccess actorAccess;
  private final Clock clock;

  /** Creates the mail template service using the system UTC clock. */
  @Autowired
  public MailTemplateServiceImpl(
      final MailTemplateRepository templateRepository,
      final MailAccountRepository accountRepository,
      final MailBuiltInTemplates builtInTemplates,
      final MailTemplateRenderer renderer,
      final MailJsonSupport jsonSupport,
      final MailActorAccess actorAccess) {
    this(
        templateRepository,
        accountRepository,
        builtInTemplates,
        renderer,
        jsonSupport,
        actorAccess,
        Clock.systemUTC());
  }

  MailTemplateServiceImpl(
      final MailTemplateRepository templateRepository,
      final MailAccountRepository accountRepository,
      final MailBuiltInTemplates builtInTemplates,
      final MailTemplateRenderer renderer,
      final MailJsonSupport jsonSupport,
      final MailActorAccess actorAccess,
      final Clock clock) {
    this.templateRepository = templateRepository;
    this.accountRepository = accountRepository;
    this.builtInTemplates = builtInTemplates;
    this.renderer = renderer;
    this.jsonSupport = jsonSupport;
    this.actorAccess = actorAccess;
    this.clock = clock;
  }

  @Override
  @Transactional
  public List<MailTemplateView> listTemplates(final String category, final String keyword) {
    ActorScope actor = actorAccess.requireTemplateViewAccess();
    builtInTemplates.ensureSeeded();
    List<MailTemplateEntity> visible = loadVisibleTemplates(actor);
    String normCategory = MailActorAccess.trimToNull(category);
    String normKeyword = MailActorAccess.trimToNull(keyword);
    return visible.stream()
        .filter(entity -> matchesFilters(entity, normCategory, normKeyword))
        .map(entity -> toView(entity, actor))
        .toList();
  }

  @Override
  @Transactional
  public Page<MailTemplateView> queryPage(
      final Map<String, String> filters, final Pageable pageable) {
    ActorScope actor = actorAccess.requireTemplateViewAccess();
    Pageable effective =
        pageable == null ? PageRequest.of(0, TablePagination.DEFAULT_PAGE_SIZE) : pageable;
    CollectionQuery.Prepared<MailTemplateView> prepared =
        CollectionQuery.prepare(
            MailTemplateView.class,
            filters == null ? Map.of() : filters,
            effective,
            Comparator.comparing(
                MailTemplateView::id, Comparator.nullsLast(Comparator.reverseOrder())));
    builtInTemplates.ensureSeeded();
    List<MailTemplateView> rows =
        loadVisibleTemplates(actor).stream().map(entity -> toView(entity, actor)).toList();
    return prepared.page(rows);
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, Boolean> capabilities() {
    ActorScope actor = actorAccess.requireTemplateViewAccess();
    return Map.of(
        "view", actorAccess.canViewTemplates(actor),
        "manage", actorAccess.canManageTemplates(actor));
  }

  @Override
  @Transactional
  public List<MailTemplateView> listTemplateOptions() {
    ActorScope actor = actorAccess.requireTemplateViewAccess();
    builtInTemplates.ensureSeeded();
    return loadVisibleTemplates(actor).stream()
        .filter(MailTemplateEntity::isEnabled)
        .map(entity -> toView(entity, actor))
        .toList();
  }

  @Override
  @Transactional
  public MailTemplateView getTemplate(final String id) {
    ActorScope actor = actorAccess.requireTemplateViewAccess();
    builtInTemplates.ensureSeeded();
    MailTemplateEntity entity = requireActiveTemplate(id);
    if (!canView(actor, entity)) {
      throw forbidden("无权查看该邮件模板");
    }
    return toView(entity, actor);
  }

  @Override
  @Transactional
  public MailTemplateView createTemplate(final MailTemplateUpsertRequest request) {
    ActorScope actor = actorAccess.requireTemplateManageAccess();
    builtInTemplates.ensureSeeded();
    if (request == null) {
      throw badRequest(
          "MAIL_TEMPLATE_REQUEST_REQUIRED", "mail.error.templateRequestRequired", "请求体不能为空");
    }
    String code = normalizeCode(request.code());
    ensureCodeUnique(actor.scopeType(), actor.tenantId(), code, null);

    final Instant now = clock.instant();
    MailTemplateEntity entity = new MailTemplateEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setScopeType(actor.scopeType().name());
    entity.setTenantId(actor.tenantId());
    entity.setCode(code);
    entity.setBuiltIn(false);
    applyTemplateFields(entity, request);
    entity.setEnabled(request.enabled() == null || request.enabled());
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    entity.setCreatedBy(actor.userId());
    entity.setUpdatedBy(actor.userId());

    MailTemplateEntity saved = templateRepository.save(entity);
    return toView(saved, actor);
  }

  @Override
  @Transactional
  public MailTemplateView updateTemplate(final String id, final MailTemplateUpsertRequest request) {
    ActorScope actor = actorAccess.requireTemplateManageAccess();
    builtInTemplates.ensureSeeded();
    if (request == null) {
      throw badRequest(
          "MAIL_TEMPLATE_REQUEST_REQUIRED", "mail.error.templateRequestRequired", "请求体不能为空");
    }
    MailTemplateEntity entity = requireActiveTemplate(id);
    if (!canEdit(actor, entity)) {
      throw forbidden("无权修改该作用域下的邮件模板");
    }

    String code = normalizeCode(request.code());
    if (entity.isBuiltIn() && !code.equalsIgnoreCase(entity.getCode())) {
      throw badRequest(
          "MAIL_BUILTIN_TEMPLATE_CODE_IMMUTABLE",
          "mail.error.builtInTemplateCodeImmutable",
          "内置系统邮件模板不允许修改模板编码");
    }
    if (!code.equalsIgnoreCase(entity.getCode())) {
      ensureCodeUnique(
          MailScopeType.valueOf(entity.getScopeType()), entity.getTenantId(), code, entity.getId());
    }

    final Instant now = clock.instant();
    entity.setCode(code);
    applyTemplateFields(entity, request);
    if (request.enabled() != null) {
      entity.setEnabled(request.enabled());
    }
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());

    MailTemplateEntity saved = templateRepository.save(entity);
    return toView(saved, actor);
  }

  @Override
  @Transactional
  public void deleteTemplate(final String id) {
    ActorScope actor = actorAccess.requireTemplateManageAccess();
    builtInTemplates.ensureSeeded();
    MailTemplateEntity entity = requireActiveTemplate(id);
    if (!canEdit(actor, entity)) {
      throw forbidden("无权删除该作用域下的邮件模板");
    }
    if (entity.isBuiltIn()) {
      throw badRequest(
          "MAIL_BUILTIN_TEMPLATE_IMMUTABLE",
          "mail.error.builtInTemplateDeleteForbidden",
          "内置系统邮件模板不允许删除");
    }
    Instant now = clock.instant();
    entity.setDeletedAt(now);
    entity.setEnabled(false);
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());
    templateRepository.save(entity);
  }

  @Override
  @Transactional
  public MailPreviewResponse previewTemplate(final MailTemplatePreviewRequest request) {
    ActorScope actor = actorAccess.requireTemplateViewAccess();
    builtInTemplates.ensureSeeded();
    if (request == null) {
      throw badRequest(
          "MAIL_PREVIEW_REQUEST_REQUIRED", "mail.error.previewRequestRequired", "预览请求不能为空");
    }

    MailTemplateEntity base = resolvePreviewBaseTemplate(actor, request);
    String subjectTpl =
        firstNonBlank(request.subjectTemplate(), base == null ? null : base.getSubjectTemplate());
    String htmlTpl =
        firstNonBlank(request.htmlBodyTemplate(), base == null ? null : base.getHtmlBodyTemplate());
    String textTpl =
        firstNonBlank(request.textBodyTemplate(), base == null ? null : base.getTextBodyTemplate());
    MailContentType contentType =
        request.contentType() != null
            ? request.contentType()
            : (base == null ? null : parseContentType(base.getContentType()));
    List<MailTemplateVariableSpec> specs =
        base == null ? List.of() : jsonSupport.parseVariableSpecs(base.getVariablesJson());

    RenderedMailContent rendered =
        renderer.render(
            subjectTpl, htmlTpl, textTpl, contentType, specs, request.variables());

    List<String> warnings = new ArrayList<>(rendered.warnings());
    MailAccountEntity resolvedAccount =
        resolvePreviewAccount(
            request.accountCode(),
            base == null ? null : base.getPreferredAccountCode(),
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

  private List<MailTemplateEntity> loadVisibleTemplates(final ActorScope actor) {
    if (actor.scopeType() == MailScopeType.SYSTEM) {
      return templateRepository.findActiveAll();
    }
    List<MailTemplateEntity> result = new ArrayList<>();
    if (actor.scopeType() == MailScopeType.PLATFORM) {
      result.addAll(templateRepository.findActiveGlobalByScope(MailScopeType.PLATFORM.name()));
    } else {
      result.addAll(
          templateRepository.findActiveByScopeAndTenant(
              MailScopeType.TENANT.name(), actor.tenantId()));
    }
    for (MailTemplateEntity sys :
        templateRepository.findActiveGlobalByScope(MailScopeType.SYSTEM.name())) {
      if (sys.isEnabled()) {
        result.add(sys);
      }
    }
    return result;
  }

  private MailTemplateEntity resolvePreviewBaseTemplate(
      final ActorScope actor, final MailTemplatePreviewRequest request) {
    String templateId = MailActorAccess.trimToNull(request.templateId());
    if (templateId != null) {
      MailTemplateEntity entity = requireActiveTemplate(templateId);
      if (!canView(actor, entity)) {
        throw forbidden("无权预览该邮件模板");
      }
      return entity;
    }
    String templateCode = MailActorAccess.trimToNull(request.templateCode());
    if (templateCode == null) {
      return null;
    }
    if (actor.scopeType() == MailScopeType.TENANT) {
      Optional<MailTemplateEntity> own =
          templateRepository.findActiveByScopeTenantAndCode(
              MailScopeType.TENANT.name(), actor.tenantId(), templateCode);
      if (own.isPresent()) {
        return own.get();
      }
    } else if (actor.scopeType() == MailScopeType.PLATFORM) {
      Optional<MailTemplateEntity> own =
          templateRepository.findActiveGlobalByScopeAndCode(
              MailScopeType.PLATFORM.name(), templateCode);
      if (own.isPresent()) {
        return own.get();
      }
    }
    return templateRepository
        .findActiveGlobalByScopeAndCode(MailScopeType.SYSTEM.name(), templateCode)
        .filter(t -> actor.scopeType() == MailScopeType.SYSTEM || t.isEnabled())
        .orElseThrow(this::notFound);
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

  private void applyTemplateFields(
      final MailTemplateEntity entity, final MailTemplateUpsertRequest request) {
    String name = trimMax(request.name(), 120);
    if (name == null) {
      throw badRequest(
          "MAIL_TEMPLATE_NAME_REQUIRED", "mail.error.templateNameRequired", "邮件模板名称不能为空");
    }
    String subjectTemplate = trimMax(request.subjectTemplate(), 500);
    if (subjectTemplate == null) {
      throw badRequest(
          "MAIL_TEMPLATE_SUBJECT_REQUIRED",
          "mail.error.templateSubjectRequired",
          "邮件主题模板不能为空");
    }
    renderer.rejectControlChars(subjectTemplate, "邮件主题模板");

    String category = MailActorAccess.trimToNull(request.category());
    category = category == null ? "CUSTOM" : category.toUpperCase(Locale.ROOT);
    if (category.length() > 32) {
      category = category.substring(0, 32);
    }

    MailContentType contentType =
        request.contentType() == null ? MailContentType.HTML : request.contentType();
    String htmlBody = request.htmlBodyTemplate();
    String textBody = request.textBodyTemplate();
    boolean hasHtml = htmlBody != null && !htmlBody.isBlank();
    boolean hasText = textBody != null && !textBody.isBlank();
    if (contentType == MailContentType.HTML && !hasHtml) {
      throw badRequest(
          "MAIL_TEMPLATE_BODY_REQUIRED", "mail.error.templateBodyRequired", "HTML 模板正文不能为空");
    }
    if (contentType == MailContentType.TEXT && !hasText) {
      throw badRequest(
          "MAIL_TEMPLATE_BODY_REQUIRED", "mail.error.templateBodyRequired", "纯文本模板正文不能为空");
    }
    if (contentType == MailContentType.MULTIPART && !hasHtml && !hasText) {
      throw badRequest(
          "MAIL_TEMPLATE_BODY_REQUIRED", "mail.error.templateBodyRequired", "邮件模板正文不能为空");
    }

    final String requestedPreferredCode =
        MailActorAccess.trimToNull(request.preferredAccountCode());
    String preferredAccountCode = null;
    if (requestedPreferredCode != null) {
      MailAccountEntity account =
          accountRepository
              .findActiveByCode(requestedPreferredCode)
              .orElseThrow(
                  () ->
                      badRequest(
                          "MAIL_PREFERRED_ACCOUNT_NOT_FOUND",
                          "mail.error.preferredAccountNotFound",
                          "指定的首选发信账号不存在: " + requestedPreferredCode));
      preferredAccountCode = account.getCode();
    }

    List<MailTemplateVariableSpec> normalizedVars = validateVariables(request.variables());

    entity.setName(name);
    entity.setCategory(category);
    entity.setDescription(trimMax(request.description(), 500));
    entity.setSubjectTemplate(subjectTemplate);
    entity.setHtmlBodyTemplate(hasHtml ? htmlBody : null);
    entity.setTextBodyTemplate(hasText ? textBody : null);
    entity.setContentType(contentType.name());
    entity.setPreferredAccountCode(preferredAccountCode);
    entity.setVariablesJson(normalizedVars.isEmpty() ? null : jsonSupport.toJson(normalizedVars));
  }

  private List<MailTemplateVariableSpec> validateVariables(
      final List<MailTemplateVariableSpec> rawVars) {
    if (rawVars == null || rawVars.isEmpty()) {
      return List.of();
    }
    Map<String, MailTemplateVariableSpec> unique = new LinkedHashMap<>();
    for (MailTemplateVariableSpec spec : rawVars) {
      if (spec == null) {
        continue;
      }
      String varName = MailActorAccess.trimToNull(spec.name());
      if (varName == null || !VARIABLE_NAME_PATTERN.matcher(varName).matches()) {
        throw badRequest(
            "MAIL_INVALID_TEMPLATE_VARIABLE",
            "mail.error.invalidTemplateVariable",
            "模板变量名无效: " + spec.name());
      }
      String label = trimMax(spec.label(), 80);
      unique.put(
          varName,
          new MailTemplateVariableSpec(
              varName,
              label == null ? varName : label,
              spec.required(),
              spec.defaultValue(),
              spec.exampleValue()));
    }
    return List.copyOf(unique.values());
  }

  private void ensureCodeUnique(
      final MailScopeType scopeType,
      final String tenantId,
      final String code,
      final String excludeId) {
    Optional<MailTemplateEntity> existing =
        scopeType == MailScopeType.TENANT
            ? templateRepository.findActiveByScopeTenantAndCode(scopeType.name(), tenantId, code)
            : templateRepository.findActiveGlobalByScopeAndCode(scopeType.name(), code);
    if (existing.isPresent() && !Objects.equals(existing.get().getId(), excludeId)) {
      throw new MailException(
          409,
          "MAIL_TEMPLATE_CODE_EXISTS",
          "mail.error.templateCodeExists",
          "当前作用域下邮件模板编码已存在: " + code);
    }
  }

  private boolean canView(final ActorScope actor, final MailTemplateEntity entity) {
    MailScopeType entityScope = MailScopeType.valueOf(entity.getScopeType());
    if (actor.scopeType() == MailScopeType.SYSTEM) {
      return true;
    }
    if (entityScope == MailScopeType.SYSTEM) {
      return entity.isEnabled();
    }
    if (actor.scopeType() == MailScopeType.PLATFORM) {
      return entityScope == MailScopeType.PLATFORM;
    }
    return entityScope == MailScopeType.TENANT
        && Objects.equals(actor.tenantId(), entity.getTenantId());
  }

  private boolean canEdit(final ActorScope actor, final MailTemplateEntity entity) {
    if (!actorAccess.canManageTemplates(actor)) {
      return false;
    }
    MailScopeType entityScope = MailScopeType.valueOf(entity.getScopeType());
    if (actor.scopeType() == MailScopeType.SYSTEM) {
      return entityScope == MailScopeType.SYSTEM;
    }
    if (actor.scopeType() == MailScopeType.PLATFORM) {
      return entityScope == MailScopeType.PLATFORM;
    }
    return entityScope == MailScopeType.TENANT
        && Objects.equals(actor.tenantId(), entity.getTenantId());
  }

  private MailTemplateView toView(final MailTemplateEntity entity, final ActorScope actor) {
    boolean editable = canEdit(actor, entity);
    boolean deletable = editable && !entity.isBuiltIn();
    return new MailTemplateView(
        entity.getId(),
        MailScopeType.valueOf(entity.getScopeType()),
        entity.getTenantId(),
        entity.getCode(),
        entity.getName(),
        entity.getCategory(),
        entity.getDescription(),
        entity.getSubjectTemplate(),
        entity.getHtmlBodyTemplate(),
        entity.getTextBodyTemplate(),
        parseContentType(entity.getContentType()),
        entity.getPreferredAccountCode(),
        jsonSupport.parseVariableSpecs(entity.getVariablesJson()),
        entity.isBuiltIn(),
        entity.isEnabled(),
        editable,
        deletable,
        entity.getCreatedAt(),
        entity.getUpdatedAt(),
        entity.getCreatedBy(),
        entity.getUpdatedBy(),
        entity.getVersion());
  }

  private MailTemplateEntity requireActiveTemplate(final String id) {
    String normalizedId = MailActorAccess.trimToNull(id);
    if (normalizedId == null) {
      throw notFound();
    }
    return templateRepository.findActiveById(normalizedId).orElseThrow(this::notFound);
  }

  private static boolean matchesFilters(
      final MailTemplateEntity entity, final String category, final String keyword) {
    if (category != null && !category.equalsIgnoreCase(entity.getCategory())) {
      return false;
    }
    if (keyword == null) {
      return true;
    }
    String lower = keyword.toLowerCase(Locale.ROOT);
    return containsIgnoreCase(entity.getCode(), lower)
        || containsIgnoreCase(entity.getName(), lower)
        || containsIgnoreCase(entity.getDescription(), lower)
        || containsIgnoreCase(entity.getSubjectTemplate(), lower);
  }

  private static boolean containsIgnoreCase(final String value, final String lowerNeedle) {
    return value != null && value.toLowerCase(Locale.ROOT).contains(lowerNeedle);
  }

  private String normalizeCode(final String raw) {
    String trimmed = MailActorAccess.trimToNull(raw);
    if (trimmed == null || !TEMPLATE_CODE_PATTERN.matcher(trimmed).matches()) {
      throw badRequest(
          "MAIL_INVALID_TEMPLATE_CODE",
          "mail.error.invalidTemplateCode",
          "邮件模板编码须为 2-80 位字母、数字、点、横杠或下划线，且以字母或数字开头");
    }
    return trimmed.toLowerCase(Locale.ROOT);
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

  private MailException notFound() {
    return new MailException(
        404, "MAIL_TEMPLATE_NOT_FOUND", "mail.error.templateNotFound", "邮件模板不存在");
  }

  private static MailException forbidden(final String message) {
    return new MailException(403, "MAIL_TEMPLATE_FORBIDDEN", "mail.error.templateForbidden", message);
  }

  private static MailException badRequest(
      final String code, final String messageKey, final String message) {
    return new MailException(400, code, messageKey, message);
  }
}
