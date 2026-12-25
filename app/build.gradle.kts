import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.kharcha.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.kharcha.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 17
        versionName = "1.6.0"
        vectorDrawables { useSupportLibrary = true }
        // The encryption library is native code; these cover every phone from the last decade and the emulator.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed with the debug key so the release APK installs without extra setup.
            signingConfig = signingConfigs.getByName("debug")
            // Otherwise the app names the exact commit it was built from.
            vcsInfo { include = false }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    // The app is English-only; this drops the translated strings that Google Play services and AndroidX bring along.
    androidResources { localeFilters += listOf("en") }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.5")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.5")
    implementation("androidx.navigation:navigation-compose:2.8.0")

    val room = "2.6.1"
    implementation("androidx.room:room-runtime:$room")
    implementation("androidx.room:room-ktx:$room")
    ksp("androidx.room:room-compiler:$room")

    // Encrypts the database file.
    implementation("net.zetetic:sqlcipher-android:4.17.0@aar")
    implementation("androidx.sqlite:sqlite:2.4.0")

    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("com.google.android.gms:play-services-auth:21.2.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260719")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("org.json:json:20260719")
}

/**
 * Fails the build if a finished app or bundle holds anything personal: any bundled data file (the app has none), the builder's
 * user name or folder, or a word from private/never-publish.txt (one per line; the file itself is never committed).
 */
val checkNothingPersonal by tasks.registering {
    val outputs = layout.buildDirectory.dir("outputs")
    val list = rootProject.file("private/never-publish.txt")
    val always = listOf(System.getProperty("user.name"), rootDir.name).filter { it.length >= 4 }
    doLast {
        val words = (always + if (list.exists()) list.readLines() else emptyList()).map { it.trim().lowercase() }.filter { it.length >= 4 }.distinct()
        // Whole words only: short names also turn up inside unrelated ones.
        val plain = words.map { String(it.toByteArray(), Charsets.ISO_8859_1) }
        val whole = plain.map { Regex("(?<![a-z0-9])" + Regex.escape(it) + "(?![a-z0-9])") }
        val apps = outputs.get().asFile.walk().filter { it.isFile && (it.extension == "apk" || it.extension == "aab") && "androidTest" !in it.path }.toList()
        val found = ArrayList<String>()
        for (f in apps) ZipFile(f).use { z ->
            for (e in z.entries()) {
                if (Regex("(^|/)assets/(?!dexopt/).+").containsMatchIn(e.name)) found += "${f.name}: unexpected file ${e.name}"
                // One byte per character, so binary files can be searched like text.
                val text = z.getInputStream(e).use { String(it.readBytes(), Charsets.ISO_8859_1) }.lowercase()
                val wide = text.replace("\u0000", "")
                // The word itself isn't printed: build logs get shared.
                plain.forEachIndexed { i, w ->
                    // The plain search is quick and rules out nearly everything.
                    if (listOf(text, wide).any { w in it && whole[i].containsMatchIn(it) }) found += "${f.name}: ${e.name} contains private word no. ${i + 1}"
                }
            }
        }
        if (found.isNotEmpty()) throw GradleException("Personal details in the app:\n" + found.joinToString("\n"))
        logger.lifecycle("Nothing personal in ${apps.size} app file(s), ${words.size} words checked")
    }
}
tasks.matching { it.name in setOf("assembleRelease", "assembleDebug", "bundleRelease") }.configureEach { finalizedBy(checkNothingPersonal) }
