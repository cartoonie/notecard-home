pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "NoteCardHome"
// notecard: NoteCard's own code and art, built from the notecard submodule (see notecard-lib).
include(":notecard")
project(":notecard").projectDir = file("notecard-lib")
include(":app")
