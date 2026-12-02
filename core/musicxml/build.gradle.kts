import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    api(project(":core:model"))

    // The XmlPull API (org.xmlpull.v1) is part of Android, so it's only compiled against here, not shipped.
    // kxml2 is the same parser Android uses; tests run with it on the JVM.
    compileOnly(libs.kxml2)
    testImplementation(libs.kxml2)
    testImplementation(testFixtures(project(":core:model")))

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(kotlin("test"))
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    // The corpus round-trip test also reads files placed in corpus-local/ (git-ignored; see its README), and
    // writes a report of what each corpus file loses on import.
    val localCorpus = layout.projectDirectory.dir("corpus-local")
    inputs.dir(localCorpus).optional().withPropertyName("localCorpus")
    systemProperty("soscore.corpus.local", localCorpus.asFile.absolutePath)
    systemProperty(
        "soscore.corpus.report",
        layout.buildDirectory.file("reports/musicxml-corpus.txt").get().asFile.absolutePath,
    )
}

// Sample exports for checking in other notation apps: ./gradlew :core:musicxml:exportSamples
tasks.register<JavaExec>("exportSamples") {
    description = "Writes sample MusicXML exports and a checklist to build/exports, to open in other notation apps."
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("org.soscore.musicxml.ExportSamplesKt")
    args(layout.buildDirectory.dir("exports").get().asFile.absolutePath)
}
