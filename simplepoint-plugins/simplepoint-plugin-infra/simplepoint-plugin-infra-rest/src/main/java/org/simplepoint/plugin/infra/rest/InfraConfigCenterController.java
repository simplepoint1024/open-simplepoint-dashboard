package org.simplepoint.plugin.infra.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigDiffView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigItemDetailView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigItemSummaryView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigRevisionView;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraCapabilitiesView;
import org.simplepoint.plugin.infra.api.model.InfraModels.RefreshConfigRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.RefreshConfigResult;
import org.simplepoint.plugin.infra.api.model.InfraModels.RollbackConfigRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.SaveConfigItemRequest;
import org.simplepoint.plugin.infra.api.service.InfraConfigCenterService;
import org.simplepoint.plugin.infra.api.service.InfraProviderConfigService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Unified 3-dimensional ({@code namespace / group / dataId}) configuration center management APIs
 * with syntax validation, secret masking, version history, line-level Diff, and audited rollback.
 */
@RestController
@RequestMapping("/infra/config")
@Tag(name = "配置中心管理", description = "统一多中间件配置中心条目浏览、语法校验发布、敏感脱敏、版本对比与受审计回滚")
public class InfraConfigCenterController {

  private final InfraConfigCenterService configCenterService;
  private final InfraProviderConfigService providerConfigService;
  private final AnnotatedTableSchemaProvider schemas;

  /** Test helper constructor without a schema provider. */
  public InfraConfigCenterController(
      final InfraConfigCenterService configCenterService,
      final InfraProviderConfigService providerConfigService) {
    this(configCenterService, providerConfigService, null);
  }

  /** Creates the configuration center controller. */
  @Autowired
  public InfraConfigCenterController(
      final InfraConfigCenterService configCenterService,
      final InfraProviderConfigService providerConfigService,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.configCenterService = configCenterService;
    this.providerConfigService = providerConfigService;
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Server-paginated config items query. */
  @GetMapping("/items")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.config.view')")
  @Operation(summary = "分页查询配置中心条目")
  public Response<Page<ConfigItemSummaryView>> queryItems(
      @RequestParam(value = "providerCode", required = false) final String providerCode,
      @RequestParam(value = "namespace", required = false) final String namespace,
      @RequestParam(value = "groupName", required = false) final String groupName,
      @RequestParam final Map<String, String> params,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    Map<String, String> filters = new LinkedHashMap<>(params);
    filters.keySet().removeAll(Set.of("providerCode", "namespace", "groupName"));
    return Response.limit(
        configCenterService.queryItems(providerCode, namespace, groupName, filters, pageable),
        ConfigItemSummaryView.class);
  }

  /** Platform table schema and capability-filtered actions for config items. */
  @GetMapping("/items/schema")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.config.view')")
  @Operation(summary = "查询配置中心表格 Schema 与操作权限")
  public Response<Map<String, Object>> itemsSchema() {
    InfraCapabilitiesView caps = providerConfigService.capabilities();
    if (!caps.canViewConfig()) {
      throw new AccessDeniedException("缺少配置中心查看权限");
    }
    List<Map<String, Object>> buttons = new ArrayList<>();
    if (caps.canEditConfig()) {
      buttons.add(
          InfraTableSchemaSupport.button(
              "add", "i18n:infra.config.action.create", "PlusOutlined", "primary", "infra.config.edit", 1));
      buttons.add(
          InfraTableSchemaSupport.button(
              "edit", "i18n:table.button.edit", "EditOutlined", "default", "infra.config.edit", 2));
    }
    buttons.add(
        InfraTableSchemaSupport.button(
            "history", "i18n:infra.config.action.history", "HistoryOutlined", "default", "infra.config.view", 3));
    if (caps.canRefreshConfig()) {
      buttons.add(
          InfraTableSchemaSupport.button(
              "refresh", "i18n:infra.config.action.refresh", "SyncOutlined", "default", "infra.config.refresh", 4));
    }
    if (caps.canDeleteConfig()) {
      buttons.add(
          InfraTableSchemaSupport.button(
              "delete", "i18n:table.button.delete", "DeleteOutlined", "default", "infra.config.delete", 5));
    }
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(InfraTableSchemaSupport.schema(schemas, ConfigItemSummaryView.class, buttons)));
  }

  /** Reads one configuration entry detail (with automatic sensitive key masking). */
  @GetMapping("/item")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.config.view')")
  @Operation(summary = "查询配置条目详情（支持敏感字段自动脱敏）")
  public Response<ConfigItemDetailView> getItem(
      @RequestParam(value = "providerCode", required = false) final String providerCode,
      @RequestParam("namespace") final String namespace,
      @RequestParam("groupName") final String groupName,
      @RequestParam("dataId") final String dataId,
      @RequestParam(value = "revealSecrets", defaultValue = "false") final boolean revealSecrets) {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(
                configCenterService.getItem(
                    providerCode, namespace, groupName, dataId, revealSecrets)));
  }

  /** Creates or updates a configuration entry after syntax validation and revision persistence. */
  @PutMapping("/item")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.config.edit')")
  @Operation(summary = "发布或更新配置条目（自动校验语法并记录不可变版本）")
  public Response<ConfigItemDetailView> saveItem(
      @RequestBody final SaveConfigItemRequest request) {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(configCenterService.saveItem(request)));
  }

  /** Deletes a configuration entry with mandatory audit reason. */
  @DeleteMapping("/item")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.config.delete')")
  @Operation(summary = "受审计删除配置条目")
  public Response<Map<String, Object>> deleteItem(
      @RequestParam(value = "providerCode", required = false) final String providerCode,
      @RequestParam("namespace") final String namespace,
      @RequestParam("groupName") final String groupName,
      @RequestParam("dataId") final String dataId,
      @RequestParam("reason") final String reason) {
    configCenterService.deleteItem(providerCode, namespace, groupName, dataId, reason);
    return Response.okay(Map.of("deleted", true, "dataId", dataId));
  }

  /** Lists historical versions of a configuration entry. */
  @GetMapping("/revisions")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.config.view')")
  @Operation(summary = "查询配置条目历史版本列表")
  public Response<List<ConfigRevisionView>> revisions(
      @RequestParam(value = "providerCode", required = false) final String providerCode,
      @RequestParam("namespace") final String namespace,
      @RequestParam("groupName") final String groupName,
      @RequestParam("dataId") final String dataId) {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(configCenterService.listRevisions(providerCode, namespace, groupName, dataId)));
  }

  /** Computes a line-by-line diff between two historical config versions. */
  @GetMapping("/diff")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.config.view')")
  @Operation(summary = "比对两个配置版本的行级差异")
  public Response<ConfigDiffView> diff(
      @RequestParam(value = "providerCode", required = false) final String providerCode,
      @RequestParam("namespace") final String namespace,
      @RequestParam("groupName") final String groupName,
      @RequestParam("dataId") final String dataId,
      @RequestParam("fromVersion") final long fromVersion,
      @RequestParam("toVersion") final long toVersion) {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(
                configCenterService.diffRevisions(
                    providerCode, namespace, groupName, dataId, fromVersion, toVersion)));
  }

  /** Rolls back a configuration entry to a target historical version. */
  @PostMapping("/rollback")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.config.rollback')")
  @Operation(summary = "受审计回滚配置到指定历史版本")
  public Response<ConfigItemDetailView> rollback(
      @RequestBody final RollbackConfigRequest request) {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(configCenterService.rollbackItem(request)));
  }

  /** Triggers a controlled configuration refresh notification. */
  @PostMapping("/refresh")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.config.refresh')")
  @Operation(summary = "受控触发配置中心变更刷新")
  public Response<RefreshConfigResult> refresh(@RequestBody final RefreshConfigRequest request) {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(configCenterService.triggerRefresh(request)));
  }
}
