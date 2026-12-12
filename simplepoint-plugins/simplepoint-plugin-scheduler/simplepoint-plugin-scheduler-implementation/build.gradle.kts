dependencies {
    implementation(project(":simplepoint-plugins:simplepoint-plugin-scheduler:simplepoint-plugin-scheduler-migrations"))
    implementation(project(":simplepoint-platform:simplepoint-platform-composition"))
    api(project(":simplepoint-plugins:simplepoint-plugin-scheduler:simplepoint-plugin-scheduler-api"))
    implementation(project(":simplepoint-core"))
    implementation(project(":simplepoint-data:simplepoint-data-jpa"))
    implementation(project(":simplepoint-plugins:simplepoint-plugins-rbac:simplepoint-plugin-rbac-tenant-api"))
    implementation(project(":simplepoint-plugins:simplepoint-plugin-notification:simplepoint-plugin-notification-api"))
    implementation(project(":simplepoint-plugins:simplepoint-plugin-app:simplepoint-plugin-app-form-api"))
    implementation(libs.db.scheduler)
    implementation("org.springframework.boot:spring-boot-autoconfigure")
    implementation("org.springframework:spring-tx")
    implementation("com.fasterxml.jackson.core:jackson-databind")
    implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("com.h2database:h2")
    testRuntimeOnly("org.postgresql:postgresql")
}
