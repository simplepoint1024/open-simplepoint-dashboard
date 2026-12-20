dependencies {
    api(project(":simplepoint-platform:simplepoint-platform-dictionary-api"))
    api(project(":simplepoint-core"))
    api(project(":simplepoint-remoting:simplepoint-remoting-core"))
    implementation("com.fasterxml.jackson.core:jackson-annotations")
    implementation(libs.swagger.annotations)
}
