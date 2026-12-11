plugins {
  alias(libs.plugins.android.library)
}

android {
  namespace = "com.vidiohatak.downloader"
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
  implementation(project(":network"))
  implementation(project(":storage"))
  implementation(project(":notifications"))
  implementation(project(":linkresolver"))
  implementation(project(":media"))
  implementation(project(":platform"))
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.work.runtime.ktx)
  implementation(libs.okhttp)
  implementation(libs.kotlinx.coroutines.android)
}
