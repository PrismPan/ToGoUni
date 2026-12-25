import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

val localProps = Properties().apply {
  val f = rootProject.file("local.properties")
  if (f.isFile) {
    f.inputStream().use { load(it) }
  }
}

fun resolveReleaseSigningProp(key: String): String? =
  System.getenv(key)?.trim()?.takeIf { it.isNotEmpty() }
    ?: localProps.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }

val releaseStoreFilePath = resolveReleaseSigningProp("TGU_RELEASE_STORE_FILE")
val releaseStorePassword = resolveReleaseSigningProp("TGU_RELEASE_STORE_PASSWORD")
val releaseKeyAlias = resolveReleaseSigningProp("TGU_RELEASE_KEY_ALIAS")
val releaseKeyPassword = resolveReleaseSigningProp("TGU_RELEASE_KEY_PASSWORD")
val hasReleaseSigning = !releaseStoreFilePath.isNullOrBlank() &&
  !releaseStorePassword.isNullOrBlank() &&
  !releaseKeyAlias.isNullOrBlank() &&
  !releaseKeyPassword.isNullOrBlank() &&
  rootProject.file(releaseStoreFilePath).isFile

android {
  namespace = "com.togouni.app"
  compileSdk {
    version = release(37) { minorApiLevel = 0 }
  }
  defaultConfig {
    applicationId = "com.togouni.app"
    minSdk = 31
    targetSdk = 36
    versionCode = 3
    versionName = "Aries 1.02"
  }

  signingConfigs {
    if (hasReleaseSigning) {
      create("release") {
        storeFile = rootProject.file(releaseStoreFilePath!!)
        storePassword = releaseStorePassword
        keyAlias = releaseKeyAlias
        keyPassword = releaseKeyPassword
        enableV1Signing = false
        enableV2Signing = true
        enableV3Signing = true
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      if (hasReleaseSigning) {
        signingConfig = signingConfigs.getByName("release")
      }
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    aidl = false
    buildConfig = false
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  compilerOptions {
    jvmTarget.set(JvmTarget.JVM_17)
  }
}

dependencies {
  implementation(project(":core:model"))
  implementation(project(":core:data"))
  implementation(project(":core:designsystem"))
  implementation(project(":connector:jwxs"))
  implementation(project(":connector:wxykt"))
  implementation(project(":connector:ujing"))
  implementation(project(":connector:chaoxing"))
  implementation(project(":connector:parcel"))

  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.webkit)
  implementation(libs.androidx.glance.appwidget)
  implementation(libs.androidx.glance.material3)
  implementation(libs.okhttp)
  implementation(libs.zxing.core)
  implementation(libs.zxing.android.embedded) {
    exclude(group = "com.google.zxing", module = "core")
  }

  debugImplementation(libs.androidx.compose.ui.tooling)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)

  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}
