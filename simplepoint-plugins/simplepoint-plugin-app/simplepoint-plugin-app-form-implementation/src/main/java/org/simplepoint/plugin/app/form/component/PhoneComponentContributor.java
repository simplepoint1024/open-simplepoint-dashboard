package org.simplepoint.plugin.app.form.component;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.simplepoint.plugin.app.form.api.ApplicationFormApiVersion;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormComponentDescriptor;
import org.simplepoint.plugin.app.form.api.model.FormComponentPropertyDescriptor;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.api.service.FormComponentContributor;

/**
 * Standard APP form component {@code field.phone@1} providing locale/region-adaptive international
 * phone number input and server-side E.164 / regional format enforcement.
 */
public final class PhoneComponentContributor implements FormComponentContributor {

  public static final String PHONE_TYPE = "field.phone";
  public static final String DEFAULT_REGION_AUTO = "AUTO";
  private static final int MAX_ALLOWED_REGIONS = 50;

  private record RegionRule(
      String region, String dialCode, Pattern nationalPattern, Pattern mobilePattern) {}

  private static final Map<String, RegionRule> REGIONS = buildRegions();
  private static final List<RegionRule> BY_DIAL_LENGTH =
      REGIONS.values().stream()
          .sorted((a, b) -> Integer.compare(b.dialCode().length(), a.dialCode().length()))
          .toList();
  private static final Pattern GENERIC_E164 = Pattern.compile("^\\+[1-9]\\d{6,14}$");

  @Override
  public Collection<FormComponentDescriptor> descriptors() {
    return List.of(
        new FormComponentDescriptor(
            PHONE_TYPE,
            ApplicationFormApiVersion.RENDERER_V1,
            false,
            true,
            Set.of(FormFieldType.STRING),
            Map.of(
                "defaultRegion",
                new FormComponentPropertyDescriptor(
                    "defaultRegion",
                    Set.of(FormValueKind.STRING),
                    false,
                    new FormValue(FormValueKind.STRING, "AUTO")),
                "allowedRegions",
                new FormComponentPropertyDescriptor(
                    "allowedRegions", Set.of(FormValueKind.STRING), false, null),
                "allowInternational",
                new FormComponentPropertyDescriptor(
                    "allowInternational",
                    Set.of(FormValueKind.BOOLEAN),
                    false,
                    new FormValue(FormValueKind.BOOLEAN, "true")),
                "requireMobile",
                new FormComponentPropertyDescriptor(
                    "requireMobile",
                    Set.of(FormValueKind.BOOLEAN),
                    false,
                    new FormValue(FormValueKind.BOOLEAN, "false"))),
            Set.of(),
            Set.of()));
  }

  @Override
  public void validate(final FormComponentDefinition component) {
    String def = defaultRegion(component);
    if (!DEFAULT_REGION_AUTO.equals(def) && !REGIONS.containsKey(def)) {
      throw invalid("Unsupported phone defaultRegion: " + def);
    }
    Set<String> allowed = allowedRegions(component);
    if (allowed.size() > MAX_ALLOWED_REGIONS) {
      throw invalid("Phone allowedRegions exceeds maximum of " + MAX_ALLOWED_REGIONS);
    }
    for (String code : allowed) {
      if (!REGIONS.containsKey(code)) {
        throw invalid("Unsupported phone allowedRegion: " + code);
      }
    }
    if (!DEFAULT_REGION_AUTO.equals(def) && !allowed.isEmpty() && !allowed.contains(def)) {
      throw invalid("Phone defaultRegion must be included in allowedRegions");
    }
    allowInternational(component);
    requireMobile(component);
  }

  /**
   * Validates a submitted phone value against E.164 and optional region/mobile rules. Uses strictly
   * bounded linear regex checks without backtracking risk.
   */
  public static void validateValue(final String raw, final FormComponentDefinition node) {
    if (raw == null || raw.isBlank()) {
      return;
    }
    String text = raw.trim();
    if (text.length() > 32) {
      throw invalid("Phone number exceeds maximum length");
    }
    String def = node == null ? DEFAULT_REGION_AUTO : defaultRegion(node);
    Set<String> allowed = node == null ? Set.of() : allowedRegions(node);
    boolean intlAllowed = node == null || allowInternational(node);
    boolean mobileOnly = node != null && requireMobile(node);

    String normalized = text.startsWith("00") ? "+" + text.substring(2) : text;
    if (normalized.startsWith("+")) {
      String compact = "+" + digitsOnly(normalized.substring(1));
      RegionRule matched = matchByDialCode(compact, def, allowed);
      if (matched == null) {
        if (!intlAllowed || !allowed.isEmpty() || !GENERIC_E164.matcher(compact).matches()) {
          throw invalid("Phone number is not a valid international E.164 number");
        }
        return;
      }
      if (!intlAllowed && !DEFAULT_REGION_AUTO.equals(def) && !matched.region().equals(def)) {
        throw invalid("International phone numbers are disabled for this field");
      }
      if (!allowed.isEmpty() && !allowed.contains(matched.region())) {
        throw invalid("Phone region is not allowed for this field");
      }
      String national = compact.substring(matched.dialCode().length());
      Pattern pattern = mobileOnly ? matched.mobilePattern() : matched.nationalPattern();
      if (!pattern.matcher(national).matches()) {
        throw invalid("Phone number format is invalid for region " + matched.region());
      }
      return;
    }

    // Legacy local number without '+' prefix: validate against pinned region or CN default.
    String digits = digitsOnly(normalized);
    String regionCode = DEFAULT_REGION_AUTO.equals(def) ? "CN" : def;
    if (!allowed.isEmpty() && !allowed.contains(regionCode)) {
      throw invalid("Phone region is not allowed for this field");
    }
    RegionRule rule = REGIONS.get(regionCode);
    if (rule == null) {
      if (digits.length() < 7 || digits.length() > 15) {
        throw invalid("Phone number length is invalid");
      }
      return;
    }
    Pattern pattern = mobileOnly ? rule.mobilePattern() : rule.nationalPattern();
    if (!pattern.matcher(digits).matches()) {
      throw invalid("Phone number format is invalid for region " + regionCode);
    }
  }

  /** Returns the normalized default region code configured on the phone component. */
  public static String defaultRegion(final FormComponentDefinition node) {
    String raw = rawProperty(node, "defaultRegion");
    if (raw == null || raw.isBlank()) {
      return DEFAULT_REGION_AUTO;
    }
    return raw.trim().toUpperCase(Locale.ROOT);
  }

  /** Returns the normalized set of allowed region codes configured on the phone component. */
  public static Set<String> allowedRegions(final FormComponentDefinition node) {
    String raw = rawProperty(node, "allowedRegions");
    if (raw == null || raw.isBlank()) {
      return Set.of();
    }
    var set = new java.util.LinkedHashSet<String>();
    for (String part : raw.split(",")) {
      String code = part.trim().toUpperCase(Locale.ROOT);
      if (!code.isEmpty()) {
        set.add(code);
      }
    }
    return Set.copyOf(set);
  }

  /** Returns whether international phone numbers are allowed by the component configuration. */
  public static boolean allowInternational(final FormComponentDefinition node) {
    return booleanProperty(node, "allowInternational", true);
  }

  /** Returns whether the component configuration restricts values to mobile numbers. */
  public static boolean requireMobile(final FormComponentDefinition node) {
    return booleanProperty(node, "requireMobile", false);
  }

  private static RegionRule matchByDialCode(
      final String e164, final String preferredRegion, final Set<String> allowed) {
    if (preferredRegion != null && REGIONS.containsKey(preferredRegion)) {
      RegionRule pref = REGIONS.get(preferredRegion);
      if (e164.startsWith(pref.dialCode())) {
        return pref;
      }
    }
    RegionRule fallback = null;
    for (RegionRule candidate : BY_DIAL_LENGTH) {
      if (e164.startsWith(candidate.dialCode())) {
        if (allowed != null && !allowed.isEmpty() && allowed.contains(candidate.region())) {
          return candidate;
        }
        if (fallback == null) {
          fallback = candidate;
        }
      }
    }
    return fallback;
  }

  private static String digitsOnly(final String text) {
    StringBuilder out = new StringBuilder(text.length());
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c >= '0' && c <= '9') {
        out.append(c);
      }
    }
    return out.toString();
  }

  private static boolean booleanProperty(
      final FormComponentDefinition node, final String key, final boolean fallback) {
    String raw = rawProperty(node, key);
    if (raw == null || raw.isBlank()) {
      return fallback;
    }
    if ("true".equalsIgnoreCase(raw.trim())) {
      return true;
    }
    if ("false".equalsIgnoreCase(raw.trim())) {
      return false;
    }
    throw invalid("Invalid boolean value for " + key);
  }

  private static String rawProperty(final FormComponentDefinition node, final String key) {
    if (node == null || node.properties() == null) {
      return null;
    }
    FormValue val = node.properties().get(key);
    return val == null ? null : val.value();
  }

  private static ApplicationFormException invalid(final String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.DOCUMENT_INVALID, message);
  }

  private static Map<String, RegionRule> buildRegions() {
    var map = new LinkedHashMap<String, RegionRule>();
    add(map, "CN", "+86", "^(?:1[3-9]\\d{9}|[2-9]\\d{6,10})$", "^1[3-9]\\d{9}$");
    add(map, "HK", "+852", "^[2-9]\\d{7}$", "^[4-9]\\d{7}$");
    add(map, "TW", "+886", "^(?:9\\d{8}|[2-8]\\d{7,8})$", "^9\\d{8}$");
    add(map, "MO", "+853", "^[268]\\d{7}$", "^6\\d{7}$");
    add(map, "US", "+1", "^[2-9]\\d{9}$", "^[2-9]\\d{9}$");
    add(map, "CA", "+1", "^[2-9]\\d{9}$", "^[2-9]\\d{9}$");
    add(map, "GB", "+44", "^[1-9]\\d{8,9}$", "^7\\d{9}$");
    add(map, "JP", "+81", "^[1-9]\\d{8,9}$", "^[789]0\\d{8}$");
    add(map, "KR", "+82", "^[1-9]\\d{7,9}$", "^10\\d{7,8}$");
    add(map, "SG", "+65", "^[3689]\\d{7}$", "^[89]\\d{7}$");
    add(map, "AU", "+61", "^[2-9]\\d{8}$", "^4\\d{8}$");
    add(map, "DE", "+49", "^[1-9]\\d{6,11}$", "^1[567]\\d{8,9}$");
    add(map, "FR", "+33", "^[1-9]\\d{8}$", "^[67]\\d{8}$");
    add(map, "ES", "+34", "^[6-9]\\d{8}$", "^[67]\\d{8}$");
    add(map, "IT", "+39", "^[03]\\d{7,9}$", "^3\\d{8,9}$");
    add(map, "NL", "+31", "^[1-9]\\d{8}$", "^6\\d{8}$");
    add(map, "BR", "+55", "^[1-9]\\d{9,10}$", "^[1-9]\\d9\\d{8}$");
    add(map, "MY", "+60", "^(?:1\\d{8,9}|[3-9]\\d{7,8})$", "^1\\d{8,9}$");
    add(map, "TH", "+66", "^[2-9]\\d{7,8}$", "^[689]\\d{8}$");
    add(map, "VN", "+84", "^[2-9]\\d{8,9}$", "^[35789]\\d{8}$");
    add(map, "ID", "+62", "^(?:8\\d{8,11}|[2-7]\\d{7,10})$", "^8\\d{8,11}$");
    add(map, "IN", "+91", "^(?:[6-9]\\d{9}|[1-5]\\d{7,9})$", "^[6-9]\\d{9}$");
    return java.util.Collections.unmodifiableMap(map);
  }

  private static void add(
      final Map<String, RegionRule> map,
      final String region,
      final String dialCode,
      final String national,
      final String mobile) {
    map.put(
        region,
        new RegionRule(region, dialCode, Pattern.compile(national), Pattern.compile(mobile)));
  }
}
