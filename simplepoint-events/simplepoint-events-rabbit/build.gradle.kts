dependencies {
    api(project(":simplepoint-events:simplepoint-events-jdbc"))
    implementation("org.springframework.boot:spring-boot-starter-amqp")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("com.h2database:h2")
}

tasks.withType<Test>().configureEach {
    val audienceBroker = providers.environmentVariable("SP_FORM_INTEGRATION_RABBIT_PORT").isPresent
    inputs.property("formIntegrationBroker", audienceBroker)
    outputs.upToDateWhen { !audienceBroker }
    outputs.doNotCacheIf("Uses an isolated form integration broker") { audienceBroker }
}
