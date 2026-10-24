buildscript {
    dependencies {
        // AGP owns Kotlin application; pin its compiler above the AGP runtime default.
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.compose) apply false
}
