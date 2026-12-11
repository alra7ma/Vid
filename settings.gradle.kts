pluginManagement {
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    mavenCentral()
  }
}

rootProject.name = "Vidiohatak"

include(
  ":app",
  ":core",
  ":domain",
  ":data",
  ":network",
  ":linkresolver",
  ":downloader",
  ":platform",
  ":media",
  ":player",
  ":videoeditor",
  ":audioeditor",
  ":photostudio",
  ":ai",
  ":subtitle",
  ":storage",
  ":projects",
  ":security",
  ":backup",
  ":automation",
  ":notifications",
  ":settings",
  ":camera",
  ":ui",
)
