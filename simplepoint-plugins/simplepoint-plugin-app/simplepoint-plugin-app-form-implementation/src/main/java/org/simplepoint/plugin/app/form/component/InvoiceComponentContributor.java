package org.simplepoint.plugin.app.form.component;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
 * Standard bridge form component {@code field.invoice@1} binding low-code business forms to the
 * Invoice Management plugin with progressive-disclosure properties, self-contained historical
 * read-only snapshots, and server-side structural validation.
 */
public final class InvoiceComponentContributor implements FormComponentContributor {

  /** Canonical component type identifier for invoice binding fields. */
  public static final String INVOICE_TYPE = "field.invoice";

  private static final int MAX_ALLOCATIONS_PER_FIELD = 50;
  private static final Set<String> VALID_BUDGET_BASIS_OVERRIDES =
      Set.of("INHERIT_TENANT", "GROSS", "EXCL_DEDUCTIBLE_TAX");
  private static final Set<String> VALID_VERIFY_OVERRIDES =
      Set.of("INHERIT_TENANT", "OFF", "WARN", "BLOCK");
  private static final Set<String> VALID_SPLIT_MODES = Set.of("FULL", "BY_LINE", "BY_AMOUNT");

  @Override
  public Collection<FormComponentDescriptor> descriptors() {
    Map<String, FormComponentPropertyDescriptor> properties = new LinkedHashMap<>();
    properties.put("allowPartialSplit", optionalBoolean("allowPartialSplit", true));
    properties.put("allowMultiple", optionalBoolean("allowMultiple", true));
    properties.put("grossAmountFieldId", optionalString("grossAmountFieldId", null));
    properties.put("expenseBookAmountFieldId", optionalString("expenseBookAmountFieldId", null));
    properties.put("deductibleTaxFieldId", optionalString("deductibleTaxFieldId", null));
    properties.put("detailTargetId", optionalString("detailTargetId", null));
    properties.put("detailDateFieldId", optionalString("detailDateFieldId", null));
    properties.put("detailInvoiceNoFieldId", optionalString("detailInvoiceNoFieldId", null));
    properties.put("detailAmountFieldId", optionalString("detailAmountFieldId", null));
    properties.put("detailDescriptionFieldId", optionalString("detailDescriptionFieldId", null));
    properties.put("budgetBasisOverride", optionalString("budgetBasisOverride", "INHERIT_TENANT"));
    properties.put(
        "requireVerifiedOverride", optionalString("requireVerifiedOverride", "INHERIT_TENANT"));
    properties.put("allowCrossUserShared", optionalBoolean("allowCrossUserShared", true));
    return List.of(
        new FormComponentDescriptor(
            INVOICE_TYPE,
            ApplicationFormApiVersion.RENDERER_V1,
            false,
            true,
            Set.of(FormFieldType.JSON),
            Map.copyOf(properties),
            Set.of(),
            Set.of()));
  }

  @Override
  public void validate(final FormComponentDefinition node) {
    if (!INVOICE_TYPE.equals(node.componentType())) {
      return;
    }
    allowPartialSplit(node);
    allowMultiple(node);
    allowCrossUserShared(node);
    String budgetBasis = budgetBasisOverride(node);
    if (!VALID_BUDGET_BASIS_OVERRIDES.contains(budgetBasis)) {
      throw invalid("Unsupported invoice budgetBasisOverride: " + budgetBasis);
    }
    String verifyOverride = requireVerifiedOverride(node);
    if (!VALID_VERIFY_OVERRIDES.contains(verifyOverride)) {
      throw invalid("Unsupported invoice requireVerifiedOverride: " + verifyOverride);
    }
    validateOptionalFieldId(grossAmountFieldId(node), "grossAmountFieldId");
    validateOptionalFieldId(expenseBookAmountFieldId(node), "expenseBookAmountFieldId");
    validateOptionalFieldId(deductibleTaxFieldId(node), "deductibleTaxFieldId");
    validateOptionalFieldId(detailTargetId(node), "detailTargetId");
    validateOptionalFieldId(detailDateFieldId(node), "detailDateFieldId");
    validateOptionalFieldId(detailInvoiceNoFieldId(node), "detailInvoiceNoFieldId");
    validateOptionalFieldId(detailAmountFieldId(node), "detailAmountFieldId");
    validateOptionalFieldId(detailDescriptionFieldId(node), "detailDescriptionFieldId");
  }

  /**
   * Validates the JSON structure of a submitted {@code field.invoice@1} binding payload.
   *
   * @param payload parsed JSON tree
   * @param node optional component definition for enforcing allowMultiple and allowPartialSplit
   */
  public static void validatePayload(
      final JsonNode payload, final FormComponentDefinition node) {
    if (payload == null || payload.isNull()) {
      return;
    }
    if (!payload.isObject()) {
      throw invalid("Invoice binding value must be a JSON object");
    }
    JsonNode allocations = payload.get("allocations");
    if (allocations == null || allocations.isNull()) {
      return;
    }
    if (!allocations.isArray()) {
      throw invalid("Invoice binding allocations must be a JSON array");
    }
    if (allocations.size() > MAX_ALLOCATIONS_PER_FIELD) {
      throw invalid("Invoice binding exceeds maximum of " + MAX_ALLOCATIONS_PER_FIELD + " entries");
    }
    boolean multi = node == null || allowMultiple(node);
    if (!multi && allocations.size() > 1) {
      throw invalid("Multiple invoices are disabled for this field");
    }
    boolean partialAllowed = node == null || allowPartialSplit(node);
    for (JsonNode item : allocations) {
      if (item == null || !item.isObject()) {
        throw invalid("Each invoice allocation entry must be a JSON object");
      }
      String invoiceId = item.path("invoiceId").asText("").trim();
      if (invoiceId.isEmpty() || invoiceId.length() > 64) {
        throw invalid("Invoice allocation requires a valid invoiceId");
      }
      String splitMode = item.path("splitMode").asText("FULL").trim().toUpperCase();
      if (!VALID_SPLIT_MODES.contains(splitMode)) {
        throw invalid("Unsupported invoice splitMode: " + splitMode);
      }
      if (!partialAllowed && !"FULL".equals(splitMode)) {
        throw invalid("Partial invoice split is disabled for this field");
      }
      JsonNode amountNode =
          item.hasNonNull("allocatedGross")
              ? item.get("allocatedGross")
              : item.get("requestedGross");
      if (amountNode != null && !amountNode.isNull()) {
        try {
          BigDecimal amount = new BigDecimal(amountNode.asText().trim());
          if (amount.signum() <= 0) {
            throw invalid("Invoice allocation amount must be positive");
          }
        } catch (NumberFormatException ex) {
          throw invalid("Invoice allocation amount must be a valid decimal number");
        }
      }
    }
  }

  /** Returns whether partial split / multi-workflow reuse is enabled on this component. */
  public static boolean allowPartialSplit(final FormComponentDefinition node) {
    return booleanProperty(node, "allowPartialSplit", true);
  }

  /** Returns whether selecting multiple invoices is enabled on this component. */
  public static boolean allowMultiple(final FormComponentDefinition node) {
    return booleanProperty(node, "allowMultiple", true);
  }

  /** Returns whether cross-user shared invoices can be selected in this component. */
  public static boolean allowCrossUserShared(final FormComponentDefinition node) {
    return booleanProperty(node, "allowCrossUserShared", true);
  }

  /** Returns the configured budget basis override ({@code INHERIT_TENANT|GROSS|EXCL_DEDUCTIBLE_TAX}). */
  public static String budgetBasisOverride(final FormComponentDefinition node) {
    return stringProperty(node, "budgetBasisOverride", "INHERIT_TENANT").toUpperCase();
  }

  /** Returns the configured verification requirement override ({@code INHERIT_TENANT|OFF|WARN|BLOCK}). */
  public static String requireVerifiedOverride(final FormComponentDefinition node) {
    return stringProperty(node, "requireVerifiedOverride", "INHERIT_TENANT").toUpperCase();
  }

  /** Returns the optional sibling fieldId bound to gross total auto-fill. */
  public static String grossAmountFieldId(final FormComponentDefinition node) {
    return nullableStringProperty(node, "grossAmountFieldId");
  }

  /** Returns the optional sibling fieldId bound to budget/expense book total auto-fill. */
  public static String expenseBookAmountFieldId(final FormComponentDefinition node) {
    return nullableStringProperty(node, "expenseBookAmountFieldId");
  }

  /** Returns the optional sibling fieldId bound to deductible VAT total auto-fill. */
  public static String deductibleTaxFieldId(final FormComponentDefinition node) {
    return nullableStringProperty(node, "deductibleTaxFieldId");
  }

  /** Returns the optional target detailId for one-click invoice-to-detail-rows generation. */
  public static String detailTargetId(final FormComponentDefinition node) {
    return nullableStringProperty(node, "detailTargetId");
  }

  /** Returns the optional detail date fieldId populated when generating detail rows from invoices. */
  public static String detailDateFieldId(final FormComponentDefinition node) {
    return nullableStringProperty(node, "detailDateFieldId");
  }

  /** Returns the optional detail invoice-number fieldId populated when generating detail rows. */
  public static String detailInvoiceNoFieldId(final FormComponentDefinition node) {
    return nullableStringProperty(node, "detailInvoiceNoFieldId");
  }

  /** Returns the optional detail amount fieldId populated when generating detail rows. */
  public static String detailAmountFieldId(final FormComponentDefinition node) {
    return nullableStringProperty(node, "detailAmountFieldId");
  }

  /** Returns the optional detail description fieldId populated when generating detail rows. */
  public static String detailDescriptionFieldId(final FormComponentDefinition node) {
    return nullableStringProperty(node, "detailDescriptionFieldId");
  }

  private static boolean booleanProperty(
      final FormComponentDefinition node, final String key, final boolean fallback) {
    if (node == null || node.properties() == null) {
      return fallback;
    }
    FormValue value = node.properties().get(key);
    if (value == null || value.kind() == FormValueKind.NULL || value.value() == null) {
      return fallback;
    }
    if (value.kind() != FormValueKind.BOOLEAN) {
      throw invalid("Invoice property " + key + " must be a boolean");
    }
    return Boolean.parseBoolean(value.value());
  }

  private static String stringProperty(
      final FormComponentDefinition node, final String key, final String fallback) {
    String raw = nullableStringProperty(node, key);
    return raw == null ? fallback : raw;
  }

  private static String nullableStringProperty(
      final FormComponentDefinition node, final String key) {
    if (node == null || node.properties() == null) {
      return null;
    }
    FormValue value = node.properties().get(key);
    if (value == null || value.kind() == FormValueKind.NULL || value.value() == null) {
      return null;
    }
    if (value.kind() != FormValueKind.STRING) {
      throw invalid("Invoice property " + key + " must be a string");
    }
    String trimmed = value.value().trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static void validateOptionalFieldId(final String fieldId, final String propertyName) {
    if (fieldId != null && !fieldId.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")) {
      throw invalid("Invalid fieldId in invoice property " + propertyName + ": " + fieldId);
    }
  }

  private static FormComponentPropertyDescriptor optionalBoolean(
      final String name, final boolean defaultValue) {
    return new FormComponentPropertyDescriptor(
        name,
        Set.of(FormValueKind.BOOLEAN),
        false,
        new FormValue(FormValueKind.BOOLEAN, Boolean.toString(defaultValue)));
  }

  private static FormComponentPropertyDescriptor optionalString(
      final String name, final String defaultValue) {
    return new FormComponentPropertyDescriptor(
        name,
        Set.of(FormValueKind.STRING),
        false,
        defaultValue == null ? null : new FormValue(FormValueKind.STRING, defaultValue));
  }

  private static ApplicationFormException invalid(final String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.DOCUMENT_INVALID, message);
  }
}
