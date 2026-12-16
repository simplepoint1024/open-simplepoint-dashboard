package org.simplepoint.plugin.mail.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.simplepoint.plugin.mail.api.entity.MailTemplateEntity;
import org.simplepoint.plugin.mail.api.model.MailContentType;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateVariableSpec;
import org.simplepoint.plugin.mail.api.model.MailScopeType;
import org.simplepoint.plugin.mail.repository.MailTemplateRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/**
 * Idempotently seeds the four built-in platform mail templates under the {@code SYSTEM} scope on
 * first access so standalone, microservice, and in-memory test runtimes always have them ready.
 */
@Component
class MailBuiltInTemplates {

  static final String CODE_AUTH_LOGIN = "auth.email_login_code";
  static final String CODE_AUTH_REGISTER = "auth.register_email_code";
  static final String CODE_USER_VERIFICATION = "user.email_verification_code";
  static final String CODE_CONNECTION_TEST = "mail.connection_test";

  private final MailTemplateRepository templateRepository;
  private final MailJsonSupport jsonSupport;
  private final MailProperties properties;
  private final Clock clock;

  @Autowired
  MailBuiltInTemplates(
      final MailTemplateRepository templateRepository,
      final MailJsonSupport jsonSupport,
      final MailProperties properties) {
    this(templateRepository, jsonSupport, properties, Clock.systemUTC());
  }

  MailBuiltInTemplates(
      final MailTemplateRepository templateRepository,
      final MailJsonSupport jsonSupport,
      final MailProperties properties,
      final Clock clock) {
    this.templateRepository = templateRepository;
    this.jsonSupport = jsonSupport;
    this.properties = properties;
    this.clock = clock;
  }

  synchronized void ensureSeeded() {
    String defaultAppName = properties.getDefaultAppName();
    Instant now = clock.instant();
    for (BuiltInSpec spec : defaultSpecs(defaultAppName)) {
      if (templateRepository
          .findActiveGlobalByScopeAndCode(MailScopeType.SYSTEM.name(), spec.code())
          .isPresent()) {
        continue;
      }
      MailTemplateEntity entity = new MailTemplateEntity();
      entity.setId(UUID.randomUUID().toString());
      entity.setScopeType(MailScopeType.SYSTEM.name());
      entity.setTenantId(null);
      entity.setCode(spec.code());
      entity.setName(spec.name());
      entity.setCategory(spec.category());
      entity.setDescription(spec.description());
      entity.setSubjectTemplate(spec.subjectTemplate());
      entity.setHtmlBodyTemplate(spec.htmlBodyTemplate());
      entity.setTextBodyTemplate(spec.textBodyTemplate());
      entity.setContentType(MailContentType.MULTIPART.name());
      entity.setVariablesJson(jsonSupport.toJson(spec.variables()));
      entity.setBuiltIn(true);
      entity.setEnabled(true);
      entity.setCreatedAt(now);
      entity.setUpdatedAt(now);
      entity.setCreatedBy("system");
      entity.setUpdatedBy("system");
      try {
        templateRepository.save(entity);
      } catch (DataIntegrityViolationException ignored) {
        // Concurrent node seeded the same built-in template first.
      }
    }
  }

  static List<BuiltInSpec> defaultSpecs(final String defaultAppName) {
    List<MailTemplateVariableSpec> codeVars =
        List.of(
            new MailTemplateVariableSpec("code", "验证码", true, null, "482910"),
            new MailTemplateVariableSpec("expiresMinutes", "有效期（分钟）", true, "10", "10"),
            new MailTemplateVariableSpec(
                "appName", "应用名称", false, defaultAppName, defaultAppName));

    List<MailTemplateVariableSpec> testVars =
        List.of(
            new MailTemplateVariableSpec("accountCode", "发信账号编码", true, null, "primary-smtp"),
            new MailTemplateVariableSpec("accountName", "发信账号名称", true, null, "企业默认发信"),
            new MailTemplateVariableSpec(
                "testedAt", "测试时间", true, null, "2026-12-16T10:00:00Z"),
            new MailTemplateVariableSpec(
                "appName", "应用名称", false, defaultAppName, defaultAppName));

    return List.of(
        new BuiltInSpec(
            CODE_AUTH_LOGIN,
            "邮箱登录验证码",
            "AUTH",
            "用于用户通过邮箱验证码安全登录系统",
            "[{{appName}}] 您的登录验证码：{{code}}",
            "<div style=\"font-family:sans-serif;line-height:1.6;color:#1f2937;\">"
                + "<h2>{{appName}} 登录验证</h2>"
                + "<p>您正在使用邮箱验证码登录系统，本次验证码为：</p>"
                + "<p style=\"font-size:28px;font-weight:700;letter-spacing:4px;color:#1677ff;\">"
                + "{{code}}</p>"
                + "<p>验证码在 <strong>{{expiresMinutes}}</strong> 分钟内有效，请勿向他人泄露。</p>"
                + "</div>",
            "[{{appName}}] 您正在登录系统，验证码：{{code}}，有效期 {{expiresMinutes}} 分钟，请勿向他人泄露。",
            codeVars),
        new BuiltInSpec(
            CODE_AUTH_REGISTER,
            "邮箱注册验证码",
            "AUTH",
            "用于新用户注册账号时校验邮箱归属",
            "[{{appName}}] 欢迎注册，您的邮箱验证码：{{code}}",
            "<div style=\"font-family:sans-serif;line-height:1.6;color:#1f2937;\">"
                + "<h2>欢迎注册 {{appName}}</h2>"
                + "<p>请使用以下验证码完成邮箱注册校验：</p>"
                + "<p style=\"font-size:28px;font-weight:700;letter-spacing:4px;color:#1677ff;\">"
                + "{{code}}</p>"
                + "<p>验证码在 <strong>{{expiresMinutes}}</strong> 分钟内有效，如非本人操作请忽略。</p>"
                + "</div>",
            "[{{appName}}] 欢迎注册，您的邮箱验证码：{{code}}，有效期 {{expiresMinutes}} 分钟，如非本人操作请忽略。",
            codeVars),
        new BuiltInSpec(
            CODE_USER_VERIFICATION,
            "邮箱安全校验验证码",
            "SECURITY",
            "用于用户绑定/换绑邮箱或敏感安全操作验证",
            "[{{appName}}] 安全验证：您的邮箱验证码为 {{code}}",
            "<div style=\"font-family:sans-serif;line-height:1.6;color:#1f2937;\">"
                + "<h2>{{appName}} 邮箱安全校验</h2>"
                + "<p>您正在执行账号安全校验操作，验证码为：</p>"
                + "<p style=\"font-size:28px;font-weight:700;letter-spacing:4px;color:#1677ff;\">"
                + "{{code}}</p>"
                + "<p>验证码将在 <strong>{{expiresMinutes}}</strong> 分钟后失效，如非本人发起请立即检查账号安全。</p>"
                + "</div>",
            "[{{appName}}] 您正在执行邮箱安全校验，验证码：{{code}}，有效期 {{expiresMinutes}} 分钟。",
            codeVars),
        new BuiltInSpec(
            CODE_CONNECTION_TEST,
            "发信账号连通性测试",
            "NOTIFICATION",
            "用于系统管理员验证 SMTP 发信账号配置与真实投递链路",
            "[{{appName}}] 发信账号连通性测试 ({{accountCode}})",
            "<div style=\"font-family:sans-serif;line-height:1.6;color:#1f2937;\">"
                + "<h2>{{appName}} 邮件服务测试成功</h2>"
                + "<p>此邮件用于验证以下 SMTP 发信账号的连通性与投递配置：</p>"
                + "<ul>"
                + "<li><strong>账号编码：</strong>{{accountCode}}</li>"
                + "<li><strong>账号名称：</strong>{{accountName}}</li>"
                + "<li><strong>测试时间：</strong>{{testedAt}}</li>"
                + "</ul>"
                + "</div>",
            "[{{appName}}] 发信账号连通性测试成功。账号编码：{{accountCode}}，账号名称：{{accountName}}，测试时间：{{testedAt}}。",
            testVars));
  }

  record BuiltInSpec(
      String code,
      String name,
      String category,
      String description,
      String subjectTemplate,
      String htmlBodyTemplate,
      String textBodyTemplate,
      List<MailTemplateVariableSpec> variables) {}
}
