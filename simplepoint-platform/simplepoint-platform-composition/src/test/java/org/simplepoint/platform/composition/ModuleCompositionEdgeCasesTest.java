package org.simplepoint.platform.composition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.simplepoint.platform.dictionary.DictionaryContribution;
import org.simplepoint.platform.dictionary.DictionaryDeclaration;
import org.simplepoint.platform.dictionary.DictionaryDefinitions;
import org.simplepoint.platform.dictionary.ModuleDictionaries;
import org.simplepoint.remoting.RemoteContract;

class ModuleCompositionEdgeCasesTest {

  @TempDir Path temporary;

  private static ModuleCompositionException assertCode(String code, Runnable action) {
    var failure = assertThrows(ModuleCompositionException.class, action::run);
    assertEquals(code, failure.code());
    return failure;
  }

  private static Class<?> reloadInChildLoader(Class<?> target) throws Exception {
    String resource = target.getName().replace('.', '/') + ".class";
    byte[] bytes;
    try (var input = target.getClassLoader().getResourceAsStream(resource)) {
      bytes = Objects.requireNonNull(input, resource).readAllBytes();
    }
    ClassLoader child =
        new ClassLoader(target.getClassLoader()) {
          @Override
          protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.equals(target.getName())) {
              Class<?> defined = defineClass(name, bytes, 0, bytes.length);
              if (resolve) {
                resolveClass(defined);
              }
              return defined;
            }
            return super.loadClass(name, resolve);
          }
        };
    return Class.forName(target.getName(), false, child);
  }

  @Test
  void clientPlanValidatesSinglePlanDuplicateModulesDeploymentMembershipAndControlChars() {
    var descriptor = ModuleDescriptor.from(ValidAlpha.class);
    var singlePlan = new ModulePlan(List.of(descriptor), Map.of(), Map.of());
    assertEquals(
        Map.of("alpha", "simplepoint-module-alpha"),
        ModuleClientPlan.identities(singlePlan, Map.of()));
    assertEquals(
        Map.of("alpha", "custom-alpha"),
        ModuleClientPlan.identities(singlePlan, Map.of("alpha", "custom-alpha")));

    var duplicatedPlan = new ModulePlan(List.of(descriptor, descriptor), Map.of(), Map.of());
    assertCode("DUPLICATE_MODULE_HOST", () -> ModuleClientPlan.identities(duplicatedPlan, Map.of()));

    assertCode(
        "INVALID_MODULE_CLIENT_ID",
        () -> ModuleClientPlan.identities(singlePlan, Map.of("alpha", "bad\u0007control")));

    UUID operationId = UUID.randomUUID();
    String client = ModuleClientPlan.deploymentClientId("simplepoint-module-alpha", operationId);
    assertTrue(ModuleClientPlan.belongsToDeployment(client, operationId));
    assertFalse(ModuleClientPlan.belongsToDeployment(client, UUID.randomUUID()));
    assertFalse(ModuleClientPlan.belongsToDeployment(client, null));
    assertFalse(ModuleClientPlan.belongsToDeployment(null, operationId));
    assertFalse(ModuleClientPlan.belongsToDeployment("invalid*", operationId));
    assertFalse(ModuleClientPlan.belongsToDeployment("simplepoint-module-alpha", operationId));
    String suffixOnly = "-deployment-" + operationId.toString().replace("-", "");
    assertFalse(ModuleClientPlan.belongsToDeployment(suffixOnly, operationId));

    assertCode(
        "INVALID_DEPLOYMENT_OPERATION",
        () -> ModuleClientPlan.deploymentClientId("simplepoint-module-alpha", null));
    assertCode(
        "INVALID_MODULE_CLIENT_ID",
        () -> ModuleClientPlan.deploymentClientId("bad*base", operationId));
    assertCode(
        "INVALID_MODULE_CLIENT_ID",
        () -> ModuleClientPlan.deploymentClientId("a".repeat(220), operationId));
  }

  @Test
  void httpPlanResolvesOwnershipWithClassLoaderFencingAndValidatesRouteErrors() throws Exception {
    var catalog = new ModuleCatalog(List.of(HttpOwned.class, NoHttpOwned.class));
    var plan = ModuleHttpPlan.from(catalog.plan(List.of("http-owned", "no-http")));

    assertEquals(Optional.of("http-owned"), plan.ownerOf(ModuleCompositionEdgeCasesTest.class));
    assertEquals(Optional.of("/owned"), plan.namespaceOf(ModuleCompositionEdgeCasesTest.class));
    assertEquals(Optional.empty(), plan.ownerOf(String.class));
    assertEquals(Optional.empty(), plan.namespaceOf(String.class));

    Class<?> foreignCopy = reloadInChildLoader(ForeignSample.class);
    assertEquals(Optional.empty(), plan.ownerOf(foreignCopy));
    assertEquals(Optional.empty(), plan.namespaceOf(foreignCopy));

    var noHttpCatalog = new ModuleCatalog(List.of(NoHttpParentPackage.class));
    var noHttpPlan = ModuleHttpPlan.from(noHttpCatalog.plan(List.of("parent-pkg")));
    assertEquals(
        Optional.of("parent-pkg"), noHttpPlan.ownerOf(ModuleCompositionEdgeCasesTest.class));
    assertEquals(Optional.empty(), noHttpPlan.namespaceOf(ModuleCompositionEdgeCasesTest.class));

    assertCode(
        "INVALID_HTTP_NAMESPACE",
        () -> new ModuleCatalog(List.of(LongNamespace.class)).plan(List.of("long-ns")));
    assertCode(
        "CUSTOM_ROUTE_FAILURE",
        () -> new ModuleCatalog(List.of(CompositionThrowingModule.class)).plan(List.of("throws")));
    assertCode(
        "MODULE_HTTP_ROUTES_FAILED",
        () -> new ModuleCatalog(List.of(RuntimeThrowingModule.class)).plan(List.of("throws-rt")));
    for (Class<?> bad :
        List.of(
            NullRoutesModule.class,
            TooManyRoutesModule.class,
            NullElementRoutesModule.class,
            TooLongRouteModule.class)) {
      assertCode(
          "INVALID_MODULE_HTTP_ROUTES",
          () -> new ModuleCatalog(List.of(bad)).plan(List.of("bad-routes")));
    }
  }

  @Test
  void moduleDescriptorRejectsInvalidTypesPackagesCapabilitiesAndInitializers() {
    assertCode("INVALID_MODULE", () -> ModuleDescriptor.from(InterfaceModule.class));
    assertCode("INVALID_MODULE", () -> ModuleDescriptor.from(AnnotationModule.class));
    assertCode("INVALID_MODULE", () -> ModuleDescriptor.from(EnumModule.class));
    assertCode("INVALID_MODULE_IDENTITY", () -> ModuleDescriptor.from(ZeroVersionModule.class));
    assertCode("MISSING_PACKAGES", () -> ModuleDescriptor.from(EmptyPackagesModule.class));
    assertCode("INVALID_PACKAGE", () -> ModuleDescriptor.from(DuplicatePackagesModule.class));
    assertCode("INVALID_MODULE_INITIALIZER", () -> ModuleDescriptor.from(InterfaceInitModule.class));
    assertCode("INVALID_MODULE_INITIALIZER", () -> ModuleDescriptor.from(AbstractInitModule.class));
    assertCode("INVALID_CAPABILITY", () -> ModuleDescriptor.from(ColonNameCapModule.class));
    assertCode("INVALID_CAPABILITY", () -> ModuleDescriptor.from(ColonVersionCapModule.class));
    assertCode("INVALID_CAPABILITY", () -> ModuleDescriptor.from(PaddedNameCapModule.class));
    assertCode("INVALID_CAPABILITY", () -> ModuleDescriptor.from(PaddedVersionCapModule.class));
    assertCode("DUPLICATE_CAPABILITY", () -> ModuleDescriptor.from(DuplicateCapModule.class));

    // Module and its initializer consuming the same contract/type succeeds cleanly
    var descriptor = ModuleDescriptor.from(SharedConsumerModule.class);
    assertEquals(Map.of("shared:1", SharedContract.class), descriptor.consumes());
  }

  @Test
  void catalogEnforcesModuleAndHostLimitsAndBiDirectionalPackageOverlap() throws Exception {
    assertCode(
        "MODULE_LIMIT",
        () -> new ModuleCatalog(Collections.nCopies(257, ValidAlpha.class)));

    var manyLines = new StringBuilder();
    for (int i = 0; i < 257; i++) {
      manyLines.append(ValidAlpha.class.getName()).append('\n');
    }
    Path index = temporary.resolve(ModuleCatalog.INDEX);
    Files.createDirectories(index.getParent());
    Files.writeString(index, manyLines.toString());
    try (var loader =
        new URLClassLoader(new URL[] {temporary.toUri().toURL()}, getClass().getClassLoader())) {
      assertCode("MODULE_LIMIT", () -> ModuleCatalog.discover(loader));
    }

    var catalog = new ModuleCatalog(List.of(ValidAlpha.class));
    var tooManyHosts = new LinkedHashMap<String, List<String>>();
    for (int i = 0; i < 257; i++) {
      tooManyHosts.put("host-" + i, List.of("alpha"));
    }
    assertCode("INVALID_HOST_COUNT", () -> catalog.deploy(tooManyHosts));

    // Exact same package conflict and reverse (child registered before parent) conflict
    assertCode(
        "OVERLAPPING_PACKAGES",
        () -> new ModuleCatalog(List.of(ValidAlpha.class, SamePackageBeta.class)));
    assertCode(
        "OVERLAPPING_PACKAGES",
        () -> new ModuleCatalog(List.of(ChildPackageFirst.class, ParentPackageSecond.class)));

    // Single module owning multiple non-overlapping packages is valid
    var multiPkgCatalog = new ModuleCatalog(List.of(MultiPackageModule.class));
    assertEquals(2, multiPkgCatalog.modules().iterator().next().packages().size());
  }

  @Test
  void moduleResourcesRejectsNullOversizedPathAndWrapsIoFailure() {
    ClassLoader cl = getClass().getClassLoader();
    assertCode("INVALID_MODULE_ASSET", () -> ModuleResources.read(null, cl, "a.json"));
    assertCode("INVALID_MODULE_ASSET", () -> ModuleResources.read("alpha", cl, null));
    assertCode("INVALID_MODULE_ASSET", () -> ModuleResources.read("alpha", cl, "a".repeat(513)));

    ClassLoader failingLoader =
        new ClassLoader(null) {
          @Override
          public Enumeration<URL> getResources(String name) throws IOException {
            throw new IOException("simulated read failure");
          }
        };
    assertCode(
        "MODULE_ASSET_READ_FAILED", () -> ModuleResources.read("alpha", failingLoader, "a.json"));
  }

  @Test
  void moduleDefaultsHandlesMissingResourcesIdenticalSharedValuesCountLimitsAndIoErrors()
      throws Exception {
    var catalog = new ModuleCatalog(List.of(ValidAlpha.class, ValidBeta.class));
    try (var emptyLoader = new URLClassLoader(new URL[0], null)) {
      assertEquals(Map.of(), ModuleDefaults.load(catalog.plan(List.of("alpha")), emptyLoader));
    }

    // Identical shared default value across two selected modules is allowed
    Path sharedDir = temporary.resolve("shared");
    Path alphaProps = sharedDir.resolve("META-INF/simplepoint/modules/alpha.properties");
    Path betaProps = sharedDir.resolve("META-INF/simplepoint/modules/beta.properties");
    Files.createDirectories(alphaProps.getParent());
    Files.writeString(alphaProps, "simplepoint.shared.key=same\n");
    Files.writeString(betaProps, "simplepoint.shared.key=same\n");
    try (var loader = new URLClassLoader(new URL[] {sharedDir.toUri().toURL()}, null)) {
      assertEquals(
          Map.of("simplepoint.shared.key", "same"),
          ModuleDefaults.load(catalog.plan(List.of("alpha", "beta")), loader));
    }

    // More than 256 properties triggers MODULE_DEFAULTS_LIMIT
    var manyProps = new StringBuilder();
    for (int i = 0; i < 257; i++) {
      manyProps.append("simplepoint.k").append(i).append("=v\n");
    }
    Files.writeString(alphaProps, manyProps.toString());
    try (var loader = new URLClassLoader(new URL[] {sharedDir.toUri().toURL()}, null)) {
      assertCode(
          "MODULE_DEFAULTS_LIMIT",
          () -> ModuleDefaults.load(catalog.plan(List.of("alpha")), loader));
    }

    // Malformed unicode escape triggers IllegalArgumentException -> MODULE_DEFAULTS_LOAD_FAILED
    Files.writeString(alphaProps, "simplepoint.bad=\\uZZZZ\n");
    try (var loader = new URLClassLoader(new URL[] {sharedDir.toUri().toURL()}, null)) {
      assertCode(
          "MODULE_DEFAULTS_LOAD_FAILED",
          () -> ModuleDefaults.load(catalog.plan(List.of("alpha")), loader));
    }

    // ClassLoader IOException -> MODULE_DEFAULTS_LOAD_FAILED
    ClassLoader failingLoader =
        new ClassLoader(null) {
          @Override
          public Enumeration<URL> getResources(String name) throws IOException {
            throw new IOException("io failure");
          }
        };
    assertCode(
        "MODULE_DEFAULTS_LOAD_FAILED",
        () -> ModuleDefaults.load(catalog.plan(List.of("alpha")), failingLoader));
  }

  @Test
  void dictionaryPlanEnforcesLoaderMatchNullContributionAndDuplicateModuleHost() throws Exception {
    Class<?> foreignDictModule = reloadInChildLoader(DictModule.class);
    var foreignDescriptor = ModuleDescriptor.from(foreignDictModule);
    var foreignPlan = new ModulePlan(List.of(foreignDescriptor), Map.of(), Map.of());
    assertCode(
        "DICTIONARY_DEFINITION_LOADER_MISMATCH",
        () -> ModuleDictionaryPlan.declarations(foreignPlan));

    assertCode(
        "DICTIONARY_MODULE_MISMATCH",
        () -> new ModuleCatalog(List.of(NullDictModule.class)).plan(List.of("null-dict")));

    var validDescriptor = ModuleDescriptor.from(DictModule.class);
    var duplicatePlan =
        new ModulePlan(List.of(validDescriptor, validDescriptor), Map.of(), Map.of());
    assertCode("DUPLICATE_MODULE_HOST", () -> ModuleDictionaryPlan.declarations(duplicatePlan));
  }

  @Test
  void resourcePlanRejectsMultipleRegistrarsAndOversizedOwnerIdentity() {
    assertCode(
        "RESOURCE_INITIALIZER_REQUIRED",
        () -> new ModuleCatalog(List.of(TwoRegistrarsModule.class)).plan(List.of("two-reg")));
    assertCode(
        "INVALID_RESOURCE_OWNER",
        () -> new ModuleCatalog(List.of(OversizedOwnerModule.class)).plan(List.of("long-owner")));
  }

  public static class ForeignSample {}

  @PlatformModule(id = "alpha", packages = "fixture.edge.alpha")
  static class ValidAlpha {}

  @PlatformModule(id = "beta", packages = "fixture.edge.beta")
  static class ValidBeta {}

  @PlatformModule(id = "same-beta", packages = "fixture.edge.alpha")
  static class SamePackageBeta {}

  @PlatformModule(id = "child-first", packages = "fixture.overlap.parent.child")
  static class ChildPackageFirst {}

  @PlatformModule(id = "parent-second", packages = "fixture.overlap.parent")
  static class ParentPackageSecond {}

  @PlatformModule(id = "multi-pkg", packages = {"fixture.multi.one", "fixture.multi.two"})
  static class MultiPackageModule {}

  @PlatformModule(id = "http-owned", packages = "org.simplepoint.platform.composition")
  @ModuleHttp(namespace = "/owned")
  static class HttpOwned {}

  @PlatformModule(id = "no-http", packages = "fixture.edge.nohttp")
  static class NoHttpOwned {}

  @PlatformModule(id = "parent-pkg", packages = "org.simplepoint.platform")
  static class NoHttpParentPackage {}

  @PlatformModule(id = "long-ns", packages = "fixture.edge.longns")
  @ModuleHttp(
      namespace =
          "/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
              + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
  static class LongNamespace {}

  public static class ThrowingCompositionRoutes implements ModuleHttpRoutes {
    public ThrowingCompositionRoutes() {
      throw new ModuleCompositionException("CUSTOM_ROUTE_FAILURE", "boom");
    }

    @Override
    public Set<String> roots(ModuleDescriptor module) {
      return Set.of("/a");
    }
  }

  public static class ThrowingRuntimeRoutes implements ModuleHttpRoutes {
    public ThrowingRuntimeRoutes() {
      throw new IllegalStateException("unexpected");
    }

    @Override
    public Set<String> roots(ModuleDescriptor module) {
      return Set.of("/a");
    }
  }

  public static class NullRoutes implements ModuleHttpRoutes {
    @Override
    public Set<String> roots(ModuleDescriptor module) {
      return null;
    }
  }

  public static class TooManyRoutes implements ModuleHttpRoutes {
    @Override
    public Set<String> roots(ModuleDescriptor module) {
      var set = new TreeSet<String>();
      for (int i = 0; i < 257; i++) {
        set.add("/r" + i);
      }
      return set;
    }
  }

  public static class NullElementRoutes implements ModuleHttpRoutes {
    @Override
    public Set<String> roots(ModuleDescriptor module) {
      return Collections.singleton(null);
    }
  }

  public static class TooLongRoute implements ModuleHttpRoutes {
    @Override
    public Set<String> roots(ModuleDescriptor module) {
      return Set.of("/" + "a".repeat(256));
    }
  }

  @PlatformModule(id = "throws", packages = "fixture.edge.throws")
  @ModuleHttp(namespace = "/common", routes = ThrowingCompositionRoutes.class)
  static class CompositionThrowingModule {}

  @PlatformModule(id = "throws-rt", packages = "fixture.edge.throwsrt")
  @ModuleHttp(namespace = "/common", routes = ThrowingRuntimeRoutes.class)
  static class RuntimeThrowingModule {}

  @PlatformModule(id = "bad-routes", packages = "fixture.edge.badroutes")
  @ModuleHttp(namespace = "/common", routes = NullRoutes.class)
  static class NullRoutesModule {}

  @PlatformModule(id = "bad-routes", packages = "fixture.edge.badroutes")
  @ModuleHttp(namespace = "/common", routes = TooManyRoutes.class)
  static class TooManyRoutesModule {}

  @PlatformModule(id = "bad-routes", packages = "fixture.edge.badroutes")
  @ModuleHttp(namespace = "/common", routes = NullElementRoutes.class)
  static class NullElementRoutesModule {}

  @PlatformModule(id = "bad-routes", packages = "fixture.edge.badroutes")
  @ModuleHttp(namespace = "/common", routes = TooLongRoute.class)
  static class TooLongRouteModule {}

  @PlatformModule(id = "iface", packages = "fixture.edge.iface")
  interface InterfaceModule {}

  @PlatformModule(id = "ann", packages = "fixture.edge.ann")
  @Retention(RetentionPolicy.RUNTIME)
  @interface AnnotationModule {}

  @PlatformModule(id = "enm", packages = "fixture.edge.enm")
  enum EnumModule {
    INSTANCE
  }

  @PlatformModule(id = "zero-v", version = 0, packages = "fixture.edge.zerov")
  static class ZeroVersionModule {}

  @PlatformModule(id = "empty-pkg", packages = {})
  static class EmptyPackagesModule {}

  @PlatformModule(id = "dup-pkg", packages = {"fixture.edge.dup", "fixture.edge.dup"})
  static class DuplicatePackagesModule {}

  @ModuleInitialization
  interface InterfaceInitializer extends ModuleInitializer {}

  @ModuleInitialization
  abstract static class AbstractInitializer implements ModuleInitializer {}

  @PlatformModule(
      id = "iface-init",
      packages = "fixture.edge.ifaceinit",
      initializers = InterfaceInitializer.class)
  static class InterfaceInitModule {}

  @PlatformModule(
      id = "abs-init",
      packages = "fixture.edge.absinit",
      initializers = AbstractInitializer.class)
  static class AbstractInitModule {}

  @RemoteContract(name = "bad:name")
  interface ColonNameContract {}

  @RemoteContract(name = "good", version = "1:2")
  interface ColonVersionContract {}

  @RemoteContract(name = " padded ")
  interface PaddedNameContract {}

  @RemoteContract(name = "good", version = " 1 ")
  interface PaddedVersionContract {}

  @RemoteContract(name = "shared")
  interface SharedContract {}

  @RemoteContract(name = "shared")
  interface DuplicateSharedContract {}

  @PlatformModule(id = "c1", packages = "fixture.edge.c1", provides = ColonNameContract.class)
  static class ColonNameCapModule {}

  @PlatformModule(id = "c2", packages = "fixture.edge.c2", provides = ColonVersionContract.class)
  static class ColonVersionCapModule {}

  @PlatformModule(id = "c3", packages = "fixture.edge.c3", provides = PaddedNameContract.class)
  static class PaddedNameCapModule {}

  @PlatformModule(id = "c4", packages = "fixture.edge.c4", provides = PaddedVersionContract.class)
  static class PaddedVersionCapModule {}

  @PlatformModule(
      id = "c5",
      packages = "fixture.edge.c5",
      provides = {SharedContract.class, DuplicateSharedContract.class})
  static class DuplicateCapModule {}

  @ModuleInitialization(consumes = SharedContract.class)
  static class SharedStartup implements ModuleInitializer {
    @Override
    public Runnable prepare(ModuleInitializationContext context) {
      return () -> {};
    }
  }

  @PlatformModule(
      id = "shared-consumer",
      packages = "fixture.edge.sharedconsumer",
      consumes = SharedContract.class,
      initializers = SharedStartup.class)
  static class SharedConsumerModule {}

  public static class ValidDictDefinitions implements DictionaryDefinitions {
    public ValidDictDefinitions() {}

    @Override
    public DictionaryContribution declaration() {
      return new DictionaryContribution(
          "dict-mod",
          "seed",
          "1",
          100,
          List.of(new DictionaryDeclaration("dict.code", "Name", null, 10, List.of())));
    }
  }

  public static class NullDictDefinitions implements DictionaryDefinitions {
    public NullDictDefinitions() {}

    @Override
    public DictionaryContribution declaration() {
      return null;
    }
  }

  @PlatformModule(id = "dict-mod", packages = "fixture.edge.dictmod")
  @ModuleDictionaries(ValidDictDefinitions.class)
  public static class DictModule {}

  @PlatformModule(id = "null-dict", packages = "fixture.edge.nulldict")
  @ModuleDictionaries(NullDictDefinitions.class)
  static class NullDictModule {}

  @ModuleInitialization(registersResources = true)
  static class FirstRegistrar implements ModuleInitializer {
    @Override
    public Runnable prepare(ModuleInitializationContext context) {
      return () -> {};
    }
  }

  @ModuleInitialization(registersResources = true)
  static class SecondRegistrar implements ModuleInitializer {
    @Override
    public Runnable prepare(ModuleInitializationContext context) {
      return () -> {};
    }
  }

  @PlatformModule(
      id = "two-reg",
      packages = "fixture.edge.tworeg",
      initializers = {FirstRegistrar.class, SecondRegistrar.class})
  @ModuleResourceOwner("two-reg-owner")
  static class TwoRegistrarsModule {}

  @PlatformModule(
      id = "long-owner",
      packages = "fixture.edge.longowner",
      initializers = FirstRegistrar.class)
  @ModuleResourceOwner(
      "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
          + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
  static class OversizedOwnerModule {}
}
