plugins { id("com.android.application") }

android {
    namespace = "app.gosai"
    compileSdk = 35
    defaultConfig {
        applicationId = "app.gosai"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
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
    commandLine("cargo", "ndk", "-t", "arm64-v8a", "-t", "armeabi-v7a",
        "-o", file("src/main/jniLibs").absolutePath, "build", "--release")
}
tasks.named("preBuild") { dependsOn(cargoNdk) }
