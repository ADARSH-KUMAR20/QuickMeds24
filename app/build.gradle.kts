plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
}

android {
    namespace = "com.quickmeds24.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.quickmeds24.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    flavorDimensions += "env"
    productFlavors {
        create("localStaging") {
            dimension = "env"
            applicationIdSuffix = ".localstaging"
            versionNameSuffix = "-local"
            resValue("string", "app_name", "QwikMeds24 Local")
            buildConfigField("String", "ENV_NAME", "\"localStaging\"")
            buildConfigField("String", "API_BASE_URL", "\"http://10.26.207.236:4000/\"")
            buildConfigField("String", "WS_BASE_URL", "\"ws://10.26.207.236:4000/\"")
            manifestPlaceholders["usesCleartextTraffic"] = true
        }
        create("staging") {
            dimension = "env"
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-staging"
            resValue("string", "app_name", "QwikMeds24 Staging")
            buildConfigField("String", "ENV_NAME", "\"staging\"")
            buildConfigField("String", "API_BASE_URL", "\"https://baking-deserve-ordering-limitation.trycloudflare.com/\"")
            buildConfigField("String", "WS_BASE_URL", "\"wss://baking-deserve-ordering-limitation.trycloudflare.com/\"")
            manifestPlaceholders["usesCleartextTraffic"] = false
        }
        create("prod") {
            dimension = "env"
            resValue("string", "app_name", "QwikMeds 24")
            buildConfigField("String", "ENV_NAME", "\"prod\"")
            buildConfigField("String", "API_BASE_URL", "\"https://api.quickmeds24.com/\"")
            buildConfigField("String", "WS_BASE_URL", "\"wss://api.quickmeds24.com/\"")
            manifestPlaceholders["usesCleartextTraffic"] = false
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    // Jetpack Compose
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // Navigation & Lifecycle ViewModel
    implementation("androidx.navigation:navigation-compose:2.8.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    // Kotlin Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Firebase Phone Auth + SMS auto-retrieval + Encrypted token storage
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.android.gms:play-services-auth-api-phone:18.1.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // OkHttp (WebSockets) & Retrofit
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.google.code.gson:gson:2.11.0")

    // Image loading for Compose
    implementation("io.coil-kt:coil-compose:2.7.0")

    // WorkManager for background sync
    implementation("androidx.work:work-runtime-ktx:2.9.1")
}
