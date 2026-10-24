plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

dependencies {
    implementation("io.ktor:ktor-server-core-jvm:2.3.7")
    implementation("io.ktor:ktor-server-netty-jvm:2.3.7")
    implementation("io.ktor:ktor-server-websockets-jvm:2.3.7")
    implementation("io.ktor:ktor-server-call-logging-jvm:2.3.7")
    implementation("io.ktor:ktor-server-status-pages-jvm:2.3.7")
    implementation("io.ktor:ktor-server-content-negotiation-jvm:2.3.7")
    implementation("io.ktor:ktor-serialization-gson-jvm:2.3.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.7.3")
    implementation("org.slf4j:slf4j-simple:2.0.9")
    runtimeOnly("org.postgresql:postgresql:42.7.3")
    implementation("org.mongodb:mongodb-driver-sync:5.9.1")
    implementation("io.lettuce:lettuce-core:6.3.2.RELEASE")
    testImplementation(kotlin("test"))
}

application {
    mainClass.set("com.madplus.lobby.ApplicationKt")
}

kotlin {
    jvmToolchain(17)
}
