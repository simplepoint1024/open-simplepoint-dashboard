package org.simplepoint.plugin.ai.core.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.permission.DomainDataAuthorization;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.ai.core.api.constants.AiPaths;
import org.simplepoint.plugin.ai.core.api.service.AiBillingQuotaService;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.BillingQuotaView;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.SaveBillingQuotaRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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

/** Scope-isolated AI budget quota CRUD endpoints mounted under {@code /ai/workbench/billing/quotas}. */
@RestController
@RequestMapping(AiPaths.BILLING + "/quotas")
@DomainDataAuthorization
@Tag(name = "AI预算配额", description = "配置工作空间/API Key/模型维度的每日与月度 Token 及费用硬限额与软告警")
public class AiBillingQuotaController {

  private final AiBillingQuotaService quotaService;
  private final AnnotatedTableSchemaProvider schemas;

  /** Creates the billing quota controller. */
  public AiBillingQuotaController(final AiBillingQuotaService quotaService) {
    this(quotaService, null);
  }

  /** Creates the billing quota controller with the platform table schema provider. */
  @Autowired
  public AiBillingQuotaController(
      final AiBillingQuotaService quotaService, final DetailsProviderService detailsProvider) {
    this.quotaService = quotaService;
    this.schemas = new AnnotatedTableSchemaProvider(detailsProvider);
  }

  /** Lists all configured budget quotas and live period consumption in the active scope. */
  @GetMapping
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.billing.view')"
          + " or hasAuthority('ai.workbench.quotas.view')")
  @Operation(summary = "查询 AI 预算配额与当前周期消耗")
  public Response<List<BillingQuotaView>> list() {
    return Response.okay(quotaService.listQuotas());
  }

  /** Queries configured budget quotas with platform table filters, sorting, and pagination. */
  @GetMapping("/page")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.billing.view')"
          + " or hasAuthority('ai.workbench.quotas.view')")
  @Operation(summary = "分页查询 AI 预算配额与当前周期消耗")
  public Response<Page<BillingQuotaView>> page(
      @RequestParam final Map<String, String> filters, final Pageable pageable) {
    return Response.okay(quotaService.queryQuotas(filters, pageable));
  }

  /** Returns the platform table schema and permission-filtered actions for AI budget quotas. */
  @GetMapping("/page/schema")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.billing.view')"
          + " or hasAuthority('ai.workbench.quotas.view')")
  @Operation(summary = "查询 AI 预算配额表格与操作元数据")
  public Response<Map<String, Object>> pageSchema() {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    Map<String, Object> base = schemas.schema(BillingQuotaView.class, context);
    if (context != null
        && (AuthorizationScopeGuards.hasEffectiveAuthority(context, "ai.workbench.billing.view")
            || AuthorizationScopeGuards.hasEffectiveAuthority(
                context, "ai.workbench.quotas.view"))) {
      ButtonDeclarations declarations =
          BillingQuotaView.class.getAnnotation(ButtonDeclarations.class);
      if (declarations != null) {
        Set<Map<String, Object>> buttons = new java.util.LinkedHashSet<>();
        for (var declaration : declarations.value()) {
          buttons.add(schemas.annotationAttributes(declaration));
        }
        return Response.okay(Map.of("schema", base.get("schema"), "buttons", buttons));
      }
    }
    return Response.okay(base);
  }

  /** Creates a new AI budget quota rule. */
  @PostMapping
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.billing.view')"
          + " or hasAuthority('ai.workbench.quotas.view')")
  @Operation(summary = "新增 AI 预算配额")
  public Response<?> create(@RequestBody final SaveBillingQuotaRequest request) {
    try {
      return Response.okay(quotaService.createQuota(request));
    } catch (IllegalArgumentException ex) {
      return error(HttpStatus.BAD_REQUEST, "AI_QUOTA_INVALID", ex.getMessage());
    }
  }

  /** Updates an existing AI budget quota rule. */
  @PutMapping("/{id}")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.billing.view')"
          + " or hasAuthority('ai.workbench.quotas.view')")
  @Operation(summary = "更新 AI 预算配额")
  public Response<?> update(
      @PathVariable("id") final String id, @RequestBody final SaveBillingQuotaRequest request) {
    try {
      return Response.okay(quotaService.updateQuota(id, request));
    } catch (NoSuchElementException ex) {
      return error(HttpStatus.NOT_FOUND, "AI_QUOTA_NOT_FOUND", ex.getMessage());
    } catch (IllegalArgumentException ex) {
      return error(HttpStatus.BAD_REQUEST, "AI_QUOTA_INVALID", ex.getMessage());
    }
  }

  /** Deletes an AI budget quota rule. */
  @DeleteMapping("/{id}")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.billing.view')"
          + " or hasAuthority('ai.workbench.quotas.view')")
  @Operation(summary = "删除 AI 预算配额")
  public Response<?> delete(@PathVariable("id") final String id) {
    try {
      quotaService.deleteQuota(id);
      return Response.okay(Map.of("deleted", true));
    } catch (NoSuchElementException ex) {
      return error(HttpStatus.NOT_FOUND, "AI_QUOTA_NOT_FOUND", ex.getMessage());
    }
  }

  private static Response<Map<String, Object>> error(
      final HttpStatus status, final String code, final String message) {
    return Response.of(
        ResponseEntity.status(status)
            .contentType(MediaType.APPLICATION_JSON)
            .body(
                Map.of(
                    "code", code,
                    "messageKey", "ai.billing.quota.error." + code,
                    "message", message == null ? code : message)));
  }
}
