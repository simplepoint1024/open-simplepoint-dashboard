dependencies {
    api(project(":simplepoint-api"))
    api(project(":simplepoint-events:simplepoint-events-api"))
    api(project(":simplepoint-remoting:simplepoint-remoting-core"))
    implementation("com.fasterxml.jackson.core:jackson-databind")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
}
