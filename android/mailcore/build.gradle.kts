plugins {
    id("org.jetbrains.kotlin.jvm")
}

kotlin { jvmToolchain(21) }

dependencies {
    api("org.eclipse.angus:jakarta.mail:2.0.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    testImplementation(kotlin("test"))
    testImplementation("com.icegreen:greenmail:2.1.3")
}

tasks.test { useJUnitPlatform() }
