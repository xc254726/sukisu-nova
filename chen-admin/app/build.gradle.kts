plugins {
    id("com.android.application")
}

// CI 会在 chen-admin/gradle.properties 里写入这四个键；本地没有时退回 debug 签名。
val ksFile = (findProperty("KEYSTORE_FILE") as String?)?.takeIf { it.isNotBlank() }

android {
    namespace = "com.chen.admin"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.chen.admin"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        if (ksFile != null) {
            create("release") {
                storeFile = rootProject.file(ksFile)
                storePassword = findProperty("KEYSTORE_PASSWORD") as String?
                keyAlias = findProperty("KEY_ALIAS") as String?
                keyPassword = findProperty("KEY_PASSWORD") as String?
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = if (ksFile != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = false
    }
}
