dependencies {
    implementation(project(":simplepoint-security:simplepoint-security-oauth2-resource"))
    api(project(":simplepoint-plugins:simplepoint-plugin-dna:simplepoint-plugin-dna-core-api"))
    api(project(":simplepoint-plugins:simplepoint-plugin-dna:simplepoint-plugin-dna-core-implementation"))
    api(project(":simplepoint-plugins:simplepoint-plugin-dna:simplepoint-plugin-dna-federation-api"))
    api(project(":simplepoint-plugins:simplepoint-plugin-dna:simplepoint-plugin-dna-federation-implementation"))
    api(project(":simplepoint-plugins:simplepoint-plugin-dna:simplepoint-plugin-dna-runtime-api"))
    api(project(":simplepoint-plugins:simplepoint-plugin-dna:simplepoint-plugin-dna-runtime-implementation"))
    implementation(project(":simplepoint-data:simplepoint-data-calcite:simplepoint-data-calcite-core"))
    implementation(project(":simplepoint-platform:simplepoint-platform-http-servlet"))
    implementation(project(":simplepoint-plugins:simplepoint-plugins-rbac:simplepoint-plugin-rbac-router-api"))
    implementation(project(":simplepoint-plugins:simplepoint-plugins-i18n:simplepoint-plugin-i18n-api"))
    implementation(project(":simplepoint-service-router:simplepoint-service-router-core"))
    implementation(project(":simplepoint-core"))
    implementation("org.springframework:spring-webmvc")
    implementation("org.springframework.data:spring-data-commons")
    implementation("org.springframework.boot:spring-boot-autoconfigure")
    implementation("org.springframework.security:spring-security-core")
    implementation("org.springframework.security:spring-security-config")
    implementation("org.springframework.security:spring-security-web")
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    implementation(libs.swagger.annotations)
    testImplementation(project(":simplepoint-data:simplepoint-data-jpa"))
    testImplementation(project(":simplepoint-data:simplepoint-data-json:simplepoint-data-json-schema"))
    testRuntimeOnly("com.h2database:h2")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-web")
    testImplementation("org.springframework.security:spring-security-config")
    testImplementation(project(":simplepoint-security:simplepoint-security-oauth2-resource"))
}

val dnaJdbcDriverBundle by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    dnaJdbcDriverBundle(
        project(
            path = ":simplepoint-plugins:simplepoint-plugin-dna:simplepoint-plugin-dna-jdbc-driver",
            configuration = "standaloneDriverArtifact"
        )
    )
}

tasks.named<Copy>("processResources") {
    from(dnaJdbcDriverBundle) {
        into("META-INF/simplepoint/dna-jdbc-driver")
        rename { "simplepoint-dna-jdbc-driver-standalone.jar" }
    }
}

tasks.named<org.gradle.testing.jacoco.tasks.JacocoReport>("jacocoTestReport") {
    classDirectories.setFrom(
        files(
            classDirectories.files.map { dir ->
                fileTree(dir) {
                    exclude("META-INF/simplepoint/dna-jdbc-driver/**")
                }
            }
        )
    )
}
