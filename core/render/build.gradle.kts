plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "org.soscore.render"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    testOptions {
        // The screenshot tests load the Bravura font from resources.
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.useJUnitPlatform()
            // The MusicXML test suite, read by the screenshot tests.
            val corpus = rootProject.layout.projectDirectory.dir("core/musicxml/src/test/resources/corpus")
            it.inputs.dir(corpus).withPropertyName("corpus")
            it.systemProperty("soscore.corpus", corpus.asFile.absolutePath)
        }
    }
}

// Screenshot tests (see CorpusScreenshotTest):
//   ./gradlew :core:render:recordRoborazziDebug    saves new reference images
//   ./gradlew :core:render:compareRoborazziDebug   saves before/after comparisons of what changed
// `./gradlew test` checks against the reference images (roborazzi.test.verify in gradle.properties).
roborazzi {
    outputDir.set(file("src/test/screenshots"))
}

dependencies {
    api(project(":core:layout"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.customview)

    testImplementation(project(":core:musicxml"))
    testImplementation(project(":core:editing"))
    testImplementation(testFixtures(project(":core:model")))
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(kotlin("test"))
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.compose.ui.test.manifest)
    testRuntimeOnly(libs.junit.vintage.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
}
