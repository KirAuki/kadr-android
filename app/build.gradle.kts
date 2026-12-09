import java.net.URI
import java.security.MessageDigest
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
        versionCode = 6
        versionName = "0.6"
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

val researchData = rootProject.file("research/local")
val catalogFiles = listOf("ml-1m.kadr.json", "ml-1m.stats.json")
val prepareMovieLens = tasks.register("prepareMovieLens") {
    outputs.files(catalogFiles.map { researchData.resolve(it) })
    onlyIf { catalogFiles.any { !researchData.resolve(it).isFile } }
    doLast {
        researchData.mkdirs()
        val archive = researchData.resolve("ml-1m.zip")
        val expected = "a6898adb50b9ca05aa231689da44c217cb524e7ebd39d264c56e2832f2c54e20"
        fun checked(bytes: ByteArray): ByteArray {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            check(digest == expected) { "MovieLens archive checksum mismatch" }
            return bytes
        }
        if (archive.isFile) checked(archive.readBytes()) else {
            check(!gradle.startParameter.isOffline) { "First build needs the MovieLens archive in research/local or network access." }
            val connection = URI("https://files.grouplens.org/datasets/movielens/ml-1m.zip").toURL().openConnection()
            connection.connectTimeout = 15000
            connection.readTimeout = 60000
            archive.writeBytes(checked(connection.getInputStream().use { it.readBytes() }))
        }
        ZipFile(archive).use { zip ->
            for (name in listOf("movies.dat", "ratings.dat")) {
                val target = researchData.resolve("ml-1m/$name")
                target.parentFile.mkdirs()
                zip.getInputStream(zip.getEntry("ml-1m/$name")).use { stream ->
                    target.outputStream().use { stream.copyTo(it) }
                }
            }
        }
        val node = ProcessBuilder("node", "research/prepare.mjs").directory(rootProject.projectDir).inheritIO().start()
        check(node.waitFor() == 0) { "research/prepare.mjs failed" }
    }
}
val seedDatabase = layout.buildDirectory.file("generated/movielens/seed/catalog.db")
val generateCatalogDatabase = tasks.register<Exec>("generateCatalogDatabase") {
    dependsOn(prepareMovieLens)
    val script = rootProject.file("research/seed-database.mjs")
    val catalog = researchData.resolve("ml-1m.kadr.json")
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
