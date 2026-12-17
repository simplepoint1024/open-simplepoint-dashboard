package org.simplepoint.plugin.contacts.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.contacts.api.ContactsModels.FieldVisibility;
import org.simplepoint.plugin.contacts.service.ContactFieldPrivacy.ProjectedField;

class ContactFieldPrivacyTest {

  @Test
  void parseVisibilityHandlesCaseWhitespaceAndInvalidFallback() {
    assertEquals(FieldVisibility.VISIBLE, ContactFieldPrivacy.parseVisibility(null));
    assertEquals(FieldVisibility.VISIBLE, ContactFieldPrivacy.parseVisibility("   "));
    assertEquals(FieldVisibility.MASKED, ContactFieldPrivacy.parseVisibility(" masked "));
    assertEquals(FieldVisibility.HIDDEN, ContactFieldPrivacy.parseVisibility("Hidden"));
    assertEquals(FieldVisibility.VISIBLE, ContactFieldPrivacy.parseVisibility("VISIBLE"));
    assertEquals(FieldVisibility.VISIBLE, ContactFieldPrivacy.parseVisibility("UNKNOWN_POLICY"));
  }

  @Test
  void effectiveValuePrefersTrimmedWorkOverrideThenAccountFallback() {
    assertEquals("010-8888", ContactFieldPrivacy.effectiveValue(" 010-8888 ", "13800001111"));
    assertEquals("13800001111", ContactFieldPrivacy.effectiveValue("   ", " 13800001111 "));
    assertEquals("13800001111", ContactFieldPrivacy.effectiveValue(null, "13800001111"));
    assertNull(ContactFieldPrivacy.effectiveValue("  ", "  "));
    assertNull(ContactFieldPrivacy.effectiveValue(null, null));
  }

  @Test
  void projectPhoneRespectsVisibilityPolicyAndSelfBypass() {
    ProjectedField visibleForOther =
        ContactFieldPrivacy.projectPhone("13800138000", FieldVisibility.VISIBLE, false);
    assertEquals("13800138000", visibleForOther.value());
    assertEquals(FieldVisibility.VISIBLE, visibleForOther.visibility());
    assertTrue(visibleForOther.visible());

    ProjectedField nullVisDefaultsVisible =
        ContactFieldPrivacy.projectPhone("13800138000", null, false);
    assertEquals("13800138000", nullVisDefaultsVisible.value());
    assertEquals(FieldVisibility.VISIBLE, nullVisDefaultsVisible.visibility());
    assertTrue(nullVisDefaultsVisible.visible());

    ProjectedField maskedForOther =
        ContactFieldPrivacy.projectPhone("13800138000", FieldVisibility.MASKED, false);
    assertEquals("138****8000", maskedForOther.value());
    assertEquals(FieldVisibility.MASKED, maskedForOther.visibility());
    assertFalse(maskedForOther.visible());

    ProjectedField maskedForSelf =
        ContactFieldPrivacy.projectPhone("13800138000", FieldVisibility.MASKED, true);
    assertEquals("13800138000", maskedForSelf.value());
    assertEquals(FieldVisibility.MASKED, maskedForSelf.visibility());
    assertTrue(maskedForSelf.visible());

    ProjectedField hiddenForOther =
        ContactFieldPrivacy.projectPhone("13800138000", FieldVisibility.HIDDEN, false);
    assertNull(hiddenForOther.value());
    assertEquals(FieldVisibility.HIDDEN, hiddenForOther.visibility());
    assertFalse(hiddenForOther.visible());

    ProjectedField hiddenForSelf =
        ContactFieldPrivacy.projectPhone("13800138000", FieldVisibility.HIDDEN, true);
    assertEquals("13800138000", hiddenForSelf.value());
    assertEquals(FieldVisibility.HIDDEN, hiddenForSelf.visibility());
    assertTrue(hiddenForSelf.visible());

    ProjectedField blankForSelf =
        ContactFieldPrivacy.projectPhone("   ", FieldVisibility.VISIBLE, true);
    assertNull(blankForSelf.value());
    assertEquals(FieldVisibility.VISIBLE, blankForSelf.visibility());
    assertFalse(blankForSelf.visible());
  }

  @Test
  void projectEmailRespectsVisibilityPolicyAndSelfBypass() {
    ProjectedField visibleForOther =
        ContactFieldPrivacy.projectEmail("alice@acme.com", FieldVisibility.VISIBLE, false);
    assertEquals("alice@acme.com", visibleForOther.value());
    assertEquals(FieldVisibility.VISIBLE, visibleForOther.visibility());
    assertTrue(visibleForOther.visible());

    ProjectedField nullVisDefaultsVisible =
        ContactFieldPrivacy.projectEmail("alice@acme.com", null, false);
    assertEquals("alice@acme.com", nullVisDefaultsVisible.value());
    assertEquals(FieldVisibility.VISIBLE, nullVisDefaultsVisible.visibility());
    assertTrue(nullVisDefaultsVisible.visible());

    ProjectedField maskedForOther =
        ContactFieldPrivacy.projectEmail("alice@acme.com", FieldVisibility.MASKED, false);
    assertEquals("a***@acme.com", maskedForOther.value());
    assertEquals(FieldVisibility.MASKED, maskedForOther.visibility());
    assertFalse(maskedForOther.visible());

    ProjectedField maskedForSelf =
        ContactFieldPrivacy.projectEmail("alice@acme.com", FieldVisibility.MASKED, true);
    assertEquals("alice@acme.com", maskedForSelf.value());
    assertEquals(FieldVisibility.MASKED, maskedForSelf.visibility());
    assertTrue(maskedForSelf.visible());

    ProjectedField hiddenForOther =
        ContactFieldPrivacy.projectEmail("alice@acme.com", FieldVisibility.HIDDEN, false);
    assertNull(hiddenForOther.value());
    assertEquals(FieldVisibility.HIDDEN, hiddenForOther.visibility());
    assertFalse(hiddenForOther.visible());

    ProjectedField hiddenForSelf =
        ContactFieldPrivacy.projectEmail("alice@acme.com", FieldVisibility.HIDDEN, true);
    assertEquals("alice@acme.com", hiddenForSelf.value());
    assertEquals(FieldVisibility.HIDDEN, hiddenForSelf.visibility());
    assertTrue(hiddenForSelf.visible());

    ProjectedField blankForOther =
        ContactFieldPrivacy.projectEmail(null, FieldVisibility.HIDDEN, false);
    assertNull(blankForOther.value());
    assertEquals(FieldVisibility.HIDDEN, blankForOther.visibility());
    assertFalse(blankForOther.visible());
  }

  @Test
  void maskPhoneAndEmailCoverShortNormalAndMalformedInputs() {
    assertNull(ContactFieldPrivacy.maskPhone(null));
    assertNull(ContactFieldPrivacy.maskPhone("  "));
    assertEquals("****", ContactFieldPrivacy.maskPhone("1234"));
    assertEquals("****", ContactFieldPrivacy.maskPhone("99"));
    assertEquals("12****5", ContactFieldPrivacy.maskPhone("12345"));
    assertEquals("12****7", ContactFieldPrivacy.maskPhone("1234567"));
    assertEquals("138****8000", ContactFieldPrivacy.maskPhone("13800138000"));
    assertEquals("+86****8000", ContactFieldPrivacy.maskPhone("+8613800138000"));

    assertNull(ContactFieldPrivacy.maskEmail(null));
    assertNull(ContactFieldPrivacy.maskEmail("  "));
    assertEquals("***", ContactFieldPrivacy.maskEmail("not-an-email"));
    assertEquals("***", ContactFieldPrivacy.maskEmail("@acme.com"));
    assertEquals("*@acme.com", ContactFieldPrivacy.maskEmail("a@acme.com"));
    assertEquals("a***@acme.com", ContactFieldPrivacy.maskEmail("alice@acme.com"));
  }

  @Test
  void safeDisplayNameNeverLeaksHiddenOrMaskedEmail() {
    assertEquals(
        "Alice Zhang",
        ContactFieldPrivacy.safeDisplayName(
            " Alice Zhang ", "ali", "alice@acme.com", FieldVisibility.HIDDEN, false));
    assertEquals(
        "ali",
        ContactFieldPrivacy.safeDisplayName(
            "  ", " ali ", "alice@acme.com", FieldVisibility.HIDDEN, false));
    assertEquals(
        "alice@acme.com",
        ContactFieldPrivacy.safeDisplayName(
            null, null, "alice@acme.com", FieldVisibility.VISIBLE, false));
    assertEquals(
        "a***@acme.com",
        ContactFieldPrivacy.safeDisplayName(
            null, null, "alice@acme.com", FieldVisibility.MASKED, false));
    assertEquals(
        "成员",
        ContactFieldPrivacy.safeDisplayName(
            null, null, "alice@acme.com", FieldVisibility.HIDDEN, false));
    assertEquals(
        "alice@acme.com",
        ContactFieldPrivacy.safeDisplayName(
            null, null, "alice@acme.com", FieldVisibility.HIDDEN, true));
    assertEquals(
        "成员",
        ContactFieldPrivacy.safeDisplayName(null, null, null, FieldVisibility.VISIBLE, true));
  }

  @Test
  void matchesSearchableContactFieldBlocksInferenceForNonVisibleViewer() {
    assertFalse(
        ContactFieldPrivacy.matchesSearchableContactField(
            "13800138000", FieldVisibility.VISIBLE, false, null));
    assertFalse(
        ContactFieldPrivacy.matchesSearchableContactField(
            "13800138000", FieldVisibility.VISIBLE, false, ""));
    assertFalse(
        ContactFieldPrivacy.matchesSearchableContactField(
            "  ", FieldVisibility.VISIBLE, true, "138"));

    assertTrue(
        ContactFieldPrivacy.matchesSearchableContactField(
            "Alice@Acme.com", FieldVisibility.VISIBLE, false, "alice@acme"));
    assertTrue(
        ContactFieldPrivacy.matchesSearchableContactField(
            "13800138000", null, false, "13800"));

    // Other viewers must never match MASKED or HIDDEN fields
    assertFalse(
        ContactFieldPrivacy.matchesSearchableContactField(
            "13800138000", FieldVisibility.MASKED, false, "13800"));
    assertFalse(
        ContactFieldPrivacy.matchesSearchableContactField(
            "13800138000", FieldVisibility.HIDDEN, false, "13800"));

    // Owner can still search their own MASKED or HIDDEN fields
    assertTrue(
        ContactFieldPrivacy.matchesSearchableContactField(
            "13800138000", FieldVisibility.MASKED, true, "13800"));
    assertTrue(
        ContactFieldPrivacy.matchesSearchableContactField(
            "alice@acme.com", FieldVisibility.HIDDEN, true, "alice"));
  }
}
