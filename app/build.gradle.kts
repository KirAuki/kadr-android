import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}
android {
    namespace = "ru.kadr.mobile"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "ru.kadr.mobile"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "0.7"
    }
    if (providers.gradleProperty("kadrIsolatedTest").isPresent) {
        buildTypes.configureEach { applicationIdSuffix = ".qa" }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
// Gradle and the compilers run on JDK 25; the app bytecode stays Java 17, which every supported Android version runs.
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
// -PkadrScale enables ScaleBenchmarkTest (MovieLens 32M catalogues from research/prepare32.mjs); it needs a larger heap.
if (providers.gradleProperty("kadrScale").isPresent) {
    tasks.withType<Test>().configureEach {
        systemProperty("kadr.scale", "1")
        maxHeapSize = "6g"
        outputs.upToDateWhen { false }
    }
}

val researchData = rootProject.file("research/local")
val catalogFiles = listOf("ml-32m.kadr.json", "ml-32m.stats.json")
// -PkadrMinRatings=500|100|20|10|1 picks the bundled catalogue size (films with at least that many training ratings).
val minRatings = providers.gradleProperty("kadrMinRatings").orNull
val prepareMovieLens = tasks.register("prepareMovieLens") {
    outputs.files(catalogFiles.map { researchData.resolve(it) })
    onlyIf { minRatings != null || catalogFiles.any { !researchData.resolve(it).isFile } }
    doLast {
        val source = researchData.resolve("ml-32m")
        val names = listOf("movies.csv", "ratings.csv", "checksums.txt", "README.txt")
        if (names.any { !source.resolve(it).isFile }) {
            // The 240 MB archive is not downloaded by the build; research/prepare32.mjs checks the MD5 sums inside it.
            val archive = listOf("ml-32m.zip", "ml-32m-download/ml-32m.zip").map(researchData::resolve).firstOrNull { it.isFile }
                ?: error("Put ml-32m.zip from https://grouplens.org/datasets/movielens/32m/ into research/local (see research/README.md)")
            ZipFile(archive).use { zip ->
                for (name in names) {
                    val target = source.resolve(name)
                    target.parentFile.mkdirs()
                    zip.getInputStream(zip.getEntry("ml-32m/$name")).use { stream -> target.outputStream().use { stream.copyTo(it) } }
                }
            }
        }
        val node = ProcessBuilder(listOf("node", "research/prepare32.mjs") + listOfNotNull(minRatings?.let { "--ship" }, minRatings))
            .directory(rootProject.projectDir).inheritIO().start()
        check(node.waitFor() == 0) { "research/prepare32.mjs failed" }
    }
}
val seedDatabase = layout.buildDirectory.file("generated/movielens/seed/catalog.db")
val generateCatalogDatabase = tasks.register<Exec>("generateCatalogDatabase") {
    dependsOn(prepareMovieLens)
    val script = rootProject.file("research/seed-database.mjs")
    val catalog = researchData.resolve("ml-32m.kadr.json")
    inputs.files(script, catalog)
    outputs.file(seedDatabase)
    val output = seedDatabase.get().asFile
    doFirst { output.parentFile.mkdirs() }
    commandLine("node", script, catalog, output)
}

val bundledAssets = layout.buildDirectory.dir("generated/movielens/assets")
val bundleMovieLens = tasks.register<Sync>("bundleMovieLens") {
    dependsOn(prepareMovieLens)
    from(researchData) { include(catalogFiles) }
    from(generateCatalogDatabase)
    into(bundledAssets)
}
// AGP 9 accepts generated directories only through the Variant API; preBuild keeps the Sync ahead of asset merging.
androidComponents.onVariants { variant ->
    variant.sources.assets?.addStaticSourceDirectory(bundledAssets.get().asFile.path)
}
tasks.named("preBuild") { dependsOn(bundleMovieLens) }
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260814")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    implementation("androidx.room:room-runtime:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.13.0")
}
