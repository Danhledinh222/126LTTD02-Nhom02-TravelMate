import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
}

val localConfig = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val weatherApiKey = providers.environmentVariable("OPEN_WEATHER_API_KEY")
    .orElse(localConfig.getProperty("OPEN_WEATHER_API_KEY", "")).get()
val mapsApiKey = providers.environmentVariable("MAPS_API_KEY")
    .orElse(localConfig.getProperty("MAPS_API_KEY", "")).get()
val apiBaseUrl = providers.environmentVariable("TRAVELMATE_API_BASE_URL")
    .orElse(localConfig.getProperty("TRAVELMATE_API_BASE_URL", "http://10.0.2.2:5118")).get()
val firebaseProjectId = providers.environmentVariable("FIREBASE_PROJECT_ID")
    .orElse(localConfig.getProperty("FIREBASE_PROJECT_ID", "travelmate-5e48c")).get()
val firebaseApiKey = providers.environmentVariable("FIREBASE_API_KEY")
    .orElse(localConfig.getProperty("FIREBASE_API_KEY", "")).get()
val firebaseAppId = providers.environmentVariable("FIREBASE_APP_ID")
    .orElse(localConfig.getProperty("FIREBASE_APP_ID", "")).get()
val googleWebClientId = providers.environmentVariable("GOOGLE_WEB_CLIENT_ID")
    .orElse(localConfig.getProperty("GOOGLE_WEB_CLIENT_ID", "")).get()

fun String.asBuildConfigString(): String =
    "\"${replace("\\", "\\\\").replace("\"", "\\\"")}\""

android {
    namespace = "com.example.travelmate"
    compileSdk {
        version = release(37)
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    defaultConfig {
        applicationId = "com.example.travelmate"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "OPEN_WEATHER_API_KEY", weatherApiKey.asBuildConfigString())
        buildConfigField("String", "TRAVELMATE_API_BASE_URL", apiBaseUrl.trimEnd('/').asBuildConfigString())
        buildConfigField("String", "FIREBASE_PROJECT_ID", firebaseProjectId.asBuildConfigString())
        buildConfigField("String", "FIREBASE_API_KEY", firebaseApiKey.asBuildConfigString())
        buildConfigField("String", "FIREBASE_APP_ID", firebaseAppId.asBuildConfigString())
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", googleWebClientId.asBuildConfigString())

        manifestPlaceholders["MAPS_API_KEY"] = mapsApiKey

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.androidx.credentials.core)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.google.id)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    implementation(libs.play.services.maps)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.livedata.ktx)
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.androidx.navigation.ui.ktx)
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.room.testing)
}

// Chỉ áp dụng plugin google-services khi có tệp cấu hình cục bộ app/google-services.json.
if (file("google-services.json").exists()) {
    apply(plugin = libs.plugins.google.services.get().pluginId)
}