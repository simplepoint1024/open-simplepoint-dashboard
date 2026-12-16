package org.simplepoint.platform.composition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class ModuleStorageBindingsTest {

  @Test
  void storesBindingsInDeterministicOrderAndRejectsMissingOrInvalidNames() {
    var alpha =
        new ModuleStorageBindings.Binding(
            "alpha",
            "alphaDataSource",
            "alphaEntityManagerFactory",
            "alphaEntityManager",
            "alphaTransactionManager",
            "alphaJdbcTemplate");
    var beta =
        new ModuleStorageBindings.Binding(
            "beta",
            "betaDataSource",
            "betaEntityManagerFactory",
            "betaEntityManager",
            "betaTransactionManager",
            "betaJdbcTemplate");

    var raw = new LinkedHashMap<String, ModuleStorageBindings.Binding>();
    raw.put("beta", beta);
    raw.put("alpha", alpha);
    var bindings = new ModuleStorageBindings(raw);

    assertEquals(List.of("alpha", "beta"), List.copyOf(bindings.modules().keySet()));
    assertEquals(alpha, bindings.require("alpha"));
    assertEquals(beta, bindings.require("beta"));
    assertThrows(UnsupportedOperationException.class, () -> bindings.modules().clear());

    var missing =
        assertThrows(ModuleCompositionException.class, () -> bindings.require("unregistered"));
    assertEquals("MISSING_MODULE_STORAGE", missing.code());

    var nullKey = new LinkedHashMap<String, ModuleStorageBindings.Binding>();
    nullKey.put(null, alpha);
    assertEquals(
        "INVALID_MODULE_STORAGE_BINDING",
        assertThrows(ModuleCompositionException.class, () -> new ModuleStorageBindings(nullKey))
            .code());

    assertEquals(
        "INVALID_MODULE_STORAGE_BINDING",
        assertThrows(
                ModuleCompositionException.class,
                () -> new ModuleStorageBindings(Map.of("   ", alpha)))
            .code());

    var nullValue = new LinkedHashMap<String, ModuleStorageBindings.Binding>();
    nullValue.put("alpha", null);
    assertThrows(NullPointerException.class, () -> new ModuleStorageBindings(nullValue));
  }

  @Test
  void rejectsNullBlankOrUntrimmedInfrastructureBeanNames() {
    for (String bad : new String[] {null, "", "  ", " padded", "padded "}) {
      assertEquals(
          "INVALID_MODULE_STORAGE_BINDING",
          assertThrows(
                  ModuleCompositionException.class,
                  () -> new ModuleStorageBindings.Binding(bad, "ds", "emf", "em", "tx", "jdbc"))
              .code());
      assertEquals(
          "INVALID_MODULE_STORAGE_BINDING",
          assertThrows(
                  ModuleCompositionException.class,
                  () -> new ModuleStorageBindings.Binding("store", "ds", "emf", "em", "tx", bad))
              .code());
    }
  }

  @Test
  void initializationContractsEnforceNonNullTaskAndDefaultUnboundResourceGuards() throws Exception {
    assertThrows(NullPointerException.class, () -> new ModuleInitializationTask(0, null));

    ModuleInitializationContext context =
        new ModuleInitializationContext() {
          @Override
          public String moduleId() {
            return "sample";
          }

          @Override
          public <T> T client(Class<T> contract) {
            throw new UnsupportedOperationException();
          }

          @Override
          public byte[] resource(String relativePath) {
            return new byte[0];
          }
        };

    assertEquals(Optional.empty(), context.resourceOwner());
    assertEquals(
        "UNBOUND_RESOURCE_DECLARATIONS",
        assertThrows(
                ModuleCompositionException.class, () -> context.claimResourceCodes(Set.of("r1")))
            .code());
    assertEquals(
        "UNBOUND_RESOURCE_DEPENDENCIES",
        assertThrows(
                ModuleCompositionException.class,
                () -> context.requireResourceParents(Map.of("p1", "owner")))
            .code());

    var ran = new AtomicBoolean(false);
    ModuleInitializer initializer = ctx -> () -> ran.set(true);
    var tasks = initializer.prepareTasks(context);
    assertEquals(1, tasks.size());
    assertEquals(0, tasks.getFirst().order());
    tasks.getFirst().action().run();
    assertTrue(ran.get());
  }
}
