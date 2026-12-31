import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
}

fun loadPropertiesIfExists(file: File): Properties = Properties().apply {
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

val localProps = loadPropertiesIfExists(rootProject.file("local.properties"))
val secretProps = loadPropertiesIfExists(rootProject.file("secrets/android/local.secrets.properties"))

fun localPropOrSecretOrEnv(key: String): String {
    return listOf(
        localProps.getProperty(key),
        secretProps.getProperty(key),
        System.getenv(key),
    ).firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
}

val releaseStoreFilePath = localPropOrSecretOrEnv("RELEASE_STORE_FILE")
val releaseStoreFile = releaseStoreFilePath
    .takeIf { it.isNotBlank() }
    ?.let { path ->
        val direct = File(path)
        when {
            direct.isAbsolute -> direct
            rootProject.file("secrets/android/$path").exists() -> rootProject.file("secrets/android/$path")
            else -> rootProject.file(path)
        }
    }
val releaseStorePassword = localPropOrSecretOrEnv("RELEASE_STORE_PASSWORD")
val releaseKeyAlias = localPropOrSecretOrEnv("RELEASE_KEY_ALIAS")
val releaseKeyPassword = localPropOrSecretOrEnv("RELEASE_KEY_PASSWORD")

fun computeGitVersionCode(): Int {
    return runCatching {
        providers.exec {
            commandLine("git", "rev-list", "--count", "HEAD")
            workingDir = rootProject.projectDir
        }.standardOutput.asText.get().trim().toInt()
    }.getOrDefault(1).coerceAtLeast(1)
}

val hasReleaseSigning = releaseStoreFile != null &&
    releaseStoreFile.isFile &&
    releaseStorePassword.isNotBlank() &&
    releaseKeyAlias.isNotBlank() &&
    releaseKeyPassword.isNotBlank()

val appVersionCode = computeGitVersionCode()
val appVersionName = "1.0.0"

base {
    archivesName.set("kotoba-v$appVersionName-b$appVersionCode")
}

android {
    namespace = "com.darkkaiser.kotoba"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.darkkaiser.kotoba"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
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

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.androidx.work.runtime.ktx)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
