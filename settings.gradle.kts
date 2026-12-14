pluginManagement {
    repositories {
        val mirror = System.getenv("RELAY_BUILD_MIRROR")?.takeIf { it == "http://127.0.0.1:18763" }
        if (mirror != null) {
            maven("$mirror/google") { isAllowInsecureProtocol = true; content { includeGroupByRegex("com\\.android.*"); includeGroupByRegex("androidx\\..*"); includeGroupByRegex("com\\.google\\.testing.*") } }
            maven("$mirror/central") { isAllowInsecureProtocol = true }
        } else {
            google()
            mavenCentral()
            gradlePluginPortal()
        }
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        val mirror = System.getenv("RELAY_BUILD_MIRROR")?.takeIf { it == "http://127.0.0.1:18763" }
        if (mirror != null) {
            maven("$mirror/google") { isAllowInsecureProtocol = true; content { includeGroupByRegex("com\\.android.*"); includeGroupByRegex("androidx\\..*"); includeGroupByRegex("com\\.google\\.testing.*") } }
            maven("$mirror/central") { isAllowInsecureProtocol = true }
        } else { google(); mavenCentral() }
    }
}
rootProject.name = "Relay"
include(":app")
