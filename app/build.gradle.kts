import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "org.aeix.ime"
    compileSdk = 35
    ndkVersion = "28.2.13676358"
    testBuildType = providers.gradleProperty("aeix.testBuildType").orElse("debug").get()

    androidResources {
        noCompress += listOf("aixp")
    }

    defaultConfig {
        applicationId = "org.aeix.ime"
        minSdk = 23
        targetSdk = 35
        versionCode = 96
        versionName = "0.9.5.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DCMAKE_BUILD_TYPE=Release", "-DANDROID_STL=c++_shared")
                targets += "aeix_rime"
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    val distributionKeystore = System.getenv("AEIX_SIGNING_KEYSTORE")?.takeIf { it.isNotBlank() }
    if (distributionKeystore != null) {
        val distributionPassword = System.getenv("AEIX_SIGNING_STORE_PASSWORD")
            ?.takeIf { it.isNotBlank() }
            ?: error("AEIX_SIGNING_STORE_PASSWORD is required when AEIX_SIGNING_KEYSTORE is set")
        val distributionAlias = System.getenv("AEIX_SIGNING_KEY_ALIAS")
            ?.takeIf { it.isNotBlank() }
            ?: error("AEIX_SIGNING_KEY_ALIAS is required when AEIX_SIGNING_KEYSTORE is set")
        val distributionSigning = signingConfigs.create("distribution") {
            storeType = "PKCS12"
            storeFile = File(distributionKeystore)
            storePassword = distributionPassword
            keyAlias = distributionAlias
            keyPassword = distributionPassword
        }
        buildTypes.getByName("debug").signingConfig = distributionSigning
        buildTypes.getByName("release").signingConfig = distributionSigning
    }
    externalNativeBuild {
        cmake {
            path = file("../native/CMakeLists.txt")
            version = "3.31.6"
        }
    }
}

dependencies {
    implementation("androidx.customview:customview:1.1.0")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("com.google.android.flexbox:flexbox:3.0.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
