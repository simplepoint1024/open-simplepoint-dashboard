dependencies {
    implementation(project(":simplepoint-platform:simplepoint-platform-composition"))
    implementation(project(":simplepoint-platform:simplepoint-platform-dictionary-registration"))
    implementation(project(":simplepoint-plugins:simplepoint-plugins-rbac:simplepoint-plugin-rbac-tenant-api"))
    implementation(project(":simplepoint-plugins:simplepoint-plugin-notification:simplepoint-plugin-notification-api"))

    api(project(":simplepoint-plugins:simplepoint-plugin-attendance:simplepoint-plugin-attendance-api"))
    api(project(":simplepoint-plugins:simplepoint-plugin-attendance:simplepoint-plugin-attendance-implementation"))
}
