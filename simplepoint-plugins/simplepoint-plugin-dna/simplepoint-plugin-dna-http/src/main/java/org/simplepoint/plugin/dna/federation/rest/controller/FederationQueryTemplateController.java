package org.simplepoint.plugin.dna.federation.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.simplepoint.core.base.controller.BaseController;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.utils.StringUtil;
import org.simplepoint.dna.http.DnaHttpErrors;
import org.simplepoint.plugin.dna.federation.api.constants.DnaFederationPaths;
import org.simplepoint.plugin.dna.federation.api.entity.FederationQueryTemplate;
import org.simplepoint.plugin.dna.federation.api.service.FederationQueryTemplateService;
import org.simplepoint.plugin.dna.federation.api.service.FederationSqlConsoleService;
import org.simplepoint.plugin.dna.federation.api.vo.FederationQueryModels;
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

/** Federation query template endpoints. */
@RestController
@RequestMapping({DnaFederationPaths.QUERY_TEMPLATES, DnaFederationPaths.PLATFORM_QUERY_TEMPLATES})
@Tag(name = "查询模板管理", description = "用于管理可复用的 SQL 查询模板并提供模板即数据 API 执行能力")
public class FederationQueryTemplateController
    extends BaseController<FederationQueryTemplateService, FederationQueryTemplate, String> {

  private final FederationSqlConsoleService sqlConsoleService;

  /**
   * Creates a federation query template controller without execution facade (tests).
   *
   * @param service query template service
   */
  public FederationQueryTemplateController(final FederationQueryTemplateService service) {
    this(service, null);
  }

  /**
   * Creates a federation query template controller.
   *
   * @param service query template service
   * @param sqlConsoleService SQL console execution service for template Data API
   */
  @Autowired
  public FederationQueryTemplateController(
      final FederationQueryTemplateService service,
      final FederationSqlConsoleService sqlConsoleService) {
    super(service);
    this.sqlConsoleService = sqlConsoleService;
  }

  /**
   * Pages federation query templates.
   *
   * @param attributes filter attributes
   * @param pageable paging arguments
   * @return paged query templates
   */
  @GetMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.query-templates.view')")
  @Operation(summary = "分页查询查询模板", description = "根据条件分页查询联邦查询模板定义")
  public Response<Page<FederationQueryTemplate>> limit(
      @RequestParam final Map<String, String> attributes, final Pageable pageable) {
    return limit(service.limit(attributes, pageable), FederationQueryTemplate.class);
  }

  /**
   * Returns all active public query templates for the SQL console template picker.
   *
   * @return public templates
   */
  @GetMapping("/public")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.query-templates.view')")
  @Operation(summary = "查询公共模板", description = "返回所有已启用的公共查询模板")
  public Response<?> listPublic() {
    return ok(service.findAllActivePublic());
  }

  /**
   * Creates a federation query template.
   *
   * @param data query template definition
   * @return created query template
   */
  @PostMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.query-templates.create')")
  @Operation(summary = "新增查询模板", description = "新增一个联邦查询模板定义")
  public Response<?> add(@RequestBody final FederationQueryTemplate data) {
    try {
      return ok(service.create(data));
    } catch (IllegalArgumentException ex) {
      return badRequest(ex.getMessage());
    }
  }

  /**
   * Updates a federation query template.
   *
   * @param data query template definition
   * @return updated query template
   */
  @PutMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.query-templates.edit')")
  @Operation(summary = "修改查询模板", description = "修改一个已存在的联邦查询模板定义")
  public Response<?> modify(@RequestBody final FederationQueryTemplate data) {
    try {
      return ok(service.modifyById(data));
    } catch (IllegalArgumentException ex) {
      return badRequest(ex.getMessage());
    }
  }

  /**
   * Deletes federation query templates by ids.
   *
   * @param ids comma-separated ids
   * @return deleted ids
   */
  @DeleteMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.query-templates.delete')")
  @Operation(summary = "删除查询模板", description = "根据 ID 集合删除联邦查询模板定义")
  public Response<?> remove(@RequestParam("ids") final String ids) {
    try {
      Set<String> idSet = StringUtil.stringToSet(ids);
      service.removeByIds(idSet);
      return ok(idSet);
    } catch (IllegalArgumentException ex) {
      return badRequest(ex.getMessage());
    }
  }

  /**
   * Executes a saved query template by ID as a parameterized read-only Data API.
   */
  @PostMapping("/{id}/execute")
  @PreAuthorize(
      "hasRole('Administrator') or (hasAuthority('dna.federation.query-templates.view') "
          + "and hasAuthority('dna.federation.sql-console.execute'))")
  @Operation(summary = "按模板 ID 执行查询 API", description = "以参数化只读数据 API 方式执行已启用的查询模板")
  public Response<?> executeById(
      @PathVariable("id") final String id,
      @RequestBody(required = false) final TemplateExecuteRequest request) {
    try {
      FederationQueryTemplate template =
          service
              .findActiveById(id)
              .orElseThrow(() -> new IllegalArgumentException("查询模板不存在: " + id));
      return ok(runTemplate(template, request));
    } catch (IllegalArgumentException | IllegalStateException ex) {
      return DnaHttpErrors.sqlError(ex);
    }
  }

  /**
   * Executes a saved query template by code as a parameterized read-only Data API.
   */
  @PostMapping("/code/{code}/execute")
  @PreAuthorize(
      "hasRole('Administrator') or (hasAuthority('dna.federation.query-templates.view') "
          + "and hasAuthority('dna.federation.sql-console.execute'))")
  @Operation(summary = "按模板编码执行查询 API", description = "通过模板唯一编码调用参数化只读数据 API")
  public Response<?> executeByCode(
      @PathVariable("code") final String code,
      @RequestBody(required = false) final TemplateExecuteRequest request) {
    try {
      FederationQueryTemplate template =
          service
              .findActiveByCode(code)
              .orElseThrow(() -> new IllegalArgumentException("查询模板不存在: " + code));
      return ok(runTemplate(template, request));
    } catch (IllegalArgumentException | IllegalStateException ex) {
      return DnaHttpErrors.sqlError(ex);
    }
  }

  private FederationQueryModels.SqlQueryResult runTemplate(
      final FederationQueryTemplate template, final TemplateExecuteRequest request) {
    if (sqlConsoleService == null) {
      throw new IllegalStateException("查询执行引擎不可用");
    }
    if (!Boolean.TRUE.equals(template.getEnabled())) {
      throw new IllegalStateException("查询模板已禁用: " + template.getCode());
    }
    String catalogCode =
        request != null && request.catalogCode() != null && !request.catalogCode().isBlank()
            ? request.catalogCode().trim()
            : template.getCatalogCode();
    if (catalogCode == null || catalogCode.isBlank()) {
      throw new IllegalArgumentException("模板未绑定数据源，请在请求参数中提供 catalogCode");
    }
    return sqlConsoleService.execute(
        new FederationQueryModels.SqlConsoleRequest(
            catalogCode,
            template.getSql(),
            request == null ? null : request.defaultSchema(),
            request == null ? null : request.parameters(),
            request == null ? null : request.maxRows(),
            request == null ? null : request.executionMode(),
            request == null ? null : request.executionId(),
            request == null ? null : request.namedParameters()));
  }

  /** Request payload for invoking a query template as a Data API. */
  public record TemplateExecuteRequest(
      String catalogCode,
      String defaultSchema,
      FederationQueryModels.SqlExecutionMode executionMode,
      List<Object> parameters,
      Map<String, Object> namedParameters,
      Integer maxRows,
      String executionId) {}

  private Response<Map<String, String>> badRequest(final String message) {
    return DnaHttpErrors.badRequest(message);
  }
}
