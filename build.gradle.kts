import dev.detekt.gradle.extensions.DetektExtension

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.spotless)
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.roborazzi) apply false
    alias(libs.plugins.ksp) apply false
}

// Files written by tools/gen_bravura_metrics.py. Regenerating them would undo any formatting.
val generatedSources = listOf("**/smufl/BravuraData.kt", "**/smufl/Glyph.kt")

// Formatting: ktlint (with Compose rules), run through Spotless.
//   ./gradlew spotlessCheck   reports formatting problems
//   ./gradlew spotlessApply   fixes them
spotless {
    // Matches .gitattributes, regardless of the local core.autocrlf setting.
    lineEndings = com.diffplug.spotless.LineEnding.UNIX
    kotlin {
        target("**/src/**/*.kt")
        targetExclude(listOf("**/build/**") + generatedSources)
        ktlint(libs.versions.ktlint.get())
            .customRuleSets(listOf(libs.compose.rules.ktlint.get().toString()))
    }
    kotlinGradle {
        target("*.gradle.kts", "**/*.gradle.kts")
        targetExclude("**/build/**")
        ktlint(libs.versions.ktlint.get())
    }
}

// Static analysis: detekt (with Compose rules) in every module.
//   ./gradlew detekt
subprojects {
    apply(plugin = "dev.detekt")
    extensions.configure<DetektExtension> {
        buildUponDefaultConfig.set(true)
        config.setFrom(rootProject.file("config/detekt/detekt.yml"))
        basePath.set(rootProject.layout.projectDirectory)
    }
    tasks.withType<dev.detekt.gradle.Detekt>().configureEach {
        exclude(generatedSources)
    }
    dependencies {
        "detektPlugins"(rootProject.libs.compose.rules.detekt)
    }
}
