import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
	`kotlin-dsl`
}

// Build with whatever JDK runs Gradle (21 or newer), but emit Java 21 bytecode
val javaVersion = libs.versions.java.jdk.get()

java {
	sourceCompatibility = JavaVersion.toVersion(javaVersion)
	targetCompatibility = JavaVersion.toVersion(javaVersion)
}

kotlin {
	compilerOptions {
		jvmTarget.set(JvmTarget.fromTarget(javaVersion))
	}
}

repositories {
	mavenCentral()
}
