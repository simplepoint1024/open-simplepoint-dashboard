package org.simplepoint.api.numbering;

/** Transportable, versioned rule for a server-owned business number. */
public record SerialNumberRule(
    int version, Mode mode, String expression, Reset reset, String zone, Integer start) {
  public enum Mode { UUID, SNOWFLAKE, CUSTOM }

  public enum Reset { NEVER, YEAR, MONTH, DAY }

  private static final java.util.Set<String> ZONES = java.time.ZoneId.getAvailableZoneIds();

  public static java.util.List<String> timeZones() {
    return ZONES.stream().sorted().toList();
  }

  public SerialNumberRule {
    if (version != 1 || mode == null) {
      throw new IllegalArgumentException("Unsupported serial number rule");
    }
    if (mode == Mode.CUSTOM) {
      if (reset == null || zone == null || zone.isBlank() || zone.length() > 64
          || start == null || start < 1 || start > 999_999_999) {
        throw new IllegalArgumentException("Invalid custom serial number settings");
      }
      if (!ZONES.contains(zone)) {
        throw new IllegalArgumentException("Serial number time zone must be an IANA identifier");
      }
      SerialNumberFormat.compile(expression, reset);
    } else if (expression != null || reset != null || zone != null || start != null) {
      throw new IllegalArgumentException("Identifier mode does not accept custom settings");
    }
  }
}
