package org.simplepoint.plugin.rbac.tenant.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.simplepoint.core.base.controller.BaseController;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.utils.StringUtil;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarEntity;
import org.simplepoint.plugin.rbac.tenant.api.service.WorkCalendarService;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarDayImportRequest;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarOptionVo;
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

/** REST controller for managing platform and tenant work calendars. */
@RestController
@RequestMapping("/system/work-calendars")
@Tag(name = "工作日历", description = "管理平台内置与组织专属工作日历及法定节假日安排")
public class WorkCalendarController
    extends BaseController<WorkCalendarService, WorkCalendarEntity, String> {

  /** Creates the work-calendar controller. */
  public WorkCalendarController(WorkCalendarService service) {
    super(service);
  }

  /** Pages work calendars visible to the active platform or tenant context. */
  @GetMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('work-calendars.view')")
  @Operation(summary = "分页查询工作日历", description = "分页检索当前上下文可见的工作日历列表")
  public Response<Page<WorkCalendarEntity>> limit(
      @RequestParam Map<String, String> attributes, Pageable pageable) {
    return limit(service.limit(attributes, pageable), WorkCalendarEntity.class);
  }

  /** Creates a new platform or tenant work calendar. */
  @PostMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('work-calendars.create')")
  @Operation(summary = "新增工作日历", description = "在当前作用域创建新的工作日历")
  public Response<WorkCalendarEntity> add(@RequestBody WorkCalendarEntity data) {
    return ok(service.create(data));
  }

  /** Updates an existing work calendar owned by the active scope. */
  @PutMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('work-calendars.edit')")
  @Operation(summary = "修改工作日历", description = "修改当前作用域下可编辑的工作日历")
  public Response<WorkCalendarEntity> modify(@RequestBody WorkCalendarEntity data) {
    return ok(service.modifyById(data));
  }

  /** Soft-deletes one or more non-built-in work calendars owned by the active scope. */
  @DeleteMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('work-calendars.delete')")
  @Operation(summary = "删除工作日历", description = "删除指定的自定义工作日历及其日期配置")
  public Response<Set<String>> remove(@RequestParam("ids") String ids) {
    Set<String> idSet = StringUtil.stringToSet(ids);
    service.removeByIds(idSet);
    return ok(idSet);
  }

  /** Lists effective enabled work-calendar options for selectors and formula assistants. */
  @GetMapping("/options")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "查询可用工作日历选项", description = "返回当前上下文生效的工作日历编码与名称列表")
  public Response<List<WorkCalendarOptionVo>> options() {
    return ok(service.options());
  }

  /** Clones a platform work-calendar template and its holiday dates into the active tenant. */
  @PostMapping("/{id}/copy-to-tenant")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('work-calendars.create')")
  @Operation(summary = "复制平台模板到本组织", description = "将平台工作日历模板及例外日期复制到当前组织用于自定义覆盖")
  public Response<WorkCalendarEntity> copyToTenant(@PathVariable("id") String id) {
    return ok(service.copyToTenant(id));
  }

  /** Bulk imports holiday and make-up workday overrides into an editable calendar. */
  @PostMapping("/{id}/days/import")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('work-calendars.config.days')")
  @Operation(summary = "批量导入节假日与调休安排", description = "向指定工作日历批量导入年度法定节假日和调休补班日期")
  public Response<Map<String, Integer>> importDays(
      @PathVariable("id") String id, @RequestBody WorkCalendarDayImportRequest request) {
    if (request == null) {
      throw new org.simplepoint.plugin.rbac.tenant.api.error.WorkCalendarException(
          org.simplepoint.plugin.rbac.tenant.api.error.WorkCalendarException.Code.INVALID_REQUEST);
    }
    int imported = service.importDays(id, request.items(), request.replaceYear());
    return ok(Map.of("imported", imported));
  }
}
