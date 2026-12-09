plugins { id("com.android.application"); id("org.jetbrains.kotlin.plugin.compose") }
android {
    namespace = "app.ytmdesk.android"
    compileSdk = 37
    defaultConfig {
        applicationId = "app.ytmdesk.android.rewrite"
        minSdk = 26
        targetSdk = 36
        versionCode = 61
        versionName = "1.1.4"
    }
    buildFeatures { compose = true }
    providers.gradleProperty("bundledLyricsDir").orNull?.let { directory ->
        sourceSets.getByName("main").assets.srcDir(directory)
    }
    packaging.resources.merges += setOf("META-INF/CONTRIBUTORS.md", "META-INF/LICENSE.md")
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}
dependencies {
    implementation("com.google.android.gms:play-services-cast-framework:23.0.0")
    implementation("com.google.guava:guava:33.7.1-jre")
    implementation("androidx.appcompat:appcompat-resources:1.8.0")
    implementation("com.github.MetrolistGroup.innertubex:innertubex:v0.11.2")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.browser:browser:1.10.0")
    implementation("androidx.compose.material3:material3:1.5.0-alpha28")
    implementation("androidx.compose.foundation:foundation:1.12.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.media3:media3-exoplayer:1.10.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.10.1")
    implementation("androidx.media3:media3-database:1.10.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.10.1")
    implementation("androidx.media3:media3-session:1.10.1")
    implementation("io.ktor:ktor-client-okhttp:3.6.0")
    implementation("io.ktor:ktor-client-content-negotiation:3.6.0")
    implementation("io.ktor:ktor-serialization-kotlinx-json:3.6.0")
    implementation("io.coil-kt.coil3:coil-compose:3.6.3")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.6.3")
    implementation("com.atilika.kuromoji:kuromoji-ipadic:0.9.0")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    testImplementation("junit:junit:4.13.2")
}
