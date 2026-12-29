import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// La llave de firma no vive en el repositorio: la compilacion la baja de los
// secretos y la deja aqui solo mientras dura. Sin ella, cada APK saldria con
// una llave distinta y Android pediria desinstalar antes de actualizar.
val propiedadesFirma = rootProject.file("firma/llave.properties")
val archivoLlave = rootProject.file("firma/llave.jks")

android {
    namespace = "com.joseflores.afinador"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.joseflores.afinador"
        minSdk = 26
        targetSdk = 36
        versionCode = 13
        versionName = "0.9.3"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (propiedadesFirma.exists() && archivoLlave.exists()) {
            create("fija") {
                storeFile = archivoLlave
                storeType = "PKCS12"
                val datos = Properties()
                propiedadesFirma.inputStream().use { datos.load(it) }
                storePassword = datos.getProperty("storePassword")
                keyAlias = datos.getProperty("keyAlias")
                keyPassword = datos.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.findByName("fija")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("fija")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.08.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")

    androidTestImplementation(platform("androidx.compose:compose-bom:2025.08.01"))
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")

    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
