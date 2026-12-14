package org.simplepoint.plugin.attendance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.attendance.api.AttendanceException;
import org.simplepoint.plugin.attendance.api.AttendanceModels.CoordinateSystem;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchCommand;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchResultStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchType;
import org.simplepoint.plugin.attendance.api.GeoCoordinateNormalizer;
import org.simplepoint.plugin.attendance.api.entity.AttendanceGroupEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendancePunchEntity;
import org.simplepoint.plugin.attendance.repository.AttendanceRepository;

/** Verifies server-authoritative clock, geofence/CRS normalization, Wi-Fi, mock & replay checks. */
class AttendanceServiceImplTest {

  private static final String WORKSPACE = "TENANT:tenant-acme";
  private static final String USER_ID = "user-1";

  @Test
  void evaluatesWgs84AgainstGcj02GeofenceWifiMockAndReplayPolicies() {
    AttendanceRepository repo = mock(AttendanceRepository.class);
    // 2026-04-15 08:55:00 Asia/Shanghai = 2026-04-15T00:55:00Z (on time for 09:00 shift)
    Clock morningClock = Clock.fixed(Instant.parse("2026-04-15T00:55:00Z"), ZoneOffset.UTC);
    AttendanceServiceImpl service = new AttendanceServiceImpl(repo, morningClock);

    String wifiHash = GeoCoordinateNormalizer.hashBssid("aa:bb:cc:dd:ee:ff");
    AttendanceGroupEntity group = new AttendanceGroupEntity();
    group.setId("grp-1");
    group.setWorkspace(WORKSPACE);
    group.setName("总部考勤组");
    group.setTimeZone("Asia/Shanghai");
    group.setShiftStartTime("09:00");
    group.setShiftEndTime("18:00");
    group.setGraceMinutes(5);
    group.setAllowFieldWork(true);
    group.setRequireFieldWorkPhoto(true);
    group.setRejectMockLocation(true);
    // Site defined in GCJ02 corresponding to WGS84 (39.908722, 116.397499)
    GeoCoordinateNormalizer.LatLng gcjSite =
        GeoCoordinateNormalizer.wgs84ToGcj02(39.908722, 116.397499);
    group.setGeofencesJson(
        """
        [{"siteId":"s1","name":"北京总部","latitude":%s,"longitude":%s,"radiusMeters":150,"coordinateSystem":"GCJ02"}]
        """
            .formatted(gcjSite.latitude(), gcjSite.longitude()));
    group.setWifiWhitelistJson(
        """
        [{"ssid":"SimplePoint-Office","bssidHash":"%s"}]
        """
            .formatted(wifiHash));

    when(repo.findGroups(WORKSPACE)).thenReturn(List.of(group));
    when(repo.findPunchByIdempotencyKey(eq(WORKSPACE), eq(USER_ID), any()))
        .thenReturn(Optional.empty());
    when(repo.existsByNonce(eq(WORKSPACE), eq(USER_ID), any())).thenReturn(false);
    when(repo.savePunch(any())).thenAnswer(inv -> inv.getArgument(0));

    AuthorizationContext ctx = mock(AuthorizationContext.class);
    when(ctx.getUserId()).thenReturn(USER_ID);
    when(ctx.getScopeType()).thenReturn(AuthorizationScopeType.TENANT);
    when(ctx.getAttribute("X-Tenant-Id")).thenReturn("tenant-acme");

    try (MockedStatic<AuthorizationContextHolder> holder =
        mockStatic(AuthorizationContextHolder.class)) {
      holder.when(AuthorizationContextHolder::getContext).thenReturn(ctx);

      // 1. WGS84 coordinates normalize cleanly into GCJ02 geofence (< 5m error)
      var normalPunch =
          service.punch(
              new PunchCommand(
                  "idem-1",
                  "nonce-1",
                  PunchType.CHECK_IN,
                  39.908722,
                  116.397499,
                  12.0,
                  CoordinateSystem.WGS84,
                  "北京东城",
                  "总部大厦",
                  null,
                  null,
                  false,
                  false,
                  null,
                  null,
                  "dev-1"));
      assertThat(normalPunch.status()).isEqualTo(PunchResultStatus.NORMAL);
      assertThat(normalPunch.matchedSiteName()).isEqualTo("北京总部");
      assertThat(normalPunch.distanceMeters()).isLessThan(10.0);

      // 2. Simulated mock GPS is hard-rejected when rejectMockLocation=true
      assertThatThrownBy(
              () ->
                  service.punch(
                      new PunchCommand(
                          "idem-2",
                          "nonce-2",
                          PunchType.CHECK_IN,
                          39.908722,
                          116.397499,
                          5.0,
                          CoordinateSystem.WGS84,
                          null,
                          null,
                          null,
                          null,
                          true,
                          false,
                          null,
                          null,
                          "dev-1")))
          .isInstanceOf(AttendanceException.class)
          .extracting(ex -> ((AttendanceException) ex).messageKey())
          .isEqualTo("attendance.error.mockLocationRejected");

      // 3. Wi-Fi BSSID hash whitelist succeeds even without GPS coordinates
      var wifiPunch =
          service.punch(
              new PunchCommand(
                  "idem-3",
                  "nonce-3",
                  PunchType.CHECK_IN,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  "SimplePoint-Office",
                  wifiHash,
                  false,
                  false,
                  null,
                  null,
                  "dev-1"));
      assertThat(wifiPunch.matchedWifiSsid()).isEqualTo("SimplePoint-Office");
      assertThat(wifiPunch.status()).isEqualTo(PunchResultStatus.NORMAL);

      // 4. Outside geofence without fieldWork flag is rejected
      assertThatThrownBy(
              () ->
                  service.punch(
                      new PunchCommand(
                          "idem-4",
                          "nonce-4",
                          PunchType.CHECK_IN,
                          31.2304,
                          121.4737,
                          15.0,
                          CoordinateSystem.GCJ02,
                          "上海",
                          null,
                          null,
                          null,
                          false,
                          false,
                          null,
                          null,
                          "dev-1")))
          .isInstanceOf(AttendanceException.class)
          .extracting(ex -> ((AttendanceException) ex).messageKey())
          .isEqualTo("attendance.error.outsideGeofence");

      // 5. Outside geofence with fieldWork + reason + live photo succeeds as OUTSIDE_FIELD
      var fieldPunch =
          service.punch(
              new PunchCommand(
                  "idem-5",
                  "nonce-5",
                  PunchType.CHECK_IN,
                  31.2304,
                  121.4737,
                  15.0,
                  CoordinateSystem.GCJ02,
                  "上海市黄浦区",
                  "客户现场",
                  null,
                  null,
                  false,
                  true,
                  "拜访华东大客户",
                  "att-photo-1",
                  "dev-1"));
      assertThat(fieldPunch.status()).isEqualTo(PunchResultStatus.OUTSIDE_FIELD);
      assertThat(fieldPunch.fieldWork()).isTrue();

      // 6. Reused nonce with a new idempotencyKey is rejected as replay
      when(repo.existsByNonce(WORKSPACE, USER_ID, "nonce-replayed")).thenReturn(true);
      assertThatThrownBy(
              () ->
                  service.punch(
                      new PunchCommand(
                          "idem-6",
                          "nonce-replayed",
                          PunchType.CHECK_IN,
                          null,
                          null,
                          null,
                          null,
                          null,
                          null,
                          null,
                          wifiHash,
                          false,
                          false,
                          null,
                          null,
                          "dev-1")))
          .isInstanceOf(AttendanceException.class)
          .extracting(ex -> ((AttendanceException) ex).messageKey())
          .isEqualTo("attendance.error.replayDetected");

      // 7. Monthly summary aggregates punched days and status counts cleanly
      AttendancePunchEntity savedLate = new AttendancePunchEntity();
      savedLate.setId("p-late");
      savedLate.setWorkDate("2026-04-15");
      savedLate.setPunchType("CHECK_IN");
      savedLate.setStatus("LATE");
      savedLate.setPunchedAt(Instant.parse("2026-04-15T01:20:00Z"));
      when(repo.findPunchesByMonth(WORKSPACE, USER_ID, "2026-04")).thenReturn(List.of(savedLate));

      var monthly = service.monthly("2026-04");
      assertThat(monthly.punchedDays()).isEqualTo(1);
      assertThat(monthly.lateCount()).isEqualTo(1);
    }
  }
}
