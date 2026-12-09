plugins {
    id("com.android.application")
    kotlin("android")
}
// Product composition (#34 :app): native platform Views, no Compose/AndroidX UI.
// Debug stays unsigned like :preview (no key in source or build); release is disabled
// until publisher identity and signing are decided. Install by signing with a disposable
// key outside source (see docs/EMULATOR_SMOKE.md).

// Environment selection (#57). Each environment has one non-secret configuration source,
// app/environments/<environment>/client-environment.json, packaged as the asset that :core
// admits at launch. Only preview has an accepted profile; staging and production stop here
// rather than build an APK that could fall back to preview fixtures. No value is echoed.
val selectedEnvironment = providers.gradleProperty("androidEnvironment").orElse("preview").get()
when (selectedEnvironment) {
    "preview" -> Unit
    "staging", "production" -> throw GradleException(
        "Android $selectedEnvironment configuration is unavailable: an accepted endpoint, application ID and " +
            "capability handoff (#35/#48) is required before app/environments/$selectedEnvironment/ and a " +
            ":core profile can be added. Build with -PandroidEnvironment=preview for synthetic local use.")
    else -> throw GradleException("Unsupported Android environment. Select preview, staging or production.")
}
val environmentSource = layout.projectDirectory.dir("environments/$selectedEnvironment")
if (!environmentSource.file("client-environment.json").asFile.isFile) throw GradleException(
    "Missing app/environments/$selectedEnvironment/client-environment.json: restore the tracked profile.")

android {
    namespace = "ai.pickyour.android.app"
    buildFeatures.buildConfig = true
    compileSdk = 36
    defaultConfig {
        applicationId = "ai.pickyour.android"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.0.1-skeleton"
        buildConfigField("String", "PYAI_ENVIRONMENT", "\"$selectedEnvironment\"")
    }
    sourceSets.getByName("main").assets.srcDir(environmentSource)
    buildTypes.getByName("debug") { signingConfig = null }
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
    implementation(project(":data"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")
    // Matches @Config(sdk = [28]) and Robolectric 4.17's instrumentation revision.
    robolectricRuntime("org.robolectric:android-all-instrumented:9-robolectric-4913185-2-i7")
}
dependencyLocking { lockAllConfigurations() }
