import com.android.build.api.artifact.SingleArtifact
import org.gradle.process.CommandLineArgumentProvider

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
}

val releaseSigningNames = listOf(
    "ANDROID_RELEASE_KEYSTORE_PATH", "ANDROID_RELEASE_STORE_PASSWORD",
    "ANDROID_RELEASE_KEY_ALIAS", "ANDROID_RELEASE_KEY_PASSWORD", "ANDROID_RELEASE_CERT_SHA256"
)
val releaseSigningEnvironment = releaseSigningNames.associateWith { providers.environmentVariable(it).orNull }
val hasReleaseSigning = releaseSigningEnvironment.values.all { !it.isNullOrBlank() }
val requestedVersionCode = providers.gradleProperty("versionCode")
    .orElse(providers.environmentVariable("ANDROID_VERSION_CODE")).orElse("1").get()
val releaseVersionCode = requestedVersionCode.toIntOrNull()
    ?.takeIf { it in 1..2100000000 }
    ?: throw GradleException("versionCode / ANDROID_VERSION_CODE must be an integer between 1 and 2100000000")

val routeProxyUrl = providers.environmentVariable("TRIPCANVAS_ROUTE_PROXY_URL").orNull.orEmpty()
val approvedRouteProxyUrl = routeProxyUrl.takeIf {
    it.startsWith("https://") && it.endsWith("/v1/routes") &&
        !it.contains('@') && !it.contains('?') && !it.contains('#') &&
        it.none { char -> char == '"' || char == '\\' }
} ?: ""

val adsAppId = providers.environmentVariable("TRIPCANVAS_ADMOB_APP_ID").orNull.orEmpty()
val adsBannerId = providers.environmentVariable("TRIPCANVAS_ADMOB_BANNER_ID").orNull.orEmpty()
val sampleAdsAppId = "ca-app-pub-3940256099942544~3347511713"
val isAdConfigured = adsAppId.matches(Regex("ca-app-pub-[0-9]{16}~[0-9]{10}")) &&
    adsBannerId.matches(Regex("ca-app-pub-[0-9]{16}/[0-9]{10}"))

android {
    namespace = "com.hebi.tripcanvas"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.hebi.tripcanvas"
        minSdk = 26
        targetSdk = 36
        versionCode = releaseVersionCode
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["admobAppId"] = if (isAdConfigured) adsAppId else sampleAdsAppId
        buildConfigField("String", "ROUTE_PROXY_URL", "\"$approvedRouteProxyUrl\"")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("existingRelease") {
                storeFile = file(releaseSigningEnvironment.getValue("ANDROID_RELEASE_KEYSTORE_PATH")!!)
                storePassword = releaseSigningEnvironment.getValue("ANDROID_RELEASE_STORE_PASSWORD")
                keyAlias = releaseSigningEnvironment.getValue("ANDROID_RELEASE_KEY_ALIAS")
                keyPassword = releaseSigningEnvironment.getValue("ANDROID_RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("boolean", "ADS_CONFIGURED", isAdConfigured.toString())
            buildConfigField("String", "ADMOB_BANNER_ID", "\"${if (isAdConfigured) adsBannerId else ""}\"")
        }
        release {
            // Keep Play builds ad-free until approval, even if a runner supplies test IDs.
            buildConfigField("boolean", "ADS_CONFIGURED", "false")
            buildConfigField("String", "ADMOB_BANNER_ID", "\"\"")
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("existingRelease")
            optimization {
                enable = true
            }
        }
    }

    sourceSets {
        if (!isAdConfigured) {
            named("debug") { manifest.srcFile("src/ads-disabled/AndroidManifest.xml") }
        }
        named("release") { manifest.srcFile("src/ads-disabled/AndroidManifest.xml") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }
}

androidComponents {
    onVariants { variant ->
        val adsEnabledForVariant = variant.buildType == "debug" && isAdConfigured
        val manifest = variant.artifacts.get(SingleArtifact.MERGED_MANIFEST)
        val verifyScript = rootProject.file("scripts/verify_ads_manifest.py")
        val variantName = variant.name.replaceFirstChar(Char::uppercaseChar)
        tasks.register<Exec>("verify${variantName}AdsManifest") {
            inputs.file(manifest)
            inputs.file(verifyScript)
            inputs.property("adsConfigured", adsEnabledForVariant)
            executable("python3")
            argumentProviders.add(CommandLineArgumentProvider {
                listOf(
                    verifyScript.absolutePath, manifest.get().asFile.absolutePath,
                    if (adsEnabledForVariant) "enabled" else "disabled",
                )
            })
        }
    }
}

val verifyReleaseSigning by tasks.registering(Exec::class) {
    doFirst {
        val missing = releaseSigningNames.filter { releaseSigningEnvironment[it].isNullOrBlank() }
        if (missing.isNotEmpty()) {
            throw GradleException("Release signing requires the provisioned app signer: ${missing.joinToString()}")
        }
        commandLine(
            "python3", rootProject.file("scripts/release_signing.py").absolutePath,
            "verify-keystore", "--keystore", releaseSigningEnvironment.getValue("ANDROID_RELEASE_KEYSTORE_PATH")!!
        )
    }
}
tasks.configureEach {
    if (name == "preReleaseBuild") dependsOn(verifyReleaseSigning)
    if (name == "bundleRelease") dependsOn("verifyReleaseAdsManifest")
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
}

dependencies {
    implementation("com.google.android.play:app-update:2.1.0")
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.room.runtime)
    implementation("org.maplibre.gl:android-sdk-opengl:13.7.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("com.android.billingclient:billing:9.1.0")
    implementation("com.google.android.gms:play-services-ads:25.5.0")
    implementation("com.google.android.ump:user-messaging-platform:4.0.0")
    implementation("com.google.mlkit:text-recognition-korean:16.0.1")
    ksp(libs.androidx.room.compiler)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
