plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// NoteCard itself, built straight from the NoteCard repo (the `notecard` git submodule), so the
// launcher uses NoteCard's real themes, art and words rather than copies. Nothing in the NoteCard
// repo is changed or copied: this module only points at its sources.
//
// The namespace matches NoteCard's package, so its code finds its own R class unchanged.
// The small bridge code in src/main/java lives in this module too, so it can use NoteCard's
// internal functions.
android {
    namespace = "dev.ethan.notecard"
    compileSdk = 34

    defaultConfig {
        minSdk = 30
    }

    sourceSets["main"].apply {
        java.srcDirs("src/main/java", "../notecard/app/src/main/java")
        res.srcDirs("../notecard/app/src/main/res")
        resources.srcDirs("../notecard/app/src/main/resources")
        manifest.srcFile("src/main/AndroidManifest.xml")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
