package org.simplepoint.plugin.mail.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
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
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.mail.api.MailException;
import org.simplepoint.plugin.mail.api.model.MailContentType;
import org.simplepoint.plugin.mail.api.model.MailMessageStatus;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountUpsertRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAttachmentSpec;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAvailabilityView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailMessagePageView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailMessageView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailPreviewRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailPreviewResponse;
import org.simplepoint.plugin.mail.api.model.MailModels.MailSendRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailSendResult;
import org.simplepoint.plugin.mail.api.model.MailModels.MailStatisticsView;
import org.simplepoint.plugin.mail.api.model.MailModels.SystemMailDispatchRequest;
import org.simplepoint.plugin.mail.api.model.MailPriority;
import org.simplepoint.plugin.mail.api.model.MailScopeType;
import org.simplepoint.plugin.mail.api.model.MailSecurityMode;
import org.simplepoint.plugin.mail.api.model.MailSendSource;
import org.simplepoint.plugin.mail.api.service.MailAccountService;
import org.simplepoint.plugin.mail.api.service.MailDispatchContract;
import org.simplepoint.plugin.mail.api.service.MailMessageService;
import org.simplepoint.plugin.mail.repository.MailAccountRepository;
import org.simplepoint.plugin.mail.repository.MailMessageRepository;
import org.simplepoint.plugin.mail.repository.MailTemplateRepository;
import org.simplepoint.plugin.mail.service.SmtpMailTransport.MailTransportPayload;
import org.simplepoint.plugin.storage.api.model.ObjectStorageSourceContent;
import org.simplepoint.plugin.storage.api.service.ObjectStorageSourceService;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;

class MailMessageAndDispatchServiceTest {

  private static AnnotationConfigApplicationContext context;
  private static MailAccountService accountService;
  private static MailMessageService messageService;
  private static MailDispatchContract dispatchContract;
  private static MailAccountRepository accountRepository;
  private static MailTemplateRepository templateRepository;
  private static MailMessageRepository messageRepository;
  private static SmtpMailTransport smtpTransport;
  private static ObjectStorageSourceService storageSourceService;
  private static MailProperties properties;
  private static AtomicReference<Instant> clockInstant;

  private MockedStatic<AuthorizationContextHolder> holderMock;

  @BeforeAll
  @SuppressWarnings("unchecked")
  static void startContext() {
    context = new AnnotationConfigApplicationContext(MailJpaTestConfiguration.class);
    accountService = context.getBean(MailAccountService.class);
    messageService = context.getBean(MailMessageService.class);
    dispatchContract = context.getBean(MailDispatchContract.class);
    accountRepository = context.getBean(MailAccountRepository.class);
    templateRepository = context.getBean(MailTemplateRepository.class);
    messageRepository = context.getBean(MailMessageRepository.class);
    smtpTransport = context.getBean(SmtpMailTransport.class);
    storageSourceService = context.getBean(ObjectStorageSourceService.class);
    properties = context.getBean(MailProperties.class);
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
    reset(smtpTransport, storageSourceService);
    properties.setMaxTotalAttachmentBytes(MailProperties.DEFAULT_MAX_TOTAL_ATTACHMENT_BYTES);
    clockInstant.set(Instant.parse("2026-12-16T09:00:00Z"));
  }

  @AfterEach
  void tearDown() {
    if (holderMock != null) {
      holderMock.close();
    }
    SecurityContextHolder.clearContext();
  }

  @Test
  void dispatchContractChecksAvailabilityAndSendsSystemMailWithoutInteractiveUser() {
    // Before any account exists
    assertFalse(dispatchContract.isMailConfigured());
    MailAvailabilityView none = dispatchContract.checkAvailability(null);
    assertFalse(none.configured());
    assertEquals("NO_ENABLED_ACCOUNT", none.reason());

    // Configure default + secondary + disabled accounts
    setSystemAdmin();
    accountService.createAccount(accountReq("default-smtp", "Default", true, true, 0));
    accountService.createAccount(accountReq("otp-smtp", "OTP Relay", true, false, 0));
    accountService.createAccount(accountReq("paused-smtp", "Paused", false, false, 0));

    // Clear interactive user context completely (simulating auth/rbac background caller!)
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(null);

    assertTrue(dispatchContract.isMailConfigured());
    MailAvailabilityView defaultAvail = dispatchContract.checkAvailability(null);
    assertTrue(defaultAvail.configured());
    assertEquals("default-smtp", defaultAvail.accountCode());

    MailAvailabilityView specificAvail = dispatchContract.checkAvailability("otp-smtp");
    assertTrue(specificAvail.configured());
    assertEquals("otp-smtp", specificAvail.accountCode());

    MailAvailabilityView disabledAvail = dispatchContract.checkAvailability("paused-smtp");
    assertFalse(disabledAvail.configured());
    assertEquals("ACCOUNT_DISABLED", disabledAvail.reason());

    MailAvailabilityView missingAvail = dispatchContract.checkAvailability("ghost");
    assertFalse(missingAvail.configured());
    assertEquals("ACCOUNT_NOT_FOUND", missingAvail.reason());

    // Send SYSTEM mail using built-in template + explicit accountCode
    when(smtpTransport.send(any(), any(), any())).thenReturn("<sys-otp-1@smtp>");
    MailSendResult otpResult =
        dispatchContract.sendSystemMail(
            new SystemMailDispatchRequest(
                "otp-smtp",
                MailBuiltInTemplates.CODE_AUTH_LOGIN,
                Map.of("code", "908172", "expiresMinutes", 5),
                List.of("alice@example.com"),
                List.of(),
                List.of(),
                null,
                null,
                null,
                null,
                null,
                MailPriority.HIGH,
                "auth.email_login_code",
                "corr-otp-1",
                null));

    assertEquals(MailMessageStatus.SENT, otpResult.status());
    assertEquals("otp-smtp", otpResult.accountCode());
    assertEquals("<sys-otp-1@smtp>", otpResult.providerMessageId());
    assertNotNull(otpResult.sentAt());

    // Send SYSTEM mail with null accountCode falls back to default-smtp
    when(smtpTransport.send(any(), any(), any())).thenReturn("<sys-default-2@smtp>");
    MailSendResult fallbackResult =
        dispatchContract.sendSystemMail(
            new SystemMailDispatchRequest(
                null,
                MailBuiltInTemplates.CODE_USER_VERIFICATION,
                Map.of("code", "112233"),
                List.of("bob@example.com"),
                List.of(),
                List.of(),
                null,
                null,
                null,
                null,
                null,
                MailPriority.NORMAL,
                "user.email_verification_code",
                "corr-ver-2",
                "tenant-a"));
    assertEquals(MailMessageStatus.SENT, fallbackResult.status());
    assertEquals("default-smtp", fallbackResult.accountCode());

    // Verify stored records distinguish SYSTEM sendSource & scope
    setSystemAdmin();
    MailMessageView otpView = messageService.getMessage(otpResult.messageId());
    assertEquals(MailSendSource.SYSTEM, otpView.sendSource());
    assertEquals(MailScopeType.SYSTEM, otpView.scopeType());
    assertEquals("system", otpView.operatorId());
    assertTrue(otpView.subject().contains("908172"));

    MailMessageView tenantSysView = messageService.getMessage(fallbackResult.messageId());
    assertEquals(MailSendSource.SYSTEM, tenantSysView.sendSource());
    assertEquals(MailScopeType.TENANT, tenantSysView.scopeType());
    assertEquals("tenant-a", tenantSysView.tenantId());
  }

  @Test
  void enforcesDailyLimitAttachmentsScopeIsolationAndResendFlow() {
    setSystemAdmin();
    accountService.createAccount(accountReq("primary", "Primary", true, true, 0));
    accountService.createAccount(accountReq("limited", "Limited Relay", true, false, 1));

    // 1. Manual send with object-storage attachment from TENANT A
    setTenantActor("tenant-a", "user-a", AuthorizationActorRole.TENANT_OWNER, Set.of());
    byte[] pdfBytes = "%PDF-1.7 sample".getBytes(StandardCharsets.UTF_8);
    when(storageSourceService.downloadSource(
            eq("obj-1"), eq("tenant-a"), eq("simplepoint-mail"), anyLong()))
        .thenReturn(
            new ObjectStorageSourceContent(pdfBytes, "invoice.pdf", "application/pdf", pdfBytes.length));
    when(smtpTransport.send(any(), any(), any())).thenReturn("<manual-a-1@smtp>");

    MailMessageView sentA =
        messageService.sendManual(
            new MailSendRequest(
                "primary",
                null,
                Map.of(),
                List.of("client@example.com"),
                List.of("cc@example.com"),
                List.of("bcc@example.com"),
                "reply@tenant-a.test",
                "Invoice #42",
                "<p>Attached <script>bad()</script> invoice</p>",
                "Attached invoice",
                MailContentType.MULTIPART,
                List.of(new MailAttachmentSpec("obj-1", "invoice.pdf", "application/pdf", (long) pdfBytes.length)),
                Map.of("X-Tenant-Code", "tenant-a"),
                MailPriority.HIGH,
                "manual.invoice",
                "corr-a-1"));

    assertEquals(MailSendSource.MANUAL, sentA.sendSource());
    assertEquals(MailScopeType.TENANT, sentA.scopeType());
    assertEquals("tenant-a", sentA.tenantId());
    assertEquals(MailMessageStatus.SENT, sentA.status());
    assertFalse(sentA.htmlBody().contains("<script>"));
    assertEquals(1, sentA.attachments().size());
    assertEquals("invoice.pdf", sentA.attachments().get(0).fileName());

    ArgumentCaptor<MailTransportPayload> payloadCaptor =
        ArgumentCaptor.forClass(MailTransportPayload.class);
    verify(smtpTransport).send(any(), any(), payloadCaptor.capture());
    assertEquals(1, payloadCaptor.getValue().attachments().size());
    assertEquals("tenant-a", payloadCaptor.getValue().customHeaders().get("X-Tenant-Code"));

    // 2. Attachment exceeding configured total byte cap is rejected!
    properties.setMaxTotalAttachmentBytes(10L);
    MailException tooLarge =
        assertThrows(
            MailException.class,
            () ->
                messageService.sendManual(
                    new MailSendRequest(
                        "primary", null, Map.of(), List.of("client@example.com"), List.of(),
                        List.of(), null, "Big", "<p>Hi</p>", null, MailContentType.HTML,
                        List.of(new MailAttachmentSpec("obj-1", "invoice.pdf", "application/pdf", 100L)),
                        Map.of(), MailPriority.NORMAL, null, null)));
    assertEquals("MAIL_ATTACHMENT_TOO_LARGE", tooLarge.code());
    properties.setMaxTotalAttachmentBytes(MailProperties.DEFAULT_MAX_TOTAL_ATTACHMENT_BYTES);

    // 3. Daily limit enforced on 'limited' account (limit = 1).
    clockInstant.set(Instant.parse("2026-12-16T09:05:00Z"));
    MailMessageView limited1 =
        messageService.sendManual(
            new MailSendRequest(
                "limited", null, Map.of(), List.of("one@example.com"), List.of(), List.of(),
                null, "First Limited", "<p>1</p>", null, MailContentType.HTML,
                List.of(), Map.of(), MailPriority.NORMAL, null, null));
    assertEquals(MailMessageStatus.SENT, limited1.status());

    MailException limitEx =
        assertThrows(
            MailException.class,
            () ->
                messageService.sendManual(
                    new MailSendRequest(
                        "limited", null, Map.of(), List.of("two@example.com"), List.of(),
                        List.of(), null, "Second Limited", "<p>2</p>", null, MailContentType.HTML,
                        List.of(), Map.of(), MailPriority.NORMAL, null, null)));
    assertEquals(429, limitEx.httpStatus());
    assertEquals("MAIL_DAILY_LIMIT_EXCEEDED", limitEx.code());

    // 4. Failed send records FAILED status durably, and resend increments retryCount to SENT!
    clockInstant.set(Instant.parse("2026-12-16T09:10:00Z"));
    when(smtpTransport.send(any(), any(), any()))
        .thenThrow(new MailException(502, "MAIL_SMTP_SEND_FAILED", "mail.error.smtpSendFailed", "421 busy"));
    MailMessageView failedAttempt =
        messageService.sendManual(
            new MailSendRequest(
                "primary", null, Map.of(), List.of("retry@example.com"), List.of(), List.of(),
                null, "Flaky Send", "<p>Retry me</p>", null, MailContentType.HTML,
                List.of(), Map.of(), MailPriority.NORMAL, "manual.retry", "corr-retry"));
    assertEquals(MailMessageStatus.FAILED, failedAttempt.status());
    assertEquals("MAIL_SMTP_SEND_FAILED", failedAttempt.errorCode());
    assertEquals(0, failedAttempt.retryCount());

    doReturn("<resent-ok@smtp>").when(smtpTransport).send(any(), any(), any());
    MailMessageView resent = messageService.resend(failedAttempt.id());
    assertEquals(MailMessageStatus.SENT, resent.status());
    assertEquals(1, resent.retryCount());
    assertEquals("<resent-ok@smtp>", resent.providerMessageId());
    assertNull(resent.errorCode());

    // 5. PLATFORM sends a PLATFORM-scoped message.
    setPlatformAdmin();
    clockInstant.set(Instant.parse("2026-12-16T09:15:00Z"));
    MailMessageView platformMsg =
        messageService.sendManual(
            new MailSendRequest(
                null, null, Map.of(), List.of("ops@example.com"), List.of(), List.of(),
                null, "Platform Broadcast", "<p>Notice</p>", null, MailContentType.HTML,
                List.of(), Map.of(), MailPriority.NORMAL, "platform.broadcast", "corr-p-1"));
    assertEquals(MailScopeType.PLATFORM, platformMsg.scopeType());

    // 6. Strict scope isolation across TENANT A, TENANT B, PLATFORM, and SYSTEM!
    setTenantActor("tenant-b", "user-b", AuthorizationActorRole.TENANT_OWNER, Set.of());
    MailMessagePageView tenantBetaPage =
        messageService.listMessages(0, 50, null, null, null, null, null);
    assertEquals(0, tenantBetaPage.totalElements());
    assertThrows(MailException.class, () -> messageService.getMessage(sentA.id()));
    assertThrows(MailException.class, () -> messageService.resend(sentA.id()));
    assertThrows(MailException.class, () -> messageService.getMessage(platformMsg.id()));
    MailStatisticsView tenantBetaStats = messageService.statistics();
    assertEquals(0L, tenantBetaStats.totalCount());
    assertTrue(tenantBetaStats.mailConfigured());

    setTenantActor("tenant-a", "user-a", AuthorizationActorRole.TENANT_OWNER, Set.of());
    MailMessagePageView tenantAlphaPage =
        messageService.listMessages(
            0, 50, null, MailSendSource.MANUAL, MailMessageStatus.SENT, "primary", "Invoice");
    assertEquals(1, tenantAlphaPage.totalElements());
    assertEquals(sentA.id(), tenantAlphaPage.content().get(0).id());
    // Filtering for SYSTEM scope inside TENANT returns empty safely.
    assertEquals(
        0,
        messageService
            .listMessages(0, 50, MailScopeType.SYSTEM, null, null, null, null)
            .totalElements());
    MailStatisticsView tenantAlphaStats = messageService.statistics();
    assertEquals(3L, tenantAlphaStats.totalCount());
    assertEquals(3L, tenantAlphaStats.sentCount());
    assertEquals(3L, tenantAlphaStats.manualCount());

    setPlatformAdmin();
    MailMessagePageView platformPage =
        messageService.listMessages(0, 50, null, null, null, null, null);
    assertEquals(1, platformPage.totalElements());
    assertEquals(platformMsg.id(), platformPage.content().get(0).id());
    assertThrows(MailException.class, () -> messageService.getMessage(sentA.id()));
    assertEquals(
        0,
        messageService.listMessages(0, 50, MailScopeType.TENANT, null, null, null, null).totalElements());

    // SYSTEM admin sees ALL messages across all scopes (3 tenant-a + 1 platform = 4).
    setSystemAdmin();
    MailMessagePageView systemAll =
        messageService.listMessages(0, 50, null, null, null, null, null);
    assertEquals(4, systemAll.totalElements());
    assertEquals(
        1,
        messageService.listMessages(0, 50, MailScopeType.PLATFORM, null, null, null, null).totalElements());
    MailStatisticsView sysStats = messageService.statistics();
    assertEquals(4L, sysStats.totalCount());
    assertEquals(2L, sysStats.enabledAccountCount());
    assertEquals("primary", sysStats.defaultAccountCode());

    // Live compose preview works with built-in template + inline overrides.
    MailPreviewResponse preview =
        messageService.preview(
            new MailPreviewRequest(
                null,
                MailBuiltInTemplates.CODE_AUTH_REGISTER,
                Map.of("code", "<b>555666</b>"),
                null,
                null,
                null,
                null));
    assertEquals("primary", preview.resolvedAccountCode());
    assertTrue(preview.htmlBody().contains("&lt;b&gt;555666&lt;/b&gt;"));
  }

  @Test
  void coversMessageErrorBranchesStorageFailuresAndSystemFailureResult() {
    setSystemAdmin();
    assertThrows(MailException.class, () -> messageService.sendManual(null));
    assertThrows(MailException.class, () -> messageService.sendSystem(null));
    assertThrows(MailException.class, () -> messageService.preview(null));
    assertThrows(MailException.class, () -> messageService.getMessage(null));
    assertThrows(MailException.class, () -> messageService.getMessage("missing-id"));

    // No account configured -> MAIL_NOT_CONFIGURED on send, warning on preview
    MailPreviewResponse noAccPreview =
        messageService.preview(
            new MailPreviewRequest(
                "ghost", null, Map.of(), "Sub", "<p>Body</p>", null, MailContentType.HTML));
    assertNull(noAccPreview.resolvedAccountCode());
    assertTrue(noAccPreview.warnings().size() >= 2);

    MailException noConfigEx =
        assertThrows(
            MailException.class,
            () ->
                messageService.sendManual(
                    new MailSendRequest(
                        null, null, Map.of(), List.of("a@ex.com"), List.of(), List.of(),
                        null, "Sub", "<p>Body</p>", null, MailContentType.HTML,
                        List.of(), Map.of(), MailPriority.NORMAL, null, null)));
    assertEquals("MAIL_NOT_CONFIGURED", noConfigEx.code());

    // Blank subject / blank body / unknown template
    assertThrows(
        MailException.class,
        () ->
            messageService.sendManual(
                new MailSendRequest(
                    null, null, Map.of(), List.of("a@ex.com"), List.of(), List.of(),
                    null, "  ", "<p>Body</p>", null, MailContentType.HTML,
                    List.of(), Map.of(), MailPriority.NORMAL, null, null)));
    assertThrows(
        MailException.class,
        () ->
            messageService.sendManual(
                new MailSendRequest(
                    null, null, Map.of(), List.of("a@ex.com"), List.of(), List.of(),
                    null, "Sub", " ", " ", MailContentType.HTML,
                    List.of(), Map.of(), MailPriority.NORMAL, null, null)));
    assertThrows(
        MailException.class,
        () ->
            messageService.sendManual(
                new MailSendRequest(
                    null, "missing.tpl", Map.of(), List.of("a@ex.com"), List.of(), List.of(),
                    null, "Sub", "<p>Body</p>", null, MailContentType.HTML,
                    List.of(), Map.of(), MailPriority.NORMAL, null, null)));

    // Disabled / missing explicit account
    accountService.createAccount(accountReq("primary", "Primary", true, true, 0));
    accountService.createAccount(accountReq("paused", "Paused", false, false, 0));

    MailException missingAcc =
        assertThrows(
            MailException.class,
            () ->
                messageService.sendManual(
                    new MailSendRequest(
                        "ghost", null, Map.of(), List.of("a@ex.com"), List.of(), List.of(),
                        null, "Sub", "<p>Body</p>", null, MailContentType.HTML,
                        List.of(), Map.of(), MailPriority.NORMAL, null, null)));
    assertEquals(404, missingAcc.httpStatus());

    MailException disabledAcc =
        assertThrows(
            MailException.class,
            () ->
                messageService.sendManual(
                    new MailSendRequest(
                        "paused", null, Map.of(), List.of("a@ex.com"), List.of(), List.of(),
                        null, "Sub", "<p>Body</p>", null, MailContentType.HTML,
                        List.of(), Map.of(), MailPriority.NORMAL, null, null)));
    assertEquals("MAIL_ACCOUNT_DISABLED", disabledAcc.code());

    // Attachment validation & download failure
    MailException invalidAtt =
        assertThrows(
            MailException.class,
            () ->
                messageService.sendManual(
                    new MailSendRequest(
                        "primary", null, Map.of(), List.of("a@ex.com"), List.of(), List.of(),
                        null, "Sub", "<p>Body</p>", null, MailContentType.HTML,
                        List.of(new MailAttachmentSpec(" ", "a.txt", "text/plain", 1L)),
                        Map.of(), MailPriority.NORMAL, null, null)));
    assertEquals("MAIL_ATTACHMENT_INVALID", invalidAtt.code());

    when(storageSourceService.downloadSource(eq("bad-obj"), any(), any(), anyLong()))
        .thenThrow(new IllegalStateException("storage offline"));
    MailException loadFail =
        assertThrows(
            MailException.class,
            () ->
                messageService.sendManual(
                    new MailSendRequest(
                        "primary", null, Map.of(), List.of("a@ex.com"), List.of(), List.of(),
                        null, "Sub", "<p>Body</p>", null, MailContentType.HTML,
                        List.of(new MailAttachmentSpec("bad-obj", "a.txt", "text/plain", 1L)),
                        Map.of(), MailPriority.NORMAL, null, null)));
    assertEquals("MAIL_ATTACHMENT_LOAD_FAILED", loadFail.code());

    // System send SMTP failure persists FAILED and returns MailSendResult(status=FAILED)
    when(smtpTransport.send(any(), any(), any()))
        .thenThrow(new RuntimeException("connection reset"));
    MailSendResult failedSys =
        dispatchContract.sendSystemMail(
            new SystemMailDispatchRequest(
                null, null, Map.of(), List.of("u@ex.com"), List.of(), List.of(),
                null, "Alert", "<p>Down</p>", null, MailContentType.HTML,
                MailPriority.HIGH, "sys.alert", "corr-err", null));
    assertEquals(MailMessageStatus.FAILED, failedSys.status());
    assertEquals("MAIL_SMTP_SEND_FAILED", failedSys.errorCode());
    assertTrue(failedSys.errorMessage().contains("connection reset"));

    // Storage unavailable (null storageSourceService) returns 503
    MailMessageServiceImpl noStorageService =
        new MailMessageServiceImpl(
            messageRepository,
            accountRepository,
            templateRepository,
            context.getBean(MailBuiltInTemplates.class),
            context.getBean(MailCredentialCipher.class),
            smtpTransport,
            context.getBean(MailTemplateRenderer.class),
            context.getBean(MailJsonSupport.class),
            properties,
            context.getBean(MailActorAccess.class),
            (ObjectStorageSourceService) null,
            context.getBean(java.time.Clock.class));
    MailException unavailable =
        assertThrows(
            MailException.class,
            () ->
                noStorageService.sendManual(
                    new MailSendRequest(
                        "primary", null, Map.of(), List.of("a@ex.com"), List.of(), List.of(),
                        null, "Sub", "<p>Body</p>", null, MailContentType.HTML,
                        List.of(new MailAttachmentSpec("obj-x", "a.txt", "text/plain", 1L)),
                        Map.of(), MailPriority.NORMAL, null, null)));
    assertEquals(503, unavailable.httpStatus());
    assertEquals("MAIL_ATTACHMENT_STORAGE_UNAVAILABLE", unavailable.code());
  }

  @Test
  void queryPageSupportsStructuredFiltersSortingScopeIsolationAndCapabilities() {
    setSystemAdmin();
    accountService.createAccount(accountReq("primary", "Primary", true, true, 0));
    when(smtpTransport.send(any(), any(), any())).thenReturn("<q-1@smtp>");

    clockInstant.set(Instant.parse("2026-12-16T09:00:00Z"));
    dispatchContract.sendSystemMail(
        new SystemMailDispatchRequest(
            "primary", null, Map.of(), List.of("sys@example.com"), List.of(), List.of(),
            null, "System Alert", "<p>Alert</p>", null, MailContentType.HTML,
            MailPriority.HIGH, "sys.alert", "corr-1", null));

    setTenantActor("tenant-a", "owner-a", AuthorizationActorRole.TENANT_OWNER, Set.of());
    clockInstant.set(Instant.parse("2026-12-16T09:05:00Z"));
    messageService.sendManual(
        new MailSendRequest(
            "primary", null, Map.of(), List.of("a@example.com"), List.of(), List.of(),
            null, "Alpha Invoice", "<p>A</p>", null, MailContentType.HTML,
            List.of(), Map.of(), MailPriority.NORMAL, "biz.invoice", "corr-a1"));

    clockInstant.set(Instant.parse("2026-12-16T09:10:00Z"));
    when(smtpTransport.send(any(), any(), any()))
        .thenThrow(new RuntimeException("550 mailbox full"));
    messageService.sendManual(
        new MailSendRequest(
            "primary", null, Map.of(), List.of("b@example.com"), List.of(), List.of(),
            null, "Beta Reminder", "<p>B</p>", null, MailContentType.HTML,
            List.of(), Map.of(), MailPriority.NORMAL, "biz.reminder", "corr-a2"));

    // Default createdAt DESC ordering inside tenant-a
    Page<MailMessageView> tenantPage = messageService.queryPage(Map.of(), PageRequest.of(0, 50));
    assertEquals(2, tenantPage.getTotalElements());
    assertEquals("Beta Reminder", tenantPage.getContent().get(0).subject());
    assertEquals("Alpha Invoice", tenantPage.getContent().get(1).subject());

    // Structured JSON column filter + explicit sort
    Page<MailMessageView> failedOnly =
        messageService.queryPage(
            Map.of(
                "status",
                "{\"version\":1,\"where\":{\"field\":\"status\",\"op\":\"in\",\"value\":[\"FAILED\"]}}",
                "subject",
                "like:Beta"),
            PageRequest.of(0, 50, Sort.by(Sort.Order.asc("subject"))));
    assertEquals(1, failedOnly.getTotalElements());
    assertEquals(MailMessageStatus.FAILED, failedOnly.getContent().get(0).status());

    // Scope isolation cannot be bypassed by requesting scopeType=SYSTEM from TENANT
    Page<MailMessageView> crossScopeAttempt =
        messageService.queryPage(Map.of("scopeType", "equals:SYSTEM"), PageRequest.of(0, 50));
    assertEquals(0, crossScopeAttempt.getTotalElements());

    // Unexposed field rejected before DB query
    assertThrows(
        InvalidQueryException.class,
        () -> messageService.queryPage(Map.of("htmlBody", "like:Alert"), PageRequest.of(0, 50)));

    // SYSTEM admin sees all 3 messages and can filter by sendSource=SYSTEM
    setSystemAdmin();
    assertEquals(3, messageService.queryPage(Map.of(), PageRequest.of(0, 50)).getTotalElements());
    Page<MailMessageView> sysOnly =
        messageService.queryPage(Map.of("sendSource", "equals:SYSTEM"), PageRequest.of(0, 50));
    assertEquals(1, sysOnly.getTotalElements());
    assertEquals("System Alert", sysOnly.getContent().get(0).subject());

    // Capabilities reflect elevated owners/admins, send permission, and read-only viewers
    setTenantActor("tenant-a", "owner-a", AuthorizationActorRole.TENANT_OWNER, Set.of());
    assertEquals(Map.of("view", true, "send", true), messageService.capabilities());
    setTenantActor("tenant-a", "admin-a", AuthorizationActorRole.TENANT_ADMIN, Set.of());
    assertEquals(Map.of("view", true, "send", true), messageService.capabilities());
    setTenantActor(
        "tenant-a", "mgr-a", AuthorizationActorRole.TENANT_MEMBER, Set.of("mail.messages.send"));
    assertEquals(Map.of("view", true, "send", true), messageService.capabilities());
    setTenantActor(
        "tenant-a", "viewer-a", AuthorizationActorRole.TENANT_MEMBER, Set.of("mail.messages.view"));
    assertEquals(Map.of("view", true, "send", false), messageService.capabilities());
    setTenantActor("tenant-a", "none-a", AuthorizationActorRole.TENANT_MEMBER, Set.of());
    assertThrows(AccessDeniedException.class, () -> messageService.capabilities());
  }

  private static MailAccountUpsertRequest accountReq(
      final String code,
      final String name,
      final boolean enabled,
      final boolean defaultAccount,
      final int dailyLimit) {
    return new MailAccountUpsertRequest(
        code,
        name,
        null,
        "SMTP",
        "smtp.example.com",
        587,
        "noreply@example.com",
        "pw",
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
        dailyLimit,
        Map.of());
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
}
