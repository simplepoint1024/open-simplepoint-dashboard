package org.simplepoint.plugin.attendance.rest;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.api.security.service.JsonSchemaDetailsService;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.attendance.api.AttendanceException;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AttendanceCapabilitiesView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AttendanceGroupView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.CoordinateSystem;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DailyLedgerView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DailyStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DayType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.GeofenceSite;
import org.simplepoint.plugin.attendance.api.AttendanceModels.MonthlySummaryView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchAuditView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchRecordView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchResultStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.RosterRowView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ServerTimeView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.TeamMonthlySummaryRow;
import org.simplepoint.plugin.attendance.api.AttendanceModels.TodayAttendanceView;
import org.simplepoint.plugin.attendance.api.AttendanceService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** MockMvc contract tests for attendance endpoints and namespaced error envelopes. */
class AttendanceControllerTest {

  private final ObjectMapper mapper = new ObjectMapper();
  private AttendanceService service;
  private MockMvc mvc;

  @BeforeEach
  void setUp() {
    service = mock(AttendanceService.class);
    mvc =
        MockMvcBuilders.standaloneSetup(new AttendanceController(service))
            .setControllerAdvice(new AttendanceExceptionHandler())
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .build();
  }

  @Test
  void servesAuthoritativeServerTimeAndTodayView() throws Exception {
    Instant now = Instant.parse("2026-04-20T00:55:00Z");
    when(service.serverTime())
        .thenReturn(new ServerTimeView(now, now.toEpochMilli(), "Asia/Shanghai"));
    AttendanceGroupView group =
        new AttendanceGroupView(
            "grp-1",
            "北京总部",
            "Asia/Shanghai",
            "09:00",
            "18:00",
            5,
            true,
            true,
            true,
            List.of(
                new GeofenceSite("site-1", "望京中心", 39.9929, 116.4810, 200, CoordinateSystem.GCJ02)),
            List.of());
    when(service.today())
        .thenReturn(new TodayAttendanceView("2026-04-20", now, group, null, null, List.of()));

    mvc.perform(get("/attendance/server-time"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.timeZone").value("Asia/Shanghai"))
        .andExpect(jsonPath("$.epochMillis").value(now.toEpochMilli()));

    mvc.perform(get("/attendance/today"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.workDate").value("2026-04-20"))
        .andExpect(jsonPath("$.group.name").value("北京总部"))
        .andExpect(jsonPath("$.group.geofences[0].radiusMeters").value(200));
  }

  @Test
  void acceptsPunchAndReturnsMonthlySummary() throws Exception {
    Instant punchedAt = Instant.parse("2026-04-20T00:58:00Z");
    PunchRecordView record =
        new PunchRecordView(
            "punch-1",
            "2026-04-20",
            PunchType.CHECK_IN,
            PunchResultStatus.NORMAL,
            punchedAt,
            39.9929,
            116.4810,
            12.0,
            CoordinateSystem.GCJ02,
            8.4,
            "望京中心",
            null,
            "北京市朝阳区望京",
            false,
            null,
            null);
    when(service.punch(any())).thenReturn(record);
    when(service.monthly("2026-04"))
        .thenReturn(new MonthlySummaryView("2026-04", 1, 1, 0, 0, 0, List.of(record)));

    String body =
        """
        {
          "idempotencyKey": "idem-001",
          "nonce": "nonce-001",
          "punchType": "CHECK_IN",
          "latitude": 39.9929,
          "longitude": 116.4810,
          "accuracyMeters": 12.0,
          "coordinateSystem": "GCJ02",
          "isMockDetected": false,
          "fieldWork": false
        }
        """;

    mvc.perform(post("/attendance/punch").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value("punch-1"))
        .andExpect(jsonPath("$.status").value("NORMAL"))
        .andExpect(jsonPath("$.matchedSiteName").value("望京中心"));

    mvc.perform(get("/attendance/monthly").param("month", "2026-04"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.yearMonth").value("2026-04"))
        .andExpect(jsonPath("$.punchedDays").value(1))
        .andExpect(jsonPath("$.normalCount").value(1));
  }

  @Test
  void mapsDomainExceptionToNamespacedErrorEnvelope() throws Exception {
    when(service.punch(any()))
        .thenThrow(
            new AttendanceException(
                422,
                "ATTENDANCE_MOCK_LOCATION_REJECTED",
                "attendance.error.mockLocationRejected",
                "检测到虚拟定位或位置模拟，打卡已拒绝"));

    mvc.perform(
            post("/attendance/punch")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"idempotencyKey\":\"idem-2\",\"punchType\":\"CHECK_IN\"}"))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("ATTENDANCE_MOCK_LOCATION_REJECTED"))
        .andExpect(jsonPath("$.messageKey").value("attendance.error.mockLocationRejected"));
  }

  @Test
  void servesAllSevenPagedEndpointsAndCapabilityFilteredSchemasAndMapsInvalidQuery()
      throws Exception {
    MockMvc schemaMvc =
        MockMvcBuilders.standaloneSetup(new AttendanceController(service, detailsProvider()))
            .setControllerAdvice(new AttendanceExceptionHandler())
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .build();

    ShiftView shift =
        new ShiftView(
            "s-1",
            "STD",
            "标准白班",
            ShiftType.FIXED,
            "09:00",
            "18:00",
            false,
            "12:00",
            "13:00",
            60,
            480,
            5,
            0,
            0,
            "#1677ff",
            true);
    AttendanceGroupView group =
        new AttendanceGroupView(
            "g-1", "总部", "Asia/Shanghai", "09:00", "18:00", 5, true, false, true, List.of(), List.of());
    DailyLedgerView daily =
        new DailyLedgerView(
            "dl-1",
            "u-1",
            "张三",
            "研发部",
            "g-1",
            "总部",
            "s-1",
            "标准白班",
            "2026-05-12",
            DayType.WORKDAY,
            DailyStatus.MISSING_IN,
            null,
            null,
            0,
            0,
            0,
            0,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            0,
            1,
            true,
            null,
            Instant.parse("2026-05-12T10:00:00Z"));
    PunchAuditView punch =
        new PunchAuditView(
            "p-1",
            "u-1",
            "张三",
            "研发部",
            "g-1",
            "总部",
            "2026-05-12",
            PunchType.CHECK_IN,
            PunchResultStatus.OUTSIDE_FIELD,
            Instant.parse("2026-05-12T01:00:00Z"),
            39.9,
            116.4,
            10.0,
            CoordinateSystem.GCJ02,
            250.0,
            null,
            null,
            "客户现场",
            true,
            "拜访",
            null,
            false,
            "ios-1");
    TeamMonthlySummaryRow teamRow =
        new TeamMonthlySummaryRow(
            "u-1",
            "张三",
            "dept-rd",
            "研发部",
            "总部",
            22,
            21,
            20,
            1,
            10,
            0,
            0,
            0,
            0,
            BigDecimal.ONE,
            BigDecimal.ZERO,
            1,
            new BigDecimal("168.00"),
            new BigDecimal("4.50"),
            1);
    RosterRowView rosterRow =
        new RosterRowView("u-1", "张三", "dept-rd", "研发部", "g-1", "总部", List.of());

    when(service.queryShiftsPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(shift), PageRequest.of(0, 50), 1));
    when(service.queryGroupsPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(group), PageRequest.of(0, 50), 1));
    when(service.queryDailyPage(any(), any(), eq("2026-05"), any(), any(), any()))
        .thenReturn(new PageImpl<>(List.of(daily), PageRequest.of(0, 50), 1));
    when(service.queryPunchesPage(any(), any(), eq("2026-05"), any(), any(), any()))
        .thenReturn(new PageImpl<>(List.of(punch), PageRequest.of(0, 50), 1));
    when(service.queryTeamMonthlyPage(eq("2026-05"), any(), any(), any()))
        .thenReturn(new PageImpl<>(List.of(teamRow), PageRequest.of(0, 50), 1));
    when(service.queryRostersPage(eq("2026-05"), any(), any(), any(), any()))
        .thenReturn(new PageImpl<>(List.of(rosterRow), PageRequest.of(0, 50), 1));
    when(service.queryMyMonthlyPage(eq("2026-05"), any(), any()))
        .thenReturn(new PageImpl<>(List.of(daily), PageRequest.of(0, 50), 1));

    schemaMvc
        .perform(get("/attendance/shifts/page").param("page", "0").param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].code").value("STD"));
    schemaMvc
        .perform(get("/attendance/groups/page").param("page", "0").param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].name").value("总部"));
    schemaMvc
        .perform(get("/attendance/daily/page").param("month", "2026-05"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].status").value("MISSING_IN"));
    schemaMvc
        .perform(get("/attendance/punches/page").param("month", "2026-05"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].outOfRange").value(true));
    schemaMvc
        .perform(get("/attendance/monthly/team/page").param("month", "2026-05"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value("u-1"));
    schemaMvc
        .perform(get("/attendance/rosters/page").param("month", "2026-05"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value("u-1"));
    schemaMvc
        .perform(get("/attendance/monthly/my/page").param("month", "2026-05"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].workDate").value("2026-05-12"));

    // Manager capabilities expose full manage buttons
    when(service.capabilities())
        .thenReturn(new AttendanceCapabilitiesView(true, true, false, "t-1", "Asia/Shanghai"));
    schemaMvc
        .perform(get("/attendance/shifts/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema['x-query'].fields.code.sortable").value(true))
        .andExpect(jsonPath("$.buttons", hasSize(3)))
        .andExpect(jsonPath("$.buttons[*].key", containsInAnyOrder("add", "edit", "delete")));
    schemaMvc
        .perform(get("/attendance/groups/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(3)));
    schemaMvc
        .perform(get("/attendance/daily/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(3)))
        .andExpect(
            jsonPath(
                "$.buttons[*].key",
                containsInAnyOrder("recalculate", "adjustment", "dispatchReminders")));
    schemaMvc
        .perform(get("/attendance/rosters/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(1)))
        .andExpect(jsonPath("$.buttons[0].key").value("batchRoster"));
    schemaMvc
        .perform(get("/attendance/monthly/team/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(1)))
        .andExpect(jsonPath("$.buttons[0].key").value("export"));
    schemaMvc
        .perform(get("/attendance/punches/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(0)));
    schemaMvc
        .perform(get("/attendance/monthly/my/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(0)));

    // Locker-only capabilities expose lock/unlock/export on team monthly, zero buttons on shifts/daily
    when(service.capabilities())
        .thenReturn(new AttendanceCapabilitiesView(false, false, true, "t-1", "Asia/Shanghai"));
    schemaMvc
        .perform(get("/attendance/monthly/team/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(3)))
        .andExpect(jsonPath("$.buttons[*].key", containsInAnyOrder("lock", "unlock", "export")));
    schemaMvc
        .perform(get("/attendance/shifts/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(0)));
    schemaMvc
        .perform(get("/attendance/daily/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(0)));
    schemaMvc
        .perform(get("/attendance/rosters/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(0)));

    // InvalidQueryException maps cleanly to HTTP 400 INVALID_QUERY
    when(service.queryShiftsPage(any(), any()))
        .thenThrow(new InvalidQueryException("此字段或操作未开放查询"));
    schemaMvc
        .perform(get("/attendance/shifts/page").param("color", "equals:red"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_QUERY"))
        .andExpect(jsonPath("$.messageKey").value("error.badRequest"));
  }

  @SuppressWarnings("unchecked")
  private ObjectProvider<DetailsProviderService> detailsProvider() {
    DetailsProviderService details = mock(DetailsProviderService.class);
    when(details.getDialect(JsonSchemaDetailsService.class))
        .thenReturn(mock(JsonSchemaDetailsService.class));
    JsonSchemaGenerator generator =
        modelClass -> {
          ObjectNode root = mapper.createObjectNode();
          root.put("type", "object");
          root.putObject("properties");
          return root;
        };
    when(details.getDialect(JsonSchemaGenerator.class)).thenReturn(generator);
    ObjectProvider<DetailsProviderService> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(details);
    return provider;
  }
}
