import com.github.gradle.node.pnpm.task.PnpmTask
import com.github.spotbugs.snom.Confidence
import com.github.spotbugs.snom.Effort
import com.github.spotbugs.snom.SpotBugsExtension
import com.github.spotbugs.snom.SpotBugsTask
import org.gradle.api.JavaVersion
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.testing.jacoco.tasks.JacocoCoverageVerification
import java.math.BigDecimal

plugins {
    java
    `java-library`
    idea
    checkstyle
    jacoco
    id("com.github.spotbugs") version "6.0.12" apply false
    id("com.github.node-gradle.node") version "7.1.0"
    id("org.springframework.boot") version libs.versions.spring.boot.get() apply false
    id("io.spring.dependency-management") version libs.versions.spring.dependency.management.get()
    kotlin("jvm") version libs.versions.kotlin.get() apply false
}

val frontendRootDir = layout.projectDirectory.dir("simplepoint-react").asFile
val workflowModelingContractFile = layout.projectDirectory.file(
    "simplepoint-plugins/simplepoint-plugin-workflow/simplepoint-plugin-workflow-api/" +
        "src/main/resources/META-INF/simplepoint/workflow/modeling.json"
)

node {
    download.set(true)
    version.set("24.19.0")
    pnpmVersion.set("11.15.1")
    nodeProjectDir.set(layout.projectDirectory.dir("simplepoint-react"))
}

val installFrontendDependencies by tasks.registering(PnpmTask::class) {
    group = "build"
    description = "Installs frontend dependencies with Gradle-managed Node.js and pnpm."
    workingDir.set(frontendRootDir)
    args.set(listOf("install", "--frozen-lockfile"))

    inputs.files(
        frontendRootDir.resolve("package.json"),
        frontendRootDir.resolve("pnpm-lock.yaml"),
        frontendRootDir.resolve("pnpm-workspace.yaml")
    )
    outputs.file(frontendRootDir.resolve("node_modules/.modules.yaml"))
}

fun registerFrontendBuildTask(taskName: String, scriptName: String, moduleName: String) {
    tasks.register<PnpmTask>(taskName) {
        group = "build"
        description = "Builds the SimplePoint $moduleName frontend with the managed toolchain."
        dependsOn(installFrontendDependencies)
        workingDir.set(frontendRootDir)
        args.set(listOf("run", scriptName))

        inputs.files(fileTree(frontendRootDir) {
            include("package.json", "pnpm-lock.yaml", "pnpm-workspace.yaml")
            include("libs/**", "modules/$moduleName/**")
            exclude("**/node_modules/**", "**/dist/**")
        })
        // The shared modeler imports the authoritative server contract outside the frontend tree.
        // A policy-only change must invalidate every potentially affected frontend artifact.
        inputs.file(workflowModelingContractFile).withPathSensitivity(PathSensitivity.RELATIVE)
        outputs.dir(frontendRootDir.resolve("modules/$moduleName/dist"))
    }
}

registerFrontendBuildTask("buildCommonFrontend", "build:common", "simplepoint-common")
registerFrontendBuildTask("buildHostFrontend", "build:host", "simplepoint-host")
registerFrontendBuildTask("buildAuditFrontend", "build:audit", "simplepoint-audit")
registerFrontendBuildTask("buildDnaFrontend", "build:dna", "simplepoint-dna")
registerFrontendBuildTask("buildAiFrontend", "build:ai", "simplepoint-ai")
registerFrontendBuildTask("buildAppFrontend", "build:app", "simplepoint-app")
registerFrontendBuildTask("buildWorkflowFrontend", "build:workflow", "simplepoint-workflow")
registerFrontendBuildTask("buildSchedulerFrontend", "build:scheduler", "simplepoint-scheduler")

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

configure(allprojects.filter { it == rootProject || it.buildFile.isFile }) {
    apply(plugin = "checkstyle")
    checkstyle {
        toolVersion = "10.23.0"
        configFile = rootProject.file("checkstyle/google_checks.xml")
        maxWarnings = 0
    }

}

subprojects {
    if (!buildFile.isFile) {
        // Organizational nodes must not create Java source sets, tests or empty JARs.
        apply(plugin = "base")
        return@subprojects
    }
    val hasKotlinSources = file("src/main/kotlin").exists() || file("src/test/kotlin").exists()

    apply(plugin = "java-library")
    apply(from = rootProject.file("gradle/project-conventions.gradle.kts"))
    if (name in setOf("simplepoint-service-host", "simplepoint-service-common",
            "simplepoint-service-auditing", "simplepoint-service-dna", "simplepoint-service-ai",
            "simplepoint-service-app", "simplepoint-service-workflow", "simplepoint-service-scheduler",
            "simplepoint-service-standalone")) {
        apply(from = rootProject.file("gradle/frontend-distribution.gradle.kts"))
    }
    apply(plugin = "idea")
    apply(plugin = "jacoco")
    apply(plugin = "com.github.spotbugs")
    extensions.configure<SpotBugsExtension> {
        toolVersion.set("4.8.6")
        effort.set(Effort.DEFAULT)
        reportLevel.set(Confidence.HIGH)
        excludeFilter.set(rootProject.file("config/spotbugs/exclude.xml"))
        ignoreFailures.set(false)
        maxHeapSize.set("1g")
    }
    tasks.withType<SpotBugsTask>().configureEach {
        if (name == "spotbugsTest") {
            enabled = false
        }
        reports.create("xml") {
            required.set(true)
        }
        reports.create("html") {
            required.set(true)
        }
    }
    extensions.configure<JavaPluginExtension> {
        toolchain.languageVersion.set(JavaLanguageVersion.of(21))
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    if (hasKotlinSources) {
        apply(plugin = "org.jetbrains.kotlin.jvm")
    }
    version = rootProject.version

    dependencies {
        // Standalone libraries must not inherit platform runtime dependencies.
        if (project.name !in setOf("simplepoint-calculation", "simplepoint-platform-composition",
                "simplepoint-platform-dictionary-api", "simplepoint-platform-dictionary-registration",
                "simplepoint-platform-installation", "simplepoint-platform-installation-jdbc",
                "simplepoint-platform-installation-dictionary", "simplepoint-platform-installation-ownership", "simplepoint-platform-bootstrap-registry-api",
                "simplepoint-remoting-core", "simplepoint-data-migrations", "simplepoint-data-migrations-api", "simplepoint-data-ownership",
                "simplepoint-events-api", "simplepoint-events-migrations",
                "simplepoint-plugin-workflow-migrations",
                "simplepoint-plugin-scheduler-migrations")) {
            implementation(platform("org.springframework.boot:spring-boot-dependencies:${rootProject.libs.versions.spring.boot.get()}"))
            implementation(platform("org.springframework.cloud:spring-cloud-dependencies:${rootProject.libs.versions.spring.cloud.get()}"))
            implementation(platform("org.springframework.security:spring-security-bom:${rootProject.libs.versions.spring.security.get()}"))
            implementation(platform("com.fasterxml.jackson:jackson-bom:${rootProject.libs.versions.jackson.get()}"))
            implementation(platform("org.springdoc:springdoc-openapi-bom:${rootProject.libs.versions.openapi.get()}"))
            implementation(platform ("com.github.victools:jsonschema-generator-bom:${rootProject.libs.versions.jsonschema.generator.get()}"))

            implementation("com.fasterxml.jackson.core:jackson-databind")
            implementation("com.fasterxml.jackson.core:jackson-core")
            implementation("com.fasterxml.jackson.core:jackson-annotations")
            implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310")

            implementation("jakarta.persistence:jakarta.persistence-api")

            compileOnly("org.projectlombok:lombok:${rootProject.libs.versions.lombok.get()}")
            annotationProcessor("org.projectlombok:lombok:${rootProject.libs.versions.lombok.get()}")
        }

        testImplementation(enforcedPlatform("org.junit:junit-bom:${rootProject.libs.versions.junit.get()}"))
        testImplementation("org.junit.jupiter:junit-jupiter")
        testRuntimeOnly("org.junit.platform:junit-platform-launcher")
        testCompileOnly("org.projectlombok:lombok:${rootProject.libs.versions.lombok.get()}")
        testAnnotationProcessor("org.projectlombok:lombok:${rootProject.libs.versions.lombok.get()}")

        if (hasKotlinSources) {
            implementation("org.jetbrains.kotlin:kotlin-stdlib-jdk8")
            implementation("com.fasterxml.jackson.module:jackson-module-kotlin")
            implementation("org.jetbrains.kotlin:kotlin-reflect")
        }
    }

    tasks.test {
        useJUnitPlatform()
        finalizedBy(tasks.named("jacocoTestReport"))
    }

    val jacocoExcludes = listOf(
        "**/grammar/**",
        "**/*Lexer.class",
        "**/*Lexer$*.class",
        "**/*Parser.class",
        "**/*Parser$*.class",
        "**/*BaseListener.class",
        "**/*BaseVisitor.class",
        "**/*Application.class"
    )

    val filteredMainClasses = listOf("classes/java/main", "classes/kotlin/main").map { rel ->
        fileTree(layout.buildDirectory.dir(rel)) { exclude(jacocoExcludes) }
    }

    tasks.named<JacocoReport>("jacocoTestReport") {
        reports {
            xml.required.set(true)
            html.required.set(true)
        }
        classDirectories.setFrom(filteredMainClasses)
        dependsOn(tasks.named("test"))
    }

    val domainCoverageFloors = mapOf(
        "simplepoint-calculation" to "0.95",
        "simplepoint-platform-composition" to "0.95",
        "simplepoint-security-oauth2-resource" to "0.95",
        "simplepoint-plugin-portal-implementation" to "0.85",
        "simplepoint-plugin-attendance-implementation" to "0.85",
        "simplepoint-plugin-contacts-implementation" to "0.85",
        "simplepoint-plugin-workflow-implementation" to "0.78",
        "simplepoint-plugin-app-form-implementation" to "0.68",
        "simplepoint-plugin-dna-federation-implementation" to "0.62",
        "simplepoint-plugin-rbac-core-implementation" to "0.62"
    )
    domainCoverageFloors[project.name]?.let { minLineRatio ->
        tasks.named<JacocoCoverageVerification>("jacocoTestCoverageVerification") {
            dependsOn(tasks.named("test"))
            classDirectories.setFrom(filteredMainClasses)
            violationRules {
                rule {
                    limit {
                        counter = "LINE"
                        value = "COVEREDRATIO"
                        minimum = BigDecimal(minLineRatio)
                    }
                }
            }
        }
    }
}

apply(from = rootProject.file("gradle/module-boundaries.gradle.kts"))

tasks.register("verifyDomainCoverage") {
    group = "verification"
    description = "Enforces minimum JaCoCo line coverage floors for Tier 1 engines and core business domain implementations"
    dependsOn(
        ":simplepoint-calculation:jacocoTestCoverageVerification",
        ":simplepoint-platform:simplepoint-platform-composition:jacocoTestCoverageVerification",
        ":simplepoint-security:simplepoint-security-oauth2-resource:jacocoTestCoverageVerification",
        ":simplepoint-plugins:simplepoint-plugin-portal:simplepoint-plugin-portal-implementation:jacocoTestCoverageVerification",
        ":simplepoint-plugins:simplepoint-plugin-attendance:simplepoint-plugin-attendance-implementation:jacocoTestCoverageVerification",
        ":simplepoint-plugins:simplepoint-plugin-contacts:simplepoint-plugin-contacts-implementation:jacocoTestCoverageVerification",
        ":simplepoint-plugins:simplepoint-plugin-workflow:simplepoint-plugin-workflow-implementation:jacocoTestCoverageVerification",
        ":simplepoint-plugins:simplepoint-plugin-app:simplepoint-plugin-app-form-implementation:jacocoTestCoverageVerification",
        ":simplepoint-plugins:simplepoint-plugin-dna:simplepoint-plugin-dna-federation-implementation:jacocoTestCoverageVerification",
        ":simplepoint-plugins:simplepoint-plugins-rbac:simplepoint-plugin-rbac-core-implementation:jacocoTestCoverageVerification"
    )
}

tasks.register<JacocoReport>("jacocoAggregatedReport") {
    group = "verification"
    description = "Aggregated cross-module JaCoCo coverage report (excludes generated grammar/entrypoint classes)"

    val aggregatedExcludes = listOf(
        "**/grammar/**",
        "**/*Lexer.class",
        "**/*Lexer$*.class",
        "**/*Parser.class",
        "**/*Parser$*.class",
        "**/*BaseListener.class",
        "**/*BaseVisitor.class",
        "**/*Application.class"
    )

    val reportTasks = subprojects.mapNotNull { sub ->
        sub.tasks.findByName("jacocoTestReport") as? JacocoReport
    }
    dependsOn(reportTasks)

    val javaProjects = subprojects.filter { it.plugins.hasPlugin("java") }
    executionData.setFrom(
        javaProjects.map { sub ->
            sub.fileTree(sub.layout.buildDirectory.dir("jacoco")) { include("*.exec") }
        }
    )

    val srcDirs = javaProjects.flatMap { sub ->
        listOf(sub.file("src/main/java"), sub.file("src/main/kotlin")).filter { it.exists() }
    }
    sourceDirectories.setFrom(files(srcDirs))

    classDirectories.setFrom(
        javaProjects.flatMap { sub ->
            listOf("classes/java/main", "classes/kotlin/main").map { rel ->
                sub.fileTree(sub.layout.buildDirectory.dir(rel)) {
                    exclude(aggregatedExcludes)
                }
            }
        }
    )

    reports {
        xml.required.set(true)
        html.required.set(
            providers.gradleProperty("simplepoint.jacoco.html").map(String::toBoolean).getOrElse(false)
        )
        html.outputLocation.set(layout.buildDirectory.dir("reports/jacoco/aggregated/html"))
        xml.outputLocation.set(layout.buildDirectory.file("reports/jacoco/aggregated/jacocoAggregated.xml"))
    }
}

tasks.register<Copy>("installGitHooks") {
    from("scripts/hooks/pre-commit")
    into(".git/hooks")
    rename { "pre-commit" }
}

tasks.named("build") {
    dependsOn("installGitHooks")
}

tasks.withType<JavaCompile> { options.encoding = "UTF-8" }
apply(from = rootProject.file("buildSrc/build.gradle.kts"))
