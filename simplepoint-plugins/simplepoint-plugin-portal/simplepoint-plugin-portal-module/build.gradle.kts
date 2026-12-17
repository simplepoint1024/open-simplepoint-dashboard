dependencies {
    implementation(project(":simplepoint-platform:simplepoint-platform-composition"))
    implementation(project(":simplepoint-plugins:simplepoint-plugins-rbac:simplepoint-plugin-rbac-tenant-api"))
    implementation(project(":simplepoint-plugins:simplepoint-plugin-registry:simplepoint-plugin-registry-api"))

    api(project(":simplepoint-plugins:simplepoint-plugin-portal:simplepoint-plugin-portal-api"))
    api(project(":simplepoint-plugins:simplepoint-plugin-portal:simplepoint-plugin-portal-implementation"))
}
