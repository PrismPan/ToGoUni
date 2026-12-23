pluginManagement {
  val useCnMirror = providers.gradleProperty("useCnMirror").orNull.equals("true", ignoreCase = true) ||
    System.getenv("TGU_USE_CN_MIRROR").equals("true", ignoreCase = true)
  repositories {
    if (useCnMirror) {
      maven("https://maven.aliyun.com/repository/google")
      maven("https://maven.aliyun.com/repository/public")
      maven("https://maven.aliyun.com/repository/gradle-plugin")
    }
    google {
      content {
        includeGroupByRegex("androidx.*")
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

dependencyResolutionManagement {
  val useCnMirror = providers.gradleProperty("useCnMirror").orNull.equals("true", ignoreCase = true) ||
    System.getenv("TGU_USE_CN_MIRROR").equals("true", ignoreCase = true)
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    if (useCnMirror) {
      maven("https://maven.aliyun.com/repository/google")
      maven("https://maven.aliyun.com/repository/public")
    }
    google {
      content {
        includeGroupByRegex("androidx.*")
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
      }
    }
    mavenCentral()
  }
}

plugins {
  id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "ToGoUni"

include(":app")
include(":core:model")
include(":core:data")
include(":core:designsystem")
include(":connector:jwxs")
include(":connector:wxykt")
include(":connector:ujing")
include(":connector:chaoxing")
include(":connector:parcel")
