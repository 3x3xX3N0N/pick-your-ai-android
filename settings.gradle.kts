pluginManagement { repositories { gradlePluginPortal(); mavenCentral(); google() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { mavenCentral(); google() }
}
rootProject.name = "pick-your-ai-android"
include(":core")

// Explicit opt-in keeps contract/JVM checks independent of an Android SDK.
// The product modules :data and :app (#34) use the same opt-in as :preview.
if (providers.gradleProperty("androidPreview").orNull == "true") include(":preview", ":data", ":app")
