dependencies {
    api(project(":simplepoint-events:simplepoint-events-api"))
    api(project(":simplepoint-api"))
    api(project(":simplepoint-remoting:simplepoint-remoting-core"))
    api("com.fasterxml.jackson.core:jackson-annotations")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
}
