plugins {
  id("com.android.application")
  id("org.jetbrains.kotlin.android")
}
val hakux = file(providers.gradleProperty("hakux").get())
android {
  namespace = "test.recorder"
  compileSdk = 36
  ndkVersion = "29.0.14206865"
  defaultConfig {
    applicationId = "test.recorder"
    minSdk = 28
    targetSdk = 36
    ndk { abiFilters += "x86_64" }
    externalNativeBuild { cmake { arguments += "-DHAKUX=$hakux" } }
  }
  externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  sourceSets["main"].java.srcDir(layout.buildDirectory.dir("recorder"))
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
// the recorder itself, without its menu page
val recorder = tasks.register<Copy>("recorder") {
  from(File(hakux, "android/app/src/main/java/com/rfandango/haku_x/record")) { exclude("RecordMenu.kt") }
  into(layout.buildDirectory.dir("recorder"))
}
tasks.named("preBuild") { dependsOn(recorder) }
