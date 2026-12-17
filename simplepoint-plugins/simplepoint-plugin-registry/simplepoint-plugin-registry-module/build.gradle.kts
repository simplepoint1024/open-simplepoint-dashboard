dependencies {
    implementation(project(":simplepoint-platform:simplepoint-platform-composition"))
    implementation(project(":simplepoint-plugins:simplepoint-plugins-storage:simplepoint-plugin-storage-api"))

    api(project(":simplepoint-plugins:simplepoint-plugin-registry:simplepoint-plugin-registry-api"))
    api(project(":simplepoint-plugins:simplepoint-plugin-registry:simplepoint-plugin-registry-implementation"))
}
