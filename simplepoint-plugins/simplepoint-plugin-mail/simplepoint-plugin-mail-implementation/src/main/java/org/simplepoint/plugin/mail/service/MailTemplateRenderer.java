package org.simplepoint.plugin.mail.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;
import org.simplepoint.plugin.mail.api.MailException;
import org.simplepoint.plugin.mail.api.model.MailContentType;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateVariableSpec;
import org.springframework.stereotype.Component;

/**
 * Renders Mustache-style {@code {{variable}}} mail templates with mandatory HTML escaping,
 * Jsoup HTML sanitization, email address RFC validation, and SMTP header injection prevention.
 */
@Component
public class MailTemplateRenderer {

  private static final Pattern PLACEHOLDER_PATTERN =
      Pattern.compile("\\{\\{\\s*([A-Za-z0-9_.-]+)\\s*\\}\\}");

  private static final Pattern EMAIL_PATTERN =
      Pattern.compile(
          "^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]{1,64}@"
              + "[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?"
              + "(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+$");

  private static final Pattern HEADER_NAME_PATTERN = Pattern.compile("^[A-Za-z0-9-]{1,64}$");

  private static final Set<String> RESERVED_HEADERS =
      Set.of(
          "from",
          "to",
          "cc",
          "bcc",
          "reply-to",
          "return-path",
          "sender",
          "subject",
          "date",
          "message-id",
          "mime-version",
          "content-type",
          "content-transfer-encoding",
          "received",
          "dkim-signature",
          "x-priority");

  private static final Safelist HTML_SAFELIST =
      Safelist.relaxed().addAttributes(":all", "style", "class");

  /**
   * Renders subject, HTML body, and plain-text body while escaping HTML variables, sanitizing
   * rendered HTML, and collecting unresolved placeholders and warnings.
   *
   * @param subjectTemplate subject template text
   * @param htmlBodyTemplate optional HTML body template
   * @param textBodyTemplate optional plain-text body template
   * @param contentType requested content type
   * @param variableSpecs declared template variable specs for defaults
   * @param suppliedVariables caller-provided variable values
   * @return rendered result with unresolved placeholders and warnings
   */
  public RenderedMailContent render(
      final String subjectTemplate,
      final String htmlBodyTemplate,
      final String textBodyTemplate,
      final MailContentType contentType,
      final List<MailTemplateVariableSpec> variableSpecs,
      final Map<String, Object> suppliedVariables) {
    Map<String, String> effectiveVariables = mergeVariables(variableSpecs, suppliedVariables);
    Set<String> unresolved = new LinkedHashSet<>();
    List<String> warnings = new ArrayList<>();

    final String renderedSubject =
        stripLineBreaks(interpolate(subjectTemplate, effectiveVariables, false, unresolved));

    String renderedHtml = null;
    if (htmlBodyTemplate != null && !htmlBodyTemplate.isBlank()) {
      String interpolatedHtml =
          interpolate(htmlBodyTemplate, effectiveVariables, true, unresolved);
      renderedHtml = sanitizeHtml(interpolatedHtml);
      if (renderedHtml.isBlank()) {
        warnings.add("HTML 正文经安全过滤后为空");
      }
    }

    String renderedText = null;
    if (textBodyTemplate != null && !textBodyTemplate.isBlank()) {
      renderedText = interpolate(textBodyTemplate, effectiveVariables, false, unresolved);
    }

    MailContentType effectiveType = resolveContentType(contentType, renderedHtml, renderedText);
    if (effectiveType == MailContentType.HTML && (renderedHtml == null || renderedHtml.isBlank())) {
      warnings.add("当前内容类型为 HTML，但 HTML 正文为空");
    }
    if (effectiveType == MailContentType.TEXT && (renderedText == null || renderedText.isBlank())) {
      warnings.add("当前内容类型为纯文本，但纯文本正文为空");
    }
    if (effectiveType == MailContentType.MULTIPART) {
      if (renderedHtml == null || renderedHtml.isBlank()) {
        warnings.add("当前内容类型为多部分邮件，但 HTML 正文为空");
      }
      if (renderedText == null || renderedText.isBlank()) {
        renderedText = renderedHtml == null ? null : Jsoup.parse(renderedHtml).text();
      }
    }

    if (!unresolved.isEmpty()) {
      warnings.add("存在未解析的模板变量: " + String.join(", ", unresolved));
    }

    return new RenderedMailContent(
        renderedSubject,
        renderedHtml,
        renderedText,
        effectiveType,
        List.copyOf(unresolved),
        List.copyOf(warnings));
  }

  /**
   * Sanitizes an HTML fragment using the relaxed safelist plus {@code style} and {@code class}
   * attributes to block active scripting and unsafe protocols.
   *
   * @param rawHtml raw HTML content
   * @return sanitized HTML content
   */
  public String sanitizeHtml(final String rawHtml) {
    if (rawHtml == null || rawHtml.isBlank()) {
      return "";
    }
    return Jsoup.clean(rawHtml, HTML_SAFELIST);
  }

  /**
   * Escapes special HTML characters in variable values prior to interpolation into HTML templates.
   *
   * @param value raw text value
   * @return HTML-escaped string
   */
  public String escapeHtml(final String value) {
    if (value == null || value.isEmpty()) {
      return "";
    }
    StringBuilder out = new StringBuilder(value.length() + 16);
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      switch (ch) {
        case '&' -> out.append("&amp;");
        case '<' -> out.append("&lt;");
        case '>' -> out.append("&gt;");
        case '"' -> out.append("&quot;");
        case '\'' -> out.append("&#39;");
        default -> out.append(ch);
      }
    }
    return out.toString();
  }

  /**
   * Validates and normalizes a single email address while rejecting CR/LF header injection.
   *
   * @param rawAddress candidate email address
   * @param fieldName diagnostic field label
   * @return trimmed valid email address
   */
  public String validateEmailAddress(final String rawAddress, final String fieldName) {
    if (rawAddress == null || rawAddress.isBlank()) {
      throw new MailException(
          400,
          "MAIL_INVALID_EMAIL",
          "mail.error.invalidEmail",
          fieldName + " 邮箱地址不能为空");
    }
    if (containsControlChars(rawAddress)) {
      throw new MailException(
          400,
          "MAIL_HEADER_INJECTION_BLOCKED",
          "mail.error.headerInjectionBlocked",
          fieldName + " 包含非法换行或控制字符");
    }
    String trimmed = rawAddress.trim();
    if (trimmed.length() > 254 || !EMAIL_PATTERN.matcher(trimmed).matches()) {
      throw new MailException(
          400,
          "MAIL_INVALID_EMAIL",
          "mail.error.invalidEmail",
          fieldName + " 邮箱地址格式无效: " + trimmed);
    }
    return trimmed;
  }

  /**
   * Validates, trims, and deduplicates a list of email addresses.
   *
   * @param addresses candidate email addresses
   * @param fieldName diagnostic field label
   * @param required whether at least one address is mandatory
   * @return immutable list of valid unique addresses
   */
  public List<String> validateEmailList(
      final List<String> addresses, final String fieldName, final boolean required) {
    if (addresses == null || addresses.isEmpty()) {
      if (required) {
        throw new MailException(
            400,
            "MAIL_RECIPIENTS_REQUIRED",
            "mail.error.recipientsRequired",
            fieldName + " 至少需要一个收件人邮箱");
      }
      return List.of();
    }
    Map<String, String> deduplicated = new LinkedHashMap<>();
    for (String entry : addresses) {
      String valid = validateEmailAddress(entry, fieldName);
      deduplicated.putIfAbsent(valid.toLowerCase(Locale.ROOT), valid);
    }
    if (required && deduplicated.isEmpty()) {
      throw new MailException(
          400,
          "MAIL_RECIPIENTS_REQUIRED",
          "mail.error.recipientsRequired",
          fieldName + " 至少需要一个收件人邮箱");
    }
    return List.copyOf(deduplicated.values());
  }

  /**
   * Validates custom SMTP headers, blocking reserved headers and CR/LF header injection.
   *
   * @param rawHeaders candidate headers
   * @return validated immutable map of safe headers
   */
  public Map<String, String> validateCustomHeaders(final Map<String, String> rawHeaders) {
    if (rawHeaders == null || rawHeaders.isEmpty()) {
      return Map.of();
    }
    Map<String, String> validated = new LinkedHashMap<>();
    for (Map.Entry<String, String> entry : rawHeaders.entrySet()) {
      String rawKey = entry.getKey();
      String rawValue = entry.getValue();
      if (rawKey == null || rawKey.isBlank()) {
        throw new MailException(
            400,
            "MAIL_INVALID_HEADER",
            "mail.error.invalidHeader",
            "自定义邮件头名称不能为空");
      }
      if (containsControlChars(rawKey) || (rawValue != null && containsControlChars(rawValue))) {
        throw new MailException(
            400,
            "MAIL_HEADER_INJECTION_BLOCKED",
            "mail.error.headerInjectionBlocked",
            "自定义邮件头包含非法换行或控制字符");
      }
      String key = rawKey.trim();
      if (!HEADER_NAME_PATTERN.matcher(key).matches()) {
        throw new MailException(
            400,
            "MAIL_INVALID_HEADER",
            "mail.error.invalidHeader",
            "自定义邮件头名称格式无效: " + key);
      }
      if (RESERVED_HEADERS.contains(key.toLowerCase(Locale.ROOT))) {
        throw new MailException(
            400,
            "MAIL_FORBIDDEN_HEADER",
            "mail.error.forbiddenHeader",
            "不允许覆盖受保护的系统邮件头: " + key);
      }
      String value = rawValue == null ? "" : rawValue.trim();
      if (value.length() > 500) {
        throw new MailException(
            400,
            "MAIL_INVALID_HEADER",
            "mail.error.invalidHeader",
            "自定义邮件头内容过长: " + key);
      }
      validated.put(key, value);
    }
    return Map.copyOf(validated);
  }

  /**
   * Rejects CR/LF/NUL control characters in header-bearing text fields (such as subject or display
   * name).
   *
   * @param value candidate text value
   * @param fieldName diagnostic field label
   */
  public void rejectControlChars(final String value, final String fieldName) {
    if (value != null && containsControlChars(value)) {
      throw new MailException(
          400,
          "MAIL_HEADER_INJECTION_BLOCKED",
          "mail.error.headerInjectionBlocked",
          fieldName + " 包含非法换行或控制字符");
    }
  }

  private Map<String, String> mergeVariables(
      final List<MailTemplateVariableSpec> specs, final Map<String, Object> supplied) {
    Map<String, String> merged = new LinkedHashMap<>();
    if (specs != null) {
      for (MailTemplateVariableSpec spec : specs) {
        if (spec != null
            && spec.name() != null
            && !spec.name().isBlank()
            && spec.defaultValue() != null) {
          merged.put(spec.name().trim(), spec.defaultValue());
        }
      }
    }
    if (supplied != null) {
      supplied.forEach(
          (key, value) -> {
            if (key != null && !key.isBlank() && value != null) {
              merged.put(key.trim(), String.valueOf(value));
            }
          });
    }
    return merged;
  }

  private String interpolate(
      final String template,
      final Map<String, String> variables,
      final boolean htmlEscape,
      final Set<String> unresolved) {
    if (template == null || template.isEmpty()) {
      return "";
    }
    Matcher matcher = PLACEHOLDER_PATTERN.matcher(template);
    StringBuilder out = new StringBuilder(template.length());
    while (matcher.find()) {
      String key = matcher.group(1);
      if (variables.containsKey(key)) {
        String rawValue = variables.get(key);
        String replacement = htmlEscape ? escapeHtml(rawValue) : rawValue;
        matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
      } else {
        unresolved.add(key);
        matcher.appendReplacement(out, Matcher.quoteReplacement(matcher.group(0)));
      }
    }
    matcher.appendTail(out);
    return out.toString();
  }

  private static MailContentType resolveContentType(
      final MailContentType requested, final String htmlBody, final String textBody) {
    if (requested != null) {
      return requested;
    }
    boolean hasHtml = htmlBody != null && !htmlBody.isBlank();
    boolean hasText = textBody != null && !textBody.isBlank();
    if (hasHtml && hasText) {
      return MailContentType.MULTIPART;
    }
    if (hasHtml) {
      return MailContentType.HTML;
    }
    return MailContentType.TEXT;
  }

  private static boolean containsControlChars(final String value) {
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      if (ch == '\r' || ch == '\n' || ch == '\0') {
        return true;
      }
    }
    return false;
  }

  private static String stripLineBreaks(final String value) {
    if (value == null) {
      return "";
    }
    return value.replace('\r', ' ').replace('\n', ' ').replace('\0', ' ').trim();
  }

  /**
   * Output of template rendering including resolved content type, unresolved keys, and warnings.
   *
   * @param subject rendered single-line subject
   * @param htmlBody rendered and sanitized HTML body (may be null)
   * @param textBody rendered plain-text body (may be null)
   * @param contentType effective content type
   * @param unresolvedVariables placeholder names lacking values
   * @param warnings non-fatal rendering warnings
   */
  public record RenderedMailContent(
      String subject,
      String htmlBody,
      String textBody,
      MailContentType contentType,
      List<String> unresolvedVariables,
      List<String> warnings) {}
}
