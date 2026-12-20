dependencies {
    testImplementation("org.junit.jupiter:junit-jupiter")
    implementation("junit:junit:junit")
    implementation(project(":simplepoint-core"))
    implementation("org.springframework.boot:spring-boot-starter-test")
    implementation("org.springframework.boot:spring-boot-starter")
    api("io.micrometer:micrometer-registry-prometheus")
    api("io.micrometer:micrometer-tracing-bridge-otel")
    api("io.opentelemetry:opentelemetry-exporter-otlp")
}
