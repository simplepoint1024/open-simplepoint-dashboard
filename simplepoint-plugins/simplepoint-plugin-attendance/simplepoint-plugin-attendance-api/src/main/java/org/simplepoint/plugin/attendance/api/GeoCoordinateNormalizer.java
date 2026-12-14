package org.simplepoint.plugin.attendance.api;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.simplepoint.plugin.attendance.api.AttendanceModels.CoordinateSystem;

/**
 * Pure-Java geodesic utilities shared across attendance geofence evaluation and anti-spoofing
 * verification: lossless WGS-84 / GCJ-02 normalization, Haversine distance, and BSSID hashing.
 */
public final class GeoCoordinateNormalizer {

  private static final double EARTH_RADIUS_METERS = 6_371_000.0;
  private static final double GCJ_A = 6_378_245.0;
  private static final double GCJ_EE = 0.00669342162296594323;

  private GeoCoordinateNormalizer() {}

  /** Two-dimensional geographic coordinate pair. */
  public record LatLng(double latitude, double longitude) {}

  /** Normalizes a point from {@code from} into {@code to} coordinate system. */
  public static LatLng normalize(
      final double latitude,
      final double longitude,
      final CoordinateSystem from,
      final CoordinateSystem to) {
    if (from == to) {
      return new LatLng(latitude, longitude);
    }
    if (from == CoordinateSystem.WGS84 && to == CoordinateSystem.GCJ02) {
      return wgs84ToGcj02(latitude, longitude);
    }
    return gcj02ToWgs84(latitude, longitude);
  }

  /** Computes Haversine surface distance in meters after normalizing into {@code targetSystem}. */
  public static double distanceMeters(
      final double lat1,
      final double lng1,
      final CoordinateSystem crs1,
      final double lat2,
      final double lng2,
      final CoordinateSystem crs2) {
    LatLng p1 = normalize(lat1, lng1, crs1, crs2);
    double deltaLat = Math.toRadians(lat2 - p1.latitude());
    double deltaLng = Math.toRadians(lng2 - p1.longitude());
    double sinLat = Math.sin(deltaLat / 2.0);
    double sinLng = Math.sin(deltaLng / 2.0);
    double a =
        sinLat * sinLat
            + Math.cos(Math.toRadians(p1.latitude()))
                * Math.cos(Math.toRadians(lat2))
                * sinLng
                * sinLng;
    double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
    return EARTH_RADIUS_METERS * c;
  }

  /** Converts a WGS-84 coordinate to GCJ-02 (pass-through outside Mainland China bbox). */
  public static LatLng wgs84ToGcj02(final double wgsLat, final double wgsLng) {
    if (isOutsideChina(wgsLat, wgsLng)) {
      return new LatLng(wgsLat, wgsLng);
    }
    double deltaLat = transformLat(wgsLng - 105.0, wgsLat - 35.0);
    double deltaLng = transformLng(wgsLng - 105.0, wgsLat - 35.0);
    double radLat = wgsLat / 180.0 * Math.PI;
    double magic = Math.sin(radLat);
    magic = 1.0 - GCJ_EE * magic * magic;
    double sqrtMagic = Math.sqrt(magic);
    deltaLat = (deltaLat * 180.0) / ((GCJ_A * (1.0 - GCJ_EE)) / (magic * sqrtMagic) * Math.PI);
    deltaLng = (deltaLng * 180.0) / (GCJ_A / sqrtMagic * Math.cos(radLat) * Math.PI);
    return new LatLng(wgsLat + deltaLat, wgsLng + deltaLng);
  }

  /** Converts a GCJ-02 coordinate back to WGS-84 using 3-step fixed-point refinement. */
  public static LatLng gcj02ToWgs84(final double gcjLat, final double gcjLng) {
    if (isOutsideChina(gcjLat, gcjLng)) {
      return new LatLng(gcjLat, gcjLng);
    }
    double wgsLat = gcjLat;
    double wgsLng = gcjLng;
    for (int i = 0; i < 3; i++) {
      LatLng projected = wgs84ToGcj02(wgsLat, wgsLng);
      wgsLat += gcjLat - projected.latitude();
      wgsLng += gcjLng - projected.longitude();
    }
    return new LatLng(wgsLat, wgsLng);
  }

  /**
   * Computes canonical lowercase SHA-256 hex digest of a Wi-Fi router BSSID so raw MAC addresses
   * are never persisted or transmitted in plaintext.
   */
  public static String hashBssid(final String rawBssid) {
    if (rawBssid == null || rawBssid.isBlank()) {
      return "";
    }
    String canonical = rawBssid.trim().toLowerCase().replace('-', ':');
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 unavailable", ex);
    }
  }

  private static boolean isOutsideChina(final double lat, final double lng) {
    return lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271;
  }

  private static double transformLat(final double x, final double y) {
    double ret =
        -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x));
    ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
    ret += (20.0 * Math.sin(y * Math.PI) + 40.0 * Math.sin(y / 3.0 * Math.PI)) * 2.0 / 3.0;
    ret +=
        (160.0 * Math.sin(y / 12.0 * Math.PI) + 320.0 * Math.sin(y * Math.PI / 30.0)) * 2.0 / 3.0;
    return ret;
  }

  private static double transformLng(final double x, final double y) {
    double ret =
        300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x));
    ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
    ret += (20.0 * Math.sin(x * Math.PI) + 40.0 * Math.sin(x / 3.0 * Math.PI)) * 2.0 / 3.0;
    ret +=
        (150.0 * Math.sin(x / 12.0 * Math.PI) + 300.0 * Math.sin(x / 30.0 * Math.PI)) * 2.0 / 3.0;
    return ret;
  }
}
