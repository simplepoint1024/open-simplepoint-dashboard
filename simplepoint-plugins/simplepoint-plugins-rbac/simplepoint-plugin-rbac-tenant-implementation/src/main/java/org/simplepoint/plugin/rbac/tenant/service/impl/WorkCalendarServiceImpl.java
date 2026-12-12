package org.simplepoint.plugin.rbac.tenant.service.impl;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.base.service.impl.BaseServiceImpl;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarDayEntity;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarEntity;
import org.simplepoint.plugin.rbac.tenant.api.error.WorkCalendarException;
import org.simplepoint.plugin.rbac.tenant.api.error.WorkCalendarException.Code;
import org.simplepoint.plugin.rbac.tenant.api.repository.WorkCalendarDayRepository;
import org.simplepoint.plugin.rbac.tenant.api.repository.WorkCalendarRepository;
import org.simplepoint.plugin.rbac.tenant.api.service.WorkCalendarService;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarDayImportItem;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarOptionVo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Service implementation for platform templates and tenant-scoped work calendars. */
@Service
public class WorkCalendarServiceImpl
    extends BaseServiceImpl<WorkCalendarRepository, WorkCalendarEntity, String>
    implements WorkCalendarService {

  private final WorkCalendarDayRepository dayRepository;

  /** Creates the work-calendar service. */
  public WorkCalendarServiceImpl(
      WorkCalendarRepository repository,
      DetailsProviderService detailsProviderService,
      WorkCalendarDayRepository dayRepository) {
    super(repository, detailsProviderService);
    this.dayRepository = dayRepository;
  }

  @Override
  protected boolean isDataScopeApplicable() {
    return false;
  }

  @Override
  public <S extends WorkCalendarEntity> Page<S> limit(
      Map<String, String> attributes, Pageable pageable) {
    WorkCalendarRules.Scope scope = WorkCalendarRules.resolveScope();
    if (scope.platform()) {
      return super.limitScoped(attributes, Map.of("tenantId", "is:null"), pageable);
    }
    List<String> visibleIds = getRepository().findVisibleIdsForTenant(scope.tenantId());
    if (visibleIds.isEmpty()) {
      return Page.empty(pageable);
    }
    return super.limitInScope(attributes, "id", visibleIds, pageable);
  }

  @Override
  @Transactional(readOnly = true)
  public List<WorkCalendarOptionVo> options() {
    WorkCalendarRules.Scope scope = WorkCalendarRules.resolveScope();
    List<WorkCalendarEntity> candidates =
        scope.platform()
            ? getRepository().findActiveEnabledPlatform()
            : getRepository().findActiveEnabledForTenant(scope.tenantId());
    Map<String, WorkCalendarEntity> merged = new LinkedHashMap<>();
    for (WorkCalendarEntity candidate : candidates) {
      merged.put(candidate.getCode().toUpperCase(Locale.ROOT), candidate);
    }
    return merged.values().stream()
        .map(
            cal ->
                new WorkCalendarOptionVo(
                    cal.getId(),
                    cal.getCode(),
                    cal.getName(),
                    cal.getWeekendDays(),
                    Boolean.TRUE.equals(cal.getBuiltIn()),
                    cal.getTenantId() != null))
        .toList();
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public <S extends WorkCalendarEntity> S create(S entity) {
    WorkCalendarRules.Scope scope = WorkCalendarRules.resolveScope();
    if (scope.platform() && !scope.platformAdmin()) {
      throw new WorkCalendarException(Code.ACCESS_DENIED);
    }
    normalizeForSave(entity, null, scope);
    assertUniqueCode(scope, entity.getCode(), null);
    return super.create(entity);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public List<WorkCalendarEntity> create(Collection<WorkCalendarEntity> entities) {
    return entities.stream().map(this::create).toList();
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public <S extends WorkCalendarEntity> WorkCalendarEntity modifyById(S entity) {
    WorkCalendarRules.Scope scope = WorkCalendarRules.resolveScope();
    if (entity == null || entity.getId() == null || entity.getId().isBlank()) {
      throw new WorkCalendarException(Code.INVALID_REQUEST);
    }
    WorkCalendarEntity current =
        findById(entity.getId()).orElseThrow(() -> new WorkCalendarException(Code.NOT_FOUND));
    WorkCalendarRules.requireWritable(current, scope);
    normalizeForSave(entity, current, scope);
    if (Boolean.TRUE.equals(current.getBuiltIn())
        && !Objects.equals(current.getCode(), entity.getCode())) {
      throw new WorkCalendarException(Code.BUILTIN_PROTECTED);
    }
    assertUniqueCode(scope, entity.getCode(), current.getId());
    return super.modifyById(entity);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void removeById(String id) {
    removeByIds(Set.of(id));
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void removeByIds(Collection<String> ids) {
    if (ids == null || ids.isEmpty()) {
      return;
    }
    WorkCalendarRules.Scope scope = WorkCalendarRules.resolveScope();
    List<WorkCalendarEntity> targets = findAllByIds(ids);
    for (WorkCalendarEntity target : targets) {
      WorkCalendarRules.requireWritable(target, scope);
      if (Boolean.TRUE.equals(target.getBuiltIn())) {
        throw new WorkCalendarException(Code.BUILTIN_PROTECTED);
      }
    }
    Set<String> targetIds =
        targets.stream().map(WorkCalendarEntity::getId).collect(Collectors.toSet());
    if (!targetIds.isEmpty()) {
      dayRepository.softDeleteByCalendarIds(targetIds, Instant.now());
      super.removeByIds(targetIds);
    }
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public WorkCalendarEntity copyToTenant(String calendarId) {
    WorkCalendarRules.Scope scope = WorkCalendarRules.resolveScope();
    if (scope.platform() || scope.tenantId() == null) {
      throw new WorkCalendarException(Code.TENANT_SCOPE_REQUIRED);
    }
    if (calendarId == null || calendarId.isBlank()) {
      throw new WorkCalendarException(Code.INVALID_REQUEST);
    }
    final WorkCalendarEntity source =
        findById(calendarId).orElseThrow(() -> new WorkCalendarException(Code.NOT_FOUND));
    WorkCalendarRules.requireVisible(source, scope);
    if (source.getTenantId() != null) {
      throw new WorkCalendarException(Code.INVALID_REQUEST);
    }
    final String normalizedCode = WorkCalendarRules.normalizeCode(source.getCode());
    if (getRepository().existsTenantCode(scope.tenantId(), normalizedCode, null)) {
      throw new WorkCalendarException(Code.DUPLICATE_CODE);
    }
    WorkCalendarEntity copy = new WorkCalendarEntity();
    copy.setTenantId(scope.tenantId());
    copy.setCode(normalizedCode);
    copy.setName(source.getName());
    copy.setWeekendDays(WorkCalendarRules.normalizeWeekendDays(source.getWeekendDays()));
    copy.setDescription(source.getDescription());
    copy.setBuiltIn(false);
    copy.setEnabled(true);
    copy.setSort(source.getSort() == null ? 0 : source.getSort());
    WorkCalendarEntity saved = super.create(copy);

    List<WorkCalendarDayEntity> sourceDays = dayRepository.findActiveByCalendarId(source.getId());
    if (!sourceDays.isEmpty()) {
      List<WorkCalendarDayEntity> clonedDays =
          sourceDays.stream()
              .map(
                  day -> {
                    WorkCalendarDayEntity cloned = new WorkCalendarDayEntity();
                    cloned.setCalendarId(saved.getId());
                    cloned.setCalendarDate(day.getCalendarDate());
                    cloned.setDayType(day.getDayType());
                    cloned.setName(day.getName());
                    cloned.setRemark(day.getRemark());
                    applyCreationAuditContext(cloned);
                    return cloned;
                  })
              .toList();
      dayRepository.saveAll(clonedDays);
    }
    return saved;
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public int importDays(
      String calendarId, List<WorkCalendarDayImportItem> items, boolean replaceYear) {
    WorkCalendarRules.Scope scope = WorkCalendarRules.resolveScope();
    if (calendarId == null || calendarId.isBlank()) {
      throw new WorkCalendarException(Code.INVALID_REQUEST);
    }
    WorkCalendarEntity calendar =
        findById(calendarId).orElseThrow(() -> new WorkCalendarException(Code.NOT_FOUND));
    WorkCalendarRules.requireWritable(calendar, scope);
    if (items == null || items.isEmpty() || items.size() > WorkCalendarRules.MAX_IMPORT_BATCH) {
      throw new WorkCalendarException(Code.INVALID_REQUEST);
    }

    Map<LocalDate, WorkCalendarDayImportItem> normalized = new LinkedHashMap<>();
    Set<Integer> affectedYears = new LinkedHashSet<>();
    for (WorkCalendarDayImportItem raw : items) {
      if (raw == null || raw.calendarDate() == null) {
        throw new WorkCalendarException(Code.INVALID_REQUEST);
      }
      String dayType = WorkCalendarRules.normalizeDayType(raw.dayType());
      String name = WorkCalendarRules.trimToNull(raw.name());
      if (name == null || name.length() > 128) {
        throw new WorkCalendarException(Code.INVALID_REQUEST);
      }
      String remark = WorkCalendarRules.trimToNull(raw.remark());
      if (remark != null && remark.length() > 255) {
        throw new WorkCalendarException(Code.INVALID_REQUEST);
      }
      normalized.put(
          raw.calendarDate(),
          new WorkCalendarDayImportItem(raw.calendarDate(), dayType, name, remark));
      affectedYears.add(raw.calendarDate().getYear());
    }

    if (replaceYear) {
      Instant now = Instant.now();
      for (int year : affectedYears) {
        List<WorkCalendarDayEntity> existingInYear =
            dayRepository.findActiveByCalendarIdAndDateBetween(
                calendar.getId(), LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31));
        for (WorkCalendarDayEntity existing : existingInYear) {
          if (!normalized.containsKey(existing.getCalendarDate())) {
            existing.setDeletedAt(now);
            applyModificationAuditContext(existing);
            dayRepository.save(existing);
          }
        }
      }
    }

    int count = 0;
    for (WorkCalendarDayImportItem item : normalized.values()) {
      WorkCalendarDayEntity entity =
          dayRepository
              .findActiveByCalendarIdAndDate(calendar.getId(), item.calendarDate())
              .orElseGet(
                  () -> {
                    WorkCalendarDayEntity created = new WorkCalendarDayEntity();
                    created.setCalendarId(calendar.getId());
                    created.setCalendarDate(item.calendarDate());
                    applyCreationAuditContext(created);
                    return created;
                  });
      entity.setDayType(item.dayType());
      entity.setName(item.name());
      entity.setRemark(item.remark());
      applyModificationAuditContext(entity);
      dayRepository.save(entity);
      count++;
    }
    return count;
  }

  private void normalizeForSave(
      WorkCalendarEntity entity, WorkCalendarEntity current, WorkCalendarRules.Scope scope) {
    if (entity == null) {
      throw new WorkCalendarException(Code.INVALID_REQUEST);
    }
    String rawCode =
        entity.getCode() != null
            ? entity.getCode()
            : (current != null ? current.getCode() : null);
    entity.setCode(WorkCalendarRules.normalizeCode(rawCode));
    String name = WorkCalendarRules.trimToNull(entity.getName());
    if (name == null && current != null) {
      name = current.getName();
    }
    if (name == null || name.length() > 128) {
      throw new WorkCalendarException(Code.INVALID_REQUEST);
    }
    entity.setName(name);
    String rawWeekends =
        entity.getWeekendDays() != null
            ? entity.getWeekendDays()
            : (current != null ? current.getWeekendDays() : null);
    entity.setWeekendDays(WorkCalendarRules.normalizeWeekendDays(rawWeekends));
    entity.setDescription(WorkCalendarRules.trimToNull(entity.getDescription()));
    if (entity.getEnabled() == null) {
      entity.setEnabled(current == null ? Boolean.TRUE : current.getEnabled());
    }
    if (entity.getSort() == null) {
      entity.setSort(current == null ? 0 : current.getSort());
    }
    entity.setTenantId(scope.platform() ? null : scope.tenantId());
    entity.setBuiltIn(current != null && Boolean.TRUE.equals(current.getBuiltIn()));
  }

  private void assertUniqueCode(
      WorkCalendarRules.Scope scope, String upperCode, String excludeId) {
    boolean exists =
        scope.platform()
            ? getRepository().existsPlatformCode(upperCode, excludeId)
            : getRepository().existsTenantCode(scope.tenantId(), upperCode, excludeId);
    if (exists) {
      throw new WorkCalendarException(Code.DUPLICATE_CODE);
    }
  }
}
