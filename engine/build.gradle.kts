plugins { id("com.android.library") }
android {
    namespace = "org.unmukto.obadh.engine"
    compileSdk { version = release(37) }
    defaultConfig { minSdk = 26 }
    sourceSets["main"].jniLibs.srcDir("../app/src/main/jniLibs")
    // The real-engine tests load the host build of the bridge (cargo build --release in
    // rust/obadh-jni) and the fetched models; without them they are skipped.
    testOptions { unitTests.all { it.systemProperty("java.library.path", rootProject.file("rust/obadh-jni/target/release").path) } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }
dependencies { testImplementation("junit:junit:4.13.2") }
