dependencies {
    implementation(project(":simplepoint-platform:simplepoint-platform-composition"))
    implementation(project(":simplepoint-plugins:simplepoint-plugins-storage:simplepoint-plugin-storage-api"))
    implementation(project(":simplepoint-plugins:simplepoint-plugin-ai:simplepoint-plugin-ai-core-api"))
    implementation(project(":simplepoint-plugins:simplepoint-plugin-scheduler:simplepoint-plugin-scheduler-api"))
    implementation(project(":simplepoint-plugins:simplepoint-plugin-registry:simplepoint-plugin-registry-api"))
    implementation(project(":simplepoint-plugins:simplepoint-plugin-portal:simplepoint-plugin-portal-api"))

    api(project(":simplepoint-plugins:simplepoint-plugin-invoice:simplepoint-plugin-invoice-api"))
    api(project(":simplepoint-plugins:simplepoint-plugin-invoice:simplepoint-plugin-invoice-implementation"))
}
