plugins {
    id("com.android.application")
}

android {
    namespace = "app.glint"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.edgelite.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 21
        versionName = "1.9.2"
    }

    // Release signing comes from keystore.properties in the project folder (ignored by git), so the
    // key's location and passwords never sit in this file. Without it, release builds stay unsigned.
    val keyProps = mutableMapOf<String, String>()
    val ksf = rootProject.file("keystore.properties")
    if (ksf.exists()) ksf.bufferedReader().use { reader ->
        reader.forEachLine { line ->
            if (line.contains("=") && !line.startsWith("#")) {
                val (k, v) = line.split("=", limit = 2)
                keyProps[k.trim()] = v.trim()
            }
        }
    }
    val store = keyProps["storeFile"]?.takeIf { it.isNotBlank() }?.let { rootProject.file(it) }
    val passwordsReady = listOf("storePassword", "keyAlias", "keyPassword")
        .all { !keyProps[it].isNullOrBlank() }
    signingConfigs {
        if (store != null && store.isFile && passwordsReady) create("release") {
            storeFile = store
            storePassword = keyProps.getValue("storePassword")
            keyAlias = keyProps.getValue("keyAlias")
            keyPassword = keyProps.getValue("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }
    // Only for tools/full-test.sh: Glint under its own name, beside the installed one, with its own data.
    if (providers.gradleProperty("phoneTest").isPresent) {
        defaultConfig { testInstrumentationRunner = "app.glint.PhoneTest" }
        buildTypes { getByName("debug") { applicationIdSuffix = ".phonetest" } }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// Glint is plain Android framework + Kotlin: no AndroidX, no analytics, no ads.
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")
}
