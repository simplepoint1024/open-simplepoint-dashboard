package org.simplepoint.plugin.mail.api.model;

import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.simplepoint.api.schema.DictionaryField;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.constants.Icons;
import org.simplepoint.core.enums.ButtonType;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.simplepoint.plugin.mail.api.constants.MailDictionaryCodes;
import org.springframework.core.annotation.Order;

/**
 * Pure transportable DTO records for mail account management, template authoring, manual dispatch,
 * system mail remoting, and message history views.
 */
public final class MailModels {

  private MailModels() {}

  private static <T> List<T> immutableList(final List<T> source) {
    return source == null ? List.of() : List.copyOf(source);
  }

  private static <V> Map<String, V> immutableNullableValueMap(final Map<String, V> source) {
    if (source == null || source.isEmpty()) {
      return Map.of();
    }
    Map<String, V> copy = new LinkedHashMap<>();
    source.forEach(
        (key, value) -> {
          if (key != null) {
            copy.put(key, value);
          }
        });
    return Collections.unmodifiableMap(copy);
  }

  /**
   * Administrative view of a configured SMTP mail account; never exposes the stored password.
   *
   * @param id account identifier
   * @param code unique logical account code
   * @param name display name
   * @param description optional description
   * @param protocol transport protocol (e.g. SMTP)
   * @param host SMTP host
   * @param port SMTP port
   * @param username SMTP authentication username
   * @param hasPassword whether an encrypted password is stored
   * @param fromAddress default sender email address
   * @param fromName optional sender display name
   * @param replyTo optional default reply-to address
   * @param securityMode transport security mode
   * @param authEnabled whether SMTP authentication is enabled
   * @param connectionTimeoutMs TCP connect timeout in milliseconds
   * @param readTimeoutMs socket read timeout in milliseconds
   * @param writeTimeoutMs socket write timeout in milliseconds
   * @param enabled whether the account is enabled
   * @param defaultAccount whether this account is the unique default sender
   * @param dailyLimit max outbound messages per UTC day (0 means unlimited)
   * @param extraProperties additional JavaMail properties
   * @param lastTestStatus last connectivity test status
   * @param lastTestMessage last connectivity test diagnostic message
   * @param lastTestedAt timestamp of last connectivity test
   * @param createdAt creation timestamp
   * @param updatedAt last update timestamp
   * @param createdBy creator user id
   * @param updatedBy last updater user id
   * @param version optimistic locking version
   */
  @Schema(title = "i18n:mail.accounts.title", description = "i18n:mail.accounts.subtitle")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "add",
        title = "i18n:mail.accounts.add",
        authority = "mail.accounts.manage",
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = 0,
        type = ButtonType.PRIMARY),
    @ButtonDeclaration(
        key = "edit",
        title = "i18n:mail.accounts.edit",
        authority = "mail.accounts.manage",
        icon = Icons.EDIT,
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1),
    @ButtonDeclaration(
        key = "setDefault",
        title = "i18n:mail.accounts.setDefault",
        authority = "mail.accounts.manage",
        icon = "StarOutlined",
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1),
    @ButtonDeclaration(
        key = "test",
        title = "i18n:mail.accounts.test",
        authority = "mail.accounts.test",
        icon = "ApiOutlined",
        sort = 3,
        argumentMinSize = 1,
        argumentMaxSize = 1),
    @ButtonDeclaration(
        key = "delete",
        title = "i18n:mail.accounts.delete",
        authority = "mail.accounts.manage",
        icon = Icons.MINUS_CIRCLE,
        sort = 4,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        danger = true,
        color = "danger")
  })
  @TableQuery(
      value = {
        @QueryField("code"),
        @QueryField("name"),
        @QueryField("host"),
        @QueryField("port"),
        @QueryField("securityMode"),
        @QueryField("username"),
        @QueryField("fromAddress"),
        @QueryField("defaultAccount"),
        @QueryField("enabled"),
        @QueryField("dailyLimit"),
        @QueryField("lastTestStatus"),
        @QueryField("lastTestedAt"),
        @QueryField("createdAt"),
        @QueryField("updatedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record MailAccountView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(1)
          @Schema(
              title = "i18n:mail.accounts.code",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String code,
      @Order(2)
          @Schema(
              title = "i18n:mail.accounts.name",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Order(15)
          @Schema(
              title = "i18n:mail.accounts.description",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String description,
      @Order(16)
          @Schema(
              title = "i18n:mail.accounts.protocol",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String protocol,
      @Order(3)
          @Schema(
              title = "i18n:mail.accounts.host",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String host,
      @Order(4)
          @Schema(
              title = "i18n:mail.accounts.port",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int port,
      @Order(11)
          @Schema(
              title = "i18n:mail.accounts.username",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          String username,
      @Order(17)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean hasPassword,
      @Order(6)
          @Schema(
              title = "i18n:mail.accounts.fromAddress",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String fromAddress,
      @Order(18)
          @Schema(
              title = "i18n:mail.accounts.fromName",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String fromName,
      @Order(19)
          @Schema(
              title = "i18n:mail.accounts.replyTo",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String replyTo,
      @Order(5)
          @DictionaryField(MailDictionaryCodes.ACCOUNT_SECURITY_MODE)
          @Schema(
              title = "i18n:mail.accounts.securityMode",
              allowableValues = {"STARTTLS", "SSL", "NONE"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          MailSecurityMode securityMode,
      @Order(20)
          @Schema(
              title = "i18n:mail.accounts.authEnabled",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean authEnabled,
      @Order(21)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          int connectionTimeoutMs,
      @Order(22)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          int readTimeoutMs,
      @Order(23)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          int writeTimeoutMs,
      @Order(8)
          @Schema(
              title = "i18n:mail.accounts.enabled",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean enabled,
      @Order(7)
          @Schema(
              title = "i18n:mail.accounts.defaultBadge",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean defaultAccount,
      @Order(9)
          @Schema(
              title = "i18n:mail.accounts.dailyLimit",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int dailyLimit,
      @Order(24)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Map<String, String> extraProperties,
      @Order(10)
          @DictionaryField(MailDictionaryCodes.ACCOUNT_TEST_STATUS)
          @Schema(
              title = "i18n:mail.accounts.lastTest",
              allowableValues = {"SUCCESS", "FAILED"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String lastTestStatus,
      @Order(25)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String lastTestMessage,
      @Order(12)
          @Schema(
              title = "i18n:mail.accounts.test",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          Instant lastTestedAt,
      @Order(13)
          @Schema(
              title = "i18n:mail.field.createdAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          Instant createdAt,
      @Order(14)
          @Schema(
              title = "i18n:tenant.resources.updatedAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant updatedAt,
      @Order(26)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String createdBy,
      @Order(27)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String updatedBy,
      @Order(28)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Long version) {

    /** Normalizes extra properties to an immutable map. */
    public MailAccountView {
      extraProperties = immutableNullableValueMap(extraProperties);
    }
  }

  /**
   * Safe sender-account option exposed to authorized SYSTEM, PLATFORM, and TENANT users without
   * leaking host, port, username, or secret credentials.
   *
   * @param id account identifier
   * @param code unique account code
   * @param name display name
   * @param fromAddress sender email address
   * @param fromName sender display name
   * @param defaultAccount whether this account is the default sender
   * @param enabled whether this account is enabled
   */
  public record MailAccountOption(
      String id,
      String code,
      String name,
      String fromAddress,
      String fromName,
      boolean defaultAccount,
      boolean enabled) {}

  /**
   * Command payload for creating or updating an SMTP mail account.
   *
   * @param code unique account code
   * @param name display name
   * @param description optional description
   * @param protocol transport protocol (defaults to SMTP)
   * @param host SMTP server host
   * @param port SMTP server port
   * @param username SMTP username
   * @param password plaintext password to encrypt (blank keeps existing on update)
   * @param clearPassword when true clears any stored password on update
   * @param fromAddress sender email address
   * @param fromName optional sender display name
   * @param replyTo optional default reply-to address
   * @param securityMode transport encryption mode
   * @param authEnabled whether SMTP auth is enabled
   * @param connectionTimeoutMs connect timeout ms
   * @param readTimeoutMs read timeout ms
   * @param writeTimeoutMs write timeout ms
   * @param enabled whether the account is enabled
   * @param defaultAccount whether to mark this account as the unique default
   * @param dailyLimit daily message limit (0 means unlimited)
   * @param extraProperties optional additional JavaMail properties
   */
  public record MailAccountUpsertRequest(
      String code,
      String name,
      String description,
      String protocol,
      String host,
      Integer port,
      String username,
      String password,
      Boolean clearPassword,
      String fromAddress,
      String fromName,
      String replyTo,
      MailSecurityMode securityMode,
      Boolean authEnabled,
      Integer connectionTimeoutMs,
      Integer readTimeoutMs,
      Integer writeTimeoutMs,
      Boolean enabled,
      Boolean defaultAccount,
      Integer dailyLimit,
      Map<String, String> extraProperties) {

    /** Normalizes optional extra properties. */
    public MailAccountUpsertRequest {
      extraProperties = immutableNullableValueMap(extraProperties);
    }
  }

  /**
   * Request to test SMTP connectivity or send a test email using a configured account.
   *
   * @param testRecipient recipient email address required when {@code sendTestMail} is true
   * @param sendTestMail whether to send a test message in addition to verifying SMTP connectivity
   */
  public record MailAccountTestRequest(String testRecipient, Boolean sendTestMail) {}

  /**
   * Result of an SMTP connectivity or test-mail verification check.
   *
   * @param success whether the test succeeded
   * @param message diagnostic summary message
   * @param messageId persisted message id when a test email was sent
   * @param testedAt timestamp of the test execution
   */
  public record MailAccountTestResult(
      boolean success, String message, String messageId, Instant testedAt) {}

  /**
   * Variable specification declared by a reusable mail template.
   *
   * @param name variable key referenced in {@code {{name}}} placeholders
   * @param label human-readable label
   * @param required whether a value is required when rendering
   * @param defaultValue optional fallback value
   * @param exampleValue optional example value for previews
   */
  public record MailTemplateVariableSpec(
      String name, String label, boolean required, String defaultValue, String exampleValue) {}

  /**
   * View of a mail template including scope ownership and caller editability hints.
   *
   * @param id template id
   * @param scopeType owning scope type
   * @param tenantId owning tenant id (null for SYSTEM and PLATFORM)
   * @param code logical template code
   * @param name display name
   * @param category template category (e.g. AUTH, SECURITY, NOTIFICATION, CUSTOM)
   * @param description optional description
   * @param subjectTemplate subject template text
   * @param htmlBodyTemplate HTML body template
   * @param textBodyTemplate plain-text body template
   * @param contentType body format
   * @param preferredAccountCode optional preferred sender account code
   * @param variables declared variable specifications
   * @param builtIn whether this is a platform built-in template
   * @param enabled whether this template is enabled
   * @param editable whether the active actor may modify this template
   * @param deletable whether the active actor may delete this template
   * @param createdAt creation timestamp
   * @param updatedAt last update timestamp
   * @param createdBy creator user id
   * @param updatedBy last updater user id
   * @param version optimistic locking version
   */
  @Schema(title = "i18n:mail.tab.templates", description = "i18n:mail.management.subtitle")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "add",
        title = "i18n:mail.action.newTemplate",
        authority = "mail.templates.manage",
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = 0,
        type = ButtonType.PRIMARY),
    @ButtonDeclaration(
        key = "edit",
        title = "i18n:mail.action.editTemplate",
        authority = "mail.templates.manage",
        icon = Icons.EDIT,
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1),
    @ButtonDeclaration(
        key = "preview",
        title = "i18n:mail.action.preview",
        authority = "mail.templates.view",
        icon = "EyeOutlined",
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1),
    @ButtonDeclaration(
        key = "delete",
        title = "i18n:table.button.delete",
        authority = "mail.templates.manage",
        icon = Icons.MINUS_CIRCLE,
        sort = 3,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        danger = true,
        color = "danger")
  })
  @TableQuery(
      value = {
        @QueryField("code"),
        @QueryField("name"),
        @QueryField("category"),
        @QueryField("scopeType"),
        @QueryField("builtIn"),
        @QueryField("enabled"),
        @QueryField("description"),
        @QueryField("preferredAccountCode"),
        @QueryField("createdAt"),
        @QueryField("updatedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record MailTemplateView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(4)
          @DictionaryField(MailDictionaryCodes.SCOPE_TYPE)
          @Schema(
              title = "i18n:mail.field.scope",
              allowableValues = {"SYSTEM", "PLATFORM", "TENANT"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          MailScopeType scopeType,
      @Order(11)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String tenantId,
      @Order(1)
          @Schema(
              title = "i18n:mail.field.templateCode",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String code,
      @Order(2)
          @Schema(
              title = "i18n:form.localized.value",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Order(3)
          @DictionaryField(MailDictionaryCodes.TEMPLATE_CATEGORY)
          @Schema(
              title = "i18n:mail.field.category",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String category,
      @Order(8)
          @Schema(
              title = "i18n:tenant.resources.description",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String description,
      @Order(12)
          @Schema(
              title = "i18n:mail.field.subject",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String subjectTemplate,
      @Order(13)
          @Schema(
              title = "i18n:mail.field.htmlBody",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String htmlBodyTemplate,
      @Order(14)
          @Schema(
              title = "i18n:mail.field.textBody",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String textBodyTemplate,
      @Order(15)
          @DictionaryField(MailDictionaryCodes.TEMPLATE_CONTENT_TYPE)
          @Schema(
              title = "i18n:mail.field.contentType",
              allowableValues = {"HTML", "TEXT", "MULTIPART"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          MailContentType contentType,
      @Order(6)
          @Schema(
              title = "i18n:mail.field.preferredAccount",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String preferredAccountCode,
      @Order(16)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          List<MailTemplateVariableSpec> variables,
      @Order(5)
          @Schema(
              title = "i18n:mail.field.builtIn",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean builtIn,
      @Order(7)
          @Schema(
              title = "i18n:mail.accounts.enabled",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean enabled,
      @Order(17)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean editable,
      @Order(18)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean deletable,
      @Order(10)
          @Schema(
              title = "i18n:mail.field.createdAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          Instant createdAt,
      @Order(9)
          @Schema(
              title = "i18n:tenant.resources.updatedAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant updatedAt,
      @Order(19)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String createdBy,
      @Order(20)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String updatedBy,
      @Order(21)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Long version) {

    /** Normalizes variable list to an immutable copy. */
    public MailTemplateView {
      variables = immutableList(variables);
    }
  }

  /**
   * Command payload for creating or updating a mail template.
   *
   * @param code logical template code
   * @param name display name
   * @param category category label (defaults to CUSTOM)
   * @param description optional description
   * @param subjectTemplate subject template
   * @param htmlBodyTemplate HTML body template
   * @param textBodyTemplate plain-text body template
   * @param contentType content type (defaults to HTML)
   * @param preferredAccountCode optional preferred sender account code
   * @param variables variable specifications
   * @param enabled whether enabled (defaults to true)
   */
  public record MailTemplateUpsertRequest(
      String code,
      String name,
      String category,
      String description,
      String subjectTemplate,
      String htmlBodyTemplate,
      String textBodyTemplate,
      MailContentType contentType,
      String preferredAccountCode,
      List<MailTemplateVariableSpec> variables,
      Boolean enabled) {

    /** Normalizes variable list to an immutable copy. */
    public MailTemplateUpsertRequest {
      variables = immutableList(variables);
    }
  }

  /**
   * Request to render a live preview of an existing or unsaved mail template.
   *
   * @param templateId optional existing template id
   * @param templateCode optional existing template code
   * @param subjectTemplate optional inline subject template override
   * @param htmlBodyTemplate optional inline HTML body template override
   * @param textBodyTemplate optional inline text body template override
   * @param contentType optional content type override
   * @param accountCode optional explicit account code to resolve sender metadata
   * @param variables variable values for placeholder interpolation
   */
  public record MailTemplatePreviewRequest(
      String templateId,
      String templateCode,
      String subjectTemplate,
      String htmlBodyTemplate,
      String textBodyTemplate,
      MailContentType contentType,
      String accountCode,
      Map<String, Object> variables) {

    /** Normalizes variables map. */
    public MailTemplatePreviewRequest {
      variables = immutableNullableValueMap(variables);
    }
  }

  /**
   * Attachment descriptor referencing an object stored in object storage.
   *
   * @param storageObjectId object storage record id
   * @param fileName attachment filename
   * @param contentType MIME content type
   * @param sizeBytes file size in bytes
   */
  public record MailAttachmentSpec(
      String storageObjectId, String fileName, String contentType, Long sizeBytes) {}

  /**
   * Interactive manual email compose and send request.
   *
   * @param accountCode optional explicit account code (defaults to template preferred or default)
   * @param templateCode optional template code
   * @param templateVariables template interpolation values
   * @param to primary recipients (required)
   * @param cc carbon-copy recipients
   * @param bcc blind carbon-copy recipients
   * @param replyTo optional reply-to address override
   * @param subject optional subject (overrides template subject if non-blank)
   * @param htmlBody optional HTML body (overrides template HTML if non-blank)
   * @param textBody optional text body (overrides template text if non-blank)
   * @param contentType optional content type
   * @param attachments optional object-storage attachments
   * @param customHeaders optional safe custom SMTP headers
   * @param priority optional delivery priority
   * @param triggerKey optional caller-defined business trigger tag
   * @param correlationId optional caller-defined correlation identifier
   */
  public record MailSendRequest(
      String accountCode,
      String templateCode,
      Map<String, Object> templateVariables,
      List<String> to,
      List<String> cc,
      List<String> bcc,
      String replyTo,
      String subject,
      String htmlBody,
      String textBody,
      MailContentType contentType,
      List<MailAttachmentSpec> attachments,
      Map<String, String> customHeaders,
      MailPriority priority,
      String triggerKey,
      String correlationId) {

    /** Normalizes collections and maps. */
    public MailSendRequest {
      templateVariables = immutableNullableValueMap(templateVariables);
      to = immutableList(to);
      cc = immutableList(cc);
      bcc = immutableList(bcc);
      attachments = immutableList(attachments);
      customHeaders = immutableNullableValueMap(customHeaders);
    }
  }

  /**
   * Request to preview a composed email before manual sending.
   *
   * @param accountCode optional explicit account code
   * @param templateCode optional template code
   * @param templateVariables template interpolation values
   * @param subject optional subject override
   * @param htmlBody optional HTML body override
   * @param textBody optional text body override
   * @param contentType optional content type
   */
  public record MailPreviewRequest(
      String accountCode,
      String templateCode,
      Map<String, Object> templateVariables,
      String subject,
      String htmlBody,
      String textBody,
      MailContentType contentType) {

    /** Normalizes template variables map. */
    public MailPreviewRequest {
      templateVariables = immutableNullableValueMap(templateVariables);
    }
  }

  /**
   * Rendered email preview response including resolved sender metadata and warnings.
   *
   * @param subject rendered subject
   * @param htmlBody rendered and sanitized HTML body
   * @param textBody rendered plain-text body
   * @param contentType effective content type
   * @param resolvedAccountCode resolved sender account code
   * @param resolvedAccountName resolved sender account display name
   * @param resolvedFromAddress resolved sender email address
   * @param resolvedFromName resolved sender display name
   * @param unresolvedVariables placeholder keys that had no supplied or default value
   * @param warnings non-fatal preview warnings
   */
  public record MailPreviewResponse(
      String subject,
      String htmlBody,
      String textBody,
      MailContentType contentType,
      String resolvedAccountCode,
      String resolvedAccountName,
      String resolvedFromAddress,
      String resolvedFromName,
      List<String> unresolvedVariables,
      List<String> warnings) {

    /** Normalizes lists to immutable copies. */
    public MailPreviewResponse {
      unresolvedVariables = immutableList(unresolvedVariables);
      warnings = immutableList(warnings);
    }
  }

  /**
   * Detailed view of a persisted mail message record.
   *
   * @param id message identifier
   * @param scopeType owning scope type
   * @param tenantId owning tenant id (null for SYSTEM/PLATFORM)
   * @param accountId sender account id
   * @param accountCode sender account code
   * @param accountName sender account display name
   * @param sendSource SYSTEM or MANUAL dispatch origin
   * @param triggerKey business trigger identifier
   * @param templateCode template code used if any
   * @param fromAddress resolved sender email address
   * @param fromName resolved sender display name
   * @param to primary recipients
   * @param cc carbon-copy recipients
   * @param bcc blind carbon-copy recipients
   * @param replyTo reply-to address
   * @param subject rendered subject
   * @param htmlBody rendered HTML body
   * @param textBody rendered plain-text body
   * @param contentType content type
   * @param attachments attachment metadata list
   * @param customHeaders custom headers map
   * @param priority message priority
   * @param status delivery status
   * @param retryCount number of resend retries performed
   * @param providerMessageId SMTP provider message id
   * @param errorCode diagnostic error code when failed
   * @param errorMessage diagnostic error message when failed
   * @param sentAt delivery completion timestamp
   * @param operatorId initiating user or system identifier
   * @param operatorName initiating operator display name
   * @param correlationId caller-supplied correlation identifier
   * @param createdAt creation timestamp
   * @param updatedAt last update timestamp
   */
  @Schema(title = "i18n:mail.tab.messages", description = "i18n:mail.management.subtitle")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "compose",
        title = "i18n:mail.action.compose",
        authority = "mail.messages.send",
        icon = "SendOutlined",
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = 1,
        type = ButtonType.PRIMARY),
    @ButtonDeclaration(
        key = "detail",
        title = "i18n:mail.action.viewDetail",
        authority = "mail.messages.view",
        icon = "EyeOutlined",
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1),
    @ButtonDeclaration(
        key = "resend",
        title = "i18n:mail.action.resend",
        authority = "mail.messages.send",
        icon = "ReloadOutlined",
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1)
  })
  @TableQuery(
      value = {
        @QueryField("sendSource"),
        @QueryField("status"),
        @QueryField("subject"),
        @QueryField("accountCode"),
        @QueryField("fromAddress"),
        @QueryField("templateCode"),
        @QueryField("scopeType"),
        @QueryField("operatorName"),
        @QueryField("triggerKey"),
        @QueryField("sentAt"),
        @QueryField("createdAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record MailMessageView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(7)
          @DictionaryField(MailDictionaryCodes.SCOPE_TYPE)
          @Schema(
              title = "i18n:mail.field.scope",
              allowableValues = {"SYSTEM", "PLATFORM", "TENANT"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          MailScopeType scopeType,
      @Order(13)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String tenantId,
      @Order(14)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String accountId,
      @Order(3)
          @Schema(
              title = "i18n:mail.accounts.code",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String accountCode,
      @Order(15)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String accountName,
      @Order(6)
          @DictionaryField(MailDictionaryCodes.MESSAGE_SOURCE)
          @Schema(
              title = "i18n:mail.field.sendSource",
              allowableValues = {"SYSTEM", "MANUAL"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          MailSendSource sendSource,
      @Order(12)
          @Schema(
              title = "i18n:mail.field.triggerKey",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          String triggerKey,
      @Order(5)
          @Schema(
              title = "i18n:mail.field.templateCode",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String templateCode,
      @Order(4)
          @Schema(
              title = "i18n:mail.accounts.fromAddress",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String fromAddress,
      @Order(16)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String fromName,
      @Order(2)
          @Schema(
              title = "i18n:mail.field.recipients",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          List<String> to,
      @Order(17)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          List<String> cc,
      @Order(18)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          List<String> bcc,
      @Order(19)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String replyTo,
      @Order(1)
          @Schema(
              title = "i18n:mail.field.subject",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String subject,
      @Order(20)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String htmlBody,
      @Order(21)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String textBody,
      @Order(22)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          MailContentType contentType,
      @Order(23)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          List<MailAttachmentSpec> attachments,
      @Order(24)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Map<String, String> customHeaders,
      @Order(25)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          MailPriority priority,
      @Order(8)
          @DictionaryField(MailDictionaryCodes.MESSAGE_STATUS)
          @Schema(
              title = "i18n:mail.field.status",
              allowableValues = {"PENDING", "SENDING", "SENT", "FAILED", "CANCELLED"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          MailMessageStatus status,
      @Order(26)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          int retryCount,
      @Order(27)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String providerMessageId,
      @Order(28)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String errorCode,
      @Order(29)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String errorMessage,
      @Order(10)
          @Schema(
              title = "i18n:mail.field.sentAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant sentAt,
      @Order(30)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String operatorId,
      @Order(9)
          @Schema(
              title = "i18n:mail.field.operator",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String operatorName,
      @Order(31)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String correlationId,
      @Order(11)
          @Schema(
              title = "i18n:mail.field.createdAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          Instant createdAt,
      @Order(32)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Instant updatedAt) {

    /** Normalizes collections and maps. */
    public MailMessageView {
      to = immutableList(to);
      cc = immutableList(cc);
      bcc = immutableList(bcc);
      attachments = immutableList(attachments);
      customHeaders = immutableNullableValueMap(customHeaders);
    }
  }

  /**
   * Paginated mail message history slice.
   *
   * @param content message records on the current page
   * @param page zero-based page index
   * @param size page size
   * @param totalElements total matching records
   * @param totalPages total pages
   */
  public record MailMessagePageView(
      List<MailMessageView> content, int page, int size, long totalElements, int totalPages) {

    /** Normalizes content list to an immutable copy. */
    public MailMessagePageView {
      content = immutableList(content);
    }
  }

  /**
   * Scope-aware outbound mail delivery statistics and global mail readiness summary.
   *
   * @param totalCount total messages visible in active scope
   * @param sentCount sent messages in active scope
   * @param failedCount failed messages in active scope
   * @param pendingCount pending or sending messages in active scope
   * @param systemCount system-dispatched messages in active scope
   * @param manualCount manually-dispatched messages in active scope
   * @param enabledAccountCount count of enabled SMTP accounts
   * @param defaultAccountCode code of the active default account (null if none)
   * @param mailConfigured whether outbound mail is ready to send
   */
  public record MailStatisticsView(
      long totalCount,
      long sentCount,
      long failedCount,
      long pendingCount,
      long systemCount,
      long manualCount,
      long enabledAccountCount,
      String defaultAccountCode,
      boolean mailConfigured) {}

  /**
   * Availability status returned to remote callers checking outbound mail readiness.
   *
   * @param configured whether the requested or default account is available
   * @param accountCode resolved account code
   * @param accountName resolved account name
   * @param fromAddress resolved sender email address
   * @param reason unavailability reason code when {@code configured} is false
   */
  public record MailAvailabilityView(
      boolean configured,
      String accountCode,
      String accountName,
      String fromAddress,
      String reason) {}

  /**
   * Pure transportable request sent over {@link org.simplepoint.plugin.mail.api.service.MailDispatchContract}
   * by platform/system modules to dispatch automated emails.
   *
   * @param accountCode optional explicit account code
   * @param templateCode optional template code
   * @param templateVariables template interpolation variables
   * @param to primary recipients (required)
   * @param cc carbon-copy recipients
   * @param bcc blind carbon-copy recipients
   * @param replyTo optional reply-to address
   * @param subject optional subject override
   * @param htmlBody optional HTML body override
   * @param textBody optional plain-text body override
   * @param contentType optional content type
   * @param priority optional delivery priority
   * @param triggerKey automated trigger identifier (e.g. {@code auth.email_login_code})
   * @param correlationId optional tracing/correlation id
   * @param tenantId optional tenant id when the system email belongs to a tenant workflow
   */
  public record SystemMailDispatchRequest(
      String accountCode,
      String templateCode,
      Map<String, Object> templateVariables,
      List<String> to,
      List<String> cc,
      List<String> bcc,
      String replyTo,
      String subject,
      String htmlBody,
      String textBody,
      MailContentType contentType,
      MailPriority priority,
      String triggerKey,
      String correlationId,
      String tenantId) {

    /** Normalizes collections and maps. */
    public SystemMailDispatchRequest {
      templateVariables = immutableNullableValueMap(templateVariables);
      to = immutableList(to);
      cc = immutableList(cc);
      bcc = immutableList(bcc);
    }
  }

  /**
   * Result returned after a system mail dispatch attempt.
   *
   * @param messageId persisted message record id
   * @param status delivery status
   * @param accountCode account code used for dispatch
   * @param providerMessageId SMTP provider message id if sent
   * @param errorCode diagnostic error code if failed
   * @param errorMessage diagnostic error message if failed
   * @param sentAt delivery completion timestamp if sent
   */
  public record MailSendResult(
      String messageId,
      MailMessageStatus status,
      String accountCode,
      String providerMessageId,
      String errorCode,
      String errorMessage,
      Instant sentAt) {}
}
