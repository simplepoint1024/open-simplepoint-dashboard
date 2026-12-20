dependencies {
    implementation(project(":simplepoint-platform:simplepoint-platform-composition"))
    implementation(project(":simplepoint-platform:simplepoint-platform-dictionary-registration"))
    implementation(project(":simplepoint-plugins:simplepoint-plugins-storage:simplepoint-plugin-storage-api"))

    api(project(":simplepoint-plugins:simplepoint-plugin-mail:simplepoint-plugin-mail-api"))
    api(project(":simplepoint-plugins:simplepoint-plugin-mail:simplepoint-plugin-mail-implementation"))
}
