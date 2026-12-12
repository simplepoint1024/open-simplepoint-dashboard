package org.simplepoint.plugin.rbac.tenant.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarDayEntity;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarEntity;
import org.simplepoint.plugin.rbac.tenant.api.error.WorkCalendarException;
import org.simplepoint.plugin.rbac.tenant.api.error.WorkCalendarException.Code;
import org.simplepoint.plugin.rbac.tenant.api.repository.WorkCalendarDayRepository;
import org.simplepoint.plugin.rbac.tenant.api.repository.WorkCalendarRepository;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarDayImportItem;

class WorkCalendarServiceImplTest {

  private WorkCalendarRepository calendarRepository;
  private WorkCalendarDayRepository dayRepository;
  private DetailsProviderService detailsProviderService;
  private WorkCalendarServiceImpl service;

  @BeforeEach
  void setUp() {
    calendarRepository = mock(WorkCalendarRepository.class);
    dayRepository = mock(WorkCalendarDayRepository.class);
    detailsProviderService = mock(DetailsProviderService.class);
    when(calendarRepository.getDomainClass()).thenReturn(WorkCalendarEntity.class);
    when(detailsProviderService.getDialects(any())).thenReturn(Set.of());
    service = new WorkCalendarServiceImpl(calendarRepository, detailsProviderService, dayRepository);
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void blocksTenantModificationOfPlatformTemplate() {
    setTenantContext("tenant-1", "user-1");
    WorkCalendarEntity template = platformTemplate("c-cn", "CN_LEGAL");
    when(calendarRepository.findById("c-cn")).thenReturn(Optional.of(template));

    WorkCalendarEntity update = new WorkCalendarEntity();
    update.setId("c-cn");
    update.setCode("CN_LEGAL");
    update.setName("篡改模板");

    assertThatThrownBy(() -> service.modifyById(update))
        .isInstanceOf(WorkCalendarException.class)
        .extracting(ex -> ((WorkCalendarException) ex).code())
        .isEqualTo(Code.PLATFORM_TEMPLATE_READONLY);
  }

  @Test
  void blocksPlatformDeletionOfBuiltInCalendar() {
    setPlatformAdminContext("admin-1");
    WorkCalendarEntity template = platformTemplate("c-cn", "CN_LEGAL");
    when(calendarRepository.findAllByIds(List.of("c-cn"))).thenReturn(List.of(template));

    assertThatThrownBy(() -> service.removeByIds(List.of("c-cn")))
        .isInstanceOf(WorkCalendarException.class)
        .extracting(ex -> ((WorkCalendarException) ex).code())
        .isEqualTo(Code.BUILTIN_PROTECTED);
  }

  @Test
  void copyToTenantClonesTemplateAndDaysKeepingSameCode() {
    setTenantContext("tenant-1", "user-1");
    WorkCalendarEntity template = platformTemplate("c-cn", "CN_LEGAL");
    when(calendarRepository.findById("c-cn")).thenReturn(Optional.of(template));
    when(calendarRepository.existsTenantCode("tenant-1", "CN_LEGAL", null)).thenReturn(false);
    when(calendarRepository.save(any(WorkCalendarEntity.class)))
        .thenAnswer(
            inv -> {
              WorkCalendarEntity saved = inv.getArgument(0);
              saved.setId("c-cn-tenant-1");
              return saved;
            });

    WorkCalendarDayEntity day = new WorkCalendarDayEntity();
    day.setId("d-1");
    day.setCalendarId("c-cn");
    day.setCalendarDate(LocalDate.of(2026, 10, 1));
    day.setDayType("HOLIDAY");
    day.setName("国庆节");
    when(dayRepository.findActiveByCalendarId("c-cn")).thenReturn(List.of(day));
    when(dayRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

    WorkCalendarEntity cloned = service.copyToTenant("c-cn");

    assertThat(cloned.getId()).isEqualTo("c-cn-tenant-1");
    assertThat(cloned.getTenantId()).isEqualTo("tenant-1");
    assertThat(cloned.getCode()).isEqualTo("CN_LEGAL");
    assertThat(cloned.getBuiltIn()).isFalse();

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<WorkCalendarDayEntity>> captor = ArgumentCaptor.forClass(List.class);
    verify(dayRepository).saveAll(captor.capture());
    assertThat(captor.getValue()).hasSize(1);
    assertThat(captor.getValue().getFirst().getCalendarId()).isEqualTo("c-cn-tenant-1");
    assertThat(captor.getValue().getFirst().getCalendarDate()).isEqualTo(LocalDate.of(2026, 10, 1));
  }

  @Test
  void importDaysReplacesExistingEntriesInSameYearOnly() {
    setTenantContext("tenant-1", "user-1");
    WorkCalendarEntity owned = new WorkCalendarEntity();
    owned.setId("c-tenant");
    owned.setTenantId("tenant-1");
    owned.setCode("CN_LEGAL");
    owned.setName("组织日历");
    owned.setWeekendDays("SATURDAY,SUNDAY");
    owned.setBuiltIn(false);
    owned.setEnabled(true);
    when(calendarRepository.findById("c-tenant")).thenReturn(Optional.of(owned));

    WorkCalendarDayEntity obsolete = new WorkCalendarDayEntity();
    obsolete.setId("d-old");
    obsolete.setCalendarId("c-tenant");
    obsolete.setCalendarDate(LocalDate.of(2027, 1, 2));
    obsolete.setDayType("HOLIDAY");
    obsolete.setName("旧假期");
    when(dayRepository.findActiveByCalendarIdAndDateBetween(
            "c-tenant", LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31)))
        .thenReturn(List.of(obsolete));
    when(dayRepository.findActiveByCalendarIdAndDate("c-tenant", LocalDate.of(2027, 1, 1)))
        .thenReturn(Optional.empty());
    when(dayRepository.save(any(WorkCalendarDayEntity.class)))
        .thenAnswer(inv -> inv.getArgument(0));

    int count =
        service.importDays(
            "c-tenant",
            List.of(new WorkCalendarDayImportItem(LocalDate.of(2027, 1, 1), "HOLIDAY", "元旦", "放假")),
            true);

    assertThat(count).isEqualTo(1);
    assertThat(obsolete.getDeletedAt()).isNotNull();
  }

  private static WorkCalendarEntity platformTemplate(String id, String code) {
    WorkCalendarEntity entity = new WorkCalendarEntity();
    entity.setId(id);
    entity.setTenantId(null);
    entity.setCode(code);
    entity.setName("中国法定工作日历");
    entity.setWeekendDays("SATURDAY,SUNDAY");
    entity.setBuiltIn(true);
    entity.setEnabled(true);
    return entity;
  }

  private static void setTenantContext(String tenantId, String userId) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setIsAdministrator(false);
    ctx.setAttributes(Map.of("X-Tenant-Id", tenantId));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static void setPlatformAdminContext(String userId) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.PLATFORM);
    ctx.setIsAdministrator(true);
    ctx.setRoles(List.of("ROLE_Administrator"));
    ctx.setAttributes(Map.of());
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }
}
