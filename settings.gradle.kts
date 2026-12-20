rootProject.name = "simplepoint-main"

dependencyResolutionManagement {
    versionCatalogs {
        create("libs") {
            from(files("./buildSrc/libs.versions.toml"))
        }
    }
}

pluginManagement {
    repositories {
        mavenLocal()
        maven { setUrl("https://maven.aliyun.com/repository/gradle-plugin") }
        maven { setUrl("https://repo.spring.io/release") }
    }
}

// Explicitly register buildable modules with directory-aligned project paths.
// Gradle's implicit parent projects provide the hierarchy used by IDE imports;
// only the listed modules receive Java/build conventions in the root build.
val moduleDirectories = listOf(
    "simplepoint-calculation",
    "simplepoint-api",
    "simplepoint-boot/simplepoint-boot-config-consul-starter",
    "simplepoint-boot/simplepoint-boot-starter",
    "simplepoint-cache/simplepoint-cache-core",
    "simplepoint-cache/simplepoint-cache-redis",
    "simplepoint-core",
    "simplepoint-data/simplepoint-data-calcite/simplepoint-data-calcite-core",
    "simplepoint-data/simplepoint-data-cp",
    "simplepoint-data/simplepoint-data-jpa",
    "simplepoint-data/simplepoint-data-jpa-composition",
    "simplepoint-data/simplepoint-data-migrations",
    "simplepoint-data/simplepoint-data-migrations-api",
    "simplepoint-data/simplepoint-data-ownership",
    "simplepoint-plugins/simplepoint-plugin-workflow/simplepoint-plugin-workflow-migrations",
    "simplepoint-plugins/simplepoint-plugin-scheduler/simplepoint-plugin-scheduler-migrations",
    "simplepoint-data/simplepoint-data-json/simplepoint-data-json-schema",
    "simplepoint-examples/simplepoint-service-router-examples/simplepoint-service-router-example-api",
    "simplepoint-examples/simplepoint-service-router-examples/simplepoint-service-router-example-consumer",
    "simplepoint-examples/simplepoint-service-router-examples/simplepoint-service-router-example-provider",
    "simplepoint-platform/simplepoint-platform-bootstrap",
    "simplepoint-platform/simplepoint-platform-bootstrap-registry",
    "simplepoint-platform/simplepoint-platform-bootstrap-registry-api",
    "simplepoint-platform/simplepoint-platform-composition",
    "simplepoint-platform/simplepoint-platform-dictionary-api",
    "simplepoint-platform/simplepoint-platform-dictionary-registration",
    "simplepoint-platform/simplepoint-platform-installation",
    "simplepoint-platform/simplepoint-platform-installation-host",
    "simplepoint-platform/simplepoint-platform-installation-jdbc",
    "simplepoint-platform/simplepoint-platform-installation-dictionary",
    "simplepoint-platform/simplepoint-platform-installation-ownership",
    "simplepoint-plugins/simplepoint-plugins-rbac/simplepoint-plugin-rbac-module",
    "simplepoint-plugins/simplepoint-plugins-rbac/simplepoint-plugin-rbac-http",
    "simplepoint-plugins/simplepoint-plugins-i18n/simplepoint-plugin-i18n-module",
    "simplepoint-plugins/simplepoint-plugins-oidc/simplepoint-plugin-oidc-module",
    "simplepoint-plugins/simplepoint-plugin-personal/simplepoint-plugin-personal-module",
    "simplepoint-plugins/simplepoint-plugin-attendance/simplepoint-plugin-attendance-module",
    "simplepoint-plugins/simplepoint-plugin-contacts/simplepoint-plugin-contacts-module",
    "simplepoint-plugins/simplepoint-plugin-portal/simplepoint-plugin-portal-module",
    "simplepoint-plugins/simplepoint-plugin-mail/simplepoint-plugin-mail-module",
    "simplepoint-plugins/simplepoint-plugin-settings/simplepoint-plugin-settings-module",
    "simplepoint-plugins/simplepoint-plugin-mobile-release/simplepoint-plugin-mobile-release-module",
    "simplepoint-plugins/simplepoint-plugin-registry/simplepoint-plugin-registry-module",
    "simplepoint-plugins/simplepoint-plugin-invoice/simplepoint-plugin-invoice-module",
    "simplepoint-plugins/simplepoint-plugin-content/simplepoint-plugin-content-module",
    "simplepoint-plugins/simplepoint-plugin-notification/simplepoint-plugin-notification-module",
    "simplepoint-plugins/simplepoint-plugin-infra/simplepoint-plugin-infra-module",
    "simplepoint-platform/simplepoint-platform-composition-spring",
    "simplepoint-platform/simplepoint-platform-http-servlet",
    "simplepoint-platform/simplepoint-platform-composition-verification",
    "simplepoint-platform/simplepoint-platform-resource-api",
    "simplepoint-plugins/simplepoint-plugin-ai/simplepoint-plugin-ai-catalog-api",
    "simplepoint-plugins/simplepoint-plugin-ai/simplepoint-plugin-ai-catalog-implementation",
    "simplepoint-plugins/simplepoint-plugin-common-ui",
    "simplepoint-plugins/simplepoint-plugin-ai/simplepoint-plugin-ai-http",
    "simplepoint-plugins/simplepoint-plugin-ai/simplepoint-plugin-ai-mcp-gateway",
    "simplepoint-plugins/simplepoint-plugin-ai/simplepoint-plugin-ai-core-api",
    "simplepoint-plugins/simplepoint-plugin-ai/simplepoint-plugin-ai-core-implementation",
    "simplepoint-plugins/simplepoint-plugin-ai/simplepoint-plugin-ai-knowledge-api",
    "simplepoint-plugins/simplepoint-plugin-ai/simplepoint-plugin-ai-knowledge-implementation",
    "simplepoint-plugins/simplepoint-plugin-ai/simplepoint-plugin-ai-mcp-api",
    "simplepoint-plugins/simplepoint-plugin-ai/simplepoint-plugin-ai-mcp-implementation",
    "simplepoint-plugins/simplepoint-plugin-ai/simplepoint-plugin-ai-runtime-api",
    "simplepoint-plugins/simplepoint-plugin-ai/simplepoint-plugin-ai-runtime-implementation",
    "simplepoint-plugins/simplepoint-plugin-ai/simplepoint-plugin-ai-agent-api",
    "simplepoint-plugins/simplepoint-plugin-ai/simplepoint-plugin-ai-agent-implementation",
    "simplepoint-plugins/simplepoint-plugin-app/simplepoint-plugin-app-form-api",
    "simplepoint-plugins/simplepoint-plugin-app/simplepoint-plugin-app-form-implementation",
    "simplepoint-plugins/simplepoint-plugin-app/simplepoint-plugin-app-http",
    "simplepoint-plugins/simplepoint-plugin-dna/simplepoint-plugin-dna-http",
    "simplepoint-plugins/simplepoint-plugin-dna/simplepoint-plugin-dna-core-api",
    "simplepoint-plugins/simplepoint-plugin-dna/simplepoint-plugin-dna-core-implementation",
    "simplepoint-plugins/simplepoint-plugin-dna/simplepoint-plugin-dna-federation-api",
    "simplepoint-plugins/simplepoint-plugin-dna/simplepoint-plugin-dna-federation-implementation",
    "simplepoint-plugins/simplepoint-plugin-dna/simplepoint-plugin-dna-jdbc-driver",
    "simplepoint-plugins/simplepoint-plugin-dna/simplepoint-plugin-dna-runtime-api",
    "simplepoint-plugins/simplepoint-plugin-dna/simplepoint-plugin-dna-runtime-implementation",
    "simplepoint-plugins/simplepoint-plugin-personal/simplepoint-plugin-personal-api",
    "simplepoint-plugins/simplepoint-plugin-personal/simplepoint-plugin-personal-implementation",
    "simplepoint-plugins/simplepoint-plugin-personal/simplepoint-plugin-personal-rest",
    "simplepoint-plugins/simplepoint-plugin-attendance/simplepoint-plugin-attendance-api",
    "simplepoint-plugins/simplepoint-plugin-attendance/simplepoint-plugin-attendance-implementation",
    "simplepoint-plugins/simplepoint-plugin-attendance/simplepoint-plugin-attendance-rest",
    "simplepoint-plugins/simplepoint-plugin-contacts/simplepoint-plugin-contacts-api",
    "simplepoint-plugins/simplepoint-plugin-contacts/simplepoint-plugin-contacts-implementation",
    "simplepoint-plugins/simplepoint-plugin-contacts/simplepoint-plugin-contacts-rest",
    "simplepoint-plugins/simplepoint-plugin-portal/simplepoint-plugin-portal-api",
    "simplepoint-plugins/simplepoint-plugin-portal/simplepoint-plugin-portal-implementation",
    "simplepoint-plugins/simplepoint-plugin-portal/simplepoint-plugin-portal-rest",
    "simplepoint-plugins/simplepoint-plugin-mail/simplepoint-plugin-mail-api",
    "simplepoint-plugins/simplepoint-plugin-mail/simplepoint-plugin-mail-implementation",
    "simplepoint-plugins/simplepoint-plugin-mail/simplepoint-plugin-mail-rest",
    "simplepoint-plugins/simplepoint-plugin-settings/simplepoint-plugin-settings-api",
    "simplepoint-plugins/simplepoint-plugin-settings/simplepoint-plugin-settings-implementation",
    "simplepoint-plugins/simplepoint-plugin-settings/simplepoint-plugin-settings-rest",
    "simplepoint-plugins/simplepoint-plugin-mobile-release/simplepoint-plugin-mobile-release-api",
    "simplepoint-plugins/simplepoint-plugin-mobile-release/simplepoint-plugin-mobile-release-implementation",
    "simplepoint-plugins/simplepoint-plugin-mobile-release/simplepoint-plugin-mobile-release-rest",
    "simplepoint-plugins/simplepoint-plugin-registry/simplepoint-plugin-registry-api",
    "simplepoint-plugins/simplepoint-plugin-registry/simplepoint-plugin-registry-implementation",
    "simplepoint-plugins/simplepoint-plugin-registry/simplepoint-plugin-registry-rest",
    "simplepoint-plugins/simplepoint-plugin-invoice/simplepoint-plugin-invoice-api",
    "simplepoint-plugins/simplepoint-plugin-invoice/simplepoint-plugin-invoice-implementation",
    "simplepoint-plugins/simplepoint-plugin-invoice/simplepoint-plugin-invoice-rest",
    "simplepoint-plugins/simplepoint-plugin-content/simplepoint-plugin-content-api",
    "simplepoint-plugins/simplepoint-plugin-content/simplepoint-plugin-content-implementation",
    "simplepoint-plugins/simplepoint-plugin-content/simplepoint-plugin-content-rest",
    "simplepoint-plugins/simplepoint-plugin-notification/simplepoint-plugin-notification-api",
    "simplepoint-plugins/simplepoint-plugin-notification/simplepoint-plugin-notification-repository",
    "simplepoint-plugins/simplepoint-plugin-notification/simplepoint-plugin-notification-rest",
    "simplepoint-plugins/simplepoint-plugin-notification/simplepoint-plugin-notification-service",
    "simplepoint-plugins/simplepoint-plugin-infra/simplepoint-plugin-infra-api",
    "simplepoint-plugins/simplepoint-plugin-infra/simplepoint-plugin-infra-implementation",
    "simplepoint-plugins/simplepoint-plugin-infra/simplepoint-plugin-infra-rest",
    "simplepoint-plugins/simplepoint-plugin-workflow/simplepoint-plugin-workflow-api",
    "simplepoint-plugins/simplepoint-plugin-workflow/simplepoint-plugin-workflow-implementation",
    "simplepoint-plugins/simplepoint-plugin-workflow/simplepoint-plugin-workflow-http",
    "simplepoint-plugins/simplepoint-plugin-scheduler/simplepoint-plugin-scheduler-api",
    "simplepoint-plugins/simplepoint-plugin-scheduler/simplepoint-plugin-scheduler-implementation",
    "simplepoint-plugins/simplepoint-plugin-scheduler/simplepoint-plugin-scheduler-http",
    "simplepoint-plugins/simplepoint-plugins-auditing/simplepoint-plugin-auditing-http",
    "simplepoint-plugins/simplepoint-plugins-auditing/simplepoint-plugin-auditing-logging-api",
    "simplepoint-plugins/simplepoint-plugins-auditing/simplepoint-plugin-auditing-logging-implementation",
    "simplepoint-plugins/simplepoint-plugins-auditing/simplepoint-plugin-auditing-logging-monitor",
    "simplepoint-plugins/simplepoint-plugins-auditing/simplepoint-plugin-auditing-rate-limit-api",
    "simplepoint-plugins/simplepoint-plugins-auditing/simplepoint-plugin-auditing-rate-limit-gateway",
    "simplepoint-plugins/simplepoint-plugins-auditing/simplepoint-plugin-auditing-rate-limit-implementation",
    "simplepoint-plugins/simplepoint-plugins-auditing/simplepoint-plugin-auditing-redis-api",
    "simplepoint-plugins/simplepoint-plugins-auditing/simplepoint-plugin-auditing-redis-implementation",
    "simplepoint-plugins/simplepoint-plugins-i18n/simplepoint-plugin-i18n-api",
    "simplepoint-plugins/simplepoint-plugins-i18n/simplepoint-plugin-i18n-repository",
    "simplepoint-plugins/simplepoint-plugins-i18n/simplepoint-plugin-i18n-rest",
    "simplepoint-plugins/simplepoint-plugins-i18n/simplepoint-plugin-i18n-service",
    "simplepoint-plugins/simplepoint-plugins-oidc/simplepoint-plugin-oidc-api",
    "simplepoint-plugins/simplepoint-plugins-oidc/simplepoint-plugin-oidc-repository",
    "simplepoint-plugins/simplepoint-plugins-oidc/simplepoint-plugin-oidc-rest",
    "simplepoint-plugins/simplepoint-plugins-oidc/simplepoint-plugin-oidc-service",
    "simplepoint-plugins/simplepoint-plugins-rbac/simplepoint-plugin-rbac-core-api",
    "simplepoint-plugins/simplepoint-plugins-rbac/simplepoint-plugin-rbac-authentication",
    "simplepoint-plugins/simplepoint-plugins-rbac/simplepoint-plugin-rbac-credentials",
    "simplepoint-plugins/simplepoint-plugins-rbac/simplepoint-plugin-rbac-core-implementation",
    "simplepoint-plugins/simplepoint-plugins-rbac/simplepoint-plugin-rbac-router-api",
    "simplepoint-plugins/simplepoint-plugins-rbac/simplepoint-plugin-rbac-router-implementation",
    "simplepoint-plugins/simplepoint-plugins-rbac/simplepoint-plugin-rbac-router-repository",
    "simplepoint-plugins/simplepoint-plugins-rbac/simplepoint-plugin-rbac-tenant-api",
    "simplepoint-plugins/simplepoint-plugins-rbac/simplepoint-plugin-rbac-tenant-implementation",
    "simplepoint-plugins/simplepoint-plugins-storage/simplepoint-plugin-storage-api",
    "simplepoint-plugins/simplepoint-plugins-storage/simplepoint-plugin-storage-http-client",
    "simplepoint-plugins/simplepoint-plugins-storage/simplepoint-plugin-storage-implementation",
    "simplepoint-plugins/simplepoint-plugins-storage/simplepoint-plugin-storage-http",
    "simplepoint-events/simplepoint-events-api",
    "simplepoint-events/simplepoint-events-composition",
    "simplepoint-events/simplepoint-events-jdbc",
    "simplepoint-events/simplepoint-events-migrations",
    "simplepoint-events/simplepoint-events-rabbit",
    "simplepoint-remoting/simplepoint-remoting-core",
    "simplepoint-security/simplepoint-security-core",
    "simplepoint-security/simplepoint-security-oauth2-resource",
    "simplepoint-security/simplepoint-security-oauth2-server",
    "simplepoint-security/simplepoint-security-authorization-audit",
    "simplepoint-security/simplepoint-security-servlet",
    "simplepoint-service-router/simplepoint-service-router-consul",
    "simplepoint-service-router/simplepoint-service-router-core",
    "simplepoint-services/simplepoint-service-ai",
    "simplepoint-services/simplepoint-service-app",
    "simplepoint-services/simplepoint-service-auditing",
    "simplepoint-services/simplepoint-service-authorization",
    "simplepoint-services/simplepoint-service-common",
    "simplepoint-services/simplepoint-service-dna",
    "simplepoint-services/simplepoint-service-host",
    "simplepoint-services/simplepoint-service-standalone",
    "simplepoint-services/simplepoint-service-mcp-gateway",
    "simplepoint-services/simplepoint-service-workflow",
    "simplepoint-services/simplepoint-service-scheduler",
)

require(moduleDirectories.map { File(it).name }.distinct().size == moduleDirectories.size) {
    "Gradle module names must be unique"
}
moduleDirectories.forEach {
    require(file("$it/build.gradle.kts").isFile) { "Missing module build file: $it" }
}

val excludedProjects = providers.gradleProperty("excludeProjects").orNull
    ?.split(",")?.map(String::trim)?.filter(String::isNotEmpty).orEmpty()
val enabledBuildFiles = fileTree(rootDir) {
    include(moduleDirectories.map { "$it/build.gradle.kts" })
    exclude(excludedProjects)
}.files

moduleDirectories.filter { file("$it/build.gradle.kts") in enabledBuildFiles }.forEach { directory ->
    val projectPath = ":" + directory.replace('/', ':')
    include(projectPath)
    project(projectPath).projectDir = file(directory)
}
