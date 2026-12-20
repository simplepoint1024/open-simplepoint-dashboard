import groovy.json.JsonSlurper
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.language.jvm.tasks.ProcessResources

plugins {
    application
}

application {
    mainClass.set("org.simplepoint.dna.server.DnaApplication")
}

val frontendRoot = rootProject.file("simplepoint-react")
val frontendDnaDistDir = frontendRoot.resolve("modules/simplepoint-dna/dist/mf")
configure<SourceSetContainer> {
    named("main") {
        resources.exclude("static/**")
    }
}

tasks.named<ProcessResources>("processResources") {
    if (!providers.gradleProperty("simplepoint.frontend.skip").map(String::toBoolean).getOrElse(false)) {
        dependsOn(rootProject.tasks.named("buildDnaFrontend"))
        from(frontendDnaDistDir) {
            exclude("@mf-types/**", "@mf-types.zip", "@mf-types.d.ts", "mf-stats.json", "**/*.LICENSE.txt")
            into(provider {
                val document = JsonSlurper().parse(frontendDnaDistDir.resolve("mf-manifest.json")) as Map<*, *>
                val metadata = document["metaData"] as Map<*, *>
                val path = metadata["publicPath"] as String
                check(Regex("/[a-z][a-z0-9-]*/mf/").matches(path)) { "Invalid module frontend mount: simplepoint-dna" }
                "static" + path.trimEnd('/')
            })
        }
    }
}

dependencies {
    implementation(project(":simplepoint-platform:simplepoint-platform-composition-spring"))
    implementation(project(":simplepoint-platform:simplepoint-platform-http-servlet"))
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
    implementation(project(":simplepoint-plugins:simplepoint-plugin-dna:simplepoint-plugin-dna-http"))
    implementation(project(":simplepoint-plugins:simplepoint-plugins-auditing:simplepoint-plugin-auditing-logging-api"))
    implementation(project(":simplepoint-plugins:simplepoint-plugins-auditing:simplepoint-plugin-auditing-logging-monitor"))

    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation(project(":simplepoint-data:simplepoint-data-calcite:simplepoint-data-calcite-core"))
    testRuntimeOnly("com.h2database:h2")
}
