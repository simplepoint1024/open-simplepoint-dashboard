package org.simplepoint.plugin.contacts.api;

import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.constants.Icons;
import org.simplepoint.core.enums.ButtonType;
import org.simplepoint.core.enums.ButtonVariantTypes;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.springframework.core.annotation.Order;

/** Public transport and SPI models for external enterprise directory sync connectors. */
public final class DirectorySyncModels {

  private DirectorySyncModels() {}

  /** Supported external enterprise directory connector types. */
  public enum DirectoryConnectorType {
    WECOM,
    DINGTALK,
    FEISHU,
    LDAP
  }

  /** Supported synchronization execution modes. */
  public enum DirectorySyncMode {
    DRY_RUN,
    MERGE_EXTERNAL_CONTACTS
  }

  /** Sync run terminal status. */
  public enum DirectorySyncStatus {
    SUCCEEDED,
    FAILED
  }

  /** Server-derived capabilities for directory connector management in the current workspace. */
  public record DirectoryConnectorCapabilitiesView(
      String scopeType,
      String tenantId,
      boolean canView,
      boolean canManage,
      List<DirectoryConnectorType> supportedTypes) {}

  /** Administrative list and detail view for a directory connector (secret always masked). */
  @Schema(
      title = "i18n:contacts.connectors.title",
      description = "i18n:contacts.connectors.description")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "add",
        title = "i18n:contacts.connectors.action.create",
        authority = "contacts.manage",
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.PRIMARY,
        variant = ButtonVariantTypes.SOLID),
    @ButtonDeclaration(
        key = "edit",
        title = "i18n:contacts.connectors.action.edit",
        authority = "contacts.manage",
        icon = Icons.EDIT,
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "testConnection",
        title = "i18n:contacts.connectors.action.test",
        authority = "contacts.manage",
        icon = "ApiOutlined",
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "previewSync",
        title = "i18n:contacts.connectors.action.preview",
        authority = "contacts.manage",
        icon = "EyeOutlined",
        sort = 3,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "executeSync",
        title = "i18n:contacts.connectors.action.sync",
        authority = "contacts.manage",
        icon = "SyncOutlined",
        sort = 4,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "viewLogs",
        title = "i18n:contacts.connectors.action.logs",
        authority = "contacts.connectors.view",
        icon = "HistoryOutlined",
        sort = 5,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "delete",
        title = "i18n:contacts.connectors.action.delete",
        authority = "contacts.manage",
        icon = Icons.MINUS_CIRCLE,
        sort = 6,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        danger = true,
        color = "danger",
        type = ButtonType.DEFAULT)
  })
  @TableQuery(
      value = {
        @QueryField("code"),
        @QueryField("name"),
        @QueryField("connectorType"),
        @QueryField("endpointUrl"),
        @QueryField("corpOrTenantId"),
        @QueryField("syncMode"),
        @QueryField("enabled"),
        @QueryField("lastSyncAt"),
        @QueryField("lastSyncStatus"),
        @QueryField("createdAt"),
        @QueryField("updatedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record DirectoryConnectorView(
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
              title = "i18n:contacts.connectors.field.code",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String code,
      @Order(2)
          @Schema(
              title = "i18n:contacts.connectors.field.name",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Order(3)
          @Schema(
              title = "i18n:contacts.connectors.field.type",
              allowableValues = {"WECOM", "DINGTALK", "FEISHU", "LDAP"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          DirectoryConnectorType connectorType,
      @Order(4)
          @Schema(
              title = "i18n:contacts.connectors.field.endpointUrl",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String endpointUrl,
      @Order(5)
          @Schema(
              title = "i18n:contacts.connectors.field.corpOrTenantId",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String corpOrTenantId,
      @Order(12)
          @Schema(
              title = "i18n:contacts.connectors.field.appKeyOrBindDn",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String appKeyOrBindDn,
      @Order(13)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean secretConfigured,
      @Order(14)
          @Schema(
              title = "i18n:contacts.connectors.field.secretPreview",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String secretPreview,
      @Order(15)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String baseDn,
      @Order(16)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String userFilter,
      @Order(17)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String deptFilter,
      @Order(18)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String fieldMappingJson,
      @Order(6)
          @Schema(
              title = "i18n:contacts.connectors.field.syncMode",
              allowableValues = {"DRY_RUN", "MERGE_EXTERNAL_CONTACTS"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          DirectorySyncMode syncMode,
      @Order(7)
          @Schema(
              title = "i18n:contacts.connectors.field.enabled",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean enabled,
      @Order(8)
          @Schema(
              title = "i18n:contacts.connectors.field.lastSyncStatus",
              allowableValues = {"SUCCEEDED", "FAILED"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          DirectorySyncStatus lastSyncStatus,
      @Order(9)
          @Schema(
              title = "i18n:contacts.connectors.field.lastSyncAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant lastSyncAt,
      @Order(10)
          @Schema(
              title = "i18n:contacts.connectors.field.lastSyncSummary",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String lastSyncSummary,
      @Order(11)
          @Schema(
              title = "i18n:tenant.resources.createdAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant createdAt,
      @Order(19)
          @Schema(
              title = "i18n:tenant.resources.updatedAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Instant updatedAt) {}

  /** Input payload for creating or updating an external directory connector. */
  public record DirectoryConnectorInput(
      String code,
      String name,
      DirectoryConnectorType connectorType,
      String endpointUrl,
      String corpOrTenantId,
      String appKeyOrBindDn,
      String secret,
      String baseDn,
      String userFilter,
      String deptFilter,
      String fieldMappingJson,
      DirectorySyncMode syncMode,
      Boolean enabled) {}

  /** Sync history row view. */
  @Schema(
      title = "i18n:contacts.connectors.logs.title",
      description = "i18n:contacts.connectors.logs.description")
  @TableQuery(
      value = {
        @QueryField("connectorId"),
        @QueryField("connectorType"),
        @QueryField("mode"),
        @QueryField("status"),
        @QueryField("departmentsFetched"),
        @QueryField("usersFetched"),
        @QueryField("createdCount"),
        @QueryField("updatedCount"),
        @QueryField("skippedCount"),
        @QueryField("startedAt"),
        @QueryField("finishedAt"),
        @QueryField("operatorId")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record DirectorySyncLogView(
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
              title = "i18n:contacts.connectors.logs.connectorId",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String connectorId,
      @Order(2)
          @Schema(
              title = "i18n:contacts.connectors.field.type",
              allowableValues = {"WECOM", "DINGTALK", "FEISHU", "LDAP"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          DirectoryConnectorType connectorType,
      @Order(3)
          @Schema(
              title = "i18n:contacts.connectors.field.syncMode",
              allowableValues = {"DRY_RUN", "MERGE_EXTERNAL_CONTACTS"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          DirectorySyncMode mode,
      @Order(4)
          @Schema(
              title = "i18n:contacts.connectors.logs.status",
              allowableValues = {"SUCCEEDED", "FAILED"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          DirectorySyncStatus status,
      @Order(5)
          @Schema(
              title = "i18n:contacts.connectors.logs.departmentsFetched",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int departmentsFetched,
      @Order(6)
          @Schema(
              title = "i18n:contacts.connectors.logs.usersFetched",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int usersFetched,
      @Order(7)
          @Schema(
              title = "i18n:contacts.connectors.logs.createdCount",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int createdCount,
      @Order(8)
          @Schema(
              title = "i18n:contacts.connectors.logs.updatedCount",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int updatedCount,
      @Order(9)
          @Schema(
              title = "i18n:contacts.connectors.logs.skippedCount",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int skippedCount,
      @Order(13)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String diffPreviewJson,
      @Order(10)
          @Schema(
              title = "i18n:contacts.connectors.logs.errorMessage",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String errorMessage,
      @Order(11)
          @Schema(
              title = "i18n:contacts.connectors.logs.startedAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant startedAt,
      @Order(12)
          @Schema(
              title = "i18n:contacts.connectors.logs.finishedAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant finishedAt,
      @Order(14)
          @Schema(
              title = "i18n:contacts.connectors.logs.operatorId",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String operatorId) {}

  /** Result of testing connectivity against an external directory provider. */
  public record DirectoryConnectionTestResult(
      String connectorId,
      DirectoryConnectorType connectorType,
      boolean reachable,
      long latencyMillis,
      int departmentsSampled,
      int usersSampled,
      String message,
      Instant testedAt) {}

  /** Normalized external department node fetched from a remote directory provider. */
  public record DirectoryDepartmentRecord(
      String externalId, String name, String parentExternalId, Integer sortOrder) {}

  /** Normalized external user record fetched from a remote directory provider. */
  public record DirectoryUserRecord(
      String externalId,
      String name,
      String departmentId,
      String departmentName,
      String jobTitle,
      String phone,
      String email,
      String employeeNo,
      boolean active) {}

  /** Aggregated remote fetch snapshot from one external directory provider. */
  public record DirectoryFetchResult(
      List<DirectoryDepartmentRecord> departments, List<DirectoryUserRecord> users) {}

  /** One diff item shown in dry-run preview or sync audit logs. */
  public record DirectorySyncDiffItem(
      String action,
      String externalKey,
      String name,
      String department,
      String phone,
      String email,
      List<String> changedFields) {}

  /** Detailed result returned from a preview or live synchronization execution. */
  public record DirectorySyncExecutionView(
      String logId,
      String connectorId,
      DirectoryConnectorType connectorType,
      DirectorySyncMode mode,
      DirectorySyncStatus status,
      int departmentsFetched,
      int usersFetched,
      int createdCount,
      int updatedCount,
      int skippedCount,
      List<DirectorySyncDiffItem> diffPreview,
      String errorMessage,
      Instant startedAt,
      Instant finishedAt) {}

  /** Decrypted runtime configuration passed strictly in memory to an SPI connector. */
  public record DirectoryConnectorRuntimeConfig(
      String connectorId,
      String tenantId,
      String code,
      String name,
      DirectoryConnectorType connectorType,
      String endpointUrl,
      String corpOrTenantId,
      String appKeyOrBindDn,
      String secret,
      String baseDn,
      String userFilter,
      String deptFilter,
      Map<String, String> fieldMapping) {}
}
