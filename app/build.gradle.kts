import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.baselineprofile)
}

val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}

/** Firma de release: local.properties (signing.*) o variables de entorno HONDANA_* (CI). */
fun signingProp(local: String, env: String): String? =
    localProps.getProperty(local)?.takeIf { it.isNotBlank() } ?: System.getenv(env)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingProp("signing.storeFile", "HONDANA_KEYSTORE_PATH")?.let(::file)?.takeIf { it.exists() }

android {
    namespace = "dev.hondana.app"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "dev.hondana.app"
        minSdk = 36 // Android 16: la app es para un móvil con Android 17.
        targetSdk = 37
        versionName = "0.14.12"
        // Sale de la versión (0.14.1 → 14001) y no del número de ejecución de Actions, que vuelve a 1 en otro repositorio:
        // Android no instala una versión con un número menor que el que tiene.
        versionCode = versionName!!.split('.').map(String::toInt).let { (major, minor, patch) -> major * 1_000_000 + minor * 1_000 + patch }
        buildConfigField("String", "MAL_CLIENT_ID", "\"${localProps.getProperty("mal.clientId", "")}\"")
        // De dónde se descargan las versiones nuevas.
        buildConfigField("String", "GITHUB_REPO", "\"${System.getenv("GITHUB_REPOSITORY") ?: "Selio30/Hondana"}\"")
        buildConfigField("String", "ANILIST_CLIENT_ID", "\"${localProps.getProperty("anilist.clientId", "")}\"")
        manifestPlaceholders["malRedirectScheme"] = "hondana"
        ndk { abiFilters += "arm64-v8a" } // los móviles con Android 16 lo son; el motor de voz ocupa 25 MB por cada tipo de procesador
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = signingProp("signing.storePassword", "HONDANA_KEYSTORE_PASSWORD")
                keyAlias = signingProp("signing.keyAlias", "HONDANA_KEY_ALIAS") ?: "hondana"
                keyPassword = signingProp("signing.keyPassword", "HONDANA_KEY_PASSWORD") ?: storePassword
            }
        }
    }

    buildTypes {
        // La versión de depuración es una app aparte: probarla no toca la de uso diario ni sus datos.
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            // Sin clave configurada (forks, PRs) se firma con la clave de depuración para que compile igual.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Las builds del generador del Baseline Profile se firman como la release (si hay clave),
        // para instalarse encima de la app del móvil sin desinstalarla ni perder datos.
        configureEach {
            if (name == "nonMinifiedRelease" || name == "benchmarkRelease") {
                signingConfigs.findByName("release")?.let { signingConfig = it }
            }
        }
    }
    compileOptions {
        // Lo exige Readium, aunque con este minSdk ya no hace nada.
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // El motor de voz, comprimido: cada versión nueva son 24 MB que bajar en vez de 40.
    packaging { jniLibs.useLegacyPackaging = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
    lint {
        // Los errores rompen el CI; las versiones nuevas las propone Dependabot.
        abortOnError = true
        checkDependencies = true
        disable += setOf("NewerVersionAvailable", "GradleDependency", "AndroidGradlePluginVersion")
        sarifReport = true
        lintConfig = file("lint.xml")
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:network"))
    implementation(project(":core:database"))
    implementation(project(":source:api"))
    implementation(project(":source:kavita"))
    implementation(project(":source:suwayomi"))
    implementation(project(":tracker:api"))
    implementation(project(":tracker:mal"))
    implementation(project(":tracker:anilist"))
    implementation(project(":tracker:mangaupdates"))
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.browser)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
    implementation(libs.koin.androidx.compose)

    implementation(libs.readium.shared)
    implementation(libs.readium.streamer)
    implementation(libs.readium.navigator)
    implementation(libs.readium.navigator.media.tts)
    implementation(libs.sherpa.onnx) { artifact { type = "aar" } }
    implementation(libs.media3.session)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment.compose)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.jsoup)

    coreLibraryDesugaring(libs.desugar.jdk.libs)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
