package org.simplepoint.plugin.contacts.service;

import java.util.Locale;
import org.simplepoint.plugin.contacts.api.ContactsModels.FieldVisibility;

/**
 * Pure privacy, masking, display-name fallback, and anti-inference helpers for contact fields.
 */
public final class ContactFieldPrivacy {

  private ContactFieldPrivacy() {}

  /** Parses a persisted visibility value, defaulting to {@link FieldVisibility#VISIBLE}. */
  public static FieldVisibility parseVisibility(final String raw) {
    if (raw == null || raw.isBlank()) {
      return FieldVisibility.VISIBLE;
    }
    try {
      return FieldVisibility.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      return FieldVisibility.VISIBLE;
    }
  }

  /** Selects tenant-specific work contact override when present, falling back to account value. */
  public static String effectiveValue(final String workOverride, final String accountFallback) {
    String work = trimToNull(workOverride);
    return work != null ? work : trimToNull(accountFallback);
  }

  /**
   * Projects a phone number according to visibility policy and whether the viewer is the owner.
   */
  public static ProjectedField projectPhone(
      final String rawPhone, final FieldVisibility visibility, final boolean self) {
    String phone = trimToNull(rawPhone);
    FieldVisibility effectiveVisibility = visibility == null ? FieldVisibility.VISIBLE : visibility;
    if (phone == null) {
      return new ProjectedField(null, effectiveVisibility, false);
    }
    if (self || effectiveVisibility == FieldVisibility.VISIBLE) {
      return new ProjectedField(phone, effectiveVisibility, true);
    }
    if (effectiveVisibility == FieldVisibility.MASKED) {
      return new ProjectedField(maskPhone(phone), effectiveVisibility, false);
    }
    return new ProjectedField(null, effectiveVisibility, false);
  }

  /**
   * Projects an email address according to visibility policy and whether the viewer is the owner.
   */
  public static ProjectedField projectEmail(
      final String rawEmail, final FieldVisibility visibility, final boolean self) {
    String email = trimToNull(rawEmail);
    FieldVisibility effectiveVisibility = visibility == null ? FieldVisibility.VISIBLE : visibility;
    if (email == null) {
      return new ProjectedField(null, effectiveVisibility, false);
    }
    if (self || effectiveVisibility == FieldVisibility.VISIBLE) {
      return new ProjectedField(email, effectiveVisibility, true);
    }
    if (effectiveVisibility == FieldVisibility.MASKED) {
      return new ProjectedField(maskEmail(email), effectiveVisibility, false);
    }
    return new ProjectedField(null, effectiveVisibility, false);
  }

  /**
   * Computes a safe display name that never leaks a hidden or masked email address when explicit
   * name and nickname are absent.
   */
  public static String safeDisplayName(
      final String explicitName,
      final String nickname,
      final String rawEmail,
      final FieldVisibility emailVisibility,
      final boolean self) {
    String name = trimToNull(explicitName);
    if (name != null) {
      return name;
    }
    String nick = trimToNull(nickname);
    if (nick != null) {
      return nick;
    }
    ProjectedField projectedEmail = projectEmail(rawEmail, emailVisibility, self);
    if (projectedEmail.value() != null) {
      return projectedEmail.value();
    }
    return "成员";
  }

  /**
   * Determines whether a viewer may match {@code rawValue} against {@code lowerKeyword} without
   * allowing search-based inference of masked or hidden contact fields.
   */
  public static boolean matchesSearchableContactField(
      final String rawValue,
      final FieldVisibility visibility,
      final boolean self,
      final String lowerKeyword) {
    if (lowerKeyword == null || lowerKeyword.isEmpty()) {
      return false;
    }
    String value = trimToNull(rawValue);
    if (value == null) {
      return false;
    }
    FieldVisibility effective = visibility == null ? FieldVisibility.VISIBLE : visibility;
    if (!self && effective != FieldVisibility.VISIBLE) {
      return false;
    }
    return value.toLowerCase(Locale.ROOT).contains(lowerKeyword);
  }

  /** Masks a phone number while keeping recognizable prefix/suffix characters. */
  public static String maskPhone(final String phone) {
    String trimmed = trimToNull(phone);
    if (trimmed == null) {
      return null;
    }
    int len = trimmed.length();
    if (len <= 4) {
      return "****";
    }
    if (len <= 7) {
      return trimmed.substring(0, 2) + "****" + trimmed.substring(len - 1);
    }
    return trimmed.substring(0, 3) + "****" + trimmed.substring(len - 4);
  }

  /** Masks the local part of an email address while preserving the domain. */
  public static String maskEmail(final String email) {
    String trimmed = trimToNull(email);
    if (trimmed == null) {
      return null;
    }
    int at = trimmed.indexOf('@');
    if (at <= 0) {
      return "***";
    }
    String local = trimmed.substring(0, at);
    String domain = trimmed.substring(at);
    if (local.length() == 1) {
      return "*" + domain;
    }
    return local.substring(0, 1) + "***" + domain;
  }

  private static String trimToNull(final String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  /** Result of projecting a contact field with its effective visibility policy. */
  public record ProjectedField(String value, FieldVisibility visibility, boolean visible) {}
}
