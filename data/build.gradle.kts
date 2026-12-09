plugins {
    id("com.android.library")
    kotlin("android")
}
// Android storage adapters behind interfaces (#34 :data). Product SDK levels: compile/target 36, min 26.
android {
    namespace = "ai.pickyour.android.data"
    compileSdk = 36
    defaultConfig { minSdk = 26 }
    testOptions.unitTests.isIncludeAndroidResources = true
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(21); compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
androidComponents { beforeVariants(selector().withBuildType("release")) { it.enable = false } }

// Robolectric would otherwise download its SDK outside Gradle locks and checksum
// verification (same arrangement as :preview). Keep it off production classpaths.
val robolectricRuntime by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}
val robolectricRuntimeDirectory = layout.buildDirectory.dir("robolectric-runtime")
val prepareRobolectricRuntime by tasks.registering(Sync::class) {
    from(robolectricRuntime)
    into(robolectricRuntimeDirectory)
}
tasks.withType<Test>().configureEach {
    dependsOn(prepareRobolectricRuntime)
    inputs.files(robolectricRuntime).withPropertyName("robolectricRuntime")
        .withPathSensitivity(PathSensitivity.NONE)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricRuntimeDirectory.get().asFile.absolutePath)
}
dependencies {
    implementation(project(":core"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")
    // Matches @Config(sdk = [28]) and Robolectric 4.17's instrumentation revision.
    robolectricRuntime("org.robolectric:android-all-instrumented:9-robolectric-4913185-2-i7")
}
dependencyLocking { lockAllConfigurations() }
