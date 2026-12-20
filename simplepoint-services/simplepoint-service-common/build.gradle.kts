import groovy.json.JsonSlurper
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.language.jvm.tasks.ProcessResources

plugins {
    application
}

application {
    mainClass.set("org.simplepoint.common.server.Common")
}

// These HTTP contracts create many independent Hibernate factories and instrumented repositories.
// Bound per-worker parser/mock metadata lifetime instead of allowing the entire suite to accumulate it.
tasks.test {
    forkEvery = 8
    inputs.files(rootProject.fileTree("simplepoint-react/scripts") { include("**/*.json") })
}

val frontendRoot = rootProject.file("simplepoint-react")
val frontendCommonDistDir = frontendRoot.resolve("modules/simplepoint-common/dist/mf")

tasks.named<ProcessResources>("processTestResources") {
    from(listOf(frontendRoot.resolve("scripts/member-schema.fixture.json"), frontendRoot.resolve("scripts/user-assignment-schema.fixture.json"),
        frontendRoot.resolve("scripts/role-assignment-schema.fixture.json"),
        frontendRoot.resolve("scripts/organization-selection-schema.fixture.json"))) {
        into("query-contracts")
    }
    from(frontendRoot.resolve("scripts/common-main-schemas")) {
        into("query-contracts/common-main")
    }
}

configure<SourceSetContainer> {
    named("main") {
        resources.exclude("static/**")
    }
}

tasks.named<ProcessResources>("processResources") {
    if (!providers.gradleProperty("simplepoint.frontend.skip").map(String::toBoolean).getOrElse(false)) {
        dependsOn(rootProject.tasks.named("buildCommonFrontend"))
        from(frontendCommonDistDir) {
            exclude("@mf-types/**", "@mf-types.zip", "@mf-types.d.ts", "mf-stats.json", "**/*.LICENSE.txt")
            into(provider {
                val document = JsonSlurper().parse(frontendCommonDistDir.resolve("mf-manifest.json")) as Map<*, *>
                val metadata = document["metaData"] as Map<*, *>
                val path = metadata["publicPath"] as String
                check(Regex("/[a-z][a-z0-9-]*/mf/").matches(path)) { "Invalid module frontend mount: simplepoint-common" }
                "static" + path.trimEnd('/')
            })
        }
    }
}

dependencies {
    implementation(project(":simplepoint-platform:simplepoint-platform-composition-spring"))
    implementation(project(":simplepoint-platform:simplepoint-platform-http-servlet"))
    implementation(project(":simplepoint-platform:simplepoint-platform-bootstrap"))
    implementation(project(":simplepoint-platform:simplepoint-platform-bootstrap-registry"))
    implementation(project(":simplepoint-data:simplepoint-data-jpa-composition"))
    implementation(project(":simplepoint-data:simplepoint-data-cp"))
    implementation(project(":simplepoint-data:simplepoint-data-json:simplepoint-data-json-schema"))
    implementation(project(":simplepoint-events:simplepoint-events-composition"))
    implementation(project(":simplepoint-boot:simplepoint-boot-config-consul-starter"))
    implementation(project(":simplepoint-service-router:simplepoint-service-router-consul"))
    implementation(project(":simplepoint-cache:simplepoint-cache-redis"))
    implementation(project(":simplepoint-security:simplepoint-security-core"))
    implementation(project(":simplepoint-security:simplepoint-security-servlet"))
    implementation(project(":simplepoint-security:simplepoint-security-oauth2-resource"))
    implementation(project(":simplepoint-plugins:simplepoint-plugin-common-ui"))
    implementation(project(":simplepoint-plugins:simplepoint-plugins-auditing:simplepoint-plugin-auditing-logging-monitor"))

    api(project(":simplepoint-core"))
    api(project(":simplepoint-security:simplepoint-security-core"))
    implementation(libs.swagger.annotations)
    implementation("org.springframework.security:spring-security-oauth2-core")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.security:spring-security-oauth2-authorization-server")
    testRuntimeOnly("com.h2database:h2")
}
