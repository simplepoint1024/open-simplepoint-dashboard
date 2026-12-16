package org.simplepoint.plugin.mail.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.mail.api.MailException;
import org.simplepoint.plugin.mail.api.model.MailContentType;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateVariableSpec;
import org.simplepoint.plugin.mail.service.MailTemplateRenderer.RenderedMailContent;

class MailTemplateRendererTest {

  private final MailTemplateRenderer renderer = new MailTemplateRenderer();

  @Test
  void escapesHtmlVariablesAndSanitizesUnsafeMarkup() {
    List<MailTemplateVariableSpec> specs =
        List.of(
            new MailTemplateVariableSpec("user", "User", true, null, "Alice"),
            new MailTemplateVariableSpec("app", "App", false, "SimplePoint", "SimplePoint"));

    String htmlTemplate =
        "<div class=\"card\" style=\"color:#111\">"
            + "<p>Hello {{ user }} from {{app}}!</p>"
            + "<script>alert('xss')</script>"
            + "<a href=\"javascript:alert(1)\" onclick=\"steal()\">bad</a>"
            + "<a href=\"https://example.com\">good</a>"
            + "</div>";

    RenderedMailContent rendered =
        renderer.render(
            "Welcome {{user}}\r\nInjected",
            htmlTemplate,
            "Hello {{user}} & {{missingVar}}",
            MailContentType.MULTIPART,
            specs,
            Map.of("user", "<img src=x onerror=alert(1)> & \"Bob\" 'O"));

    assertFalse(rendered.subject().contains("\r"));
    assertFalse(rendered.subject().contains("\n"));
    assertTrue(rendered.subject().contains("<img src=x onerror=alert(1)>"));

    assertFalse(rendered.htmlBody().contains("<script"));
    assertFalse(rendered.htmlBody().contains("javascript:"));
    assertFalse(rendered.htmlBody().contains("onclick"));
    assertTrue(rendered.htmlBody().contains("&lt;img src=x onerror=alert(1)&gt;"));
    assertTrue(rendered.htmlBody().contains("class=\"card\""));
    assertTrue(rendered.htmlBody().contains("https://example.com"));

    assertEquals(List.of("missingVar"), rendered.unresolvedVariables());
    assertTrue(rendered.warnings().stream().anyMatch(w -> w.contains("missingVar")));
    assertEquals(MailContentType.MULTIPART, rendered.contentType());
  }

  @Test
  void infersContentTypesAndWarnsOnEmptyBodies() {
    RenderedMailContent htmlOnly =
        renderer.render("Sub", "<p>Hi</p>", null, null, List.of(), Map.of());
    assertEquals(MailContentType.HTML, htmlOnly.contentType());

    RenderedMailContent textOnly =
        renderer.render("Sub", null, "Plain text", null, List.of(), Map.of());
    assertEquals(MailContentType.TEXT, textOnly.contentType());

    RenderedMailContent multipartDerivedText =
        renderer.render("Sub", "<p>Hello <b>World</b></p>", null, MailContentType.MULTIPART, List.of(), Map.of());
    assertEquals("Hello World", multipartDerivedText.textBody());

    RenderedMailContent strippedHtml =
        renderer.render("Sub", "<script>bad()</script>", null, MailContentType.HTML, List.of(), Map.of());
    assertEquals("", strippedHtml.htmlBody());
    assertTrue(strippedHtml.warnings().size() >= 2);

    RenderedMailContent emptyText =
        renderer.render("Sub", null, "", MailContentType.TEXT, List.of(), Map.of());
    assertFalse(emptyText.warnings().isEmpty());
  }

  @Test
  void validatesEmailAddressesAndBlocksHeaderInjection() {
    List<String> valid =
        renderer.validateEmailList(
            List.of("  Alice@Example.com ", "alice@example.com", "bob+tag@sub.example.org"),
            "收件人",
            true);
    assertEquals(List.of("Alice@Example.com", "bob+tag@sub.example.org"), valid);
    assertTrue(renderer.validateEmailList(List.of(), "抄送人", false).isEmpty());

    assertThrows(
        MailException.class, () -> renderer.validateEmailList(List.of(), "收件人", true));
    assertThrows(
        MailException.class, () -> renderer.validateEmailAddress("   ", "收件人"));
    assertThrows(
        MailException.class, () -> renderer.validateEmailAddress("not-an-email", "收件人"));

    MailException crlf =
        assertThrows(
            MailException.class,
            () -> renderer.validateEmailAddress("victim@example.com\r\nBcc: evil@attacker.com", "收件人"));
    assertEquals("MAIL_HEADER_INJECTION_BLOCKED", crlf.code());
  }

  @Test
  void validatesCustomHeadersAndBlocksReservedOrControlChars() {
    Map<String, String> ok =
        renderer.validateCustomHeaders(Map.of("X-Tenant-Trace", "trace-123", "X-Tag", "billing"));
    assertEquals("trace-123", ok.get("X-Tenant-Trace"));
    assertTrue(renderer.validateCustomHeaders(null).isEmpty());

    MailException reserved =
        assertThrows(
            MailException.class,
            () -> renderer.validateCustomHeaders(Map.of("Return-Path", "evil@example.com")));
    assertEquals("MAIL_FORBIDDEN_HEADER", reserved.code());

    MailException injection =
        assertThrows(
            MailException.class,
            () -> renderer.validateCustomHeaders(Map.of("X-Custom", "ok\nBcc: evil@example.com")));
    assertEquals("MAIL_HEADER_INJECTION_BLOCKED", injection.code());

    MailException invalidName =
        assertThrows(
            MailException.class,
            () -> renderer.validateCustomHeaders(Map.of("X Bad Header", "val")));
    assertEquals("MAIL_INVALID_HEADER", invalidName.code());

    MailException blankName =
        assertThrows(
            MailException.class,
            () -> renderer.validateCustomHeaders(Map.of("   ", "val")));
    assertEquals("MAIL_INVALID_HEADER", blankName.code());

    MailException tooLong =
        assertThrows(
            MailException.class,
            () -> renderer.validateCustomHeaders(Map.of("X-Long", "a".repeat(501))));
    assertEquals("MAIL_INVALID_HEADER", tooLong.code());
  }

  @Test
  void rejectControlCharsBlocksNulAndCrLf() {
    renderer.rejectControlChars("Normal Subject", "主题");
    renderer.rejectControlChars(null, "主题");
    assertThrows(
        MailException.class, () -> renderer.rejectControlChars("Bad\0Subject", "主题"));
    assertEquals("", renderer.escapeHtml(null));
    assertEquals("", renderer.sanitizeHtml("  "));
  }
}
