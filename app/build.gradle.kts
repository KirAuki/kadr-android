import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.kapt")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "ru.kadr.mobile"
    compileSdk = 35
    defaultConfig {
        applicationId = "ru.kadr.mobile"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "0.5"
    }
    if (providers.gradleProperty("kadrIsolatedTest").isPresent) {
        buildTypes.getByName("debug") { applicationIdSuffix = ".qa" }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

val researchData = rootProject.file("research/local")
val catalogFiles = listOf("ml-1m.kadr.json", "ml-1m.stats.json")
val prepareMovieLens by tasks.registering {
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
        project.exec { workingDir(rootProject.projectDir); commandLine("node", "research/prepare.mjs") }
    }
}
val seedDatabase = layout.buildDirectory.file("generated/movielens/seed/catalog.db")
val generateCatalogDatabase by tasks.registering(Exec::class) {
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
val bundleMovieLens by tasks.registering(Sync::class) {
    dependsOn(prepareMovieLens)
    from(researchData) { include(catalogFiles) }
    from(generateCatalogDatabase)
    into(bundledAssets)
}
android.sourceSets.getByName("main").assets.srcDir(bundledAssets)
tasks.named("preBuild") { dependsOn(bundleMovieLens) }
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    implementation("androidx.room:room-runtime:2.6.1")
    kapt("androidx.room:room-compiler:2.6.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
}
