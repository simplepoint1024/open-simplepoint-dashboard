package org.simplepoint.plugin.contacts.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.contacts.api.ContactsDirectorySyncService;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectionTestResult;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorCapabilitiesView;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorInput;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorView;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectorySyncExecutionView;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectorySyncLogView;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for external enterprise directory sync connectors (WeCom / DingTalk / Feishu /
 * LDAP-AD) mounted under {@code /common/contacts/connectors}.
 */
@RestController
@RequestMapping("/contacts/connectors")
@Tag(
    name = "企业目录同步连接器",
    description = "管理企业微信、钉钉、飞书、LDAP/AD 外部企业通讯录连接器、连通性测试、Dry-Run 预览与同步历史")
public class ContactsDirectoryConnectorController {

  private static final String VIEW_AUTHORITY =
      "hasRole('Administrator') or hasAnyAuthority('contacts.manage',"
          + " 'contacts.connectors.view', 'contacts.connectors.manage')";

  private static final String MANAGE_AUTHORITY =
      "hasRole('Administrator') or hasAnyAuthority('contacts.manage', 'contacts.connectors.manage')";

  private final ContactsDirectorySyncService service;
  private final AnnotatedTableSchemaProvider schemas;

  /** Creates the connector controller without schema metadata generation. */
  public ContactsDirectoryConnectorController(final ContactsDirectorySyncService service) {
    this(service, null);
  }

  /** Creates the connector controller with platform table schema support. */
  @Autowired
  public ContactsDirectoryConnectorController(
      final ContactsDirectorySyncService service,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.service = service;
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Returns server-derived capabilities for directory connectors in the active workspace. */
  @GetMapping("/capabilities")
  @PreAuthorize(VIEW_AUTHORITY)
  @Operation(summary = "获取目录同步连接器权限与支持类型")
  public Response<DirectoryConnectorCapabilitiesView> capabilities() {
    return Response.okay(service.capabilities());
  }

  /** Queries tenant-owned directory connectors using DB-bounded pagination and column filters. */
  @GetMapping("/page")
  @PreAuthorize(VIEW_AUTHORITY)
  @Operation(summary = "分页查询企业目录同步连接器")
  public Response<Page<DirectoryConnectorView>> page(
      @RequestParam(required = false) final Map<String, String> filters, final Pageable pageable) {
    return Response.limit(
        service.queryConnectorsPage(filters, pageable), DirectoryConnectorView.class);
  }

  /** Returns platform table schema and capability-filtered actions for directory connectors. */
  @GetMapping("/page/schema")
  @PreAuthorize(VIEW_AUTHORITY)
  @Operation(summary = "查询目录同步连接器表格结构与操作权限")
  public Response<Map<String, Object>> pageSchema() {
    DirectoryConnectorCapabilitiesView capabilities = service.capabilities();
    return Response.okay(
        ContactsTableSchemaSupport.schema(
            schemas,
            DirectoryConnectorView.class,
            button -> allowConnectorButton(button.key(), capabilities)));
  }

  /** Returns one directory connector with masked credentials. */
  @GetMapping("/{id}")
  @PreAuthorize(VIEW_AUTHORITY)
  @Operation(summary = "查看企业目录同步连接器详情")
  public Response<DirectoryConnectorView> get(@PathVariable("id") final String id) {
    return Response.okay(service.getConnector(id));
  }

  /** Creates a new tenant-owned external directory connector. */
  @PostMapping
  @PreAuthorize(MANAGE_AUTHORITY)
  @Operation(summary = "新建企业目录同步连接器")
  public Response<DirectoryConnectorView> create(
      @RequestBody final DirectoryConnectorInput input) {
    return Response.okay(service.createConnector(input));
  }

  /** Updates an existing tenant-owned external directory connector. */
  @PutMapping("/{id}")
  @PreAuthorize(MANAGE_AUTHORITY)
  @Operation(summary = "更新企业目录同步连接器")
  public Response<DirectoryConnectorView> update(
      @PathVariable("id") final String id, @RequestBody final DirectoryConnectorInput input) {
    return Response.okay(service.updateConnector(id, input));
  }

  /** Soft-deletes a tenant-owned external directory connector. */
  @DeleteMapping("/{id}")
  @PreAuthorize(MANAGE_AUTHORITY)
  @Operation(summary = "删除企业目录同步连接器")
  public Response<Void> delete(@PathVariable("id") final String id) {
    service.deleteConnector(id);
    return Response.okay(null);
  }

  /** Executes a live connectivity test against the configured directory endpoint. */
  @PostMapping("/{id}/test")
  @PreAuthorize(MANAGE_AUTHORITY)
  @Operation(summary = "测试目录连接器连通性")
  public Response<DirectoryConnectionTestResult> testConnection(
      @PathVariable("id") final String id) {
    return Response.okay(service.testConnection(id));
  }

  /** Runs a non-mutating Dry-Run diff preview against existing external contacts. */
  @PostMapping("/{id}/preview")
  @PreAuthorize(MANAGE_AUTHORITY)
  @Operation(summary = "执行目录同步 Dry-Run 差异预览")
  public Response<DirectorySyncExecutionView> previewSync(@PathVariable("id") final String id) {
    return Response.okay(service.previewSync(id));
  }

  /** Executes directory synchronization according to the connector's configured mode. */
  @PostMapping("/{id}/sync")
  @PreAuthorize(MANAGE_AUTHORITY)
  @Operation(summary = "执行外部企业目录同步")
  public Response<DirectorySyncExecutionView> executeSync(@PathVariable("id") final String id) {
    return Response.okay(service.executeSync(id));
  }

  /** Pages tenant-owned directory sync logs with optional connectorId filtering. */
  @GetMapping("/logs/page")
  @PreAuthorize(VIEW_AUTHORITY)
  @Operation(summary = "分页查询目录同步历史记录")
  public Response<Page<DirectorySyncLogView>> logsPage(
      @RequestParam(name = "connectorId", required = false) final String connectorId,
      @RequestParam(required = false) final Map<String, String> filters,
      final Pageable pageable) {
    Map<String, String> sanitized = filters == null ? Map.of() : new LinkedHashMap<>(filters);
    if (sanitized instanceof LinkedHashMap<String, String> mutable) {
      mutable.remove("connectorId");
    }
    return Response.limit(
        service.querySyncLogsPage(connectorId, sanitized, pageable), DirectorySyncLogView.class);
  }

  /** Returns platform table schema for directory sync execution logs. */
  @GetMapping("/logs/page/schema")
  @PreAuthorize(VIEW_AUTHORITY)
  @Operation(summary = "查询目录同步历史表格结构")
  public Response<Map<String, Object>> logsPageSchema() {
    service.capabilities();
    return Response.okay(
        ContactsTableSchemaSupport.schema(schemas, DirectorySyncLogView.class, button -> false));
  }

  /** Pages sync execution logs scoped to a single directory connector. */
  @GetMapping("/{id}/logs/page")
  @PreAuthorize(VIEW_AUTHORITY)
  @Operation(summary = "分页查询单个连接器的目录同步历史")
  public Response<Page<DirectorySyncLogView>> connectorLogsPage(
      @PathVariable("id") final String id,
      @RequestParam(required = false) final Map<String, String> filters,
      final Pageable pageable) {
    return Response.limit(
        service.querySyncLogsPage(id, filters, pageable), DirectorySyncLogView.class);
  }

  private static boolean allowConnectorButton(
      final String key, final DirectoryConnectorCapabilitiesView capabilities) {
    return switch (key) {
      case "viewLogs" -> capabilities.canView();
      case "add", "edit", "testConnection", "previewSync", "executeSync", "delete" ->
          capabilities.canManage();
      default -> false;
    };
  }
}
