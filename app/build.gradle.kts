import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.safeguard.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.safeguard.app"
        minSdk = 26
        targetSdk = 34
        versionCode = (System.getenv("SG_VERSION_CODE") ?: "1").toInt()
        versionName = "1.4"
    }

    // Release signing: env vars (CI) or ../keys/keystore.properties (local). Never commit keys.
    val keyProps = Properties().apply {
        val f = rootProject.file("../keys/keystore.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    fun signValue(env: String, prop: String): String? = System.getenv(env) ?: keyProps.getProperty(prop)
    val storePath = signValue("SG_KEYSTORE_FILE", "storeFile")

    signingConfigs {
        if (storePath != null) {
            create("release") {
                storeFile = file(storePath)
                storePassword = signValue("SG_KEYSTORE_PASSWORD", "storePassword")
                keyAlias = signValue("SG_KEY_ALIAS", "keyAlias")
                keyPassword = signValue("SG_KEY_PASSWORD", "keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (storePath != null) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
}
