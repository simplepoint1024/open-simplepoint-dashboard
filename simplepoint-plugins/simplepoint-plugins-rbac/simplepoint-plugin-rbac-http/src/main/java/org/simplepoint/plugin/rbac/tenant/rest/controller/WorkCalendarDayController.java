package org.simplepoint.plugin.rbac.tenant.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.simplepoint.core.base.controller.BaseController;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.utils.StringUtil;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarDayEntity;
import org.simplepoint.plugin.rbac.tenant.api.service.WorkCalendarDayService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST controller for managing holiday and make-up workday overrides inside a work calendar. */
@RestController
@RequestMapping("/system/work-calendar-days")
@Tag(name = "工作日历例外日期", description = "管理工作日历中的法定节假日放假与调休补班日期")
public class WorkCalendarDayController
    extends BaseController<WorkCalendarDayService, WorkCalendarDayEntity, String> {

  /** Creates the work-calendar day controller. */
  public WorkCalendarDayController(WorkCalendarDayService service) {
    super(service);
  }

  /** Pages holiday and make-up workday entries inside a specified work calendar. */
  @GetMapping
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('work-calendars.view') or"
          + " hasAuthority('work-calendars.config.days')")
  @Operation(summary = "分页查询工作日历例外日期", description = "分页检索指定工作日历的法定节假日与调休补班安排")
  public Response<Page<WorkCalendarDayEntity>> limit(
      @RequestParam Map<String, String> attributes, Pageable pageable) {
    var filters = new LinkedHashMap<>(attributes);
    String parentCalendarId = filters.remove("parentCalendarId");
    if (parentCalendarId == null || parentCalendarId.isBlank()) {
      String raw = filters.remove("calendarId");
      if (raw != null && raw.startsWith("equals:")) {
        parentCalendarId = raw.substring("equals:".length());
      } else {
        parentCalendarId = raw;
      }
    }
    return limit(
        service.limitInCalendar(parentCalendarId, filters, pageable), WorkCalendarDayEntity.class);
  }

  /** Adds a holiday or make-up workday entry to an editable work calendar. */
  @PostMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('work-calendars.config.days')")
  @Operation(summary = "新增例外日期", description = "为指定工作日历新增法定放假或调休补班日期")
  public Response<WorkCalendarDayEntity> add(@RequestBody WorkCalendarDayEntity data) {
    return ok(service.create(data));
  }

  /** Modifies an existing holiday or make-up workday entry. */
  @PutMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('work-calendars.config.days')")
  @Operation(summary = "修改例外日期", description = "修改指定的法定放假或调休补班日期")
  public Response<WorkCalendarDayEntity> modify(@RequestBody WorkCalendarDayEntity data) {
    return ok(service.modifyById(data));
  }

  /** Soft-deletes one or more holiday or make-up workday entries. */
  @DeleteMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('work-calendars.config.days')")
  @Operation(summary = "删除例外日期", description = "删除指定的法定放假或调休补班日期")
  public Response<Set<String>> remove(@RequestParam("ids") String ids) {
    Set<String> idSet = StringUtil.stringToSet(ids);
    service.removeByIds(idSet);
    return ok(idSet);
  }
}
