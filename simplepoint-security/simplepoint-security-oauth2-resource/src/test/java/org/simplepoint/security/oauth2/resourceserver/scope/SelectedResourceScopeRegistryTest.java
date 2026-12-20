package org.simplepoint.security.oauth2.resourceserver.scope;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.simplepoint.core.permission.PermissionPage;
import org.simplepoint.platform.composition.ModuleCatalog;
import org.simplepoint.platform.composition.ModuleCompositionException;
import org.simplepoint.platform.composition.ModuleInitialization;
import org.simplepoint.platform.composition.ModuleInitializationContext;
import org.simplepoint.platform.composition.ModuleInitializer;
import org.simplepoint.platform.composition.ModuleResourceOwner;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.security.entity.ResourceScopeType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;

class SelectedResourceScopeRegistryTest {
  @TempDir Path directory;
  private final ModuleCatalog catalog =
      new ModuleCatalog(List.of(One.class, Two.class, Plain.class));

  @Test
  void selectedDeclarationsExcludeLegacyAndUnselectedResourcesIncludingMalformedAssets()
      throws Exception {
    write("META-INF/simplepoint/modules/one/resources.json", document("old-one", "one.view"));
    write("META-INF/simplepoint/modules/two/resources.json", "{broken");
    write("META-INF/simplepoint/resources/unselected.json", "{broken");
    try (var loader = loader(directory)) {
      var selected =
          new ClasspathResourceScopeRegistry(
              new ObjectMapper(), catalog.plan(List.of("one")), loader);
      assertEquals(Map.of("one.view", Set.of(ResourceScopeType.TENANT)), selected.snapshot());
      assertEquals("one.view", selected.findPage("one.view").orElseThrow());
      assertTrue(
          new ClasspathResourceScopeRegistry(
                  new ObjectMapper(), catalog.plan(List.of("plain")), loader)
              .snapshot()
              .isEmpty());
    }
  }

  @Test
  void duplicateCodesAcrossDifferentCompleteOwnersAreNotHiddenByIdenticalScopes() throws Exception {
    write("META-INF/simplepoint/modules/one/resources.json", document("old-one", "same.view"));
    write("META-INF/simplepoint/modules/two/resources.json", document("old-two", "same.view"));
    try (var loader = loader(directory)) {
      assertEquals(
          "DUPLICATE_RESOURCE_CODE",
          assertThrows(
                  ModuleCompositionException.class,
                  () ->
                      new ClasspathResourceScopeRegistry(
                          new ObjectMapper(), catalog.plan(List.of("one", "two")), loader))
              .code());
    }
  }

  @Test
  void selectedMissingMismatchedAndDuplicateAssetsFailClosed() throws Exception {
    try (var loader = loader(directory)) {
      assertEquals(
          "MISSING_MODULE_ASSET",
          assertThrows(
                  ModuleCompositionException.class,
                  () ->
                      new ClasspathResourceScopeRegistry(
                          new ObjectMapper(), catalog.plan(List.of("one")), loader))
              .code());
    }
    write("META-INF/simplepoint/modules/one/resources.json", document("wrong-owner", "one.view"));
    try (var loader = loader(directory)) {
      assertEquals(
          "INVALID_RESOURCE_DECLARATION",
          assertThrows(
                  ModuleCompositionException.class,
                  () ->
                      new ClasspathResourceScopeRegistry(
                          new ObjectMapper(), catalog.plan(List.of("one")), loader))
              .code());
    }
    Path second = Files.createDirectory(directory.resolve("other-artifact"));
    Path duplicate = second.resolve("META-INF/simplepoint/modules/one/resources.json");
    Files.createDirectories(duplicate.getParent());
    Files.writeString(duplicate, document("old-one", "one.view"));
    try (var loader = loader(directory, second)) {
      assertEquals(
          "DUPLICATE_MODULE_ASSET",
          assertThrows(
                  ModuleCompositionException.class,
                  () ->
                      new ClasspathResourceScopeRegistry(
                          new ObjectMapper(), catalog.plan(List.of("one")), loader))
              .code());
    }
  }

  @Test
  void classpathFallbackLoadsModuleDeclarationsOnly() throws Exception {
    write("META-INF/simplepoint/modules/one/resources.json", document("old-one", "one.view"));
    write("META-INF/simplepoint/resources/legacy.json", document("legacy", "legacy.view"));
    try (var loader = loader(directory)) {
      var registry = new ClasspathResourceScopeRegistry(new ObjectMapper(), null, loader);
      assertTrue(registry.findScopes("one.view").isPresent());
      assertFalse(registry.findScopes("legacy.view").isPresent());
    }
  }

  @Test
  void constructorsAndBlankLookupsHandleDefaultClasspathAndSingleScopeMap() throws Exception {
    var defaultRegistry = new ClasspathResourceScopeRegistry(new ObjectMapper());
    assertTrue(defaultRegistry.findScopes(null).isEmpty());
    assertTrue(defaultRegistry.findScopes("   ").isEmpty());

    var mapRegistry =
        new ClasspathResourceScopeRegistry(Map.of("orders.read", Set.of(ResourceScopeType.TENANT)));
    assertEquals(Optional.of(Set.of(ResourceScopeType.TENANT)), mapRegistry.findScopes("orders.read"));
    assertTrue(mapRegistry.findPage("orders.read").isEmpty());
  }

  @Test
  void legacyCollectionSupportsTopLevelArraysInheritedScopesSingleScopeTypeChildrenAndValidation()
      throws Exception {
    // Top-level array, folder without code, default root scope, inherited child scope,
    // singular scopeType, identical duplicate code, and non-array resources file skipped.
    Path validDir = Files.createDirectory(directory.resolve("valid-legacy"));
    writeAt(
        validDir,
        "META-INF/simplepoint/modules/array/resources.json",
        "["
            + "{\"code\":\"\",\"type\":\"DIRECTORY\",\"children\":["
            + "  {\"code\":\"default.root\",\"type\":\"PAGE\",\"children\":["
            + "    {\"code\":\"default.child\",\"type\":\"ACTION\"}"
            + "  ]}"
            + "]},"
            + "{\"code\":\"tenant.page\",\"type\":\"PAGE\",\"scopeType\":\"TENANT\",\"children\":["
            + "  {\"code\":\"tenant.action\",\"type\":\"ACTION\"},"
            + "  {\"code\":\"tenant.explicit\",\"type\":\"ACTION\",\"scopeType\":\"TENANT\"}"
            + "]}"
            + "]");
    writeAt(
        validDir,
        "META-INF/simplepoint/modules/duplicate-same/resources.json",
        "{\"resources\":[{\"code\":\"tenant.page\",\"type\":\"PAGE\",\"scopeType\":\"TENANT\","
            + "\"children\":[{\"code\":\"tenant.action\",\"type\":\"ACTION\"}]}]}");
    writeAt(
        validDir,
        "META-INF/simplepoint/modules/non-array/resources.json",
        "{\"resources\":\"ignored\"}");
    try (var loader = new URLClassLoader(new URL[] {validDir.toUri().toURL()}, null)) {
      var registry = new ClasspathResourceScopeRegistry(new ObjectMapper(), null, loader);
      assertFalse(registry.snapshot().containsKey(""));
      assertTrue(registry.findScopes("default.root").isPresent());
      assertEquals(registry.findScopes("default.root"), registry.findScopes("default.child"));
      assertEquals(Optional.of("default.root"), registry.findPage("default.child"));
      assertEquals(Optional.of(Set.of(ResourceScopeType.TENANT)), registry.findScopes("tenant.page"));
      assertEquals(
          Optional.of(Set.of(ResourceScopeType.TENANT)), registry.findScopes("tenant.action"));
      assertEquals(
          Optional.of(Set.of(ResourceScopeType.TENANT)), registry.findScopes("tenant.explicit"));
      assertEquals(Optional.of("tenant.page"), registry.findPage("tenant.action"));
    }

    // Child scope widening beyond parent boundary fails closed
    Path invalidChildDir = Files.createDirectory(directory.resolve("invalid-child"));
    writeAt(
        invalidChildDir,
        "META-INF/simplepoint/modules/bad-child/resources.json",
        "[{\"code\":\"parent.tenant\",\"type\":\"PAGE\",\"scopeTypes\":[\"TENANT\"],"
            + "\"children\":[{\"code\":\"child.system\",\"type\":\"ACTION\","
            + "\"scopeTypes\":[\"SYSTEM\"]}]}]");
    try (var loader = new URLClassLoader(new URL[] {invalidChildDir.toUri().toURL()}, null)) {
      assertThrows(
          IllegalStateException.class,
          () -> new ClasspathResourceScopeRegistry(new ObjectMapper(), null, loader));
    }

    // Conflicting scopes for duplicate code in legacy mode fails closed
    Path conflictScopeDir = Files.createDirectory(directory.resolve("conflict-scope"));
    writeAt(
        conflictScopeDir,
        "META-INF/simplepoint/modules/conflict-scope/resources.json",
        "[{\"code\":\"dup.code\",\"type\":\"PAGE\",\"scopeTypes\":[\"TENANT\"]},"
            + "{\"code\":\"dup.code\",\"type\":\"PAGE\",\"scopeTypes\":[\"SYSTEM\"]}]");
    try (var loader = new URLClassLoader(new URL[] {conflictScopeDir.toUri().toURL()}, null)) {
      assertThrows(
          IllegalStateException.class,
          () -> new ClasspathResourceScopeRegistry(new ObjectMapper(), null, loader));
    }

    // Conflicting parent page for duplicate action code fails closed
    Path conflictPageDir = Files.createDirectory(directory.resolve("conflict-page"));
    writeAt(
        conflictPageDir,
        "META-INF/simplepoint/modules/conflict-page/resources.json",
        "[{\"code\":\"page.one\",\"type\":\"PAGE\",\"scopeTypes\":[\"TENANT\"],"
            + "\"children\":[{\"code\":\"shared.action\",\"type\":\"ACTION\"}]},"
            + "{\"code\":\"page.two\",\"type\":\"PAGE\",\"scopeTypes\":[\"TENANT\"],"
            + "\"children\":[{\"code\":\"shared.action\",\"type\":\"ACTION\"}]}]");
    try (var loader = new URLClassLoader(new URL[] {conflictPageDir.toUri().toURL()}, null)) {
      assertThrows(
          IllegalStateException.class,
          () -> new ClasspathResourceScopeRegistry(new ObjectMapper(), null, loader));
    }
  }

  @Test
  void findControllerPageResolvesClassPreAuthorizeExplicitPageAndRejectsAmbiguousRoots() {
    var registry =
        new ClasspathResourceScopeRegistry(
            Map.of(
                "page.a.read", Set.of(ResourceScopeType.TENANT),
                "page.b.read", Set.of(ResourceScopeType.TENANT)),
            Map.of("page.a.read", "page.a", "page.b.read", "page.b"));

    assertEquals(Optional.of("page.a"), registry.findControllerPage(ClassLevelAuthController.class));
    assertEquals(
        Optional.of("explicit.page"), registry.findControllerPage(ExplicitAnnotationController.class));
    assertEquals(Optional.empty(), registry.findControllerPage(UnannotatedRootController.class));
    assertEquals(Optional.empty(), registry.findControllerPage(AmbiguousPagesController.class));
    assertEquals(Optional.empty(), registry.findControllerPage(SubPathOnlyController.class));
  }

  private void writeAt(Path root, String path, String content) throws Exception {
    Path file = root.resolve(path);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
  }

  @PreAuthorize("hasAuthority('page.a.read')")
  static class ClassLevelAuthController {
    @GetMapping
    public void list() {}

    @GetMapping("/nested")
    public void nested() {}

    @GetMapping(path = "/other")
    public void other() {}
  }

  @PermissionPage(value = "explicit.page", model = String.class)
  static class ExplicitAnnotationController {
    @GetMapping
    public void list() {}
  }

  static class UnannotatedRootController {
    @GetMapping
    public void list() {}
  }

  static class AmbiguousPagesController {
    @GetMapping
    @PreAuthorize("hasAnyAuthority('page.a.read', 'page.b.read')")
    public void list() {}
  }

  static class SubPathOnlyController {
    @GetMapping("/sub")
    @PreAuthorize("hasAuthority('page.a.read')")
    public void sub() {}

    @GetMapping(path = "/sub2")
    @PreAuthorize("hasAuthority('page.a.read')")
    public void sub2() {}
  }

  private void write(String path, String content) throws Exception {
    Path file = directory.resolve(path);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
  }

  private URLClassLoader loader(Path... roots) throws Exception {
    var urls = new java.util.ArrayList<URL>();
    for (Path root : roots) {
      urls.add(root.toUri().toURL());
    }
    return new URLClassLoader(urls.toArray(URL[]::new), getClass().getClassLoader());
  }

  private static String document(String owner, String code) {
    return "{\"module\":\""
        + owner
        + "\",\"resources\":[{\"code\":\""
        + code
        + "\",\"type\":\"PAGE\",\"scopeTypes\":[\"TENANT\"]}]}";
  }

  @ModuleInitialization(registersResources = true)
  static class Registrar implements ModuleInitializer {
    @Override
    public Runnable prepare(ModuleInitializationContext context) {
      return () -> {};
    }
  }

  @PlatformModule(id = "one", packages = "fixture.one", initializers = Registrar.class)
  @ModuleResourceOwner("old-one")
  static class One {}

  @PlatformModule(id = "two", packages = "fixture.two", initializers = Registrar.class)
  @ModuleResourceOwner("old-two")
  static class Two {}

  @PlatformModule(id = "plain", packages = "fixture.plain")
  static class Plain {}
}
