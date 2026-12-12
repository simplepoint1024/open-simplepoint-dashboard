package org.simplepoint.plugin.rbac.tenant.service.impl;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.base.service.impl.BaseServiceImpl;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarDayEntity;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarEntity;
import org.simplepoint.plugin.rbac.tenant.api.error.WorkCalendarException;
import org.simplepoint.plugin.rbac.tenant.api.error.WorkCalendarException.Code;
import org.simplepoint.plugin.rbac.tenant.api.repository.WorkCalendarDayRepository;
import org.simplepoint.plugin.rbac.tenant.api.repository.WorkCalendarRepository;
import org.simplepoint.plugin.rbac.tenant.api.service.WorkCalendarDayService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Service implementation for holiday and make-up workday overrides inside a work calendar. */
@Service
public class WorkCalendarDayServiceImpl
    extends BaseServiceImpl<WorkCalendarDayRepository, WorkCalendarDayEntity, String>
    implements WorkCalendarDayService {

  private static final Sort DEFAULT_CHRONOLOGICAL_SORT = Sort.by(Sort.Order.asc("calendarDate"));

  private final WorkCalendarRepository calendarRepository;

  /** Creates the work-calendar day service. */
  public WorkCalendarDayServiceImpl(
      WorkCalendarDayRepository repository,
      DetailsProviderService detailsProviderService,
      WorkCalendarRepository calendarRepository) {
    super(repository, detailsProviderService);
    this.calendarRepository = calendarRepository;
  }

  @Override
  protected boolean isDataScopeApplicable() {
    return false;
  }

  @Override
  public <S extends WorkCalendarDayEntity> Page<S> limit(
      Map<String, String> attributes, Pageable pageable) {
    throw new InvalidQueryException("所属工作日历 ID 不能为空");
  }

  @Override
  public Page<WorkCalendarDayEntity> limitInCalendar(
      String calendarId, Map<String, String> filters, Pageable pageable) {
    if (calendarId == null || calendarId.isBlank() || calendarId.length() > 255) {
      throw new InvalidQueryException("所属工作日历 ID 不能为空");
    }
    WorkCalendarRules.Scope scope = WorkCalendarRules.resolveScope();
    WorkCalendarEntity calendar =
        calendarRepository
            .findById(calendarId)
            .orElseThrow(() -> new WorkCalendarException(Code.NOT_FOUND));
    WorkCalendarRules.requireVisible(calendar, scope);
    Pageable effectivePageable =
        pageable.getSort().isSorted()
            ? pageable
            : PageRequest.of(
                pageable.getPageNumber(), pageable.getPageSize(), DEFAULT_CHRONOLOGICAL_SORT);
    return super.limitScoped(
        filters, Map.of("calendarId", "equals:" + calendarId), effectivePageable);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public <S extends WorkCalendarDayEntity> S create(S entity) {
    WorkCalendarRules.Scope scope = WorkCalendarRules.resolveScope();
    normalizeAndValidate(entity, null, scope);
    return super.create(entity);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public List<WorkCalendarDayEntity> create(Collection<WorkCalendarDayEntity> entities) {
    return entities.stream().map(this::create).toList();
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public <S extends WorkCalendarDayEntity> WorkCalendarDayEntity modifyById(S entity) {
    WorkCalendarRules.Scope scope = WorkCalendarRules.resolveScope();
    if (entity == null || entity.getId() == null || entity.getId().isBlank()) {
      throw new WorkCalendarException(Code.INVALID_REQUEST);
    }
    WorkCalendarDayEntity current =
        findById(entity.getId()).orElseThrow(() -> new WorkCalendarException(Code.NOT_FOUND));
    normalizeAndValidate(entity, current, scope);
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
    List<WorkCalendarDayEntity> targets = findAllByIds(ids);
    for (WorkCalendarDayEntity target : targets) {
      WorkCalendarEntity owner =
          calendarRepository
              .findById(target.getCalendarId())
              .orElseThrow(() -> new WorkCalendarException(Code.NOT_FOUND));
      WorkCalendarRules.requireWritable(owner, scope);
    }
    super.removeByIds(ids);
  }

  private void normalizeAndValidate(
      WorkCalendarDayEntity entity,
      WorkCalendarDayEntity current,
      WorkCalendarRules.Scope scope) {
    if (entity == null) {
      throw new WorkCalendarException(Code.INVALID_REQUEST);
    }
    String calendarId = WorkCalendarRules.trimToNull(entity.getCalendarId());
    if (calendarId == null && current != null) {
      calendarId = current.getCalendarId();
    }
    if (calendarId == null) {
      throw new WorkCalendarException(Code.INVALID_REQUEST);
    }
    if (current != null && !Objects.equals(current.getCalendarId(), calendarId)) {
      throw new WorkCalendarException(Code.INVALID_REQUEST);
    }
    WorkCalendarEntity owner =
        calendarRepository
            .findById(calendarId)
            .orElseThrow(() -> new WorkCalendarException(Code.NOT_FOUND));
    WorkCalendarRules.requireWritable(owner, scope);

    entity.setCalendarId(calendarId);
    if (entity.getCalendarDate() == null && current != null) {
      entity.setCalendarDate(current.getCalendarDate());
    }
    if (entity.getCalendarDate() == null) {
      throw new WorkCalendarException(Code.INVALID_REQUEST);
    }
    String rawDayType =
        entity.getDayType() != null
            ? entity.getDayType()
            : (current != null ? current.getDayType() : null);
    entity.setDayType(WorkCalendarRules.normalizeDayType(rawDayType));
    String name = WorkCalendarRules.trimToNull(entity.getName());
    if (name == null && current != null) {
      name = current.getName();
    }
    if (name == null || name.length() > 128) {
      throw new WorkCalendarException(Code.INVALID_REQUEST);
    }
    entity.setName(name);
    entity.setRemark(WorkCalendarRules.trimToNull(entity.getRemark()));

    getRepository()
        .findActiveByCalendarIdAndDate(calendarId, entity.getCalendarDate())
        .filter(existing -> current == null || !Objects.equals(existing.getId(), current.getId()))
        .ifPresent(
            conflict -> {
              throw new WorkCalendarException(Code.DUPLICATE_DATE);
            });
  }
}
