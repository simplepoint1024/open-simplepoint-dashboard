dependencies {
    implementation(project(":simplepoint-plugins:simplepoint-plugin-workflow:simplepoint-plugin-workflow-api"))
    implementation(project(":simplepoint-platform:simplepoint-platform-composition"))
    implementation(project(":simplepoint-platform:simplepoint-platform-dictionary-registration"))

    api(project(":simplepoint-plugins:simplepoint-plugin-personal:simplepoint-plugin-personal-api"))
    api(project(":simplepoint-plugins:simplepoint-plugin-personal:simplepoint-plugin-personal-implementation"))
}
