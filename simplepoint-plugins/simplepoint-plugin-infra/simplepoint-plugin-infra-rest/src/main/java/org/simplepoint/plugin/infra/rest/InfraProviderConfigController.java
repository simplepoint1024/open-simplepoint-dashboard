package org.simplepoint.plugin.infra.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraCapabilitiesView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderCategory;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderConfigView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderConnectionTestResult;
import org.simplepoint.plugin.infra.api.model.InfraModels.SaveProviderConfigRequest;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Manages extensible middleware provider configurations (MQ, Service Registry, Config Center). */
@RestController
@RequestMapping("/infra/providers")
@Tag(name = "中间件连接器管理", description = "统一管理消息队列、注册中心与配置中心的多中间件适配器配置")
public class InfraProviderConfigController {

  private final InfraProviderConfigService providerConfigService;
  private final AnnotatedTableSchemaProvider schemas;

  /** Test helper constructor without a schema provider. */
  public InfraProviderConfigController(final InfraProviderConfigService providerConfigService) {
    this(providerConfigService, null);
  }

  /** Creates the middleware provider configuration controller. */
  @Autowired
  public InfraProviderConfigController(
      final InfraProviderConfigService providerConfigService,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.providerConfigService = providerConfigService;
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Server-paginated middleware provider configurations list. */
  @GetMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.providers.view')")
  @Operation(summary = "分页查询中间件连接器配置")
  public Response<Page<ProviderConfigView>> query(
      @RequestParam final Map<String, String> filters,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    return Response.limit(
        providerConfigService.queryProviders(filters, pageable), ProviderConfigView.class);
  }

  /** Returns platform table schema and capability-filtered action buttons. */
  @GetMapping("/schema")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.providers.view')")
  @Operation(summary = "查询中间件连接器表格 Schema 与操作权限")
  public Response<Map<String, Object>> schema() {
    InfraCapabilitiesView caps = providerConfigService.capabilities();
    if (!caps.canViewProviders()) {
      throw new AccessDeniedException("缺少中间件连接器查看权限");
    }
    List<Map<String, Object>> buttons = new ArrayList<>();
    if (caps.canManageProviders()) {
      buttons.add(
          InfraTableSchemaSupport.button(
              "add", "i18n:infra.provider.action.create", "PlusOutlined", "primary", "infra.providers.manage", 1));
      buttons.add(
          InfraTableSchemaSupport.button(
              "edit", "i18n:table.button.edit", "EditOutlined", "default", "infra.providers.manage", 2));
      buttons.add(
          InfraTableSchemaSupport.button(
              "test", "i18n:infra.provider.action.test", "ApiOutlined", "default", "infra.providers.manage", 3));
      buttons.add(
          InfraTableSchemaSupport.button(
              "delete", "i18n:table.button.delete", "DeleteOutlined", "default", "infra.providers.manage", 4));
    }
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(InfraTableSchemaSupport.schema(schemas, ProviderConfigView.class, buttons)));
  }

  /** Lists enabled provider configurations for a specific category. */
  @GetMapping("/enabled")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('infra.providers.view') or"
          + " hasAuthority('infra.services.view') or hasAuthority('infra.routes.view') or"
          + " hasAuthority('infra.mq.view') or hasAuthority('infra.config.view')")
  @Operation(summary = "按分类查询已启用的中间件连接器")
  public Response<List<ProviderConfigView>> enabled(
      @RequestParam("category") final ProviderCategory category) {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(providerConfigService.listEnabledProviders(category)));
  }

  /** Creates a new middleware provider configuration. */
  @PostMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.providers.manage')")
  @Operation(summary = "新增中间件连接器配置")
  public Response<ProviderConfigView> create(
      @RequestBody final SaveProviderConfigRequest request) {
    return Response.okay(providerConfigService.createProvider(request));
  }

  /** Updates an existing middleware provider configuration. */
  @PutMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.providers.manage')")
  @Operation(summary = "更新中间件连接器配置")
  public Response<ProviderConfigView> update(
      @PathVariable("id") final String id, @RequestBody final SaveProviderConfigRequest request) {
    return Response.okay(providerConfigService.updateProvider(id, request));
  }

  /** Deletes a middleware provider configuration. */
  @DeleteMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.providers.manage')")
  @Operation(summary = "删除中间件连接器配置")
  public Response<Map<String, Object>> delete(@PathVariable("id") final String id) {
    providerConfigService.deleteProvider(id);
    return Response.okay(Map.of("deleted", true, "id", id));
  }

  /** Executes a live connectivity test against the provider outside any DB transaction. */
  @PostMapping("/{id}/test")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.providers.manage')")
  @Operation(summary = "测试中间件连接器连通性")
  public Response<ProviderConnectionTestResult> test(@PathVariable("id") final String id) {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(providerConfigService.testProvider(id)));
  }
}
