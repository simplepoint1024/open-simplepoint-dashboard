dependencies {
    implementation(project(":simplepoint-platform:simplepoint-platform-composition"))
    implementation(project(":simplepoint-plugins:simplepoint-plugins-storage:simplepoint-plugin-storage-api"))

    api(project(":simplepoint-plugins:simplepoint-plugin-mobile-release:simplepoint-plugin-mobile-release-api"))
    api(project(":simplepoint-plugins:simplepoint-plugin-mobile-release:simplepoint-plugin-mobile-release-implementation"))
}
