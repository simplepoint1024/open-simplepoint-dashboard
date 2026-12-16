// Shared conventions formerly held by source-free parent projects.
// Keep existing Maven groups independently of the Gradle project hierarchy.
val moduleDirectory = rootProject.relativePath(projectDir).replace(File.separatorChar, '/')
val domainGroups = linkedMapOf(
    "simplepoint-plugins/simplepoint-plugin-ai/" to "org.simplepoint.plugins.ai",
    "simplepoint-plugins/simplepoint-plugin-app/" to "org.simplepoint.plugins.app",
    "simplepoint-plugins/simplepoint-plugin-attendance/" to "org.simplepoint.plugins.attendance",
    "simplepoint-plugins/simplepoint-plugin-common-ui" to "org.simplepoint.plugins.common",
    "simplepoint-plugins/simplepoint-plugin-contacts/" to "org.simplepoint.plugins.contacts",
    "simplepoint-plugins/simplepoint-plugin-dna/" to "org.simplepoint.plugins.dna",
    "simplepoint-plugins/simplepoint-plugin-notification/" to "org.simplepoint.plugins.notification",
    "simplepoint-plugins/simplepoint-plugin-personal/" to "org.simplepoint.plugins.personal",
    "simplepoint-plugins/simplepoint-plugin-portal/" to "org.simplepoint.plugins.portal",
    "simplepoint-plugins/simplepoint-plugin-mail/" to "org.simplepoint.plugins.mail",
    "simplepoint-plugins/simplepoint-plugin-settings/" to "org.simplepoint.plugins.settings",
    "simplepoint-plugins/simplepoint-plugin-mobile-release/" to "org.simplepoint.plugins.mobile",
    "simplepoint-plugins/simplepoint-plugin-workflow/" to "org.simplepoint.plugins.workflow",
    "simplepoint-plugins/simplepoint-plugin-scheduler/" to "org.simplepoint.plugins.scheduler",
    "simplepoint-plugins/simplepoint-plugins-auditing/" to "org.simplepoint.plugins.audit",
    "simplepoint-plugins/simplepoint-plugins-i18n/" to "org.simplepoint.plugins.i18n",
    "simplepoint-plugins/simplepoint-plugins-oidc/" to "org.simplepoint.plugins.oidc",
    "simplepoint-plugins/simplepoint-plugins-rbac/" to "org.simplepoint.plugins.rbac",
    "simplepoint-plugins/simplepoint-plugins-storage/" to "org.simplepoint.plugins.storage",
    "simplepoint-data/simplepoint-data-calcite/" to "org.simplepoint.data.calcite",
    "simplepoint-data/simplepoint-data-json/" to "org.simplepoint.data.json",
    "simplepoint-examples/simplepoint-service-router-examples/" to "org.simplepoint.example.router",
    "simplepoint-boot/" to "org.simplepoint.boot",
    "simplepoint-cache/" to "org.simplepoint.cache",
    "simplepoint-data/" to "org.simplepoint.data",
    "simplepoint-security/" to "org.simplepoint.security",
    "simplepoint-services/" to "org.simplepoint.services",
    "simplepoint-examples/" to "org.simplepoint.example",
    "simplepoint-platform/" to "simplepoint-main.simplepoint-platform",
    "simplepoint-remoting/" to "simplepoint-main.simplepoint-remoting",
    "simplepoint-service-router/" to "simplepoint-main.simplepoint-service-router"
)
group = domainGroups.entries.firstOrNull { moduleDirectory.startsWith(it.key) }?.value
    ?: "org.simplepoint"

val databaseFreeServices = setOf(
    "simplepoint-service-host",
    "simplepoint-service-mcp-gateway"
)

if (moduleDirectory.startsWith("simplepoint-services/") && project.name !in databaseFreeServices) {
    dependencies {
        add("implementation", "mysql:mysql-connector-java:8.0.33")
        add("implementation", "org.postgresql:postgresql:42.7.5")
    }
}
