package org.simplepoint.plugin.ai.agent.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AiWorkbenchCapabilitiesView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.SkillImportMarkdownCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.SkillSaveCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.SkillView;
import org.simplepoint.plugin.ai.agent.api.service.AiSkillService;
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

/** AI Skill Designer & standard SKILL.md import/export endpoints. */
@RestController
@RequestMapping("/workbench/skills")
@Tag(name = "AI技能中心", description = "可视化设计 AI 技能并支持标准 SKILL.md 格式导入导出")
public class AiSkillWorkbenchController {

  private final AiSkillService skillService;
  private final AnnotatedTableSchemaProvider schemaProvider;

  /** Creates the AI skill workbench REST controller. */
  public AiSkillWorkbenchController(
      final AiSkillService skillService, final DetailsProviderService detailsProvider) {
    this.skillService = skillService;
    this.schemaProvider = new AnnotatedTableSchemaProvider(detailsProvider);
  }

  /** Returns the current caller's skill workbench capabilities. */
  @GetMapping("/capabilities")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.skills.view')"
          + " or hasAuthority('ai.workbench.skills.manage')")
  @Operation(summary = "获取技能中心操作能力")
  public Response<?> capabilities() {
    return Response.okay(skillService.capabilities());
  }

  /** Returns the platform table schema and authorized action buttons for AI skills. */
  @GetMapping("/schema")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.skills.view')"
          + " or hasAuthority('ai.workbench.skills.manage')")
  @Operation(summary = "获取技能表格 Schema")
  public Response<?> schema() {
    AiWorkbenchCapabilitiesView caps = skillService.capabilities();
    return Response.okay(
        AiAgentTableSchemaSupport.schema(
            schemaProvider,
            SkillView.class,
            button -> {
              String key = button.key();
              if ("add".equals(key) || "importMd".equals(key)) {
                return caps.canCreate();
              }
              if ("edit".equals(key)) {
                return caps.canEdit();
              }
              if ("delete".equals(key)) {
                return caps.canDelete();
              }
              return true;
            }));
  }

  /** Queries AI skills with server-side filtering and pagination. */
  @GetMapping
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.skills.view')"
          + " or hasAuthority('ai.workbench.skills.manage')"
          + " or hasAuthority('ai.workbench.agents.view')")
  @Operation(summary = "分页查询技能列表")
  public Response<?> page(
      @RequestParam(required = false) final Map<String, String> query, final Pageable pageable) {
    return Response.okay(skillService.page(query, pageable));
  }

  /** Lists all published and enabled skills available in the current workspace. */
  @GetMapping("/available")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "查询当前空间全部可用技能")
  public Response<?> available() {
    return Response.okay(skillService.listAvailable());
  }

  /** Loads the full definition of a skill by ID or code. */
  @GetMapping("/{idOrCode}")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.skills.view')"
          + " or hasAuthority('ai.workbench.skills.manage')"
          + " or hasAuthority('ai.workbench.agents.view')")
  @Operation(summary = "查询技能详情")
  public Response<?> detail(@PathVariable("idOrCode") final String idOrCode) {
    return Response.okay(skillService.detail(idOrCode));
  }

  /** Creates a new custom AI skill definition. */
  @PostMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.skills.manage')")
  @Operation(summary = "新建技能")
  public Response<?> create(@RequestBody final SkillSaveCommand command) {
    return Response.okay(skillService.create(command));
  }

  /** Updates an existing AI skill definition by ID. */
  @PutMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.skills.manage')")
  @Operation(summary = "更新技能")
  public Response<?> update(
      @PathVariable("id") final String id, @RequestBody final SkillSaveCommand command) {
    return Response.okay(skillService.update(id, command));
  }

  /** Imports a skill definition from standard {@code SKILL.md} markdown text. */
  @PostMapping("/import-markdown")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.skills.manage')")
  @Operation(summary = "导入标准 SKILL.md 文件内容")
  public Response<?> importMarkdown(@RequestBody final SkillImportMarkdownCommand command) {
    return Response.okay(skillService.importMarkdown(command));
  }

  /** Exports a skill definition as a standard {@code SKILL.md} document. */
  @GetMapping("/{idOrCode}/export-markdown")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.skills.view')"
          + " or hasAuthority('ai.workbench.skills.manage')")
  @Operation(summary = "导出标准 SKILL.md 文件内容")
  public Response<?> exportMarkdown(@PathVariable("idOrCode") final String idOrCode) {
    return Response.okay(skillService.exportMarkdown(idOrCode));
  }

  /** Deletes a custom AI skill definition by ID. */
  @DeleteMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.skills.manage')")
  @Operation(summary = "删除技能")
  public Response<?> delete(@PathVariable("id") final String id) {
    skillService.delete(id);
    return Response.okay(Map.of("deleted", true));
  }
}
