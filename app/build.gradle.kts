plugins { id("com.android.application") }

// -Pemu: emülatör için x86_64 de derlenir
val abis = listOf("arm64-v8a", "armeabi-v7a") + if (project.hasProperty("emu")) listOf("x86_64") else listOf()

android {
    namespace = "app.gosai"
    compileSdk = 35
    defaultConfig {
        applicationId = "app.gosai"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters += abis }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug") // ponytail: kişisel kullanım; mağaza için gerçek anahtar ekle
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

val cargoNdk = tasks.register<Exec>("cargoNdk") {
    workingDir = rootProject.file("rust")
    commandLine(listOf("cargo", "ndk") + abis.flatMap { listOf("-t", it) } +
        listOf("-o", file("src/main/jniLibs").absolutePath, "build", "--release"))
}
tasks.named("preBuild") { dependsOn(cargoNdk) }
