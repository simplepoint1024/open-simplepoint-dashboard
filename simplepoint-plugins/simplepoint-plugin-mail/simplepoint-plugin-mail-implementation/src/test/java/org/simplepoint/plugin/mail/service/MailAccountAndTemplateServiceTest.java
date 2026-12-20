package org.simplepoint.plugin.mail.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.mail.api.MailException;
import org.simplepoint.plugin.mail.api.entity.MailAccountEntity;
import org.simplepoint.plugin.mail.api.entity.MailMessageEntity;
import org.simplepoint.plugin.mail.api.model.MailContentType;
import org.simplepoint.plugin.mail.api.model.MailMessageStatus;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountOption;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountTestRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountTestResult;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountUpsertRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailPreviewResponse;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplatePreviewRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateUpsertRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateVariableSpec;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateView;
import org.simplepoint.plugin.mail.api.model.MailScopeType;
import org.simplepoint.plugin.mail.api.model.MailSecurityMode;
import org.simplepoint.plugin.mail.api.model.MailSendSource;
import org.simplepoint.plugin.mail.api.service.MailAccountService;
import org.simplepoint.plugin.mail.api.service.MailTemplateService;
import org.simplepoint.plugin.mail.repository.MailAccountRepository;
import org.simplepoint.plugin.mail.repository.MailMessageRepository;
import org.simplepoint.plugin.mail.repository.MailTemplateRepository;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;

class MailAccountAndTemplateServiceTest {

  private static AnnotationConfigApplicationContext context;
  private static MailAccountService accountService;
  private static MailTemplateService templateService;
  private static MailAccountRepository accountRepository;
  private static MailTemplateRepository templateRepository;
  private static MailMessageRepository messageRepository;
  private static SmtpMailTransport smtpTransport;
  private static MailCredentialCipher cipher;
  private static AtomicReference<Instant> clockInstant;

  private MockedStatic<AuthorizationContextHolder> holderMock;

  @BeforeAll
  @SuppressWarnings("unchecked")
  static void startContext() {
    context = new AnnotationConfigApplicationContext(MailJpaTestConfiguration.class);
    accountService = context.getBean(MailAccountService.class);
    templateService = context.getBean(MailTemplateService.class);
    accountRepository = context.getBean(MailAccountRepository.class);
    templateRepository = context.getBean(MailTemplateRepository.class);
    messageRepository = context.getBean(MailMessageRepository.class);
    smtpTransport = context.getBean(SmtpMailTransport.class);
    cipher = context.getBean(MailCredentialCipher.class);
    clockInstant = context.getBean("testClockInstant", AtomicReference.class);
  }

  @AfterAll
  static void stopContext() {
    if (context != null) {
      context.close();
    }
  }

  @BeforeEach
  void setUp() {
    holderMock = mockStatic(AuthorizationContextHolder.class);
    messageRepository.deleteAll();
    templateRepository.deleteAll();
    accountRepository.deleteAll();
    reset(smtpTransport);
    clockInstant.set(Instant.parse("2026-12-16T08:00:00Z"));
  }

  @AfterEach
  void tearDown() {
    if (holderMock != null) {
      holderMock.close();
    }
    SecurityContextHolder.clearContext();
  }

  @Test
  void enforcesUniqueDefaultAccountAcrossCreateUpdateSetDefaultDisableAndDelete() {
    setSystemAdmin();

    // 1. First created enabled account automatically becomes unique default.
    MailAccountView first =
        accountService.createAccount(accountReq("primary", "Primary SMTP", "p1", true, false));
    assertTrue(first.defaultAccount());
    assertTrue(first.hasPassword());
    assertEquals("primary", first.code());
    assertEquals(1, countActiveDefaults());

    // 2. Second account created with defaultAccount=false leaves first as default.
    clockInstant.set(Instant.parse("2026-12-16T08:05:00Z"));
    MailAccountView second =
        accountService.createAccount(accountReq("backup", "Backup SMTP", "p2", true, false));
    assertFalse(second.defaultAccount());
    assertTrue(accountService.getAccount(first.id()).defaultAccount());
    assertEquals(1, countActiveDefaults());

    // 3. Third account created with defaultAccount=true atomically clears first.
    clockInstant.set(Instant.parse("2026-12-16T08:10:00Z"));
    MailAccountView third =
        accountService.createAccount(accountReq("alerts", "Alerts SMTP", "p3", true, true));
    assertTrue(third.defaultAccount());
    assertFalse(accountService.getAccount(first.id()).defaultAccount());
    assertFalse(accountService.getAccount(second.id()).defaultAccount());
    assertEquals(1, countActiveDefaults());

    // 4. Explicit setDefault switches uniquely to second.
    MailAccountView switched = accountService.setDefault(second.id());
    assertTrue(switched.defaultAccount());
    assertFalse(accountService.getAccount(third.id()).defaultAccount());
    assertEquals(1, countActiveDefaults());

    // 5. Rejects setting a disabled account as default.
    MailAccountView disabled =
        accountService.createAccount(accountReq("inactive", "Inactive", null, false, false));
    assertFalse(disabled.defaultAccount());
    assertFalse(disabled.hasPassword());
    MailException setDisabledEx =
        assertThrows(MailException.class, () -> accountService.setDefault(disabled.id()));
    assertEquals("MAIL_DEFAULT_ACCOUNT_DISABLED", setDisabledEx.code());

    MailException createDisabledDefaultEx =
        assertThrows(
            MailException.class,
            () -> accountService.createAccount(accountReq("bad-def", "Bad", null, false, true)));
    assertEquals("MAIL_DEFAULT_ACCOUNT_DISABLED", createDisabledDefaultEx.code());

    // 6. Disabling current default account (second) promotes oldest remaining enabled account (first).
    MailAccountView disabledSecond =
        accountService.updateAccount(
            second.id(), accountReq("backup", "Backup Disabled", null, false, false));
    assertFalse(disabledSecond.enabled());
    assertFalse(disabledSecond.defaultAccount());
    assertTrue(accountService.getAccount(first.id()).defaultAccount());
    assertEquals(1, countActiveDefaults());

    // 7. Deleting current default account (first) promotes next oldest enabled (third) and frees code.
    accountService.deleteAccount(first.id());
    assertTrue(accountService.getAccount(third.id()).defaultAccount());
    assertEquals(1, countActiveDefaults());

    // 8. Freed code 'primary' can now be reused!
    MailAccountView recreated =
        accountService.createAccount(accountReq("primary", "Primary V2", "newPass", true, false));
    assertEquals("primary", recreated.code());
    assertFalse(recreated.defaultAccount());

    // 9. Password preservation, overwrite, and clear semantics.
    MailAccountView kept =
        accountService.updateAccount(
            recreated.id(), accountReq("primary", "Primary V2 Renamed", "", true, false));
    assertTrue(kept.hasPassword());
    MailAccountEntity rawEntity = accountRepository.findActiveById(recreated.id()).orElseThrow();
    assertEquals("newPass", cipher.decrypt(rawEntity.getEncryptedPassword()));

    MailAccountView cleared =
        accountService.updateAccount(
            recreated.id(),
            new MailAccountUpsertRequest(
                "primary", "Primary Cleared", null, "SMTP", "smtp.example.com", 587, "user",
                null, true, "noreply@example.com", "SP", null, MailSecurityMode.STARTTLS,
                true, 10000, 15000, 15000, true, false, 0, Map.of()));
    assertFalse(cleared.hasPassword());

    // Duplicate code rejected.
    MailException dupEx =
        assertThrows(
            MailException.class,
            () -> accountService.createAccount(accountReq("alerts", "Dup", null, true, false)));
    assertEquals(409, dupEx.httpStatus());
    assertEquals("MAIL_ACCOUNT_CODE_EXISTS", dupEx.code());
  }

  @Test
  void enforcesSystemAdminOnlyForAccountAdminAndSafeOptionsForMultiScope() {
    setSystemAdmin();
    accountService.createAccount(accountReq("primary", "Primary", "secret", true, true));
    accountService.createAccount(accountReq("disabled-acc", "Disabled", "secret", false, false));

    // SYSTEM admin sees full account list.
    assertEquals(2, accountService.listAccounts().size());

    // PLATFORM admin cannot manage accounts but CAN list enabled options without secrets.
    setPlatformAdmin();
    assertThrows(AccessDeniedException.class, () -> accountService.listAccounts());
    assertThrows(
        AccessDeniedException.class,
        () -> accountService.createAccount(accountReq("x", "X", null, true, false)));
    List<MailAccountOption> platformOptions = accountService.listAccountOptions();
    assertEquals(1, platformOptions.size());
    assertEquals("primary", platformOptions.get(0).code());

    // TENANT user with mail.messages.send permission can list enabled options.
    setTenantActor(
        "tenant-a", "u-a", AuthorizationActorRole.TENANT_MEMBER, Set.of("mail.messages.send"));
    assertEquals(1, accountService.listAccountOptions().size());

    // TENANT member without mail permissions is denied.
    setTenantActor("tenant-a", "u-none", AuthorizationActorRole.TENANT_MEMBER, Set.of());
    assertThrows(AccessDeniedException.class, () -> accountService.listAccountOptions());

    // PERSONAL scope is rejected with MAIL_SCOPE_UNSUPPORTED.
    setPersonalActor();
    MailException personalEx =
        assertThrows(MailException.class, () -> accountService.listAccountOptions());
    assertEquals("MAIL_SCOPE_UNSUPPORTED", personalEx.code());
  }

  @Test
  void testAccountHandlesConnectionOnlyAndSendTestMailSuccessAndFailure() {
    setSystemAdmin();
    MailAccountView account =
        accountService.createAccount(accountReq("primary", "Primary", "pw", true, true));

    // Connection-only success
    doNothing().when(smtpTransport).testConnection(any(), eq("pw"));
    MailAccountTestResult okConn = accountService.testAccount(account.id(), null);
    assertTrue(okConn.success());
    assertNull(okConn.messageId());
    assertEquals("SUCCESS", accountService.getAccount(account.id()).lastTestStatus());

    // Connection-only failure persists FAILED status on account
    doThrow(
            new MailException(
                400, "MAIL_CONNECTION_FAILED", "mail.error.connectionFailed", "timeout"))
        .when(smtpTransport)
        .testConnection(any(), eq("pw"));
    MailAccountTestResult failConn =
        accountService.testAccount(account.id(), new MailAccountTestRequest(null, false));
    assertFalse(failConn.success());
    assertEquals("FAILED", accountService.getAccount(account.id()).lastTestStatus());
    assertEquals("timeout", accountService.getAccount(account.id()).lastTestMessage());

    // Send test mail success persists MANUAL MailMessageEntity
    when(smtpTransport.send(any(), eq("pw"), any())).thenReturn("<test-msg-1@smtp>");
    MailAccountTestResult okMail =
        accountService.testAccount(
            account.id(), new MailAccountTestRequest("qa@example.com", true));
    assertTrue(okMail.success());
    assertNotNull(okMail.messageId());
    MailMessageEntity savedMsg = messageRepository.findById(okMail.messageId()).orElseThrow();
    assertEquals(MailSendSource.MANUAL.name(), savedMsg.getSendSource());
    assertEquals(MailMessageStatus.SENT.name(), savedMsg.getStatus());
    assertEquals("<test-msg-1@smtp>", savedMsg.getProviderMessageId());

    // Send test mail failure persists FAILED MailMessageEntity and FAILED account test status
    when(smtpTransport.send(any(), eq("pw"), any()))
        .thenThrow(
            new MailException(
                502, "MAIL_SMTP_SEND_FAILED", "mail.error.smtpSendFailed", "550 rejected"));
    MailAccountTestResult failMail =
        accountService.testAccount(
            account.id(), new MailAccountTestRequest("qa@example.com", true));
    assertFalse(failMail.success());
    assertNotNull(failMail.messageId());
    MailMessageEntity failedMsg = messageRepository.findById(failMail.messageId()).orElseThrow();
    assertEquals(MailMessageStatus.FAILED.name(), failedMsg.getStatus());
    assertEquals("MAIL_SMTP_SEND_FAILED", failedMsg.getErrorCode());
  }

  @Test
  void seedsBuiltInTemplatesAndEnforcesMultiScopeOwnershipAndPreview() {
    setSystemAdmin();
    accountService.createAccount(accountReq("primary", "Primary", "pw", true, true));

    // Built-in templates seeded automatically and idempotently.
    List<MailTemplateView> sysTemplates = templateService.listTemplates(null, null);
    assertEquals(4, sysTemplates.size());
    assertEquals(4, templateService.listTemplates(null, null).size());
    MailTemplateView authLogin =
        sysTemplates.stream()
            .filter(t -> MailBuiltInTemplates.CODE_AUTH_LOGIN.equals(t.code()))
            .findFirst()
            .orElseThrow();
    assertTrue(authLogin.builtIn());
    assertTrue(authLogin.editable());
    assertFalse(authLogin.deletable());

    // SYSTEM admin can edit built-in subject/body/preferredAccountCode but cannot delete or rename code.
    MailTemplateView editedBuiltIn =
        templateService.updateTemplate(
            authLogin.id(),
            new MailTemplateUpsertRequest(
                authLogin.code(),
                "自定义登录验证码",
                "AUTH",
                "desc",
                "[{{appName}}] 验证码 {{code}}",
                "<p>您的验证码是 {{code}}</p>",
                "验证码 {{code}}",
                MailContentType.MULTIPART,
                "primary",
                authLogin.variables(),
                true));
    assertEquals("primary", editedBuiltIn.preferredAccountCode());

    MailException codeChangeEx =
        assertThrows(
            MailException.class,
            () ->
                templateService.updateTemplate(
                    authLogin.id(),
                    new MailTemplateUpsertRequest(
                        "renamed.code", "X", "AUTH", null, "S", "<p>H</p>", null,
                        MailContentType.HTML, null, List.of(), true)));
    assertEquals("MAIL_BUILTIN_TEMPLATE_CODE_IMMUTABLE", codeChangeEx.code());

    MailException deleteBuiltInEx =
        assertThrows(MailException.class, () -> templateService.deleteTemplate(authLogin.id()));
    assertEquals("MAIL_BUILTIN_TEMPLATE_IMMUTABLE", deleteBuiltInEx.code());

    // PLATFORM scope creates own PLATFORM template; sees PLATFORM + enabled SYSTEM templates.
    setPlatformAdmin();
    MailTemplateView platformTpl =
        templateService.createTemplate(
            new MailTemplateUpsertRequest(
                "platform.notice",
                "平台公告",
                "NOTIFICATION",
                "Platform notice",
                "平台公告: {{title}}",
                "<p>{{body}}</p>",
                null,
                MailContentType.HTML,
                "primary",
                List.of(new MailTemplateVariableSpec("title", "标题", true, null, "停机维护")),
                true));
    assertEquals(MailScopeType.PLATFORM, platformTpl.scopeType());
    assertNull(platformTpl.tenantId());
    assertTrue(platformTpl.editable());
    assertTrue(platformTpl.deletable());
    assertEquals(5, templateService.listTemplates(null, null).size());
    assertEquals(2, templateService.listTemplates("NOTIFICATION", null).size());
    assertEquals(1, templateService.listTemplates(null, "平台公告").size());

    // PLATFORM cannot edit or delete SYSTEM built-in templates.
    MailException platformEditSys =
        assertThrows(
            MailException.class,
            () ->
                templateService.updateTemplate(
                    authLogin.id(),
                    new MailTemplateUpsertRequest(
                        authLogin.code(), "Hack", "AUTH", null, "S", "<p>H</p>", null,
                        MailContentType.HTML, null, List.of(), true)));
    assertEquals(403, platformEditSys.httpStatus());

    // TENANT A creates own template; sees own + enabled SYSTEM (NOT PLATFORM!).
    setTenantActor(
        "tenant-a", "owner-a", AuthorizationActorRole.TENANT_OWNER, Set.of());
    MailTemplateView tenantAlphaTpl =
        templateService.createTemplate(
            new MailTemplateUpsertRequest(
                "tenant.welcome",
                "欢迎加入 A 公司",
                "CUSTOM",
                null,
                "欢迎 {{name}}",
                "<p>你好 {{name}}</p>",
                "你好 {{name}}",
                MailContentType.MULTIPART,
                null,
                List.of(new MailTemplateVariableSpec("name", "姓名", true, null, "张三")),
                true));
    assertEquals(MailScopeType.TENANT, tenantAlphaTpl.scopeType());
    assertEquals("tenant-a", tenantAlphaTpl.tenantId());
    assertEquals(5, templateService.listTemplates(null, null).size());
    assertEquals(5, templateService.listTemplateOptions().size());

    // TENANT B cannot read, edit, or delete TENANT A's template, nor PLATFORM's template.
    setTenantActor(
        "tenant-b", "owner-b", AuthorizationActorRole.TENANT_OWNER, Set.of());
    assertEquals(4, templateService.listTemplates(null, null).size());
    assertThrows(MailException.class, () -> templateService.getTemplate(tenantAlphaTpl.id()));
    assertThrows(MailException.class, () -> templateService.getTemplate(platformTpl.id()));
    assertThrows(
        MailException.class,
        () ->
            templateService.updateTemplate(
                tenantAlphaTpl.id(),
                new MailTemplateUpsertRequest(
                    "tenant.welcome", "Tamper", "CUSTOM", null, "S", "<p>H</p>", null,
                    MailContentType.HTML, null, List.of(), true)));
    assertThrows(MailException.class, () -> templateService.deleteTemplate(tenantAlphaTpl.id()));

    // SYSTEM admin can inspect ALL scopes (4 built-in + 1 platform + 1 tenant-a = 6).
    setSystemAdmin();
    assertEquals(6, templateService.listTemplates(null, null).size());

    // Live template preview with XSS escaping & account resolution.
    MailPreviewResponse preview =
        templateService.previewTemplate(
            new MailTemplatePreviewRequest(
                authLogin.id(),
                null,
                null,
                null,
                null,
                null,
                null,
                Map.of("code", "<script>654321</script>")));
    assertEquals("primary", preview.resolvedAccountCode());
    assertFalse(preview.htmlBody().contains("<script>"));
    assertTrue(preview.htmlBody().contains("&lt;script&gt;654321&lt;/script&gt;"));

    // Tenant A can delete its own non-built-in template.
    setTenantActor(
        "tenant-a", "owner-a", AuthorizationActorRole.TENANT_OWNER, Set.of());
    templateService.deleteTemplate(tenantAlphaTpl.id());
    assertEquals(4, templateService.listTemplates(null, null).size());
  }

  @Test
  void coversAccountAndTemplateValidationAndPreviewEdgeCases() {
    setSystemAdmin();

    // Account validations
    assertThrows(MailException.class, () -> accountService.createAccount(null));
    assertThrows(MailException.class, () -> accountService.getAccount(null));
    assertThrows(MailException.class, () -> accountService.getAccount("missing"));
    assertThrows(
        MailException.class,
        () -> accountService.createAccount(accountReq("!", "BadCode", null, true, false)));
    assertThrows(
        MailException.class,
        () -> accountService.createAccount(accountReq("ok1", "   ", null, true, false)));
    assertThrows(
        MailException.class,
        () ->
            accountService.createAccount(
                new MailAccountUpsertRequest(
                    "badproto", "Bad", null, "POP3", "smtp.ex.com", null, null, null, false,
                    "a@ex.com", null, null, MailSecurityMode.SSL, true, null, null, null,
                    true, false, 0, Map.of())));
    assertThrows(
        MailException.class,
        () ->
            accountService.createAccount(
                new MailAccountUpsertRequest(
                    "badhost", "Bad", null, "SMTP", "bad host", 587, null, null, false,
                    "a@ex.com", null, null, MailSecurityMode.NONE, true, null, null, null,
                    true, false, 0, Map.of())));
    assertThrows(
        MailException.class,
        () ->
            accountService.createAccount(
                new MailAccountUpsertRequest(
                    "badport", "Bad", null, "SMTP", "smtp.ex.com", 70000, null, null, false,
                    "a@ex.com", null, null, MailSecurityMode.STARTTLS, true, null, null, null,
                    true, false, 0, Map.of())));
    assertThrows(
        MailException.class,
        () ->
            accountService.createAccount(
                new MailAccountUpsertRequest(
                    "badto", "Bad", null, "SMTP", "smtp.ex.com", 587, null, null, false,
                    "a@ex.com", null, null, MailSecurityMode.STARTTLS, true, 50, null, null,
                    true, false, 0, Map.of())));
    assertThrows(
        MailException.class,
        () ->
            accountService.createAccount(
                new MailAccountUpsertRequest(
                    "badlimit", "Bad", null, "SMTP", "smtp.ex.com", 587, null, null, false,
                    "a@ex.com", null, null, MailSecurityMode.STARTTLS, true, null, null, null,
                    true, false, -5, Map.of())));

    // Default port inference for SSL (465) and NONE (25), plus enabling when 0 defaults exist
    MailAccountView sslAcc =
        accountService.createAccount(
            new MailAccountUpsertRequest(
                "ssl-acc", "SSL Acc", null, "SMTPS", "smtp.ex.com", null, "u", "p", false,
                "a@ex.com", "A", null, MailSecurityMode.SSL, true, null, null, null,
                false, false, 0, Map.of()));
    assertEquals(465, sslAcc.port());
    assertFalse(sslAcc.defaultAccount());
    MailAccountView enabledSsl =
        accountService.updateAccount(
            sslAcc.id(),
            new MailAccountUpsertRequest(
                "ssl-acc", "SSL Acc", null, "SMTP", "smtp.ex.com", null, "u", null, false,
                "a@ex.com", "A", null, MailSecurityMode.NONE, false, null, null, null,
                true, null, 0, Map.of()));
    assertEquals(25, enabledSsl.port());
    assertTrue(enabledSsl.defaultAccount());

    // Update with null request & duplicate code rejection
    assertThrows(MailException.class, () -> accountService.updateAccount(sslAcc.id(), null));
    MailAccountView second =
        accountService.createAccount(accountReq("second", "Second", null, true, false));
    assertThrows(
        MailException.class,
        () -> accountService.updateAccount(second.id(), accountReq("ssl-acc", "Dup", null, true, false)));

    // Template validations & preview edge cases
    assertThrows(MailException.class, () -> templateService.createTemplate(null));
    assertThrows(MailException.class, () -> templateService.getTemplate(null));
    assertThrows(MailException.class, () -> templateService.getTemplate("missing"));
    assertThrows(MailException.class, () -> templateService.previewTemplate(null));
    assertThrows(
        MailException.class,
        () ->
            templateService.createTemplate(
                new MailTemplateUpsertRequest(
                    "!", "Bad", null, null, "Sub", "<p>H</p>", null, MailContentType.HTML, null,
                    List.of(), true)));
    assertThrows(
        MailException.class,
        () ->
            templateService.createTemplate(
                new MailTemplateUpsertRequest(
                    "ok.code", "  ", null, null, "Sub", "<p>H</p>", null, MailContentType.HTML, null,
                    List.of(), true)));
    assertThrows(
        MailException.class,
        () ->
            templateService.createTemplate(
                new MailTemplateUpsertRequest(
                    "ok.code", "Name", null, null, "  ", "<p>H</p>", null, MailContentType.HTML, null,
                    List.of(), true)));
    assertThrows(
        MailException.class,
        () ->
            templateService.createTemplate(
                new MailTemplateUpsertRequest(
                    "ok.code", "Name", null, null, "Sub", " ", null, MailContentType.HTML, null,
                    List.of(), true)));
    assertThrows(
        MailException.class,
        () ->
            templateService.createTemplate(
                new MailTemplateUpsertRequest(
                    "ok.code", "Name", null, null, "Sub", null, " ", MailContentType.TEXT, null,
                    List.of(), true)));
    assertThrows(
        MailException.class,
        () ->
            templateService.createTemplate(
                new MailTemplateUpsertRequest(
                    "ok.code", "Name", null, null, "Sub", null, null, MailContentType.MULTIPART, null,
                    List.of(), true)));
    assertThrows(
        MailException.class,
        () ->
            templateService.createTemplate(
                new MailTemplateUpsertRequest(
                    "ok.code", "Name", null, null, "Sub", "<p>H</p>", null, MailContentType.HTML,
                    "ghost-account", List.of(), true)));
    assertThrows(
        MailException.class,
        () ->
            templateService.createTemplate(
                new MailTemplateUpsertRequest(
                    "ok.code", "Name", null, null, "Sub", "<p>H</p>", null, MailContentType.HTML,
                    null, List.of(new MailTemplateVariableSpec("bad var!", "X", true, null, null)),
                    true)));

    // Duplicate template code in same scope rejected
    MailTemplateView created =
        templateService.createTemplate(
            new MailTemplateUpsertRequest(
                "custom.one", "One", null, null, "Sub", "<p>H</p>", null, MailContentType.HTML,
                null, List.of(), true));
    assertThrows(
        MailException.class,
        () ->
            templateService.createTemplate(
                new MailTemplateUpsertRequest(
                    "custom.one", "Dup", null, null, "Sub", "<p>H</p>", null, MailContentType.HTML,
                    null, List.of(), true)));
    assertThrows(MailException.class, () -> templateService.updateTemplate(created.id(), null));

    // Preview by templateCode, with unknown/disabled account warnings, and inline unsaved preview
    accountService.createAccount(accountReq("off-acc", "Off", null, false, false));
    MailPreviewResponse previewByCode =
        templateService.previewTemplate(
            new MailTemplatePreviewRequest(
                null, "custom.one", "Override {{x}}", null, null, null, "ghost", Map.of("x", "1")));
    assertTrue(previewByCode.warnings().stream().anyMatch(w -> w.contains("ghost")));
    assertEquals("Override 1", previewByCode.subject());

    MailPreviewResponse previewDisabledAcc =
        templateService.previewTemplate(
            new MailTemplatePreviewRequest(
                null, null, "Inline", "<p>Body</p>", null, MailContentType.HTML, "off-acc", Map.of()));
    assertTrue(previewDisabledAcc.warnings().stream().anyMatch(w -> w.contains("off-acc")));

    // Delete all accounts and verify preview warns cleanly instead of failing
    accountRepository.deleteAll();
    MailPreviewResponse previewNoAccount =
        templateService.previewTemplate(
            new MailTemplatePreviewRequest(
                null, null, "Inline", "<p>Body</p>", null, MailContentType.HTML, null, Map.of()));
    assertNull(previewNoAccount.resolvedAccountCode());
    assertTrue(previewNoAccount.warnings().stream().anyMatch(w -> w.contains("默认发信账号")));
  }

  @Test
  void queryPageAndCapabilitiesSupportFilteringSortingAndFineGrainedPermissions() {
    setSystemAdmin();
    clockInstant.set(Instant.parse("2026-12-16T08:00:00Z"));
    accountService.createAccount(accountReq("alpha", "Alpha SMTP", "p1", true, true));
    clockInstant.set(Instant.parse("2026-12-16T08:10:00Z"));
    accountService.createAccount(
        new MailAccountUpsertRequest(
            "beta", "Beta SSL", "desc", "SMTP", "ssl.example.com", 465, "u", "p2", false,
            "beta@example.com", "Beta", null, MailSecurityMode.SSL, true, 10000, 15000, 15000,
            false, false, 100, Map.of()));

    // Default ordering is createdAt DESC
    Page<MailAccountView> allAccounts =
        accountService.queryPage(Map.of(), PageRequest.of(0, 50));
    assertEquals(2, allAccounts.getTotalElements());
    assertEquals("beta", allAccounts.getContent().get(0).code());
    assertEquals("alpha", allAccounts.getContent().get(1).code());

    // Filter by securityMode and sort ascending by code
    Page<MailAccountView> sslOnly =
        accountService.queryPage(
            Map.of("securityMode", "equals:SSL"),
            PageRequest.of(0, 50, Sort.by(Sort.Order.asc("code"))));
    assertEquals(1, sslOnly.getTotalElements());
    assertEquals("beta", sslOnly.getContent().get(0).code());

    // Reject unexposed query fields
    assertThrows(
        InvalidQueryException.class,
        () -> accountService.queryPage(Map.of("encryptedPassword", "like:a"), PageRequest.of(0, 50)));

    // Account capabilities for SYSTEM admin, delegated test-only, view-only, and non-SYSTEM
    assertEquals(Map.of("view", true, "manage", true, "test", true), accountService.capabilities());
    setSystemDelegated("sys-tester", Set.of("mail.accounts.test"));
    assertEquals(Map.of("view", true, "manage", false, "test", true), accountService.capabilities());
    setSystemDelegated("sys-viewer", Set.of("mail.accounts.view"));
    assertEquals(Map.of("view", true, "manage", false, "test", false), accountService.capabilities());
    setPlatformAdmin();
    assertThrows(AccessDeniedException.class, () -> accountService.capabilities());

    // Templates queryPage + capabilities across TENANT_OWNER, TENANT_ADMIN, mail.manage, view-only
    setTenantActor("tenant-a", "owner-a", AuthorizationActorRole.TENANT_OWNER, Set.of());
    assertEquals(Map.of("view", true, "manage", true), templateService.capabilities());
    templateService.createTemplate(
        new MailTemplateUpsertRequest(
            "tenant.custom", "Tenant Custom", "CUSTOM", "Custom desc", "Sub", "<p>Body</p>", null,
            MailContentType.HTML, null, List.of(), true));

    Page<MailTemplateView> customOnly =
        templateService.queryPage(
            Map.of("builtIn", "equals:false", "scopeType", "equals:TENANT"), PageRequest.of(0, 50));
    assertEquals(1, customOnly.getTotalElements());
    assertEquals("tenant.custom", customOnly.getContent().get(0).code());

    // Unexposed template field rejected
    assertThrows(
        InvalidQueryException.class,
        () -> templateService.queryPage(Map.of("htmlBodyTemplate", "like:Body"), PageRequest.of(0, 50)));

    // TENANT_ADMIN is elevated
    setTenantActor("tenant-a", "admin-a", AuthorizationActorRole.TENANT_ADMIN, Set.of());
    assertEquals(Map.of("view", true, "manage", true), templateService.capabilities());

    // Delegated member with mail.templates.manage can manage templates
    setTenantActor(
        "tenant-a",
        "mgr-a",
        AuthorizationActorRole.TENANT_MEMBER,
        Set.of("mail.templates.manage"));
    assertEquals(Map.of("view", true, "manage", true), templateService.capabilities());

    // Delegated member with mail.templates.view is read-only
    setTenantActor(
        "tenant-a",
        "viewer-a",
        AuthorizationActorRole.TENANT_MEMBER,
        Set.of("mail.templates.view"));
    assertEquals(Map.of("view", true, "manage", false), templateService.capabilities());

    // Cross-tenant isolation on queryPage
    setTenantActor("tenant-b", "owner-b", AuthorizationActorRole.TENANT_OWNER, Set.of());
    Page<MailTemplateView> tenantBetaCustom =
        templateService.queryPage(Map.of("scopeType", "equals:TENANT"), PageRequest.of(0, 50));
    assertEquals(0, tenantBetaCustom.getTotalElements());
  }

  private void setSystemDelegated(final String userId, final Set<String> resources) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.SYSTEM);
    ctx.setIsAdministrator(false);
    ctx.setResources(resources);
    ctx.setAttributes(Map.of("X-User-Name", userId));
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(ctx);
  }

  private int countActiveDefaults() {
    return (int)
        accountRepository.findActiveAll().stream()
            .filter(MailAccountEntity::isDefaultAccount)
            .count();
  }

  private static MailAccountUpsertRequest accountReq(
      final String code,
      final String name,
      final String password,
      final boolean enabled,
      final boolean defaultAccount) {
    return new MailAccountUpsertRequest(
        code,
        name,
        "desc",
        "SMTP",
        "smtp.example.com",
        587,
        "noreply@example.com",
        password,
        false,
        "noreply@example.com",
        "SimplePoint",
        "support@example.com",
        MailSecurityMode.STARTTLS,
        true,
        10000,
        15000,
        15000,
        enabled,
        defaultAccount,
        0,
        Map.of("mail.debug", "false"));
  }

  private void setSystemAdmin() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("sys-admin");
    ctx.setScopeType(AuthorizationScopeType.SYSTEM);
    ctx.setIsAdministrator(true);
    ctx.setAttributes(Map.of("X-User-Name", "System Admin"));
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(ctx);
  }

  private void setPlatformAdmin() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("plat-admin");
    ctx.setScopeType(AuthorizationScopeType.PLATFORM);
    ctx.setIsAdministrator(true);
    ctx.setAttributes(Map.of("X-User-Name", "Platform Admin"));
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(ctx);
  }

  private void setTenantActor(
      final String tenantId,
      final String userId,
      final AuthorizationActorRole role,
      final Set<String> resources) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setActorRole(role);
    ctx.setIsAdministrator(false);
    ctx.setResources(resources);
    ctx.setAttributes(Map.of("X-Tenant-Id", tenantId, "X-User-Name", userId));
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(ctx);
  }

  private void setPersonalActor() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("personal-1");
    ctx.setScopeType(AuthorizationScopeType.PERSONAL);
    ctx.setActorRole(AuthorizationActorRole.PERSONAL_OWNER);
    ctx.setIsAdministrator(false);
    ctx.setAttributes(Map.of("X-Tenant-Id", "p-1"));
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(ctx);
  }
}
