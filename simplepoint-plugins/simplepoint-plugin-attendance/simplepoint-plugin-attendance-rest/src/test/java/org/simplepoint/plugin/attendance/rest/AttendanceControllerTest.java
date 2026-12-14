package org.simplepoint.plugin.attendance.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.attendance.api.AttendanceException;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AttendanceGroupView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.CoordinateSystem;
import org.simplepoint.plugin.attendance.api.AttendanceModels.GeofenceSite;
import org.simplepoint.plugin.attendance.api.AttendanceModels.MonthlySummaryView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchRecordView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchResultStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ServerTimeView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.TodayAttendanceView;
import org.simplepoint.plugin.attendance.api.AttendanceService;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** MockMvc contract tests for attendance endpoints and namespaced error envelopes. */
class AttendanceControllerTest {

  private AttendanceService service;
  private MockMvc mvc;

  @BeforeEach
  void setUp() {
    service = mock(AttendanceService.class);
    mvc =
        MockMvcBuilders.standaloneSetup(new AttendanceController(service))
            .setControllerAdvice(new AttendanceExceptionHandler())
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
}
