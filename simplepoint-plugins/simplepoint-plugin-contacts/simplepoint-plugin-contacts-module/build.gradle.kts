dependencies {
    implementation(project(":simplepoint-platform:simplepoint-platform-composition"))
    implementation(project(":simplepoint-plugins:simplepoint-plugins-rbac:simplepoint-plugin-rbac-tenant-api"))

    api(project(":simplepoint-plugins:simplepoint-plugin-contacts:simplepoint-plugin-contacts-api"))
    api(project(":simplepoint-plugins:simplepoint-plugin-contacts:simplepoint-plugin-contacts-implementation"))
}
