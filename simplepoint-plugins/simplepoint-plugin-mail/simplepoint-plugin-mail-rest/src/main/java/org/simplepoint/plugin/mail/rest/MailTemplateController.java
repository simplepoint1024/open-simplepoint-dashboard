package org.simplepoint.plugin.mail.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.mail.api.model.MailModels.MailPreviewResponse;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplatePreviewRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateUpsertRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateView;
import org.simplepoint.plugin.mail.api.service.MailTemplateService;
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

/** Authenticated REST endpoints for scope-aware mail templates mounted under {@code /common/mail/templates}. */
@RestController
@RequestMapping("/mail/templates")
@PreAuthorize("isAuthenticated()")
@Tag(name = "邮件模板", description = "多作用域邮件模板管理与变量实时预览")
public class MailTemplateController {

  private final MailTemplateService templateService;
  private final AnnotatedTableSchemaProvider schemas;

  /**
   * Creates the mail template REST controller backed by the owning domain service.
   *
   * @param templateService mail template domain service
   */
  public MailTemplateController(final MailTemplateService templateService) {
    this(templateService, null);
  }

  /**
   * Creates the mail template REST controller with platform table schema support.
   *
   * @param templateService mail template domain service
   * @param detailsProvider optional platform schema generator provider
   */
  @Autowired
  public MailTemplateController(
      final MailTemplateService templateService,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.templateService = templateService;
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Lists mail templates visible in the active authorization scope. */
  @GetMapping
  @Operation(summary = "查询邮件模板列表")
  public Response<List<MailTemplateView>> list(
      @RequestParam(name = "category", required = false) final String category,
      @RequestParam(name = "keyword", required = false) final String keyword) {
    return Response.okay(templateService.listTemplates(category, keyword));
  }

  /** Queries paginated mail templates using the platform table query contract. */
  @GetMapping("/page")
  @Operation(summary = "按平台表格契约分页查询邮件模板")
  public Response<Page<MailTemplateView>> page(
      @RequestParam final Map<String, String> filters, final Pageable pageable) {
    return Response.limit(templateService.queryPage(filters, pageable), MailTemplateView.class);
  }

  /** Returns the platform table schema and capability-filtered actions for mail templates. */
  @GetMapping("/page/schema")
  @Operation(summary = "查询邮件模板表格结构与操作权限")
  public Response<Map<String, Object>> pageSchema() {
    Map<String, Boolean> capabilities = templateService.capabilities();
    boolean canView = Boolean.TRUE.equals(capabilities.get("view"));
    boolean canManage = Boolean.TRUE.equals(capabilities.get("manage"));
    return Response.okay(
        MailTableSchemaSupport.schema(
            schemas,
            MailTemplateView.class,
            button -> allowTemplateButton(button.key(), canView, canManage)));
  }

  private static boolean allowTemplateButton(
      final String key, final boolean canView, final boolean canManage) {
    return switch (key) {
      case "add", "edit", "delete" -> canManage;
      case "preview" -> canView;
      default -> false;
    };
  }

  /** Lists enabled mail template options selectable in the active authorization scope. */
  @GetMapping("/options")
  @Operation(summary = "查询可选邮件模板列表")
  public Response<List<MailTemplateView>> options() {
    return Response.okay(templateService.listTemplateOptions());
  }

  /** Retrieves details of one mail template visible to the active authorization scope. */
  @GetMapping("/{id}")
  @Operation(summary = "查询邮件模板详情")
  public Response<MailTemplateView> get(@PathVariable("id") final String id) {
    return Response.okay(templateService.getTemplate(id));
  }

  /** Creates a mail template owned by the active authorization scope. */
  @PostMapping
  @Operation(summary = "创建邮件模板")
  public Response<MailTemplateView> create(@RequestBody final MailTemplateUpsertRequest request) {
    return Response.okay(templateService.createTemplate(request));
  }

  /** Updates a mail template owned by the active authorization scope. */
  @PutMapping("/{id}")
  @Operation(summary = "更新邮件模板")
  public Response<MailTemplateView> update(
      @PathVariable("id") final String id, @RequestBody final MailTemplateUpsertRequest request) {
    return Response.okay(templateService.updateTemplate(id, request));
  }

  /** Soft-deletes a non-built-in mail template owned by the active authorization scope. */
  @DeleteMapping("/{id}")
  @Operation(summary = "删除邮件模板")
  public Response<Void> delete(@PathVariable("id") final String id) {
    templateService.deleteTemplate(id);
    return Response.okay(null);
  }

  /** Renders a live sanitized preview for an existing or unsaved mail template. */
  @PostMapping("/preview")
  @Operation(summary = "实时预览邮件模板渲染结果")
  public Response<MailPreviewResponse> preview(
      @RequestBody final MailTemplatePreviewRequest request) {
    return Response.okay(templateService.previewTemplate(request));
  }
}
