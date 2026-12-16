package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormSceneDefinition;
import org.simplepoint.plugin.app.form.api.model.FormSceneType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationCardinality;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationDefinition;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationField;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationTarget;

class StandaloneRelationDeprecationTest {

  private static final FormRelationTarget TARGET =
      new FormRelationTarget("app-a", "form-offline", "res-offline");

  private static FormFieldDefinition refField(String id) {
    return new FormFieldDefinition(
        id, id, id, id, FormFieldType.UUID, FormStorageMode.REFERENCE, false, false, null, null, null, null, List.of());
  }

  private static ApplicationFormDocument document(List<FormRelationDefinition> relations) {
    var root =
        new FormComponentDefinition(
            "root", "layout.form", "1", null, 24, null, null, null, null, false, Map.of(), List.of());
    var scene = new FormSceneDefinition("main", "main", "Main", FormSceneType.MAIN, null, root);
    return new ApplicationFormDocument(
        "1", List.of(refField("travelId")), List.of(), List.of(scene), List.of(), List.of(), List.of(), null, relations);
  }

  @Test
  void freezesPreservedBindingForStandaloneDeprecatedRootRelationWithoutCollectionMigration() {
    var active =
        new FormRelationDefinition(
            "1", "rel_trv", FormRelationCardinality.MANY_TO_ONE, new FormRelationField(null, "travelId"), TARGET);
    var deprecated =
        new FormRelationDefinition(
            "1",
            "rel_trv",
            FormRelationCardinality.MANY_TO_ONE,
            new FormRelationField(null, "travelId"),
            TARGET,
            null,
            null,
            List.of(),
            null,
            null,
            null,
            Boolean.TRUE);
    var binding =
        new FormRelationBinding("rel_trv", TARGET, "page-offline", "res.offline", "model-offline");

    var publishedDoc = document(List.of(active));
    var nextDoc = document(List.of(deprecated));

    assertThat(deprecated.retired()).isTrue();
    assertThat(FormRelationConversion.retiredFields(nextDoc)).containsExactly("travelId");
    assertThat(FormRelationConversion.freezeRetired(nextDoc, publishedDoc, List.of(binding)))
        .containsExactlyEntriesOf(Map.of("rel_trv", binding));
    assertThat(FormRelationConversion.command(nextDoc, null)).isNull();

    // Un-retiring a previously deprecated relation remains forbidden.
    assertThatThrownBy(
            () -> FormRelationConversion.freezeRetired(publishedDoc, nextDoc, List.of(binding)))
        .isInstanceOf(ApplicationFormException.class);
  }
}
