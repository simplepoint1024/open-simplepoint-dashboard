package org.simplepoint.plugin.mail.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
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
import org.simplepoint.plugin.mail.api.model.MailModels.MailAttachmentSpec;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAvailabilityView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailMessagePageView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailMessageView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailPreviewRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailPreviewResponse;
import org.simplepoint.plugin.mail.api.model.MailModels.MailSendRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailSendResult;
import org.simplepoint.plugin.mail.api.model.MailModels.MailStatisticsView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplatePreviewRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateUpsertRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateVariableSpec;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateView;
import org.simplepoint.plugin.mail.api.model.MailModels.SystemMailDispatchRequest;
import org.simplepoint.plugin.mail.api.model.MailPriority;
import org.simplepoint.plugin.mail.api.model.MailScopeType;
import org.simplepoint.plugin.mail.api.model.MailSecurityMode;
import org.simplepoint.plugin.mail.api.model.MailSendSource;
import org.simplepoint.plugin.mail.api.service.MailDispatchContract;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

class MailApiContractsTest {

  @Test
  void mailExceptionPreservesStatusCodeMessageKeyAndCause() {
    final IllegalStateException cause = new IllegalStateException("root");
    MailException ex1 =
        new MailException(400, "MAIL_BAD", "mail.error.bad", "invalid mail payload");
    assertEquals(400, ex1.httpStatus());
    assertEquals("MAIL_BAD", ex1.code());
    assertEquals("mail.error.bad", ex1.messageKey());
    assertEquals("invalid mail payload", ex1.getMessage());
    assertNull(ex1.getCause());

    MailException ex2 =
        new MailException(502, "MAIL_SMTP", "mail.error.smtp", "smtp failure", cause);
    assertEquals(502, ex2.httpStatus());
    assertSame(cause, ex2.getCause());
  }

  @Test
  void mailAccountEntityHidesEncryptedPasswordFromJsonAndExposesAllProperties() throws Exception {
    Instant now = Instant.parse("2026-12-16T10:00:00Z");
    MailAccountEntity entity = new MailAccountEntity();
    entity.setId("acc-1");
    entity.setCode("primary");
    entity.setName("Primary SMTP");
    entity.setDescription("Main relay");
    entity.setProtocol("SMTP");
    entity.setHost("smtp.example.com");
    entity.setPort(587);
    entity.setUsername("noreply@example.com");
    entity.setEncryptedPassword("v1:super-secret-ciphertext");
    entity.setFromAddress("noreply@example.com");
    entity.setFromName("SimplePoint");
    entity.setReplyTo("support@example.com");
    entity.setSecurityMode("STARTTLS");
    entity.setAuthEnabled(true);
    entity.setConnectionTimeoutMs(10000);
    entity.setReadTimeoutMs(15000);
    entity.setWriteTimeoutMs(15000);
    entity.setEnabled(true);
    entity.setDefaultAccount(true);
    entity.setDailyLimit(500);
    entity.setExtraPropertiesJson("{\"mail.debug\":\"false\"}");
    entity.setLastTestStatus("SUCCESS");
    entity.setLastTestMessage("OK");
    entity.setLastTestedAt(now);
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    entity.setDeletedAt(null);
    entity.setCreatedBy("admin");
    entity.setUpdatedBy("admin");
    entity.setVersion(1L);

    assertEquals("acc-1", entity.getId());
    assertEquals("primary", entity.getCode());
    assertEquals("Primary SMTP", entity.getName());
    assertEquals("Main relay", entity.getDescription());
    assertEquals("SMTP", entity.getProtocol());
    assertEquals("smtp.example.com", entity.getHost());
    assertEquals(587, entity.getPort());
    assertEquals("noreply@example.com", entity.getUsername());
    assertEquals("v1:super-secret-ciphertext", entity.getEncryptedPassword());
    assertEquals("noreply@example.com", entity.getFromAddress());
    assertEquals("SimplePoint", entity.getFromName());
    assertEquals("support@example.com", entity.getReplyTo());
    assertEquals("STARTTLS", entity.getSecurityMode());
    assertTrue(entity.isAuthEnabled());
    assertEquals(10000, entity.getConnectionTimeoutMs());
    assertEquals(15000, entity.getReadTimeoutMs());
    assertEquals(15000, entity.getWriteTimeoutMs());
    assertTrue(entity.isEnabled());
    assertTrue(entity.isDefaultAccount());
    assertEquals(500, entity.getDailyLimit());
    assertEquals("{\"mail.debug\":\"false\"}", entity.getExtraPropertiesJson());
    assertEquals("SUCCESS", entity.getLastTestStatus());
    assertEquals("OK", entity.getLastTestMessage());
    assertEquals(now, entity.getLastTestedAt());
    assertEquals(now, entity.getCreatedAt());
    assertEquals(now, entity.getUpdatedAt());
    assertNull(entity.getDeletedAt());
    assertEquals("admin", entity.getCreatedBy());
    assertEquals("admin", entity.getUpdatedBy());
    assertEquals(1L, entity.getVersion());

    ObjectMapper mapper = JsonMapper.builder().findAndAddModules().build();
    String json = mapper.writeValueAsString(entity);
    assertFalse(json.contains("super-secret-ciphertext"));
    assertFalse(json.contains("encryptedPassword"));
  }

  @Test
  void templateAndMessageEntitiesRoundTripAllFields() {
    Instant now = Instant.parse("2026-12-16T10:00:00Z");
    MailTemplateEntity tpl = new MailTemplateEntity();
    tpl.setId("tpl-1");
    tpl.setScopeType("TENANT");
    tpl.setTenantId("t-1");
    tpl.setCode("welcome");
    tpl.setName("Welcome");
    tpl.setCategory("CUSTOM");
    tpl.setDescription("desc");
    tpl.setSubjectTemplate("Hello {{user}}");
    tpl.setHtmlBodyTemplate("<p>Hi {{user}}</p>");
    tpl.setTextBodyTemplate("Hi {{user}}");
    tpl.setContentType("MULTIPART");
    tpl.setPreferredAccountCode("primary");
    tpl.setVariablesJson("[]");
    tpl.setBuiltIn(false);
    tpl.setEnabled(true);
    tpl.setCreatedAt(now);
    tpl.setUpdatedAt(now);
    tpl.setDeletedAt(null);
    tpl.setCreatedBy("u1");
    tpl.setUpdatedBy("u1");
    tpl.setVersion(2L);

    assertEquals("tpl-1", tpl.getId());
    assertEquals("TENANT", tpl.getScopeType());
    assertEquals("t-1", tpl.getTenantId());
    assertEquals("welcome", tpl.getCode());
    assertEquals("Welcome", tpl.getName());
    assertEquals("CUSTOM", tpl.getCategory());
    assertEquals("desc", tpl.getDescription());
    assertEquals("Hello {{user}}", tpl.getSubjectTemplate());
    assertEquals("<p>Hi {{user}}</p>", tpl.getHtmlBodyTemplate());
    assertEquals("Hi {{user}}", tpl.getTextBodyTemplate());
    assertEquals("MULTIPART", tpl.getContentType());
    assertEquals("primary", tpl.getPreferredAccountCode());
    assertEquals("[]", tpl.getVariablesJson());
    assertFalse(tpl.isBuiltIn());
    assertTrue(tpl.isEnabled());
    assertEquals(now, tpl.getCreatedAt());
    assertEquals(now, tpl.getUpdatedAt());
    assertNull(tpl.getDeletedAt());
    assertEquals("u1", tpl.getCreatedBy());
    assertEquals("u1", tpl.getUpdatedBy());
    assertEquals(2L, tpl.getVersion());

    MailMessageEntity msg = new MailMessageEntity();
    msg.setId("msg-1");
    msg.setScopeType("SYSTEM");
    msg.setTenantId(null);
    msg.setAccountId("acc-1");
    msg.setAccountCode("primary");
    msg.setAccountName("Primary");
    msg.setSendSource("SYSTEM");
    msg.setTriggerKey("auth.email_login_code");
    msg.setTemplateCode("auth.email_login_code");
    msg.setFromAddress("noreply@example.com");
    msg.setFromName("SimplePoint");
    msg.setToRecipientsJson("[\"user@example.com\"]");
    msg.setCcRecipientsJson("[]");
    msg.setBccRecipientsJson("[]");
    msg.setReplyTo("support@example.com");
    msg.setSubject("Code 123456");
    msg.setHtmlBody("<p>123456</p>");
    msg.setTextBody("123456");
    msg.setContentType("MULTIPART");
    msg.setAttachmentsJson("[]");
    msg.setCustomHeadersJson("{}");
    msg.setPriority("HIGH");
    msg.setStatus("SENT");
    msg.setRetryCount(1);
    msg.setProviderMessageId("<id@smtp>");
    msg.setErrorCode(null);
    msg.setErrorMessage(null);
    msg.setSentAt(now);
    msg.setOperatorId("system");
    msg.setOperatorName("System");
    msg.setCorrelationId("corr-1");
    msg.setCreatedAt(now);
    msg.setUpdatedAt(now);
    msg.setVersion(1L);

    assertEquals("msg-1", msg.getId());
    assertEquals("SYSTEM", msg.getScopeType());
    assertNull(msg.getTenantId());
    assertEquals("acc-1", msg.getAccountId());
    assertEquals("primary", msg.getAccountCode());
    assertEquals("Primary", msg.getAccountName());
    assertEquals("SYSTEM", msg.getSendSource());
    assertEquals("auth.email_login_code", msg.getTriggerKey());
    assertEquals("auth.email_login_code", msg.getTemplateCode());
    assertEquals("noreply@example.com", msg.getFromAddress());
    assertEquals("SimplePoint", msg.getFromName());
    assertEquals("[\"user@example.com\"]", msg.getToRecipientsJson());
    assertEquals("[]", msg.getCcRecipientsJson());
    assertEquals("[]", msg.getBccRecipientsJson());
    assertEquals("support@example.com", msg.getReplyTo());
    assertEquals("Code 123456", msg.getSubject());
    assertEquals("<p>123456</p>", msg.getHtmlBody());
    assertEquals("123456", msg.getTextBody());
    assertEquals("MULTIPART", msg.getContentType());
    assertEquals("[]", msg.getAttachmentsJson());
    assertEquals("{}", msg.getCustomHeadersJson());
    assertEquals("HIGH", msg.getPriority());
    assertEquals("SENT", msg.getStatus());
    assertEquals(1, msg.getRetryCount());
    assertEquals("<id@smtp>", msg.getProviderMessageId());
    assertNull(msg.getErrorCode());
    assertNull(msg.getErrorMessage());
    assertEquals(now, msg.getSentAt());
    assertEquals("system", msg.getOperatorId());
    assertEquals("System", msg.getOperatorName());
    assertEquals("corr-1", msg.getCorrelationId());
    assertEquals(now, msg.getCreatedAt());
    assertEquals(now, msg.getUpdatedAt());
    assertEquals(1L, msg.getVersion());
  }

  @Test
  void dtoRecordsNormalizeNullCollectionsAndAllowNullableTemplateValues() {
    Map<String, Object> nullableVars = new HashMap<>();
    nullableVars.put("code", "123456");
    nullableVars.put("optional", null);
    nullableVars.put(null, "ignored");

    MailSendRequest sendReq =
        new MailSendRequest(
            "primary", null, nullableVars, null, null, null, null, "Sub", null, "Txt",
            MailContentType.TEXT, null, null, MailPriority.NORMAL, "manual", "corr");
    assertTrue(sendReq.to().isEmpty());
    assertTrue(sendReq.cc().isEmpty());
    assertTrue(sendReq.bcc().isEmpty());
    assertTrue(sendReq.attachments().isEmpty());
    assertTrue(sendReq.customHeaders().isEmpty());
    assertEquals("123456", sendReq.templateVariables().get("code"));
    assertTrue(sendReq.templateVariables().containsKey("optional"));
    assertFalse(sendReq.templateVariables().containsKey(null));

    Instant now = Instant.parse("2026-12-16T10:00:00Z");
    MailAccountView accountView =
        new MailAccountView(
            "id", "code", "name", null, "SMTP", "host", 587, "u", true,
            "from@ex.com", "From", null, MailSecurityMode.STARTTLS, true,
            10000, 15000, 15000, true, true, 0, null, null, null, null,
            now, now, "a", "a", 1L);
    assertTrue(accountView.extraProperties().isEmpty());

    MailAccountUpsertRequest upsert =
        new MailAccountUpsertRequest(
            "code", "name", null, "SMTP", "host", 587, "u", "p", false,
            "from@ex.com", "From", null, MailSecurityMode.SSL, true,
            10000, 15000, 15000, true, true, 0, null);
    assertTrue(upsert.extraProperties().isEmpty());

    MailTemplateView tplView =
        new MailTemplateView(
            "t1", MailScopeType.SYSTEM, null, "c", "n", "AUTH", null, "s", "<p>h</p>", "t",
            MailContentType.HTML, null, null, true, true, true, false, now, now, "a", "a", 0L);
    assertTrue(tplView.variables().isEmpty());

    MailTemplateUpsertRequest tplUpsert =
        new MailTemplateUpsertRequest(
            "c", "n", "AUTH", null, "s", "<p>h</p>", null, MailContentType.HTML, null, null, true);
    assertTrue(tplUpsert.variables().isEmpty());

    MailTemplatePreviewRequest tplPrev =
        new MailTemplatePreviewRequest("t1", null, null, null, null, null, null, null);
    assertTrue(tplPrev.variables().isEmpty());

    MailPreviewRequest msgPrev =
        new MailPreviewRequest(null, null, null, "s", "<p>h</p>", null, MailContentType.HTML);
    assertTrue(msgPrev.templateVariables().isEmpty());

    MailPreviewResponse prevResp =
        new MailPreviewResponse("s", "<p>h</p>", null, MailContentType.HTML, "c", "n", "f", "fn", null, null);
    assertTrue(prevResp.unresolvedVariables().isEmpty());
    assertTrue(prevResp.warnings().isEmpty());

    MailMessageView msgView =
        new MailMessageView(
            "m1", MailScopeType.TENANT, "ten", "a1", "c", "n", MailSendSource.MANUAL, "tk", "tc",
            "f@e.com", "fn", null, null, null, null, "s", "<p>h</p>", "t", MailContentType.HTML,
            null, null, MailPriority.LOW, MailMessageStatus.PENDING, 0, null, null, null, null,
            "u", "U", "corr", now, now);
    assertTrue(msgView.to().isEmpty());
    assertTrue(msgView.attachments().isEmpty());
    assertTrue(msgView.customHeaders().isEmpty());

    MailMessagePageView page = new MailMessagePageView(null, 0, 50, 0, 0);
    assertTrue(page.content().isEmpty());

    SystemMailDispatchRequest sysReq =
        new SystemMailDispatchRequest(
            null, "auth.email_login_code", null, null, null, null, null, null, null, null,
            null, null, "auth", "c1", null);
    assertTrue(sysReq.to().isEmpty());
    assertTrue(sysReq.templateVariables().isEmpty());

    assertEquals("opt", new MailAccountOption("1", "opt", "Opt", "a@b.c", "A", true, true).code());
    assertTrue(new MailAccountTestRequest("a@b.c", true).sendTestMail());
    assertTrue(new MailAccountTestResult(true, "ok", "m1", now).success());
    assertEquals("code", new MailTemplateVariableSpec("code", "Code", true, null, "123").name());
    assertEquals("obj1", new MailAttachmentSpec("obj1", "a.pdf", "application/pdf", 12L).storageObjectId());
    assertTrue(new MailStatisticsView(1, 1, 0, 0, 1, 0, 1, "primary", true).mailConfigured());
    assertTrue(new MailAvailabilityView(true, "primary", "Primary", "a@b.c", null).configured());
    assertEquals(
        MailMessageStatus.SENT,
        new MailSendResult("m1", MailMessageStatus.SENT, "primary", "<id>", null, null, now).status());
    assertEquals(List.of(MailMessageStatus.values()).size(), 5);
  }

  @Test
  void remoteContractMetadataMatchesPlatformRules() throws NoSuchMethodException {
    RemoteContract contract = MailDispatchContract.class.getAnnotation(RemoteContract.class);
    assertEquals("mail.dispatch", contract.name());
    assertEquals("1", contract.version());

    Method configured = MailDispatchContract.class.getMethod("isMailConfigured");
    assertTrue(configured.getAnnotation(RemoteOperation.class).idempotent());

    Method availability = MailDispatchContract.class.getMethod("checkAvailability", String.class);
    assertTrue(availability.getAnnotation(RemoteOperation.class).idempotent());

    Method sendSystem =
        MailDispatchContract.class.getMethod("sendSystemMail", SystemMailDispatchRequest.class);
    assertFalse(sendSystem.getAnnotation(RemoteOperation.class).idempotent());
  }
}
