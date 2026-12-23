import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
}

android {
    namespace = "io.github.lmk26.protonunlock"
    compileSdk = 36
    ndkVersion = "26.3.11579264"

    defaultConfig {
        applicationId = "io.github.lmk26.protonunlock"
        minSdk = 29
        targetSdk = 36
        versionCode = 100
        versionName = "1.0.0"

        ndk {
            abiFilters += "arm64-v8a"
        }
        externalNativeBuild {
            cmake {
                arguments += "-DANDROID_STL=c++_static"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    val commonStoreFile = providers.gradleProperty("common.signing.storeFile").orNull
    val commonStorePassword = providers.gradleProperty("common.signing.storePassword").orNull
    val commonKeyAlias = providers.gradleProperty("common.signing.keyAlias").orNull
    val commonKeyPassword = providers.gradleProperty("common.signing.keyPassword").orNull
    val hasCommonSigning = !commonStoreFile.isNullOrBlank() &&
        !commonStorePassword.isNullOrBlank() &&
        !commonKeyAlias.isNullOrBlank() &&
        !commonKeyPassword.isNullOrBlank()

    if (hasCommonSigning) {
        signingConfigs {
            create("common") {
                storeFile = file(commonStoreFile!!)
                storePassword = commonStorePassword
                keyAlias = commonKeyAlias
                keyPassword = commonKeyPassword
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (hasCommonSigning) {
                signingConfig = signingConfigs.getByName("common")
            }
        }
        getByName("release") {
            isMinifyEnabled = false
            if (hasCommonSigning) {
                signingConfig = signingConfigs.getByName("common")
            } else {
                signingConfig = signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    compileOnly("io.github.libxposed:api:102.0.0")
}
