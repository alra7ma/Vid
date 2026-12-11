plugins {
  alias(libs.plugins.android.library)
}

android {
  namespace = "com.vidiohatak.videoeditor"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    minSdk = 24
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
}

dependencies {
  implementation(project(":core"))
  implementation(project(":domain"))
  implementation(project(":storage"))
  implementation(project(":media"))
  implementation(project(":audioeditor"))
  implementation(project(":subtitle"))
  implementation(libs.androidx.core.ktx)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.androidx.media3.common)
  implementation(libs.androidx.media3.transformer)
  implementation(libs.androidx.media3.effect)
  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.exifinterface)
}
