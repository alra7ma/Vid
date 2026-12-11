plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.kotlin.compose)
}

android {
  namespace = "com.vidiohatak.ui"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    minSdk = 24
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }

  buildFeatures {
    compose = true
  }
}

dependencies {
  implementation(project(":core"))
  implementation(project(":domain"))
  implementation(project(":platform"))
  implementation(project(":storage"))
  implementation(project(":network"))
  implementation(project(":linkresolver"))
  implementation(project(":downloader"))
  implementation(project(":media"))
  implementation(project(":player"))
  implementation(project(":videoeditor"))
  implementation(project(":audioeditor"))
  implementation(project(":photostudio"))
  implementation(project(":ai"))
  implementation(project(":subtitle"))
  implementation(project(":projects"))
  implementation(project(":security"))
  implementation(project(":backup"))
  implementation(project(":automation"))
  implementation(project(":notifications"))
  implementation(project(":settings"))
  implementation(project(":camera"))

  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.coil.compose)
  implementation(libs.play.services.code.scanner)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.androidx.camera.core)
  implementation(libs.androidx.camera.camera2)
  implementation(libs.androidx.camera.lifecycle)
  implementation(libs.androidx.camera.video)
  implementation(libs.androidx.camera.view)
  implementation(libs.androidx.media3.common)
  implementation(libs.androidx.media3.transformer)
  implementation(libs.androidx.media3.effect)
  implementation(libs.androidx.media3.ui)
  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.biometric)
  implementation(libs.androidx.fragment)
  implementation(libs.androidx.documentfile)
}
