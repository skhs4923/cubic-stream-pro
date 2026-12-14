plugins {
  alias(libs.plugins.android.library)
}

android {
  namespace = "com.cubicmusic.extensions"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    minSdk = 24
    consumerProguardFiles("consumer-rules.pro")
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
}

dependencies {
  implementation(project(":modules:innertube"))
  implementation(libs.androidx.core.ktx)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.okhttp)
  implementation(libs.moshi.kotlin)
  implementation(libs.timber)

  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
}
