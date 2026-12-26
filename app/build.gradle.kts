import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val configuredEndpoint = providers.gradleProperty("mosquitoApiUrl").orNull?.trimEnd('/')
val legacyEndpoint = "http://13.61.234.107:5008"
val server = configuredEndpoint ?: legacyEndpoint.replaceFirst("http:", "https:")
val uri = URI(server)
require(uri.scheme == "https" && uri.host != null && uri.userInfo == null &&
    uri.query == null && uri.fragment == null) { "mosquitoApiUrl must be an HTTPS URL" }

android {
    namespace = "com.example.mssgr"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.mssgr"
        minSdk = 24
        targetSdk = 35
        versionCode = 3
        buildConfigField("String", "LEGACY_API_URL", "\"$legacyEndpoint/\"")
        versionName = "1.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            val debugServer = configuredEndpoint ?: server.replaceFirst("https:", "http:")
            buildConfigField("String", "API_URL", "\"$debugServer/\"")
        }
        release {
            buildConfigField("String", "API_URL", "\"$server/\"")
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlinOptions {
        jvmTarget = "11"
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.lifecycle.vm)
    implementation("androidx.compose.material:material-icons-extended")
    implementation(libs.okhttp)
    implementation(libs.coroutines)
    implementation(libs.security.crypto)
    implementation(libs.tink)
    implementation(libs.jsch)
    implementation(libs.webrtc)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
