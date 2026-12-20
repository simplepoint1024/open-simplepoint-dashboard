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
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AcknowledgeAlertRequest;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertEvaluationSummary;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertEventView;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertRuleView;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.MetricSnapshotPoint;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.SaveAlertRuleRequest;
import org.simplepoint.plugin.infra.api.service.InfraObservabilityService;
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

/**
 * Exposes infrastructure time-series metric snapshot history and threshold alert rule / event
 * governance APIs under {@code /infra/cockpit/history} and {@code /infra/alerts/**}.
 */
@RestController
@RequestMapping("/infra")
@Tag(name = "系统指标趋势与阈值告警", description = "查询历史时序指标快照并管理基础设施阈值告警规则与告警事件")
public class InfraObservabilityController {

  private final InfraObservabilityService observabilityService;
  private final InfraProviderConfigService providerConfigService;
  private final AnnotatedTableSchemaProvider schemas;

  /** Test helper constructor without a schema provider. */
  public InfraObservabilityController(
      final InfraObservabilityService observabilityService,
      final InfraProviderConfigService providerConfigService) {
    this(observabilityService, providerConfigService, null);
  }

  /** Creates the observability and threshold alert governance controller. */
  @Autowired
  public InfraObservabilityController(
      final InfraObservabilityService observabilityService,
      final InfraProviderConfigService providerConfigService,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.observabilityService = observabilityService;
    this.providerConfigService = providerConfigService;
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Returns chronological time-series infrastructure metric snapshots (1..168 hours, max 500). */
  @GetMapping("/cockpit/history")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.cockpit.view')")
  @Operation(summary = "查询驾驶舱历史时序指标快照")
  public Response<List<MetricSnapshotPoint>> history(
      @RequestParam(value = "hours", defaultValue = "24") final int hours) {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(observabilityService.history(hours)));
  }

  /** Captures a fresh metric snapshot and evaluates all enabled alert rules immediately. */
  @PostMapping("/alerts/evaluate")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.providers.manage')")
  @Operation(summary = "立即采集指标快照并执行全量告警规则评估")
  public Response<AlertEvaluationSummary> evaluateNow() {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(observabilityService.captureAndEvaluateNow()));
  }

  /** DB-paginated threshold alert rules list. */
  @GetMapping("/alerts/rules")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.cockpit.view')")
  @Operation(summary = "分页查询阈值告警规则")
  public Response<Page<AlertRuleView>> queryRules(
      @RequestParam final Map<String, String> filters,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    return Response.limit(observabilityService.queryRules(filters, pageable), AlertRuleView.class);
  }

  /** Platform table schema and capability-filtered action descriptors for alert rules. */
  @GetMapping("/alerts/rules/schema")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.cockpit.view')")
  @Operation(summary = "查询阈值告警规则表格 Schema 与操作权限")
  public Response<Map<String, Object>> rulesSchema() {
    InfraCapabilitiesView caps = providerConfigService.capabilities();
    if (!caps.canViewCockpit()) {
      throw new AccessDeniedException("缺少基础设施监控查看权限");
    }
    List<Map<String, Object>> buttons = new ArrayList<>();
    if (caps.canManageProviders()) {
      buttons.add(
          InfraTableSchemaSupport.button(
              "add",
              "i18n:infra.alert.rule.action.create",
              "PlusOutlined",
              "primary",
              "infra.providers.manage",
              1));
      buttons.add(
          InfraTableSchemaSupport.button(
              "evaluate",
              "i18n:infra.alert.rule.action.evaluate",
              "ThunderboltOutlined",
              "default",
              "infra.providers.manage",
              2));
      buttons.add(
          InfraTableSchemaSupport.button(
              "edit",
              "i18n:table.button.edit",
              "EditOutlined",
              "default",
              "infra.providers.manage",
              3));
      buttons.add(
          InfraTableSchemaSupport.button(
              "delete",
              "i18n:table.button.delete",
              "DeleteOutlined",
              "default",
              "infra.providers.manage",
              4));
    }
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(InfraTableSchemaSupport.schema(schemas, AlertRuleView.class, buttons)));
  }

  /** Creates a new threshold alert rule. */
  @PostMapping("/alerts/rules")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.providers.manage')")
  @Operation(summary = "新增阈值告警规则")
  public Response<AlertRuleView> createRule(@RequestBody final SaveAlertRuleRequest request) {
    return Response.okay(observabilityService.createRule(request));
  }

  /** Updates an existing threshold alert rule by ID. */
  @PutMapping("/alerts/rules/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.providers.manage')")
  @Operation(summary = "更新阈值告警规则")
  public Response<AlertRuleView> updateRule(
      @PathVariable("id") final String id, @RequestBody final SaveAlertRuleRequest request) {
    return Response.okay(observabilityService.updateRule(id, request));
  }

  /** Soft-deletes a threshold alert rule by ID. */
  @DeleteMapping("/alerts/rules/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.providers.manage')")
  @Operation(summary = "删除阈值告警规则")
  public Response<Map<String, Object>> deleteRule(@PathVariable("id") final String id) {
    observabilityService.deleteRule(id);
    return Response.okay(Map.of("deleted", true, "id", id));
  }

  /** DB-paginated alert events list. */
  @GetMapping("/alerts/events")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.cockpit.view')")
  @Operation(summary = "分页查询告警事件记录")
  public Response<Page<AlertEventView>> queryEvents(
      @RequestParam final Map<String, String> filters,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    return Response.limit(observabilityService.queryEvents(filters, pageable), AlertEventView.class);
  }

  /** Platform table schema and capability-filtered action descriptors for alert events. */
  @GetMapping("/alerts/events/schema")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.cockpit.view')")
  @Operation(summary = "查询告警事件表格 Schema 与操作权限")
  public Response<Map<String, Object>> eventsSchema() {
    InfraCapabilitiesView caps = providerConfigService.capabilities();
    if (!caps.canViewCockpit()) {
      throw new AccessDeniedException("缺少基础设施监控查看权限");
    }
    List<Map<String, Object>> buttons = new ArrayList<>();
    if (caps.canManageProviders()) {
      buttons.add(
          InfraTableSchemaSupport.button(
              "acknowledge",
              "i18n:infra.alert.event.action.acknowledge",
              "CheckOutlined",
              "primary",
              "infra.providers.manage",
              1));
    }
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(InfraTableSchemaSupport.schema(schemas, AlertEventView.class, buttons)));
  }

  /** Acknowledges an active alert event with an optional note. */
  @PostMapping("/alerts/events/{id}/acknowledge")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.providers.manage')")
  @Operation(summary = "确认处理中的告警事件")
  public Response<AlertEventView> acknowledgeEvent(
      @PathVariable("id") final String id,
      @RequestBody(required = false) final AcknowledgeAlertRequest request) {
    return Response.okay(
        observabilityService.acknowledgeEvent(id, request == null ? null : request.note()));
  }
}
