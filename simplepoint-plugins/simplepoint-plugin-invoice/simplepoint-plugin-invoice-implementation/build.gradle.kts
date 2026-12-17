dependencies {
    implementation(project(":simplepoint-data:simplepoint-data-jpa"))
    implementation(project(":simplepoint-plugins:simplepoint-plugin-invoice:simplepoint-plugin-invoice-api"))
    implementation(project(":simplepoint-plugins:simplepoint-plugins-storage:simplepoint-plugin-storage-api"))
    implementation(project(":simplepoint-plugins:simplepoint-plugin-ai:simplepoint-plugin-ai-core-api"))
    implementation(project(":simplepoint-plugins:simplepoint-plugin-scheduler:simplepoint-plugin-scheduler-api"))
    implementation("org.springframework:spring-tx")
    implementation("org.springframework:spring-web")
    implementation("org.apache.pdfbox:pdfbox:3.0.5")
    implementation(libs.zxing.core)
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("com.h2database:h2")
    testRuntimeOnly("org.postgresql:postgresql")
}
