package org.simplepoint.plugin.settings.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.settings.api.SystemSettingException;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.AuthSecurityPolicyView;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingBatchUpdateRequest;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingCreateRequest;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingUpdateRequest;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingView;
import org.simplepoint.plugin.settings.api.service.SystemSettingService;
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
 * REST endpoints for global system settings administration and authenticated security policy reads,
 * mounted under {@code /common/system/settings}.
 */
@RestController
@RequestMapping("/system/settings")
@Tag(name = "系统设置", description = "全局系统参数配置管理、认证安全策略与公开参数查询")
public class SystemSettingController {

  private static final String VIEW_EXPRESSION =
      "hasRole('Administrator') or hasAuthority('system.settings.view')"
          + " or hasAuthority('system.settings.manage')";

  private static final String MANAGE_EXPRESSION =
      "hasRole('Administrator') or hasAuthority('system.settings.manage')";

  private final SystemSettingService service;
  private final AnnotatedTableSchemaProvider schemas;

  /** Creates the system settings REST controller backed by the owning domain service. */
  public SystemSettingController(final SystemSettingService service) {
    this(service, null);
  }

  /** Creates the system settings REST controller with the platform table schema provider. */
  @Autowired
  public SystemSettingController(
      final SystemSettingService service,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.service = service;
    DetailsProviderService details =
        detailsProvider == null ? null : detailsProvider.getIfAvailable();
    this.schemas = new AnnotatedTableSchemaProvider(details);
  }

  /** Lists active system settings filtered optionally by category and search keyword. */
  @GetMapping
  @PreAuthorize(VIEW_EXPRESSION)
  @Operation(summary = "查询全局系统参数列表")
  public Response<List<SystemSettingView>> list(
      @RequestParam(name = "category", required = false) final String category,
      @RequestParam(name = "keyword", required = false) final String keyword) {
    return Response.okay(service.list(category, keyword));
  }

  /** Queries active system settings with platform table filters, sorting, and pagination. */
  @GetMapping("/page")
  @PreAuthorize(VIEW_EXPRESSION)
  @Operation(summary = "分页查询全局系统参数")
  public Response<Page<SystemSettingView>> page(
      @RequestParam final Map<String, String> filters, final Pageable pageable) {
    return Response.okay(service.queryPage(filters, pageable));
  }

  /** Returns the platform table schema and permission-filtered actions for system settings. */
  @GetMapping("/page/schema")
  @PreAuthorize(VIEW_EXPRESSION)
  @Operation(summary = "查询系统参数表格与操作元数据")
  public Response<Map<String, Object>> pageSchema() {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    if (context != null && context.getScopeType() != AuthorizationScopeType.SYSTEM) {
      throw SystemSettingException.forbidden(
          "SETTINGS_SYSTEM_SCOPE_REQUIRED",
          "settings.error.systemScopeRequired",
          "仅系统工作台允许访问系统参数设置");
    }
    return Response.okay(schemas.schema(SystemSettingView.class, context));
  }

  /** Returns the effective authentication registration and 2FA policy for any logged-in user. */
  @GetMapping("/auth-policy")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "查询认证注册与 2FA 安全策略")
  public Response<AuthSecurityPolicyView> authPolicy() {
    return Response.okay(service.getAuthSecurityPolicy());
  }

  /** Returns safe non-sensitive public system settings for any logged-in user. */
  @GetMapping("/public")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "查询公开只读系统参数")
  public Response<Map<String, String>> publicSettings() {
    return Response.okay(service.getPublicSettings());
  }

  /** Retrieves a single active system setting by its unique key. */
  @GetMapping("/{key}")
  @PreAuthorize(VIEW_EXPRESSION)
  @Operation(summary = "按参数键查询系统参数详情")
  public Response<SystemSettingView> getByKey(@PathVariable("key") final String key) {
    return Response.okay(service.getByKey(key));
  }

  /** Creates a new custom system setting. */
  @PostMapping
  @PreAuthorize(MANAGE_EXPRESSION)
  @Operation(summary = "新增自定义系统参数")
  public Response<SystemSettingView> create(
      @RequestBody final SystemSettingCreateRequest request) {
    return Response.okay(service.create(request));
  }

  /** Updates an existing system setting's metadata or value. */
  @PutMapping("/{key}")
  @PreAuthorize(MANAGE_EXPRESSION)
  @Operation(summary = "更新系统参数配置")
  public Response<SystemSettingView> update(
      @PathVariable("key") final String key,
      @RequestBody final SystemSettingUpdateRequest request) {
    return Response.okay(service.update(key, request));
  }

  /** Atomically updates multiple system setting values in one request. */
  @PostMapping("/batch")
  @PreAuthorize(MANAGE_EXPRESSION)
  @Operation(summary = "批量更新系统参数值")
  public Response<List<SystemSettingView>> batchUpdate(
      @RequestBody final SystemSettingBatchUpdateRequest request) {
    return Response.okay(service.batchUpdate(request));
  }

  /** Resets an active system setting back to its declared default value. */
  @PostMapping("/{key}/reset")
  @PreAuthorize(MANAGE_EXPRESSION)
  @Operation(summary = "恢复系统参数默认值")
  public Response<SystemSettingView> resetToDefault(@PathVariable("key") final String key) {
    return Response.okay(service.resetToDefault(key));
  }

  /** Soft-deletes a custom system setting; built-in settings cannot be deleted. */
  @DeleteMapping("/{key}")
  @PreAuthorize(MANAGE_EXPRESSION)
  @Operation(summary = "删除自定义系统参数")
  public Response<Void> delete(@PathVariable("key") final String key) {
    service.delete(key);
    return Response.okay(null);
  }
}
