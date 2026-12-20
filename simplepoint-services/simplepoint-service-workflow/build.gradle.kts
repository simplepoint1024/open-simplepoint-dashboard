import groovy.json.JsonSlurper
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.language.jvm.tasks.ProcessResources

plugins {
    application
}

application {
    mainClass.set("org.simplepoint.workflow.server.WorkflowApplication")
}

val frontendRoot = rootProject.file("simplepoint-react")
val frontendWorkflowDistDir = frontendRoot.resolve("modules/simplepoint-workflow/dist/mf")
configure<SourceSetContainer> {
    named("main") {
        resources.exclude("static/**")
    }
}

tasks.named<ProcessResources>("processResources") {
    if (!providers.gradleProperty("simplepoint.frontend.skip").map(String::toBoolean).getOrElse(false)) {
        dependsOn(rootProject.tasks.named("buildWorkflowFrontend"))
        from(frontendWorkflowDistDir) {
            exclude("@mf-types/**", "@mf-types.zip", "@mf-types.d.ts", "mf-stats.json", "**/*.LICENSE.txt")
            into(provider {
                val document = JsonSlurper().parse(frontendWorkflowDistDir.resolve("mf-manifest.json")) as Map<*, *>
                val metadata = document["metaData"] as Map<*, *>
                val path = metadata["publicPath"] as String
                check(Regex("/[a-z][a-z0-9-]*/mf/").matches(path)) { "Invalid module frontend mount: simplepoint-workflow" }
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
    implementation(project(":simplepoint-plugins:simplepoint-plugin-workflow:simplepoint-plugin-workflow-http"))

    implementation(platform("org.flowable:flowable-bom:${rootProject.libs.versions.flowable.get()}"))
    implementation("org.flowable:flowable-spring")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("com.h2database:h2")
}
