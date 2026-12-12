package org.simplepoint.plugin.rbac.tenant.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarDayEntity;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarEntity;
import org.simplepoint.plugin.rbac.tenant.api.repository.WorkCalendarDayRepository;
import org.simplepoint.plugin.rbac.tenant.api.repository.WorkCalendarRepository;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.DefaultOAuth2AuthenticatedPrincipal;

class WorkCalendarDirectoryImplTest {

  private final WorkCalendarRepository calendarRepository = mock(WorkCalendarRepository.class);
  private final WorkCalendarDayRepository dayRepository = mock(WorkCalendarDayRepository.class);
  private final WorkCalendarDirectoryImpl directory =
      new WorkCalendarDirectoryImpl(calendarRepository, dayRepository);

  @AfterEach
  void clearSecurity() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void rejectsUnauthenticatedCaller() {
    SecurityContextHolder.clearContext();
    assertThatThrownBy(() -> directory.listActiveCalendars("tenant-1"))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  void mergesPlatformTemplatesWithTenantOverridesByCode() {
    authenticateService("simplepoint-service-app");
    WorkCalendarEntity std = calendar("c-std", null, "STANDARD", "标准双休", "SATURDAY,SUNDAY", true);
    WorkCalendarEntity cnPlatform =
        calendar("c-cn-p", null, "CN_LEGAL", "中国法定工作日历", "SATURDAY,SUNDAY", true);
    WorkCalendarEntity cnTenant =
        calendar("c-cn-t", "tenant-1", "CN_LEGAL", "企业定制中国法定工作日历", "SATURDAY,SUNDAY", false);
    when(calendarRepository.findActiveEnabledForTenant("tenant-1"))
        .thenReturn(List.of(std, cnPlatform, cnTenant));

    WorkCalendarDayEntity holiday =
        day("d-1", "c-cn-t", LocalDate.of(2026, 10, 1), "HOLIDAY", "国庆节");
    WorkCalendarDayEntity companyHoliday =
        day("d-2", "c-cn-t", LocalDate.of(2026, 12, 23), "HOLIDAY", "司庆日");
    WorkCalendarDayEntity makeup =
        day("d-3", "c-cn-t", LocalDate.of(2026, 10, 10), "WORKDAY", "国庆调休补班");
    when(dayRepository.findActiveByCalendarIds(List.of("c-std", "c-cn-t")))
        .thenReturn(List.of(holiday, companyHoliday, makeup));

    List<WorkCalendarSnapshot> snapshots = directory.listActiveCalendars("tenant-1");

    assertThat(snapshots).hasSize(2);
    assertThat(snapshots.get(0).code()).isEqualTo("STANDARD");
    assertThat(snapshots.get(0).holidays()).isEmpty();
    assertThat(snapshots.get(1).code()).isEqualTo("CN_LEGAL");
    assertThat(snapshots.get(1).name()).isEqualTo("企业定制中国法定工作日历");
    assertThat(snapshots.get(1).holidays()).containsExactly("2026-10-01", "2026-12-23");
    assertThat(snapshots.get(1).workdays()).containsExactly("2026-10-10");
  }

  private static void authenticateService(String clientId) {
    SecurityContextHolder.getContext()
        .setAuthentication(
            new TestingAuthenticationToken(
                new DefaultOAuth2AuthenticatedPrincipal(
                    clientId,
                    Map.of("client_id", clientId, "grant_type", "client_credentials"),
                    List.of()),
                null,
                "SCOPE_service-router.invoke"));
  }

  private static WorkCalendarEntity calendar(
      String id, String tenantId, String code, String name, String weekends, boolean builtIn) {
    WorkCalendarEntity entity = new WorkCalendarEntity();
    entity.setId(id);
    entity.setTenantId(tenantId);
    entity.setCode(code);
    entity.setName(name);
    entity.setWeekendDays(weekends);
    entity.setBuiltIn(builtIn);
    entity.setEnabled(true);
    return entity;
  }

  private static WorkCalendarDayEntity day(
      String id, String calendarId, LocalDate date, String type, String name) {
    WorkCalendarDayEntity entity = new WorkCalendarDayEntity();
    entity.setId(id);
    entity.setCalendarId(calendarId);
    entity.setCalendarDate(date);
    entity.setDayType(type);
    entity.setName(name);
    return entity;
  }
}
