dependencies {
    implementation(project(":simplepoint-platform:simplepoint-platform-composition"))
    implementation(project(":simplepoint-core"))
    implementation(project(":simplepoint-remoting:simplepoint-remoting-core"))
    implementation(project(":simplepoint-cache:simplepoint-cache-core"))
    implementation("com.github.victools:jsonschema-module-jakarta-validation")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation(libs.swagger.annotations)
    implementation(libs.zxing.core)
    api("org.springframework.boot:spring-boot-starter-security")
    implementation("commons-codec:commons-codec")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
}
