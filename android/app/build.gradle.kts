import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

// ---- Ad IDs -------------------------------------------------------------------------------
// -PadmobProperties=/some/file lets CI (or a trial build) point to a file outside the repo.
val admobFile = (findProperty("admobProperties") as String?)?.let(::File)
    ?: rootProject.file("admob.properties")
val admob = Properties().apply { if (admobFile.exists()) admobFile.inputStream().use(::load) }
fun admobId(key: String): String = admob.getProperty(key)?.trim().orEmpty()

// ---- Upload key (optional) ----------------------------------------------------------------
val keystoreFile = rootProject.file("keystore.properties")
val keystore = Properties().apply { if (keystoreFile.exists()) keystoreFile.inputStream().use(::load) }

android {
    namespace = "com.piotrgebski.stackandblast"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.piotrgebski.stackandblast"
        minSdk = 26
        // Tested on API 36. Raise to 37 only together with a test run on an Android 17 device.
        targetSdk = 36
        versionCode = 1
        versionName = "1.2.0"
    }

    signingConfigs {
        if (keystoreFile.exists()) {
            create("upload") {
                storeFile = rootProject.file(keystore.getProperty("storeFile"))
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Google's public test IDs: tapping real ads during development can get the account banned
            manifestPlaceholders["admobAppId"] = "ca-app-pub-3940256099942544~3347511713"
            buildConfigField("String", "REWARDED_AD_ID", "\"ca-app-pub-3940256099942544/5224354917\"")
            buildConfigField("String", "INTERSTITIAL_AD_ID", "\"ca-app-pub-3940256099942544/1033173712\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Empty values never reach a build: verifyReleaseAdIds stops it first
            manifestPlaceholders["admobAppId"] = admobId("admob.appId")
            buildConfigField("String", "REWARDED_AD_ID", "\"${admobId("admob.rewardedId")}\"")
            buildConfigField("String", "INTERSTITIAL_AD_ID", "\"${admobId("admob.interstitialId")}\"")
            // Without keystore.properties the release build stays unsigned
            signingConfig = signingConfigs.findByName("upload")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        generateLocaleConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "1500m"
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                // ./gradlew testDebugUnitTest -Pscreenshots=/some/folder writes pictures of the screens
                providers.gradleProperty("screenshots").orNull?.let { folder -> it.systemProperty("screenshots", folder) }
            }
        }
    }

    lint {
        abortOnError = true
        // These report newer versions on the day they appear, which would break an unchanged build
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
        // Style only: short helpers don't need the KTX wrappers, and the texts are worded so that
        // the numbers they really get (90 seconds, 50 XP, …) fit without plural forms
        disable += setOf("UseKtx", "PluralsCandidate")
    }
}

/** Stops a release build that would ship without ads, with test ads, or with the iOS app's ad units. */
abstract class VerifyAdIds : DefaultTask() {
    @get:Input abstract val source: Property<String>
    @get:Input abstract val ids: MapProperty<String, String>

    @TaskAction
    fun verify() {
        val problems = ids.get().mapNotNull { (key, value) ->
            val separator = if (key.endsWith("appId")) "~" else "/"
            when {
                value.isEmpty() -> "$key is missing"
                !Regex("ca-app-pub-\\d{16}$separator\\d{10}").matches(value) -> "$key is not a valid AdMob ID"
                value.contains("0000000000000000") -> "$key still has the example value"
                value.contains("3940256099942544") -> "$key is one of Google's test IDs"
                IOS_IDS.any(value::endsWith) -> "$key belongs to the iOS app; create an Android one"
                else -> null
            }
        }
        if (problems.isNotEmpty()) {
            throw GradleException(
                "Release builds need this app's own AdMob IDs.\n" +
                    problems.joinToString("\n") { "  - $it" } +
                    "\nCopy android/admob.properties.example to android/admob.properties and fill it in " +
                    "(looked in: ${source.get()})."
            )
        }
    }

    private companion object {
        val IOS_IDS = listOf("~7671478866", "/8805323485", "/9545196682")
    }
}

val verifyReleaseAdIds = tasks.register<VerifyAdIds>("verifyReleaseAdIds") {
    source.set(admobFile.path)
    ids.set(listOf("admob.appId", "admob.rewardedId", "admob.interstitialId").associateWith(::admobId))
}

/** Stops a release build whose leaderboards would silently lose every score: missing, invented or repeated IDs. */
abstract class VerifyGameIds : DefaultTask() {
    @get:InputFile abstract val file: RegularFileProperty

    @TaskAction
    fun verify() {
        val ids = Regex("<string name=\"(games_project_id|leaderboard_\\w+)\"[^>]*>([^<]*)<")
            .findAll(file.get().asFile.readText()).associate { it.groupValues[1] to it.groupValues[2] }
        val problems = ids.mapNotNull { (name, value) ->
            val valid = if (name == "games_project_id") Regex("\\d{9,}") else Regex("Cgk[\\w-]{10,}")
            if (valid.matches(value)) null else "$name is not an ID from Play Console: \"$value\""
        } + ids.values.groupBy { it }.filter { it.value.size > 1 }.keys.map { "$it is used more than once" }
        if (ids.size != 7 || problems.isNotEmpty()) {
            throw GradleException(
                "games.xml needs the project ID and six leaderboards (found ${ids.size} of 7).\n" +
                    problems.joinToString("\n") { "  - $it" }
            )
        }
    }
}

val verifyReleaseGameIds = tasks.register<VerifyGameIds>("verifyReleaseGameIds") {
    file.set(layout.projectDirectory.file("src/main/res/values/games.xml"))
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(verifyReleaseAdIds, verifyReleaseGameIds) }

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.core.ktx)
    implementation(libs.core.splashscreen)
    implementation(libs.work.runtime)
    implementation(libs.serialization.json)
    implementation(libs.coroutines.android)
    implementation(libs.play.services.ads)
    implementation(libs.ump)
    implementation(libs.play.review)
    implementation(libs.play.games)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
    testImplementation(libs.work.testing)
}
