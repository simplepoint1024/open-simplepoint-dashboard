package org.simplepoint.plugin.app.form.component;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.service.DefaultFormComponentRegistry;

/** Verifies field.phone@1 component descriptor, property validation, and E.164/regional checks. */
class PhoneComponentContributorTest {

  @Test
  void defaultRegistryExposesPhoneComponentDescriptor() {
    var registry = new DefaultFormComponentRegistry();
    var phone = registry.find("field.phone", "1").orElseThrow();
    assertThat(phone.propertySchema().keySet())
        .containsExactlyInAnyOrder(
            "defaultRegion", "allowedRegions", "allowInternational", "requireMobile");
  }

  @Test
  void phoneContributorValidatesPropertiesAndEnforcesRegionalNumbers() {
    var contributor = new PhoneComponentContributor();
    var invalidRegion =
        node(Map.of("defaultRegion", new FormValue(FormValueKind.STRING, "XX")));
    assertThatThrownBy(() -> contributor.validate(invalidRegion))
        .isInstanceOf(ApplicationFormException.class);

    var restricted =
        node(
            Map.of(
                "defaultRegion", new FormValue(FormValueKind.STRING, "CN"),
                "allowedRegions", new FormValue(FormValueKind.STRING, "CN,HK,US"),
                "requireMobile", new FormValue(FormValueKind.BOOLEAN, "true")));
    contributor.validate(restricted);

    PhoneComponentContributor.validateValue("+8613800138000", restricted);
    PhoneComponentContributor.validateValue("+85291234567", restricted);
    PhoneComponentContributor.validateValue("+14155550199", restricted);
    PhoneComponentContributor.validateValue("13800138000", restricted);

    assertThatThrownBy(() -> PhoneComponentContributor.validateValue("+819012345678", restricted))
        .isInstanceOf(ApplicationFormException.class);
    assertThatThrownBy(() -> PhoneComponentContributor.validateValue("+8612345", restricted))
        .isInstanceOf(ApplicationFormException.class);
  }

  private static FormComponentDefinition node(final Map<String, FormValue> props) {
    return new FormComponentDefinition(
        "c_phone", "field.phone", "1", "phone", 12, "手机号", null, null, null, false, props, List.of(), null);
  }
}
