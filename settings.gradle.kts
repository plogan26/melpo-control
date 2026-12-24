pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    // repo1 is a mirror of Maven Central, used if the main address fails
    repositories { google(); mavenCentral(); maven("https://repo1.maven.org/maven2") }
}
rootProject.name = "MelpoControl"
include(":app")
include(":wear")
