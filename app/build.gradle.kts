import com.android.build.api.artifact.SingleArtifact

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.calicoledger.app"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.calicoledger.app"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("personalFull") {
            dimension = "distribution"
            buildConfigField("Boolean", "IS_STORE_COMPLIANT", "false")
        }
        create("storeCompliant") {
            dimension = "distribution"
            buildConfigField("Boolean", "IS_STORE_COMPLIANT", "true")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = false
        shaders = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    // Shared core & standard capture modules
    implementation(projects.core.model)
    implementation(projects.core.database)
    implementation(projects.core.pipeline)
    implementation(projects.core.ai)
    implementation(projects.capture.base)

    // Privileged capture channels are strictly isolated to personalFull at compile time.
    add("personalFullImplementation", projects.capture.privileged)

    // Compose
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // DI, storage & background work
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)

    // Coroutines, media, charts & offline screenshot OCR
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coil.compose)
    implementation(libs.vico.compose.m3)
    implementation(libs.mlkit.text.recognition.chinese)

    // JVM unit tests
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.turbine)
    testImplementation(libs.kotlinx.coroutines.test)

    // Instrumented tests
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.work.testing)
    androidTestImplementation(libs.hilt.android.testing)
}

abstract class VerifyStoreCompliantManifestTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    @TaskAction
    fun verify() {
        val file = mergedManifest.get().asFile
        val content = file.readText()
        val forbiddenTokens = listOf(
            "BIND_ACCESSIBILITY_SERVICE",
            "AccessibilityService",
            "RECEIVE_SMS",
            "READ_SMS",
            "SYSTEM_ALERT_WINDOW",
            "READ_MEDIA_IMAGES",
            "READ_EXTERNAL_STORAGE",
            "com.calicoledger.capture.privileged",
        )
        val violations = forbiddenTokens.filter { content.contains(it) }
        if (violations.isNotEmpty()) {
            throw GradleException(
                "storeCompliant merged AndroidManifest.xml contains forbidden privileged declarations: $violations",
            )
        }
    }
}

androidComponents {
    onVariants(selector().withFlavor("distribution" to "storeCompliant").withBuildType("debug")) { variant ->
        val verifyTask = tasks.register<VerifyStoreCompliantManifestTask>("verifyStoreCompliantManifest") {
            group = "verification"
            description = "Verifies storeCompliant merged manifest excludes privileged permissions and services."
            mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
        }
        tasks.named("check") {
            dependsOn(verifyTask)
        }
    }
}
