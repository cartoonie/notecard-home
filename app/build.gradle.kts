plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Every build gets a higher version code (GitHub's run number), so a new APK always installs over
// the old one. GitHub builds add their build number to the version (0.1.12), matching the release
// tag, so Obtainium can tell exactly which build is installed.
val ciBuild = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
val baseVersion = "0.1"

android {
    namespace = "dev.ethan.notecard.home"
    compileSdk = 34

    defaultConfig {
        applicationId = "dev.ethan.notecard.home"
        minSdk = 30
        targetSdk = 34
        versionCode = if (ciBuild != null) 100 + ciBuild else 3
        versionName = if (ciBuild != null) "$baseVersion.$ciBuild" else baseVersion
    }

    // One permanent key for every build, so updates install in place. It's the same key NoteCard
    // uses, which lets the two apps trust each other later (for example to share the theme).
    // If the build has a NOTECARD_KEY_PASSWORD secret (and the workflow has written the
    // NOTECARD_KEYSTORE secret to app/release.keystore), that private key is used instead.
    val secretPw = System.getenv("NOTECARD_KEY_PASSWORD")?.takeIf { it.isNotEmpty() }
    val secretStore = file("release.keystore")
    signingConfigs {
        create("notecard") {
            if (secretPw != null && secretStore.exists()) {
                storeFile = secretStore
                storePassword = secretPw
                keyAlias = "notecard"
                keyPassword = secretPw
            } else {
                storeFile = file("notecard.keystore")
                storePassword = "notecard"
                keyAlias = "notecard"
                keyPassword = "notecard"
            }
        }
    }
    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("notecard")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":notecard"))
    testImplementation("junit:junit:4.13.2")
}
