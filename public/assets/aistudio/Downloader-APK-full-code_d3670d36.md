# Downloader-APK — الكود الكامل

عدد الملفات: 50

## الفهرس

1. `.github/workflows/build-apk.yml`
2. `.gitignore`
3. `app/build.gradle.kts`
4. `app/proguard-rules.pro`
5. `build.gradle.kts`
6. `gradle.properties`
7. `gradle/libs.versions.toml`
8. `gradle/wrapper/gradle-wrapper.properties`
9. `settings.gradle.kts`
10. `app/src/main/AndroidManifest.xml`
11. `app/src/main/java/com/clean/mediagrab/MainActivity.kt`
12. `app/src/main/java/com/clean/mediagrab/MediaGrabApp.kt`
13. `app/src/main/java/com/clean/mediagrab/core/FilenameSanitizer.kt`
14. `app/src/main/java/com/clean/mediagrab/core/FormatBuilder.kt`
15. `app/src/main/java/com/clean/mediagrab/core/MediaUrlParser.kt`
16. `app/src/main/java/com/clean/mediagrab/core/Models.kt`
17. `app/src/main/java/com/clean/mediagrab/core/YtDlpOutputParser.kt`
18. `app/src/main/java/com/clean/mediagrab/data/engine/MediaStoreSaver.kt`
19. `app/src/main/java/com/clean/mediagrab/data/engine/YtDlpEngine.kt`
20. `app/src/main/java/com/clean/mediagrab/data/local/AppDatabase.kt`
21. `app/src/main/java/com/clean/mediagrab/data/local/DownloadDao.kt`
22. `app/src/main/java/com/clean/mediagrab/data/local/DownloadEntity.kt`
23. `app/src/main/java/com/clean/mediagrab/data/local/SettingsStore.kt`
24. `app/src/main/java/com/clean/mediagrab/data/repository/DownloadRepository.kt`
25. `app/src/main/java/com/clean/mediagrab/service/DownloadForegroundService.kt`
26. `app/src/main/java/com/clean/mediagrab/ui/MediaGrabRoot.kt`
27. `app/src/main/java/com/clean/mediagrab/ui/MediaGrabViewModel.kt`
28. `app/src/main/java/com/clean/mediagrab/ui/components/CommonComponents.kt`
29. `app/src/main/java/com/clean/mediagrab/ui/components/QualityPickerSheet.kt`
30. `app/src/main/java/com/clean/mediagrab/ui/screens/BrowserScreen.kt`
31. `app/src/main/java/com/clean/mediagrab/ui/screens/DownloadsScreen.kt`
32. `app/src/main/java/com/clean/mediagrab/ui/screens/HomeScreen.kt`
33. `app/src/main/java/com/clean/mediagrab/ui/screens/PlayerScreen.kt`
34. `app/src/main/java/com/clean/mediagrab/ui/screens/SettingsScreen.kt`
35. `app/src/main/java/com/clean/mediagrab/ui/theme/Color.kt`
36. `app/src/main/java/com/clean/mediagrab/ui/theme/Theme.kt`
37. `app/src/main/java/com/clean/mediagrab/ui/theme/Type.kt`
38. `app/src/main/res/drawable/ic_launcher_background.xml`
39. `app/src/main/res/drawable/ic_launcher_foreground.xml`
40. `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`
41. `app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml`
42. `app/src/main/res/values-ar/strings.xml`
43. `app/src/main/res/values/strings.xml`
44. `app/src/main/res/values/themes.xml`
45. `app/src/main/res/xml/file_paths.xml`
46. `app/src/main/res/xml/locales_config.xml`
47. `app/src/test/java/com/clean/mediagrab/core/FilenameSanitizerTest.kt`
48. `app/src/test/java/com/clean/mediagrab/core/FormatBuilderTest.kt`
49. `app/src/test/java/com/clean/mediagrab/core/MediaUrlParserTest.kt`
50. `app/src/test/java/com/clean/mediagrab/core/YtDlpOutputParserTest.kt`

## 1. `.github/workflows/build-apk.yml`

```yaml
name: Build & Release Android APK

on:
  push:
    branches:
      - main
      - master
    tags:
      - "v*"
  pull_request:
    branches:
      - main
      - master
  workflow_dispatch:

permissions:
  contents: write

jobs:
  build:
    name: Test, Build (arm64-v8a), and Publish Release
    runs-on: ubuntu-latest

    steps:
      - name: Checkout repository (SHA-256 safe)
        env:
          GH_TOKEN: ${{ github.token }}
          REPO: ${{ github.repository }}
          FULL_REF: ${{ github.ref }}
        run: |
          BASIC_AUTH="$(printf 'x-access-token:%s' "$GH_TOKEN" | base64 -w 0)"
          echo "::add-mask::${BASIC_AUTH}"
          git init --object-format=sha256
          git remote add origin "https://github.com/${REPO}.git"
          git -c "http.https://github.com/.extraheader=AUTHORIZATION: basic ${BASIC_AUTH}" \
            fetch --depth 1 --no-tags origin "${FULL_REF}"
          git checkout --force FETCH_HEAD

      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: "17"

      - name: Setup Gradle 8.11.1 with caching
        uses: gradle/actions/setup-gradle@v4
        with:
          gradle-version: "8.11.1"
          cache-read-only: false

      - name: Run unit tests
        run: gradle testDebugUnitTest --stacktrace

      - name: Build debug APK (arm64-v8a)
        run: gradle assembleDebug --stacktrace

      - name: Prepare release asset
        id: asset
        run: |
          SRC="app/build/outputs/apk/debug/app-debug.apk"
          DEST="MediaGrab-arm64-v8a-debug.apk"
          cp "$SRC" "$DEST"
          ls -lh "$DEST"
          if [[ "${GITHUB_REF}" == refs/tags/* ]]; then
            echo "tag=${GITHUB_REF_NAME}" >> "$GITHUB_OUTPUT"
          else
            echo "tag=latest-debug" >> "$GITHUB_OUTPUT"
          fi

      - name: Publish APK directly to GitHub Release
        if: github.event_name != 'pull_request'
        uses: softprops/action-gh-release@v2
        with:
          tag_name: ${{ steps.asset.outputs.tag }}
          name: "MediaGrab (${{ steps.asset.outputs.tag }})"
          body: |
            Automated build of **MediaGrab** (`com.clean.mediagrab`, `arm64-v8a`).
            - Engine: `yt-dlp` + `FFmpeg` (`io.github.junkfood02.youtubedl-android:0.18.1`)
            - Commit: `${{ github.sha }}`
            - Unit tests passed before packaging.
          files: MediaGrab-arm64-v8a-debug.apk
          prerelease: ${{ !startsWith(github.ref, 'refs/tags/v') }}
          make_latest: ${{ startsWith(github.ref, 'refs/tags/v') && 'true' || 'false' }}
```

## 2. `.gitignore`

```
*.iml
.gradle/
/local.properties
/.idea/
.DS_Store
/build/
/app/build/
/captures/
.externalNativeBuild/
.cxx/
*.apk
*.aab
*.jks
*.keystore
```

## 3. `app/build.gradle.kts`

```kotlin
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.clean.mediagrab"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.clean.mediagrab"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Default to arm64-v8a for fast builds and modern devices.
        // To support older 32-bit devices later, add "armeabi-v7a" below.
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ""
            isDebuggable = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            // Required by youtubedl-android so bundled Python/FFmpeg/QuickJS binaries
            // are extracted into nativeLibraryDir and executable at runtime.
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        abortOnError = false
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)

    implementation(libs.coil.compose)

    // Real yt-dlp + FFmpeg Android engine (Maven Central)
    implementation(libs.youtubedl.android.library)
    implementation(libs.youtubedl.android.ffmpeg)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
```

## 4. `app/proguard-rules.pro`

```proguard
# Keep Room and Kotlinx Serialization models
-keepattributes *Annotation*
-keepclassmembers class * {
    @kotlinx.serialization.SerialName <fields>;
}

# Keep youtubedl-android classes and JNI entrypoints
-keep class com.yausername.** { *; }
-dontwarn com.yausername.**
```

## 5. `build.gradle.kts`

```kotlin
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}
```

## 6. `gradle.properties`

```properties
org.gradle.jvmargs=-Xmx3072m -Dfile.encoding=UTF-8
android.useAndroidX=true
kotlin.code.style=official
android.nonTransitiveRClass=true
org.gradle.caching=true
org.gradle.parallel=true
```

## 7. `gradle/libs.versions.toml`

```toml
[versions]
agp = "8.9.1"
kotlin = "2.1.0"
ksp = "2.1.0-1.0.29"
composeBom = "2025.04.01"
coreKtx = "1.16.0"
lifecycle = "2.8.7"
activityCompose = "1.10.1"
coroutines = "1.9.0"
serializationJson = "1.7.3"
room = "2.7.0"
media3 = "1.6.0"
coil = "2.7.0"
appcompat = "1.7.0"
documentfile = "1.0.1"
youtubedlAndroid = "0.18.1"
junit = "4.13.2"
turbine = "1.2.0"

[libraries]
androidx-core-ktx = { group = "androidx.core", name = "core-ktx", version.ref = "coreKtx" }
androidx-appcompat = { group = "androidx.appcompat", name = "appcompat", version.ref = "appcompat" }
androidx-documentfile = { group = "androidx.documentfile", name = "documentfile", version.ref = "documentfile" }
androidx-lifecycle-runtime-ktx = { group = "androidx.lifecycle", name = "lifecycle-runtime-ktx", version.ref = "lifecycle" }
androidx-lifecycle-viewmodel-compose = { group = "androidx.lifecycle", name = "lifecycle-viewmodel-compose", version.ref = "lifecycle" }
androidx-lifecycle-runtime-compose = { group = "androidx.lifecycle", name = "lifecycle-runtime-compose", version.ref = "lifecycle" }
androidx-activity-compose = { group = "androidx.activity", name = "activity-compose", version.ref = "activityCompose" }

androidx-compose-bom = { group = "androidx.compose", name = "compose-bom", version.ref = "composeBom" }
androidx-compose-ui = { group = "androidx.compose.ui", name = "ui" }
androidx-compose-ui-graphics = { group = "androidx.compose.ui", name = "ui-graphics" }
androidx-compose-ui-tooling = { group = "androidx.compose.ui", name = "ui-tooling" }
androidx-compose-ui-tooling-preview = { group = "androidx.compose.ui", name = "ui-tooling-preview" }
androidx-compose-material3 = { group = "androidx.compose.material3", name = "material3" }
androidx-compose-material-icons-extended = { group = "androidx.compose.material", name = "material-icons-extended" }

kotlinx-coroutines-android = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-android", version.ref = "coroutines" }
kotlinx-coroutines-test = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-test", version.ref = "coroutines" }
kotlinx-serialization-json = { group = "org.jetbrains.kotlinx", name = "kotlinx-serialization-json", version.ref = "serializationJson" }

androidx-room-runtime = { group = "androidx.room", name = "room-runtime", version.ref = "room" }
androidx-room-ktx = { group = "androidx.room", name = "room-ktx", version.ref = "room" }
androidx-room-compiler = { group = "androidx.room", name = "room-compiler", version.ref = "room" }

androidx-media3-exoplayer = { group = "androidx.media3", name = "media3-exoplayer", version.ref = "media3" }
androidx-media3-ui = { group = "androidx.media3", name = "media3-ui", version.ref = "media3" }

coil-compose = { group = "io.coil-kt", name = "coil-compose", version.ref = "coil" }

youtubedl-android-library = { group = "io.github.junkfood02.youtubedl-android", name = "library", version.ref = "youtubedlAndroid" }
youtubedl-android-ffmpeg = { group = "io.github.junkfood02.youtubedl-android", name = "ffmpeg", version.ref = "youtubedlAndroid" }

junit = { group = "junit", name = "junit", version.ref = "junit" }

[plugins]
android-application = { id = "com.android.application", version.ref = "agp" }
kotlin-android = { id = "org.jetbrains.kotlin.android", version.ref = "kotlin" }
kotlin-compose = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
kotlin-serialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
ksp = { id = "com.google.devtools.ksp", version.ref = "ksp" }
```

## 8. `gradle/wrapper/gradle-wrapper.properties`

```properties
distributionBase=GRADLE_USER_HOME
distributionPath=wrapper/dists
distributionUrl=https\://services.gradle.org/distributions/gradle-8.11.1-bin.zip
networkTimeout=10000
validateDistributionUrl=true
zipStoreBase=GRADLE_USER_HOME
zipStorePath=wrapper/dists
```

## 9. `settings.gradle.kts`

```kotlin
pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "MediaGrab"
include(":app")
```

## 10. `app/src/main/AndroidManifest.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools">

    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
    <uses-permission android:name="android.permission.WAKE_LOCK" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <uses-permission
        android:name="android.permission.WRITE_EXTERNAL_STORAGE"
        android:maxSdkVersion="28" />
    <uses-permission
        android:name="android.permission.READ_EXTERNAL_STORAGE"
        android:maxSdkVersion="32" />

    <application
        android:name=".MediaGrabApp"
        android:allowBackup="false"
        android:extractNativeLibs="true"
        android:icon="@mipmap/ic_launcher"
        android:label="@string/app_name"
        android:localeConfig="@xml/locales_config"
        android:roundIcon="@mipmap/ic_launcher_round"
        android:supportsRtl="true"
        android:theme="@style/Theme.MediaGrab"
        android:usesCleartextTraffic="false"
        tools:targetApi="35">

        <activity
            android:name=".MainActivity"
            android:configChanges="orientation|screenSize|screenLayout|keyboardHidden|locale|layoutDirection"
            android:exported="true"
            android:launchMode="singleTop"
            android:windowSoftInputMode="adjustResize">

            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>

            <intent-filter>
                <action android:name="android.intent.action.SEND" />
                <category android:name="android.intent.category.DEFAULT" />
                <data android:mimeType="text/plain" />
            </intent-filter>
        </activity>

        <service
            android:name=".service.DownloadForegroundService"
            android:exported="false"
            android:foregroundServiceType="dataSync" />

        <provider
            android:name="androidx.core.content.FileProvider"
            android:authorities="${applicationId}.fileprovider"
            android:exported="false"
            android:grantUriPermissions="true">
            <meta-data
                android:name="android.support.FILE_PROVIDER_PATHS"
                android:resource="@xml/file_paths" />
        </provider>

    </application>

</manifest>
```

## 11. `app/src/main/java/com/clean/mediagrab/MainActivity.kt`

```kotlin
package com.clean.mediagrab

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.os.LocaleListCompat
import com.clean.mediagrab.ui.MediaGrabRoot
import com.clean.mediagrab.ui.MediaGrabViewModel
import com.clean.mediagrab.ui.theme.MediaGrabTheme

class MainActivity : AppCompatActivity() {

    private val viewModel: MediaGrabViewModel by viewModels {
        MediaGrabViewModel.Factory(application as MediaGrabApp)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Apply saved language locale before rendering
        val savedLang = (application as MediaGrabApp).settings.language.value.tag
        val currentLocales = AppCompatDelegate.getApplicationLocales()
        if (currentLocales.isEmpty || currentLocales.toLanguageTags() != savedLang) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(savedLang))
        }

        handleIncomingIntent(intent)

        setContent {
            val themeMode by viewModel.themeMode.collectAsState()
            val language by viewModel.language.collectAsState()

            MediaGrabTheme(themeMode = themeMode, language = language) {
                MediaGrabRoot(
                    viewModel = viewModel,
                    onLanguageSelected = { newLang ->
                        viewModel.setLanguage(newLang)
                        AppCompatDelegate.setApplicationLocales(
                            LocaleListCompat.forLanguageTags(newLang.tag)
                        )
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!sharedText.isNullOrBlank()) {
                viewModel.onSharedTextReceived(sharedText)
            }
        }
    }
}
```

## 12. `app/src/main/java/com/clean/mediagrab/MediaGrabApp.kt`

```kotlin
package com.clean.mediagrab

import android.app.Application
import com.clean.mediagrab.data.engine.YtDlpEngine
import com.clean.mediagrab.data.local.AppDatabase
import com.clean.mediagrab.data.local.SettingsStore
import com.clean.mediagrab.data.repository.DownloadRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MediaGrabApp : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var engine: YtDlpEngine
        private set

    lateinit var database: AppDatabase
        private set

    lateinit var repository: DownloadRepository
        private set

    lateinit var settings: SettingsStore
        private set

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        engine = YtDlpEngine(this)
        database = AppDatabase.getInstance(this)
        repository = DownloadRepository(this, database.downloadDao(), engine)

        // Sync cookies flag with actual local file state
        settings.setHasCookies(engine.hasLocalCookies())

        // Warm up yt-dlp + FFmpeg off the main thread
        appScope.launch {
            engine.ensureInitialized()
        }
    }
}
```

## 13. `app/src/main/java/com/clean/mediagrab/core/FilenameSanitizer.kt`

```kotlin
package com.clean.mediagrab.core

/**
 * Sanitizes video/audio titles into safe cross-platform filenames while preserving Arabic and Latin text.
 */
object FilenameSanitizer {

    private val illegalCharsRegex = Regex("""[/\\:*?"<>|\u0000-\u001F\u007F]""")
    private val bidiControlCharsRegex = Regex("""[\u202A-\u202E\u2066-\u2069\u200E\u200F\uFEFF]""")
    private val whitespaceRegex = Regex("""\s+""")

    private val reservedWindowsNames = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    )

    fun sanitize(
        title: String?,
        fallbackId: String? = null,
        platform: MediaPlatform? = null,
        maxLength: Int = 96
    ): String {
        val raw = title.orEmpty()
        var cleaned = raw
            .replace(bidiControlCharsRegex, "")
            .replace(illegalCharsRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()
            .trim('.', ' ', '_', '-')

        if (cleaned.isEmpty()) {
            val safeId = fallbackId
                ?.replace(bidiControlCharsRegex, "")
                ?.replace(illegalCharsRegex, "")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            cleaned = when {
                platform != null && safeId != null -> "${platform.displayName.lowercase()}_$safeId"
                safeId != null -> safeId
                platform != null -> "${platform.displayName.lowercase()}_media"
                else -> "media"
            }
        }

        if (cleaned.uppercase() in reservedWindowsNames) {
            cleaned = "${cleaned}_media"
        }

        return truncateSafely(cleaned, maxLength).trim('.', ' ')
            .ifEmpty { "media" }
    }

    /**
     * Truncates without splitting UTF-16 surrogate pairs (emojis / astral symbols).
     */
    private fun truncateSafely(text: String, maxLength: Int): String {
        if (maxLength <= 0) return ""
        if (text.length <= maxLength) return text
        var end = maxLength
        if (Character.isHighSurrogate(text[end - 1])) {
            end -= 1
        }
        return text.substring(0, end)
    }
}
```

## 14. `app/src/main/java/com/clean/mediagrab/core/FormatBuilder.kt`

```kotlin
package com.clean.mediagrab.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Builds real MediaMetadata and selectable FormatOption lists from raw `yt-dlp --dump-json` output.
 * Never invents fake resolutions or sizes.
 */
object FormatBuilder {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val supportedVideoHeights = listOf(2160, 1440, 1080, 720, 480, 360)

    fun parseMetadata(rawOutput: String, sourceUrl: String, platform: MediaPlatform): MediaMetadata {
        val jsonText = extractJsonObject(rawOutput)
            ?: throw IllegalArgumentException("yt-dlp did not return valid metadata JSON.")

        val root = json.parseToJsonElement(jsonText).jsonObject
        val id = root.string("id").orEmpty().ifBlank { "media" }
        val title = root.string("title")?.takeIf { it.isNotBlank() }
            ?: root.string("fulltitle")?.takeIf { it.isNotBlank() }
            ?: root.string("description")?.lineSequence()?.firstOrNull()?.take(80)?.takeIf { it.isNotBlank() }
            ?: id
        val uploader = root.string("channel")
            ?: root.string("uploader")
            ?: root.string("creator")
        val durationSeconds = root.double("duration")?.toLong()
        val thumbnailUrl = root.string("thumbnail")
        val isPlaylist = root.string("_type") == "playlist"

        val hasSubtitles = hasNonEmptyObject(root["subtitles"]) || hasNonEmptyObject(root["automatic_captions"])
        val formatsArray = root["formats"] as? JsonArray ?: JsonArray(emptyList())

        val formats = buildFormatOptions(formatsArray, isPlaylist)
        return MediaMetadata(
            id = id,
            sourceUrl = sourceUrl,
            platform = platform,
            title = title.trim(),
            uploader = uploader?.trim()?.takeIf { it.isNotEmpty() },
            durationSeconds = durationSeconds,
            thumbnailUrl = thumbnailUrl,
            hasSubtitles = hasSubtitles,
            isPlaylist = isPlaylist,
            formats = formats
        )
    }

    internal fun buildFormatOptions(formatsArray: JsonArray, isPlaylist: Boolean = false): List<FormatOption> {
        val parsedFormats = formatsArray.mapNotNull { it as? JsonObject }.map { obj ->
            RawFormat(
                formatId = obj.string("format_id"),
                ext = obj.string("ext")?.lowercase(),
                vcodec = obj.string("vcodec"),
                acodec = obj.string("acodec"),
                height = obj.int("height"),
                tbr = obj.double("tbr"),
                filesize = obj.long("filesize") ?: obj.long("filesize_approx"),
                hasDrm = obj.boolean("has_drm") == true
            )
        }.filterNot { it.hasDrm }

        val videoStreams = parsedFormats.filter { it.hasVideo }
        val audioOnlyStreams = parsedFormats.filter { it.hasAudio && !it.hasVideo }
        val bestAudio = audioOnlyStreams.maxByOrNull { it.filesize ?: 0L }
            ?: parsedFormats.filter { it.hasAudio }.maxByOrNull { it.tbr ?: 0.0 }

        val options = mutableListOf<FormatOption>()

        if (isPlaylist) {
            options.add(
                FormatOption(
                    id = "video_best",
                    label = "Best available (MP4)",
                    badge = "BEST",
                    kind = FormatKind.VIDEO,
                    extension = "mp4",
                    ytDlpFormatSelector = "bestvideo+bestaudio/best",
                    requiresFfmpegMerge = true
                )
            )
            options.add(
                FormatOption(
                    id = "video_1080",
                    label = "Up to 1080p (MP4)",
                    badge = "1080p",
                    kind = FormatKind.VIDEO,
                    extension = "mp4",
                    height = 1080,
                    ytDlpFormatSelector = "bestvideo[height<=1080]+bestaudio/best[height<=1080]/best",
                    requiresFfmpegMerge = true
                )
            )
            options.add(
                FormatOption(
                    id = "video_720",
                    label = "Up to 720p (MP4)",
                    badge = "720p",
                    kind = FormatKind.VIDEO,
                    extension = "mp4",
                    height = 720,
                    ytDlpFormatSelector = "bestvideo[height<=720]+bestaudio/best[height<=720]/best",
                    requiresFfmpegMerge = true
                )
            )
            options.add(
                FormatOption(
                    id = "audio_m4a",
                    label = "Audio only (M4A)",
                    badge = "M4A",
                    kind = FormatKind.AUDIO,
                    extension = "m4a",
                    ytDlpFormatSelector = "bestaudio/best",
                    audioCodec = "m4a",
                    requiresFfmpegMerge = true
                )
            )
            options.add(
                FormatOption(
                    id = "audio_mp3",
                    label = "Audio only (MP3)",
                    badge = "MP3",
                    kind = FormatKind.AUDIO,
                    extension = "mp3",
                    ytDlpFormatSelector = "bestaudio/best",
                    audioCodec = "mp3",
                    requiresFfmpegMerge = true
                )
            )
            return options
        }

        // Best video option based on highest real reported stream
        val topVideo = videoStreams.maxWithOrNull(
            compareBy<RawFormat> { it.height ?: 0 }.thenBy { it.tbr ?: 0.0 }
        )
        if (topVideo != null) {
            val topSize = combineSizes(topVideo, bestAudio)
            val topBadge = when {
                (topVideo.height ?: 0) >= 2160 -> "4K"
                (topVideo.height ?: 0) >= 1440 -> "1440p"
                (topVideo.height ?: 0) >= 1080 -> "1080p"
                (topVideo.height ?: 0) >= 720 -> "HD"
                (topVideo.height ?: 0) > 0 -> "${topVideo.height}p"
                else -> "BEST"
            }
            options.add(
                FormatOption(
                    id = "video_best",
                    label = if (topVideo.height != null) "Best (${topVideo.height}p MP4)" else "Best (MP4)",
                    badge = topBadge,
                    kind = FormatKind.VIDEO,
                    extension = "mp4",
                    height = topVideo.height,
                    estimatedBytes = topSize,
                    ytDlpFormatSelector = "bestvideo[ext=mp4]+bestaudio[ext=m4a]/bestvideo+bestaudio/best",
                    requiresFfmpegMerge = !topVideo.hasAudio
                )
            )

            // Add only resolution tiers actually reported in the metadata JSON
            val availableHeights = videoStreams.mapNotNull { it.height }.toSet()
            for (tier in supportedVideoHeights) {
                val matching = videoStreams
                    .filter { it.height == tier }
                    .maxWithOrNull(compareBy<RawFormat> { it.ext == "mp4" }.thenBy { it.tbr ?: 0.0 })
                if (matching != null && tier in availableHeights) {
                    val estBytes = combineSizes(matching, bestAudio)
                    val tierBadge = when {
                        tier >= 2160 -> "4K"
                        tier == 720 -> "HD"
                        else -> "${tier}p"
                    }
                    options.add(
                        FormatOption(
                            id = "video_$tier",
                            label = "${tier}p (MP4)",
                            badge = tierBadge,
                            kind = FormatKind.VIDEO,
                            extension = "mp4",
                            height = tier,
                            estimatedBytes = estBytes,
                            ytDlpFormatSelector = "bestvideo[height<=$tier][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=$tier]+bestaudio/best[height<=$tier]/best",
                            requiresFfmpegMerge = !matching.hasAudio
                        )
                    )
                }
            }
        }

        // Audio extraction options (via FFmpeg) when audio is available
        if (bestAudio != null || videoStreams.any { it.hasAudio }) {
            val audioSize = bestAudio?.filesize
            options.add(
                FormatOption(
                    id = "audio_m4a",
                    label = "Audio only (M4A)",
                    badge = "M4A",
                    kind = FormatKind.AUDIO,
                    extension = "m4a",
                    estimatedBytes = audioSize,
                    ytDlpFormatSelector = "bestaudio[ext=m4a]/bestaudio/best",
                    audioCodec = "m4a",
                    requiresFfmpegMerge = true
                )
            )
            options.add(
                FormatOption(
                    id = "audio_mp3",
                    label = "Audio only (MP3)",
                    badge = "MP3",
                    kind = FormatKind.AUDIO,
                    extension = "mp3",
                    estimatedBytes = audioSize,
                    ytDlpFormatSelector = "bestaudio/best",
                    audioCodec = "mp3",
                    requiresFfmpegMerge = true
                )
            )
        }

        return options
    }

    private fun combineSizes(video: RawFormat, audio: RawFormat?): Long? {
        val vSize = video.filesize ?: return null
        if (video.hasAudio) return vSize
        val aSize = audio?.filesize ?: 0L
        return vSize + aSize
    }

    private fun extractJsonObject(raw: String): String? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start == -1 || end <= start) return null
        return raw.substring(start, end + 1)
    }

    private fun hasNonEmptyObject(element: kotlinx.serialization.json.JsonElement?): Boolean {
        val obj = element as? JsonObject ?: return false
        return obj.isNotEmpty()
    }

    private fun JsonObject.string(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        this[key]?.jsonPrimitive?.intOrNull

    private fun JsonObject.long(key: String): Long? =
        this[key]?.jsonPrimitive?.longOrNull

    private fun JsonObject.double(key: String): Double? =
        this[key]?.jsonPrimitive?.doubleOrNull

    private fun JsonObject.boolean(key: String): Boolean? =
        this[key]?.jsonPrimitive?.booleanOrNull

    private data class RawFormat(
        val formatId: String?,
        val ext: String?,
        val vcodec: String?,
        val acodec: String?,
        val height: Int?,
        val tbr: Double?,
        val filesize: Long?,
        val hasDrm: Boolean
    ) {
        val hasVideo: Boolean
            get() = !vcodec.isNullOrBlank() && !vcodec.equals("none", ignoreCase = true)
        val hasAudio: Boolean
            get() = !acodec.isNullOrBlank() && !acodec.equals("none", ignoreCase = true)
    }
}
```

## 15. `app/src/main/java/com/clean/mediagrab/core/MediaUrlParser.kt`

```kotlin
package com.clean.mediagrab.core

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Pure Kotlin URL extractor and validator for YouTube and Facebook public media links.
 * Handles messy ACTION_SEND share captions containing surrounding text, emojis, or punctuation.
 */
object MediaUrlParser {

    private val urlRegex = Regex(
        """https?://[^\s<>"'`]+""",
        setOf(RegexOption.IGNORE_CASE)
    )

    private val bareDomainRegex = Regex(
        """\b((?:www\.|m\.|web\.|music\.)?(?:youtube\.com|youtu\.be|facebook\.com|fb\.watch)/[^\s<>"'`]+)""",
        setOf(RegexOption.IGNORE_CASE)
    )

    private val trailingPunctuation = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '>', '"', '\'', '،', '؛')

    private val youtubeHosts = setOf(
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "music.youtube.com",
        "youtube-nocookie.com",
        "www.youtube-nocookie.com"
    )

    private val facebookHosts = setOf(
        "facebook.com",
        "www.facebook.com",
        "m.facebook.com",
        "web.facebook.com",
        "mbasic.facebook.com",
        "touch.facebook.com"
    )

    /**
     * Extracts the first supported YouTube or Facebook media URL from arbitrary text.
     */
    fun parse(input: String?): ParsedMediaUrl? {
        if (input.isNullOrBlank()) return null

        val candidates = mutableListOf<String>()
        urlRegex.findAll(input).forEach { candidates.add(cleanCandidate(it.value)) }
        if (candidates.isEmpty()) {
            bareDomainRegex.findAll(input).forEach {
                candidates.add("https://" + cleanCandidate(it.groupValues[1]))
            }
        }

        for (candidate in candidates) {
            val parsed = parseSingleUrl(candidate)
            if (parsed != null) return parsed
        }
        return null
    }

    /**
     * Returns true if the input contains a valid YouTube or Facebook media URL.
     */
    fun isSupported(input: String?): Boolean = parse(input) != null

    /**
     * Strips playlist parameters when the user chooses single-video mode.
     */
    fun stripPlaylistParams(url: String): String {
        val uri = runCatching { URI(url) }.getOrNull() ?: return url
        val query = uri.rawQuery ?: return url
        val filtered = query.split('&')
            .filter { part ->
                val key = part.substringBefore('=').lowercase()
                key != "list" && key != "index" && key != "start_radio"
            }
        val rebuiltQuery = if (filtered.isEmpty()) null else filtered.joinToString("&")
        return URI(uri.scheme, uri.authority, uri.path, rebuiltQuery, null).toString()
    }

    private fun cleanCandidate(raw: String): String {
        var s = raw.trim()
        while (s.isNotEmpty() && s.last() in trailingPunctuation) {
            s = s.dropLast(1)
        }
        return s
    }

    private fun parseSingleUrl(rawUrl: String): ParsedMediaUrl? {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null

        val host = uri.host?.lowercase() ?: return null
        val path = uri.path ?: ""
        val queryMap = parseQuery(uri.rawQuery)

        // Unwrap Facebook redirect links (l.facebook.com/l.php?u=...)
        if (host == "l.facebook.com" || host == "lm.facebook.com") {
            val target = queryMap["u"] ?: return null
            return parseSingleUrl(target)
        }

        return when {
            host == "youtu.be" -> parseYouTubeShort(rawUrl, path, queryMap)
            host in youtubeHosts -> parseYouTube(rawUrl, host, path, queryMap)
            host == "fb.watch" || host == "www.fb.watch" -> parseFbWatch(rawUrl, path)
            host in facebookHosts -> parseFacebook(rawUrl, path, queryMap)
            else -> null
        }
    }

    private fun parseYouTubeShort(rawUrl: String, path: String, query: Map<String, String>): ParsedMediaUrl? {
        val id = path.trim('/').split('/').firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val hasPlaylist = !query["list"].isNullOrBlank()
        return ParsedMediaUrl(
            normalizedUrl = normalizeHttps(rawUrl),
            platform = MediaPlatform.YOUTUBE,
            mediaId = id,
            isPlaylistUrl = hasPlaylist,
            hasSingleVideoInPlaylist = hasPlaylist
        )
    }

    private fun parseYouTube(
        rawUrl: String,
        host: String,
        path: String,
        query: Map<String, String>
    ): ParsedMediaUrl? {
        val segments = path.trim('/').split('/').filter { it.isNotBlank() }
        val normalized = normalizeHttps(rawUrl)
        val hasListParam = !query["list"].isNullOrBlank()

        if (segments.isEmpty()) return null

        return when (segments[0].lowercase()) {
            "watch" -> {
                val videoId = query["v"]?.takeIf { it.isNotBlank() } ?: return null
                ParsedMediaUrl(
                    normalizedUrl = normalized,
                    platform = MediaPlatform.YOUTUBE,
                    mediaId = videoId,
                    isPlaylistUrl = hasListParam,
                    hasSingleVideoInPlaylist = hasListParam
                )
            }
            "shorts", "live", "embed" -> {
                val videoId = segments.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
                ParsedMediaUrl(
                    normalizedUrl = normalized,
                    platform = MediaPlatform.YOUTUBE,
                    mediaId = videoId,
                    isPlaylistUrl = hasListParam,
                    hasSingleVideoInPlaylist = hasListParam
                )
            }
            "playlist" -> {
                val listId = query["list"]?.takeIf { it.isNotBlank() } ?: return null
                ParsedMediaUrl(
                    normalizedUrl = normalized,
                    platform = MediaPlatform.YOUTUBE,
                    mediaId = listId,
                    isPlaylistUrl = true,
                    hasSingleVideoInPlaylist = false
                )
            }
            else -> {
                if (host == "music.youtube.com" && query["v"] != null) {
                    ParsedMediaUrl(
                        normalizedUrl = normalized,
                        platform = MediaPlatform.YOUTUBE,
                        mediaId = query["v"],
                        isPlaylistUrl = hasListParam,
                        hasSingleVideoInPlaylist = hasListParam
                    )
                } else {
                    null
                }
            }
        }
    }

    private fun parseFbWatch(rawUrl: String, path: String): ParsedMediaUrl? {
        val id = path.trim('/').split('/').firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
        return ParsedMediaUrl(
            normalizedUrl = normalizeHttps(rawUrl),
            platform = MediaPlatform.FACEBOOK,
            mediaId = id
        )
    }

    private fun parseFacebook(rawUrl: String, path: String, query: Map<String, String>): ParsedMediaUrl? {
        val segments = path.trim('/').split('/').filter { it.isNotBlank() }
        val normalized = normalizeHttps(rawUrl)

        if (segments.isEmpty()) return null
        val first = segments[0].lowercase()

        // /watch/?v=123 or /watch/live/?v=123
        if (first == "watch") {
            val videoId = query["v"]?.takeIf { it.isNotBlank() } ?: return null
            return ParsedMediaUrl(normalized, MediaPlatform.FACEBOOK, mediaId = videoId)
        }

        // /reel/123 or /reels/123
        if (first == "reel" || first == "reels") {
            val reelId = segments.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
            return ParsedMediaUrl(normalized, MediaPlatform.FACEBOOK, mediaId = reelId)
        }

        // /share/v/xxx, /share/r/xxx, /share/xxx
        if (first == "share") {
            val second = segments.getOrNull(1)?.lowercase() ?: return null
            return if (second == "v" || second == "r") {
                val shareId = segments.getOrNull(2)?.takeIf { it.isNotBlank() } ?: return null
                ParsedMediaUrl(normalized, MediaPlatform.FACEBOOK, mediaId = shareId)
            } else {
                // Only accept /share/<id> when not /share/p/ (photo/post without video indicator)
                if (second == "p") null
                else ParsedMediaUrl(normalized, MediaPlatform.FACEBOOK, mediaId = segments[1])
            }
        }

        // /<user_or_page>/videos/<id> or /<user>/videos/<title>/<id>
        val videosIndex = segments.indexOfFirst { it.equals("videos", ignoreCase = true) }
        if (videosIndex != -1 && videosIndex < segments.lastIndex) {
            val videoId = segments.lastOrNull { it.all(Char::isDigit) }
                ?: segments.getOrNull(videosIndex + 1)
            return ParsedMediaUrl(normalized, MediaPlatform.FACEBOOK, mediaId = videoId)
        }

        // /story.php or /video.php with v= query param
        if ((first == "video.php" || first == "story.php") && !query["v"].isNullOrBlank()) {
            return ParsedMediaUrl(normalized, MediaPlatform.FACEBOOK, mediaId = query["v"])
        }

        return null
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val result = mutableMapOf<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isBlank()) continue
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            val value = if (idx >= 0) pair.substring(idx + 1) else ""
            val decodedKey = runCatching { URLDecoder.decode(key, StandardCharsets.UTF_8.name()) }.getOrDefault(key)
            val decodedVal = runCatching { URLDecoder.decode(value, StandardCharsets.UTF_8.name()) }.getOrDefault(value)
            result[decodedKey.lowercase()] = decodedVal
        }
        return result
    }

    private fun normalizeHttps(url: String): String {
        return if (url.startsWith("http://", ignoreCase = true)) {
            "https://" + url.substring(7)
        } else {
            url
        }
    }
}
```

## 16. `app/src/main/java/com/clean/mediagrab/core/Models.kt`

```kotlin
package com.clean.mediagrab.core

enum class MediaPlatform(val displayName: String) {
    YOUTUBE("YouTube"),
    FACEBOOK("Facebook")
}

data class ParsedMediaUrl(
    val normalizedUrl: String,
    val platform: MediaPlatform,
    val mediaId: String? = null,
    val isPlaylistUrl: Boolean = false,
    val hasSingleVideoInPlaylist: Boolean = false
)

enum class DownloadStatus {
    QUEUED,
    RUNNING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELED
}

enum class DownloadPhase {
    QUEUED,
    PREPARING,
    DOWNLOADING_VIDEO,
    DOWNLOADING_AUDIO,
    MERGING,
    SAVING,
    COMPLETED,
    PAUSED,
    CANCELED,
    FAILED
}

enum class ThemeMode {
    LIGHT,
    DARK,
    AMOLED
}

enum class AppLanguage(val tag: String) {
    ENGLISH("en"),
    ARABIC("ar")
}

enum class DefaultQuality(val key: String) {
    ASK("ask"),
    BEST("best"),
    P1080("1080"),
    P720("720"),
    AUDIO_M4A("audio_m4a")
}

enum class FormatKind {
    VIDEO,
    AUDIO
}

data class FormatOption(
    val id: String,
    val label: String,
    val badge: String,
    val kind: FormatKind,
    val extension: String,
    val height: Int? = null,
    val estimatedBytes: Long? = null,
    val ytDlpFormatSelector: String,
    val audioCodec: String? = null,
    val requiresFfmpegMerge: Boolean = false
)

data class MediaMetadata(
    val id: String,
    val sourceUrl: String,
    val platform: MediaPlatform,
    val title: String,
    val uploader: String?,
    val durationSeconds: Long?,
    val thumbnailUrl: String?,
    val hasSubtitles: Boolean,
    val isPlaylist: Boolean = false,
    val formats: List<FormatOption>
)

data class YtDlpProgressEvent(
    val percent: Float? = null,
    val speedText: String? = null,
    val etaText: String? = null,
    val phase: DownloadPhase? = null,
    val errorMessage: String? = null,
    val rawLine: String = ""
)

sealed class YtDlpUpdateResult {
    data class Updated(val version: String?) : YtDlpUpdateResult()
    data class AlreadyUpToDate(val version: String?) : YtDlpUpdateResult()
    data class Error(val message: String) : YtDlpUpdateResult()
}

object Formatting {
    fun formatBytes(bytes: Long?): String {
        if (bytes == null || bytes <= 0L) return ""
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(java.util.Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(java.util.Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(java.util.Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatDuration(seconds: Long?): String {
        if (seconds == null || seconds <= 0L) return ""
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) {
            String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(java.util.Locale.US, "%d:%02d", m, s)
        }
    }
}
```

## 17. `app/src/main/java/com/clean/mediagrab/core/YtDlpOutputParser.kt`

```kotlin
package com.clean.mediagrab.core

/**
 * Parses real stdout/stderr lines from yt-dlp into structured progress, phase, and error events.
 */
object YtDlpOutputParser {

    private val progressRegex = Regex(
        """\[download]\s+(\d+(?:\.\d+)?)%\s+of\s+~?\s*([^\s]+)(?:\s+at\s+([^\s]+))?(?:\s+ETA\s+([^\s]+))?"""
    )

    private val destinationRegex = Regex("""\[download]\s+Destination:\s+(.+)""")
    private val alreadyDownloadedRegex = Regex("""\[download]\s+(.+?)\s+has already been downloaded""")

    private val audioFormatHintRegex = Regex("""\.f(139|140|141|249|250|251|599|600)\b|\.(m4a|mp3|opus|ogg|aac|wav|flac)$""", RegexOption.IGNORE_CASE)

    fun parseLine(line: String, isAudioOnlyJob: Boolean = false): YtDlpProgressEvent {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return YtDlpProgressEvent(rawLine = line)

        // Error line
        if (trimmed.startsWith("ERROR:", ignoreCase = true)) {
            return YtDlpProgressEvent(
                phase = DownloadPhase.FAILED,
                errorMessage = humanizeError(trimmed),
                rawLine = line
            )
        }

        // FFmpeg merging / post-processing stages
        if (trimmed.startsWith("[Merger]") ||
            trimmed.startsWith("[ExtractAudio]") ||
            trimmed.startsWith("[EmbedThumbnail]") ||
            trimmed.startsWith("[Metadata]") ||
            trimmed.startsWith("[ffmpeg]", ignoreCase = true) ||
            trimmed.startsWith("[VideoRemuxer]") ||
            trimmed.startsWith("[VideoConvertor]")
        ) {
            return YtDlpProgressEvent(
                percent = 100f,
                phase = DownloadPhase.MERGING,
                rawLine = line
            )
        }

        // Destination indicates whether yt-dlp is fetching video or audio stream
        destinationRegex.find(trimmed)?.let { match ->
            val path = match.groupValues[1]
            val phase = if (isAudioOnlyJob || audioFormatHintRegex.containsMatchIn(path)) {
                DownloadPhase.DOWNLOADING_AUDIO
            } else {
                DownloadPhase.DOWNLOADING_VIDEO
            }
            return YtDlpProgressEvent(phase = phase, rawLine = line)
        }

        // Already downloaded stream
        alreadyDownloadedRegex.find(trimmed)?.let {
            return YtDlpProgressEvent(
                percent = 100f,
                phase = if (isAudioOnlyJob) DownloadPhase.MERGING else DownloadPhase.DOWNLOADING_VIDEO,
                rawLine = line
            )
        }

        // Standard percentage progress line
        progressRegex.find(trimmed)?.let { match ->
            val percent = match.groupValues[1].toFloatOrNull()?.coerceIn(0f, 100f)
            val speed = match.groupValues.getOrNull(3)?.takeIf { it.isNotBlank() && it != "Unknown" }
            val eta = match.groupValues.getOrNull(4)?.takeIf { it.isNotBlank() && it != "Unknown" }
            return YtDlpProgressEvent(
                percent = percent,
                speedText = speed,
                etaText = eta,
                rawLine = line
            )
        }

        return YtDlpProgressEvent(rawLine = line)
    }

    /**
     * Converts raw yt-dlp error messages into honest, readable explanations for users.
     */
    fun humanizeError(rawError: String): String {
        val cleaned = rawError
            .replace(Regex("""^ERROR:\s*""", RegexOption.IGNORE_CASE), "")
            .trim()
        val lower = cleaned.lowercase()

        return when {
            "private video" in lower || "this video is private" in lower ->
                "This video is private and cannot be downloaded without authorized local access."
            "drm" in lower || "widevine" in lower || "encrypted" in lower ->
                "This media is DRM-protected and cannot be downloaded."
            "video unavailable" in lower || "has been removed" in lower || "does not exist" in lower || "404" in lower ->
                "This video is unavailable or has been deleted."
            "sign in to confirm you're not a bot" in lower || "confirm your age" in lower || "login required" in lower || "cookies" in lower ->
                "The site requested sign-in or a bot check. Try importing a local cookies.txt file in Settings."
            "429" in lower || "too many requests" in lower || "rate limit" in lower ->
                "Rate-limited by the server (HTTP 429). Please wait and try again later."
            "geo" in lower || "not available in your country" in lower ->
                "This video is not available in your region."
            "unable to resolve host" in lower || "network is unreachable" in lower || "timed out" in lower || "connection" in lower ->
                "Network error while contacting the media server. Check your connection and retry."
            "no video formats" in lower || "cannot parse data" in lower || "unsupported url" in lower ->
                "No downloadable public media was found at this link. Updating yt-dlp in Settings may help."
            cleaned.isBlank() ->
                "Download failed due to an unknown extraction error."
            else -> cleaned.take(280)
        }
    }
}
```

## 18. `app/src/main/java/com/clean/mediagrab/data/engine/MediaStoreSaver.kt`

```kotlin
package com.clean.mediagrab.data.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * Saves completed downloads into MediaStore (Movies/MediaGrab or Music/MediaGrab)
 * so they appear immediately in the Gallery and Music apps.
 */
object MediaStoreSaver {

    private const val FOLDER_NAME = "MediaGrab"

    fun saveToLibrary(
        context: Context,
        sourceFile: File,
        displayNameWithoutExt: String,
        mimeType: String,
        isAudio: Boolean
    ): Uri {
        val ext = sourceFile.extension.lowercase().ifBlank { if (isAudio) "m4a" else "mp4" }
        val finalDisplayName = "$displayNameWithoutExt.$ext"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val collection = if (isAudio) {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val relativePath = if (isAudio) {
                "${Environment.DIRECTORY_MUSIC}/$FOLDER_NAME"
            } else {
                "${Environment.DIRECTORY_MOVIES}/$FOLDER_NAME"
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, finalDisplayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val uri = resolver.insert(collection, values)
                ?: throw IllegalStateException("Could not create MediaStore entry for $finalDisplayName.")

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                } ?: throw IllegalStateException("Could not open MediaStore output stream.")

                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
                return uri
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            val rootDir = Environment.getExternalStoragePublicDirectory(
                if (isAudio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
            )
            val appDir = File(rootDir, FOLDER_NAME)
            if (!appDir.exists()) appDir.mkdirs()
            var target = File(appDir, finalDisplayName)
            var index = 1
            while (target.exists()) {
                target = File(appDir, "${displayNameWithoutExt}_$index.$ext")
                index++
            }
            sourceFile.copyTo(target, overwrite = true)
            return Uri.fromFile(target)
        }
    }

    fun deleteFromLibrary(context: Context, uriString: String?): Boolean {
        if (uriString.isNullOrBlank()) return false
        return runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "content") {
                context.contentResolver.delete(uri, null, null) > 0
            } else if (uri.scheme == "file" && uri.path != null) {
                File(uri.path!!).delete()
            } else {
                false
            }
        }.getOrDefault(false)
    }

    fun renameInLibrary(context: Context, uriString: String?, newBaseName: String): Boolean {
        if (uriString.isNullOrBlank()) return false
        return runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "content" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, newBaseName)
                }
                context.contentResolver.update(uri, values, null, null) > 0
            } else if (uri.scheme == "file" && uri.path != null) {
                val file = File(uri.path!!)
                val target = File(file.parentFile, "$newBaseName.${file.extension}")
                file.renameTo(target)
            } else {
                false
            }
        }.getOrDefault(false)
    }
}
```

## 19. `app/src/main/java/com/clean/mediagrab/data/engine/YtDlpEngine.kt`

```kotlin
package com.clean.mediagrab.data.engine

import android.content.Context
import com.clean.mediagrab.core.DownloadPhase
import com.clean.mediagrab.core.FormatBuilder
import com.clean.mediagrab.core.FormatKind
import com.clean.mediagrab.core.MediaMetadata
import com.clean.mediagrab.core.MediaPlatform
import com.clean.mediagrab.core.MediaUrlParser
import com.clean.mediagrab.core.YtDlpOutputParser
import com.clean.mediagrab.core.YtDlpProgressEvent
import com.clean.mediagrab.core.YtDlpUpdateResult
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

class YtDlpEngine(private val appContext: Context) {

    private val initMutex = Mutex()

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _initError = MutableStateFlow<String?>(null)
    val initError: StateFlow<String?> = _initError.asStateFlow()

    private val _installedVersion = MutableStateFlow<String?>(null)
    val installedVersion: StateFlow<String?> = _installedVersion.asStateFlow()

    val cookiesFile: File
        get() = File(appContext.filesDir, "cookies/cookies.txt")

    suspend fun ensureInitialized(): Result<Unit> = initMutex.withLock {
        if (_isReady.value) return Result.success(Unit)
        withContext(Dispatchers.IO) {
            runCatching {
                YoutubeDL.getInstance().init(appContext)
                FFmpeg.getInstance().init(appContext)
                _installedVersion.value = runCatching {
                    YoutubeDL.getInstance().version(appContext)
                }.getOrNull()
                _initError.value = null
                _isReady.value = true
            }.onFailure { err ->
                _initError.value = err.message ?: "Failed to initialize yt-dlp engine."
            }
        }
    }

    suspend fun updateEngine(): YtDlpUpdateResult = withContext(Dispatchers.IO) {
        val initResult = ensureInitialized()
        if (initResult.isFailure) {
            return@withContext YtDlpUpdateResult.Error(
                initResult.exceptionOrNull()?.message ?: "Engine initialization failed."
            )
        }
        runCatching {
            val status = YoutubeDL.getInstance().updateYoutubeDL(
                appContext,
                YoutubeDL.UpdateChannel.STABLE
            )
            val version = runCatching { YoutubeDL.getInstance().version(appContext) }.getOrNull()
            _installedVersion.value = version
            when (status) {
                YoutubeDL.UpdateStatus.DONE -> YtDlpUpdateResult.Updated(version)
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> YtDlpUpdateResult.AlreadyUpToDate(version)
                else -> YtDlpUpdateResult.AlreadyUpToDate(version)
            }
        }.getOrElse { err ->
            YtDlpUpdateResult.Error(err.message ?: "Unable to update yt-dlp.")
        }
    }

    suspend fun fetchMetadata(
        url: String,
        platform: MediaPlatform,
        playlistMode: Boolean
    ): Result<MediaMetadata> = withContext(Dispatchers.IO) {
        val initResult = ensureInitialized()
        if (initResult.isFailure) {
            return@withContext Result.failure(
                initResult.exceptionOrNull() ?: IllegalStateException("Engine not initialized.")
            )
        }

        val effectiveUrl = if (!playlistMode && platform == MediaPlatform.YOUTUBE) {
            MediaUrlParser.stripPlaylistParams(url)
        } else {
            url
        }

        runCatching {
            val request = YoutubeDLRequest(effectiveUrl)
            applyCommonOptions(request, platform)
            request.addOption("--dump-json")
            request.addOption("--no-warnings")
            request.addOption("--no-download")
            if (playlistMode) {
                request.addOption("--flat-playlist")
                request.addOption("--dump-single-json")
            } else {
                request.addOption("--no-playlist")
            }

            val response = YoutubeDL.getInstance().execute(request)
            val output = response.out
            if (output.isBlank()) {
                val errLine = response.err.ifBlank { "No metadata returned by yt-dlp." }
                throw IllegalStateException(YtDlpOutputParser.humanizeError(errLine))
            }
            FormatBuilder.parseMetadata(output, effectiveUrl, platform)
        }.recoverCatching { err ->
            throw IllegalStateException(
                YtDlpOutputParser.humanizeError(err.message ?: "Failed to fetch metadata.")
            )
        }
    }

    data class DownloadRequestSpec(
        val jobId: Long,
        val processId: String,
        val url: String,
        val platform: MediaPlatform,
        val outputBaseName: String,
        val formatSelector: String,
        val formatKind: FormatKind,
        val targetExtension: String,
        val embedThumbnailAndMetadata: Boolean,
        val downloadSubtitles: Boolean,
        val playlistMode: Boolean
    )

    data class DownloadExecutionResult(
        val outputFile: File,
        val mimeType: String,
        val sizeBytes: Long
    )

    suspend fun download(
        spec: DownloadRequestSpec,
        onProgress: (YtDlpProgressEvent) -> Unit
    ): DownloadExecutionResult = withContext(Dispatchers.IO) {
        ensureInitialized().getOrThrow()

        val stagingDir = jobStagingDir(spec.jobId)
        if (!stagingDir.exists()) stagingDir.mkdirs()

        val outputTemplate = File(stagingDir, "${spec.outputBaseName}.%(ext)s").absolutePath
        val isAudio = spec.formatKind == FormatKind.AUDIO

        val request = YoutubeDLRequest(spec.url)
        applyCommonOptions(request, spec.platform)
        request.addOption("-f", spec.formatSelector)
        request.addOption("-o", outputTemplate)
        request.addOption("--continue")
        request.addOption("--newline")
        request.addOption("--no-mtime")
        request.addOption("--no-colors")
        request.addOption("--retries", "3")
        request.addOption("--fragment-retries", "3")
        request.addOption("--restrict-filenames")
        if (!spec.playlistMode) {
            request.addOption("--no-playlist")
        }

        if (isAudio) {
            request.addOption("--extract-audio")
            request.addOption("--audio-format", spec.targetExtension.lowercase())
            request.addOption("--audio-quality", "0")
        } else {
            request.addOption("--merge-output-format", "mp4")
        }

        if (spec.embedThumbnailAndMetadata) {
            request.addOption("--embed-thumbnail")
            request.addOption("--embed-metadata")
        }

        if (spec.downloadSubtitles) {
            request.addOption("--write-subs")
            request.addOption("--write-auto-subs")
            request.addOption("--sub-langs", "en,ar")
            request.addOption("--convert-subs", "srt")
        }

        var lastErrorLine: String? = null
        try {
            onProgress(YtDlpProgressEvent(percent = 0f, phase = DownloadPhase.PREPARING))
            YoutubeDL.getInstance().execute(request, spec.processId) { progress, etaInSeconds, line ->
                val parsed = YtDlpOutputParser.parseLine(line, isAudioOnlyJob = isAudio)
                if (parsed.errorMessage != null) {
                    lastErrorLine = parsed.errorMessage
                }
                val mergedEvent = parsed.copy(
                    percent = parsed.percent ?: if (progress >= 0f) progress.coerceIn(0f, 100f) else null,
                    etaText = parsed.etaText ?: if (etaInSeconds > 0L) formatEta(etaInSeconds) else null
                )
                onProgress(mergedEvent)
            }
        } catch (e: YoutubeDL.CanceledException) {
            throw e
        } catch (e: YoutubeDLException) {
            val message = lastErrorLine ?: YtDlpOutputParser.humanizeError(e.message ?: "Download failed.")
            throw IllegalStateException(message, e)
        }

        val finalFile = findOutputMediaFile(stagingDir, isAudio)
            ?: throw IllegalStateException(
                lastErrorLine ?: "Download finished, but no playable media file was produced."
            )

        // Guard against silently saving HTML error pages or empty files
        if (finalFile.length() < 512L) {
            throw IllegalStateException("Downloaded file is empty or invalid.")
        }
        val header = finalFile.inputStream().use { stream ->
            val buf = ByteArray(64)
            val read = stream.read(buf)
            if (read > 0) String(buf, 0, read, Charsets.UTF_8).trim().lowercase() else ""
        }
        if (header.startsWith("<!doctype html") || header.startsWith("<html")) {
            finalFile.delete()
            throw IllegalStateException("The server returned an HTML page instead of media (possible login or bot check).")
        }

        val mimeType = when (finalFile.extension.lowercase()) {
            "mp4" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> if (isAudio) "audio/webm" else "video/webm"
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "opus" -> "audio/opus"
            else -> if (isAudio) "audio/*" else "video/mp4"
        }

        DownloadExecutionResult(
            outputFile = finalFile,
            mimeType = mimeType,
            sizeBytes = finalFile.length()
        )
    }

    fun cancelProcess(processId: String) {
        runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
    }

    fun jobStagingDir(jobId: Long): File =
        File(appContext.filesDir, "staging/job_$jobId")

    fun cleanupStagingDir(jobId: Long) {
        runCatching {
            val dir = jobStagingDir(jobId)
            if (dir.exists()) dir.deleteRecursively()
        }
    }

    fun hasLocalCookies(): Boolean = cookiesFile.exists() && cookiesFile.length() > 0L

    fun clearLocalCookies() {
        runCatching {
            if (cookiesFile.exists()) cookiesFile.delete()
        }
    }

    private fun applyCommonOptions(request: YoutubeDLRequest, platform: MediaPlatform) {
        // Attach QuickJS runtime explicitly only if bundled in nativeLibraryDir
        val qjsBinary = File(appContext.applicationInfo.nativeLibraryDir, "libqjs.so")
        if (qjsBinary.exists() && qjsBinary.canExecute()) {
            request.addOption("--js-runtimes", "quickjs:${qjsBinary.absolutePath}")
        }

        // Optional local-only cookies.txt (never sent anywhere except requested media domain)
        if (hasLocalCookies()) {
            request.addOption("--cookies", cookiesFile.absolutePath)
        }

        if (platform == MediaPlatform.YOUTUBE) {
            request.addOption("--socket-timeout", "20")
        } else {
            request.addOption("--socket-timeout", "25")
        }
    }

    private fun findOutputMediaFile(dir: File, isAudio: Boolean): File? {
        val preferredExts = if (isAudio) {
            setOf("m4a", "mp3", "opus", "ogg", "wav", "flac")
        } else {
            setOf("mp4", "mkv", "webm", "mov")
        }
        val candidates = dir.listFiles().orEmpty().filter { file ->
            file.isFile &&
                !file.name.endsWith(".part") &&
                !file.name.endsWith(".ytdl") &&
                !file.name.endsWith(".temp") &&
                file.extension.lowercase() in preferredExts
        }
        return candidates.maxByOrNull { it.length() }
    }

    private fun formatEta(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) {
            String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(java.util.Locale.US, "%02d:%02d", m, s)
        }
    }
}
```

## 20. `app/src/main/java/com/clean/mediagrab/data/local/AppDatabase.kt`

```kotlin
package com.clean.mediagrab.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [DownloadEntity::class],
    version = 1,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "mediagrab.db"
                ).build().also { instance = it }
            }
        }
    }
}
```

## 21. `app/src/main/java/com/clean/mediagrab/data/local/DownloadDao.kt`

```kotlin
package com.clean.mediagrab.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE status = :status ORDER BY createdAt ASC LIMIT 1")
    suspend fun getNextByStatus(status: String): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DownloadEntity): Long

    @Update
    suspend fun update(entity: DownloadEntity)

    @Delete
    suspend fun delete(entity: DownloadEntity)

    @Query(
        """
        UPDATE downloads
        SET status = :status, phase = :phase, progress = :progress,
            speedText = :speedText, etaText = :etaText, updatedAt = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateProgress(
        id: Long,
        status: String,
        phase: String,
        progress: Float,
        speedText: String?,
        etaText: String?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE downloads
        SET status = :status, phase = :phase, errorReason = :errorReason,
            speedText = NULL, etaText = NULL, updatedAt = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateStatusAndError(
        id: Long,
        status: String,
        phase: String,
        errorReason: String?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE downloads
        SET status = :status, phase = :phase, progress = 100,
            outputUri = :outputUri, mimeType = :mimeType, sizeBytes = :sizeBytes,
            speedText = NULL, etaText = NULL, errorReason = NULL, updatedAt = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun markCompleted(
        id: Long,
        status: String,
        phase: String,
        outputUri: String,
        mimeType: String,
        sizeBytes: Long,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE downloads SET title = :newTitle, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateTitle(id: Long, newTitle: String, updatedAt: Long = System.currentTimeMillis())
}
```

## 22. `app/src/main/java/com/clean/mediagrab/data/local/DownloadEntity.kt`

```kotlin
package com.clean.mediagrab.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.clean.mediagrab.core.DownloadPhase
import com.clean.mediagrab.core.DownloadStatus
import com.clean.mediagrab.core.FormatKind
import com.clean.mediagrab.core.MediaPlatform

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val url: String,
    val platform: String = MediaPlatform.YOUTUBE.name,
    val title: String,
    val uploader: String? = null,
    val thumbnailUrl: String? = null,
    val formatLabel: String,
    val qualityBadge: String,
    val formatKind: String = FormatKind.VIDEO.name,
    val formatSelector: String,
    val targetExtension: String,
    val embedThumbnailAndMetadata: Boolean = true,
    val downloadSubtitles: Boolean = false,
    val playlistMode: Boolean = false,
    val status: String = DownloadStatus.QUEUED.name,
    val phase: String = DownloadPhase.QUEUED.name,
    val progress: Float = 0f,
    val speedText: String? = null,
    val etaText: String? = null,
    val sizeBytes: Long? = null,
    val outputUri: String? = null,
    val mimeType: String? = null,
    val errorReason: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val platformEnum: MediaPlatform
        get() = runCatching { MediaPlatform.valueOf(platform) }.getOrDefault(MediaPlatform.YOUTUBE)

    val statusEnum: DownloadStatus
        get() = runCatching { DownloadStatus.valueOf(status) }.getOrDefault(DownloadStatus.QUEUED)

    val phaseEnum: DownloadPhase
        get() = runCatching { DownloadPhase.valueOf(phase) }.getOrDefault(DownloadPhase.QUEUED)

    val formatKindEnum: FormatKind
        get() = runCatching { FormatKind.valueOf(formatKind) }.getOrDefault(FormatKind.VIDEO)

    val isAudio: Boolean
        get() = formatKindEnum == FormatKind.AUDIO
}
```

## 23. `app/src/main/java/com/clean/mediagrab/data/local/SettingsStore.kt`

```kotlin
package com.clean.mediagrab.data.local

import android.content.Context
import com.clean.mediagrab.core.AppLanguage
import com.clean.mediagrab.core.DefaultQuality
import com.clean.mediagrab.core.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("mediagrab_prefs", Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(loadTheme())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _language = MutableStateFlow(loadLanguage())
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val _defaultQuality = MutableStateFlow(loadDefaultQuality())
    val defaultQuality: StateFlow<DefaultQuality> = _defaultQuality.asStateFlow()

    private val _wifiOnly = MutableStateFlow(prefs.getBoolean(KEY_WIFI_ONLY, false))
    val wifiOnly: StateFlow<Boolean> = _wifiOnly.asStateFlow()

    private val _playlistMode = MutableStateFlow(prefs.getBoolean(KEY_PLAYLIST_MODE, false))
    val playlistMode: StateFlow<Boolean> = _playlistMode.asStateFlow()

    private val _hasCookies = MutableStateFlow(prefs.getBoolean(KEY_HAS_COOKIES, false))
    val hasCookies: StateFlow<Boolean> = _hasCookies.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.name).apply()
        _themeMode.value = mode
    }

    fun setLanguage(lang: AppLanguage) {
        prefs.edit().putString(KEY_LANG, lang.tag).apply()
        _language.value = lang
    }

    fun setDefaultQuality(quality: DefaultQuality) {
        prefs.edit().putString(KEY_QUALITY, quality.key).apply()
        _defaultQuality.value = quality
    }

    fun setWifiOnly(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY, enabled).apply()
        _wifiOnly.value = enabled
    }

    fun setPlaylistMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PLAYLIST_MODE, enabled).apply()
        _playlistMode.value = enabled
    }

    fun setHasCookies(imported: Boolean) {
        prefs.edit().putBoolean(KEY_HAS_COOKIES, imported).apply()
        _hasCookies.value = imported
    }

    private fun loadTheme(): ThemeMode {
        val raw = prefs.getString(KEY_THEME, ThemeMode.DARK.name)
        return runCatching { ThemeMode.valueOf(raw ?: ThemeMode.DARK.name) }
            .getOrDefault(ThemeMode.DARK)
    }

    private fun loadLanguage(): AppLanguage {
        val raw = prefs.getString(KEY_LANG, AppLanguage.ENGLISH.tag)
        return if (raw == AppLanguage.ARABIC.tag) AppLanguage.ARABIC else AppLanguage.ENGLISH
    }

    private fun loadDefaultQuality(): DefaultQuality {
        val raw = prefs.getString(KEY_QUALITY, DefaultQuality.ASK.key)
        return DefaultQuality.entries.firstOrNull { it.key == raw } ?: DefaultQuality.ASK
    }

    companion object {
        private const val KEY_THEME = "theme_mode"
        private const val KEY_LANG = "app_language"
        private const val KEY_QUALITY = "default_quality"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_PLAYLIST_MODE = "playlist_mode"
        private const val KEY_HAS_COOKIES = "has_cookies"
    }
}
```

## 24. `app/src/main/java/com/clean/mediagrab/data/repository/DownloadRepository.kt`

```kotlin
package com.clean.mediagrab.data.repository

import android.content.Context
import com.clean.mediagrab.core.DownloadPhase
import com.clean.mediagrab.core.DownloadStatus
import com.clean.mediagrab.core.FilenameSanitizer
import com.clean.mediagrab.core.FormatOption
import com.clean.mediagrab.core.MediaMetadata
import com.clean.mediagrab.data.engine.MediaStoreSaver
import com.clean.mediagrab.data.engine.YtDlpEngine
import com.clean.mediagrab.data.local.DownloadDao
import com.clean.mediagrab.data.local.DownloadEntity
import kotlinx.coroutines.flow.Flow

class DownloadRepository(
    private val context: Context,
    private val dao: DownloadDao,
    private val engine: YtDlpEngine
) {

    fun observeDownloads(): Flow<List<DownloadEntity>> = dao.observeAll()

    suspend fun getById(id: Long): DownloadEntity? = dao.getById(id)

    suspend fun getNextQueued(): DownloadEntity? =
        dao.getNextByStatus(DownloadStatus.QUEUED.name)

    suspend fun enqueueDownload(
        metadata: MediaMetadata,
        format: FormatOption,
        embedThumbnailAndMetadata: Boolean,
        downloadSubtitles: Boolean,
        playlistMode: Boolean
    ): Long {
        val cleanTitle = FilenameSanitizer.sanitize(
            title = metadata.title,
            fallbackId = metadata.id,
            platform = metadata.platform
        )
        val entity = DownloadEntity(
            url = metadata.sourceUrl,
            platform = metadata.platform.name,
            title = cleanTitle,
            uploader = metadata.uploader,
            thumbnailUrl = metadata.thumbnailUrl,
            formatLabel = format.label,
            qualityBadge = format.badge,
            formatKind = format.kind.name,
            formatSelector = format.ytDlpFormatSelector,
            targetExtension = format.extension,
            embedThumbnailAndMetadata = embedThumbnailAndMetadata,
            downloadSubtitles = downloadSubtitles && metadata.hasSubtitles,
            playlistMode = playlistMode,
            status = DownloadStatus.QUEUED.name,
            phase = DownloadPhase.QUEUED.name,
            sizeBytes = format.estimatedBytes
        )
        return dao.insert(entity)
    }

    suspend fun markQueued(id: Long) {
        dao.updateStatusAndError(
            id = id,
            status = DownloadStatus.QUEUED.name,
            phase = DownloadPhase.QUEUED.name,
            errorReason = null
        )
    }

    suspend fun markPaused(id: Long) {
        dao.updateStatusAndError(
            id = id,
            status = DownloadStatus.PAUSED.name,
            phase = DownloadPhase.PAUSED.name,
            errorReason = null
        )
    }

    suspend fun markCanceled(id: Long) {
        engine.cleanupStagingDir(id)
        dao.updateStatusAndError(
            id = id,
            status = DownloadStatus.CANCELED.name,
            phase = DownloadPhase.CANCELED.name,
            errorReason = null
        )
    }

    suspend fun markFailed(id: Long, reason: String) {
        dao.updateStatusAndError(
            id = id,
            status = DownloadStatus.FAILED.name,
            phase = DownloadPhase.FAILED.name,
            errorReason = reason
        )
    }

    suspend fun updateProgress(
        id: Long,
        phase: DownloadPhase,
        progress: Float,
        speedText: String?,
        etaText: String?
    ) {
        dao.updateProgress(
            id = id,
            status = DownloadStatus.RUNNING.name,
            phase = phase.name,
            progress = progress,
            speedText = speedText,
            etaText = etaText
        )
    }

    suspend fun markCompleted(
        id: Long,
        outputUri: String,
        mimeType: String,
        sizeBytes: Long
    ) {
        dao.markCompleted(
            id = id,
            status = DownloadStatus.COMPLETED.name,
            phase = DownloadPhase.COMPLETED.name,
            outputUri = outputUri,
            mimeType = mimeType,
            sizeBytes = sizeBytes
        )
    }

    suspend fun renameDownload(entity: DownloadEntity, newTitleInput: String) {
        val sanitized = FilenameSanitizer.sanitize(
            title = newTitleInput,
            fallbackId = entity.id.toString(),
            platform = entity.platformEnum
        )
        if (!entity.outputUri.isNullOrBlank()) {
            MediaStoreSaver.renameInLibrary(
                context = context,
                uriString = entity.outputUri,
                newBaseName = "$sanitized.${entity.targetExtension}"
            )
        }
        dao.updateTitle(entity.id, sanitized)
    }

    suspend fun deleteDownload(entity: DownloadEntity, deleteFile: Boolean) {
        engine.cleanupStagingDir(entity.id)
        if (deleteFile && !entity.outputUri.isNullOrBlank()) {
            MediaStoreSaver.deleteFromLibrary(context, entity.outputUri)
        }
        dao.delete(entity)
    }
}
```

## 25. `app/src/main/java/com/clean/mediagrab/service/DownloadForegroundService.kt`

```kotlin
package com.clean.mediagrab.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.clean.mediagrab.MainActivity
import com.clean.mediagrab.MediaGrabApp
import com.clean.mediagrab.R
import com.clean.mediagrab.core.DownloadPhase
import com.clean.mediagrab.core.DownloadStatus
import com.clean.mediagrab.core.FilenameSanitizer
import com.clean.mediagrab.data.engine.MediaStoreSaver
import com.clean.mediagrab.data.engine.YtDlpEngine
import com.clean.mediagrab.data.local.DownloadEntity
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class DownloadForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var workerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var activeJobId: Long? = null

    @Volatile
    private var activeProcessId: String? = null

    // Tracks whether an interruption was user-initiated Pause vs Cancel
    private val pendingControl = ConcurrentHashMap<Long, ControlAction>()

    private enum class ControlAction { PAUSE, CANCEL }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as MediaGrabApp
        when (intent?.action) {
            ACTION_PAUSE -> {
                val jobId = intent.getLongExtra(EXTRA_JOB_ID, -1L)
                if (jobId > 0L) {
                    pendingControl[jobId] = ControlAction.PAUSE
                    if (activeJobId == jobId) {
                        activeProcessId?.let { app.engine.cancelProcess(it) }
                    } else {
                        scope.launch { app.repository.markPaused(jobId) }
                    }
                }
            }
            ACTION_CANCEL -> {
                val jobId = intent.getLongExtra(EXTRA_JOB_ID, -1L)
                if (jobId > 0L) {
                    pendingControl[jobId] = ControlAction.CANCEL
                    if (activeJobId == jobId) {
                        activeProcessId?.let { app.engine.cancelProcess(it) }
                    } else {
                        scope.launch { app.repository.markCanceled(jobId) }
                    }
                }
            }
            ACTION_ENQUEUE, ACTION_RESUME -> {
                val jobId = intent.getLongExtra(EXTRA_JOB_ID, -1L)
                if (jobId > 0L && intent.action == ACTION_RESUME) {
                    scope.launch {
                        app.repository.markQueued(jobId)
                        startWorkerIfIdle()
                    }
                } else {
                    startWorkerIfIdle()
                }
            }
            else -> startWorkerIfIdle()
        }
        return START_NOT_STICKY
    }

    private fun startWorkerIfIdle() {
        if (workerJob?.isActive == true) return
        promoteToForeground(buildProgressNotification("Preparing download queue…", 0, true, null))
        acquireWakeLock()

        workerJob = scope.launch {
            val app = application as MediaGrabApp
            try {
                while (true) {
                    val next = app.repository.getNextQueued() ?: break
                    runJob(app, next)
                }
            } finally {
                releaseWakeLock()
                activeJobId = null
                activeProcessId = null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private suspend fun runJob(app: MediaGrabApp, entity: DownloadEntity) {
        val jobId = entity.id
        val processId = "job_${jobId}_${System.currentTimeMillis()}"
        activeJobId = jobId
        activeProcessId = processId
        pendingControl.remove(jobId)

        var currentPhase = DownloadPhase.PREPARING
        var lastProgress = entity.progress
        var lastUpdateTime = 0L

        app.repository.updateProgress(
            id = jobId,
            phase = DownloadPhase.PREPARING,
            progress = lastProgress,
            speedText = null,
            etaText = null
        )

        val safeBaseName = FilenameSanitizer.sanitize(
            title = entity.title,
            fallbackId = jobId.toString(),
            platform = entity.platformEnum
        )

        val spec = YtDlpEngine.DownloadRequestSpec(
            jobId = jobId,
            processId = processId,
            url = entity.url,
            platform = entity.platformEnum,
            outputBaseName = safeBaseName,
            formatSelector = entity.formatSelector,
            formatKind = entity.formatKindEnum,
            targetExtension = entity.targetExtension,
            embedThumbnailAndMetadata = entity.embedThumbnailAndMetadata,
            downloadSubtitles = entity.downloadSubtitles,
            playlistMode = entity.playlistMode
        )

        try {
            val result = app.engine.download(spec) { event ->
                event.phase?.let { currentPhase = it }
                event.percent?.let { lastProgress = it }

                val now = System.currentTimeMillis()
                val shouldThrottle = event.phase == null && (now - lastUpdateTime) < 350L
                if (!shouldThrottle) {
                    lastUpdateTime = now
                    scope.launch {
                        app.repository.updateProgress(
                            id = jobId,
                            phase = currentPhase,
                            progress = lastProgress,
                            speedText = event.speedText,
                            etaText = event.etaText
                        )
                    }
                    val statusText = buildPhaseText(currentPhase, event.speedText, event.etaText)
                    val notification = buildProgressNotification(
                        title = entity.title,
                        progress = lastProgress.toInt(),
                        indeterminate = currentPhase == DownloadPhase.PREPARING || currentPhase == DownloadPhase.MERGING,
                        jobId = jobId,
                        contentText = statusText
                    )
                    notify(NOTIFICATION_ID, notification)
                }
            }

            // Save to MediaStore so Gallery / Music apps see it immediately
            app.repository.updateProgress(jobId, DownloadPhase.SAVING, 100f, null, null)
            val savedUri = MediaStoreSaver.saveToLibrary(
                context = this@DownloadForegroundService,
                sourceFile = result.outputFile,
                displayNameWithoutExt = safeBaseName,
                mimeType = result.mimeType,
                isAudio = entity.isAudio
            )

            app.engine.cleanupStagingDir(jobId)
            app.repository.markCompleted(
                id = jobId,
                outputUri = savedUri.toString(),
                mimeType = result.mimeType,
                sizeBytes = result.sizeBytes
            )
            postCompletionNotification(entity.title, true, null, jobId)
        } catch (e: YoutubeDL.CanceledException) {
            when (pendingControl.remove(jobId)) {
                ControlAction.PAUSE -> app.repository.markPaused(jobId)
                ControlAction.CANCEL -> app.repository.markCanceled(jobId)
                null -> app.repository.markPaused(jobId)
            }
        } catch (e: Exception) {
            val ctrl = pendingControl.remove(jobId)
            if (ctrl == ControlAction.PAUSE) {
                app.repository.markPaused(jobId)
            } else if (ctrl == ControlAction.CANCEL) {
                app.repository.markCanceled(jobId)
            } else {
                val message = e.message?.takeIf { it.isNotBlank() } ?: "Download failed."
                app.repository.markFailed(jobId, message)
                postCompletionNotification(entity.title, false, message, jobId)
            }
        } finally {
            if (activeJobId == jobId) {
                activeJobId = null
                activeProcessId = null
            }
        }
    }

    private fun buildPhaseText(phase: DownloadPhase, speed: String?, eta: String?): String {
        val base = when (phase) {
            DownloadPhase.QUEUED -> getString(R.string.phase_queued)
            DownloadPhase.PREPARING -> getString(R.string.phase_preparing)
            DownloadPhase.DOWNLOADING_VIDEO -> getString(R.string.phase_downloading_video)
            DownloadPhase.DOWNLOADING_AUDIO -> getString(R.string.phase_downloading_audio)
            DownloadPhase.MERGING -> getString(R.string.phase_merging)
            DownloadPhase.SAVING -> getString(R.string.phase_saving)
            DownloadPhase.COMPLETED -> getString(R.string.phase_completed)
            DownloadPhase.PAUSED -> getString(R.string.phase_paused)
            DownloadPhase.CANCELED -> getString(R.string.phase_canceled)
            DownloadPhase.FAILED -> getString(R.string.phase_failed)
        }
        val extras = listOfNotNull(speed, eta?.let { "ETA $it" }).joinToString(" • ")
        return if (extras.isNotEmpty()) "$base • $extras" else base
    }

    private fun promoteToForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildProgressNotification(
        title: String,
        progress: Int,
        indeterminate: Boolean,
        jobId: Long?,
        contentText: String? = null
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(contentText ?: getString(R.string.phase_preparing))
            .setContentIntent(openIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, progress.coerceIn(0, 100), indeterminate)

        if (jobId != null) {
            val pauseIntent = PendingIntent.getService(
                this,
                (jobId * 2).toInt(),
                Intent(this, DownloadForegroundService::class.java).apply {
                    action = ACTION_PAUSE
                    putExtra(EXTRA_JOB_ID, jobId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val cancelIntent = PendingIntent.getService(
                this,
                (jobId * 2 + 1).toInt(),
                Intent(this, DownloadForegroundService::class.java).apply {
                    action = ACTION_CANCEL
                    putExtra(EXTRA_JOB_ID, jobId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, getString(R.string.action_pause), pauseIntent)
            builder.addAction(0, getString(R.string.action_cancel), cancelIntent)
        }

        return builder.build()
    }

    private fun postCompletionNotification(title: String, success: Boolean, error: String?, jobId: Long) {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(
                if (success) android.R.drawable.stat_sys_download_done
                else android.R.drawable.stat_notify_error
            )
            .setContentTitle(title)
            .setContentText(
                if (success) getString(R.string.phase_completed)
                else (error ?: getString(R.string.phase_failed))
            )
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .build()
        notify((2000 + jobId).toInt(), notification)
    }

    private fun notify(id: Int, notification: Notification) {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        mgr.notify(id, notification)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
            }
            mgr.createNotificationChannel(channel)
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MediaGrab::DownloadLock")
            .apply { acquire(30 * 60 * 1000L) }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    override fun onDestroy() {
        releaseWakeLock()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "mediagrab_downloads"
        const val NOTIFICATION_ID = 1001

        const val ACTION_ENQUEUE = "com.clean.mediagrab.action.ENQUEUE"
        const val ACTION_PAUSE = "com.clean.mediagrab.action.PAUSE"
        const val ACTION_RESUME = "com.clean.mediagrab.action.RESUME"
        const val ACTION_CANCEL = "com.clean.mediagrab.action.CANCEL"
        const val EXTRA_JOB_ID = "extra_job_id"

        fun enqueue(context: Context) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_ENQUEUE
            }
            startServiceCompat(context, intent)
        }

        fun pause(context: Context, jobId: Long) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_PAUSE
                putExtra(EXTRA_JOB_ID, jobId)
            }
            context.startService(intent)
        }

        fun resume(context: Context, jobId: Long) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_RESUME
                putExtra(EXTRA_JOB_ID, jobId)
            }
            startServiceCompat(context, intent)
        }

        fun cancel(context: Context, jobId: Long) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_CANCEL
                putExtra(EXTRA_JOB_ID, jobId)
            }
            context.startService(intent)
        }

        private fun startServiceCompat(context: Context, intent: Intent) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
```

## 26. `app/src/main/java/com/clean/mediagrab/ui/MediaGrabRoot.kt`

```kotlin
package com.clean.mediagrab.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.clean.mediagrab.R
import com.clean.mediagrab.core.AppLanguage
import com.clean.mediagrab.ui.components.QualityPickerSheet
import com.clean.mediagrab.ui.screens.BrowserScreen
import com.clean.mediagrab.ui.screens.DownloadsScreen
import com.clean.mediagrab.ui.screens.HomeScreen
import com.clean.mediagrab.ui.screens.PlayerScreen
import com.clean.mediagrab.ui.screens.SettingsScreen

@Composable
fun MediaGrabRoot(
    viewModel: MediaGrabViewModel,
    onLanguageSelected: (AppLanguage) -> Unit
) {
    val context = LocalContext.current
    val snackHostState = remember { SnackbarHostState() }

    val currentTab by viewModel.currentTab.collectAsState()
    val urlInput by viewModel.urlInput.collectAsState()
    val isFetching by viewModel.isFetching.collectAsState()
    val fetchError by viewModel.fetchError.collectAsState()
    val engineReady by viewModel.engineReady.collectAsState()
    val engineInitError by viewModel.engineInitError.collectAsState()
    val installedVersion by viewModel.installedVersion.collectAsState()
    val playlistMode by viewModel.playlistMode.collectAsState()
    val clipboardSuggestion by viewModel.clipboardSuggestion.collectAsState()
    val playlistPrompt by viewModel.playlistPrompt.collectAsState()
    val activeMetadata by viewModel.activeMetadata.collectAsState()
    val downloads by viewModel.downloads.collectAsState()
    val defaultQuality by viewModel.defaultQuality.collectAsState()
    val wifiOnly by viewModel.wifiOnly.collectAsState()
    val isUpdatingEngine by viewModel.isUpdatingEngine.collectAsState()
    val engineUpdateStatus by viewModel.engineUpdateStatus.collectAsState()
    val hasCookies by viewModel.hasCookies.collectAsState()
    val themeMode by viewModel.themeMode.collectAsState()
    val language by viewModel.language.collectAsState()
    val playingItem by viewModel.playingItem.collectAsState()

    // Android 13+ POST_NOTIFICATIONS permission flow
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* handled gracefully even if denied */ }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.snackMessages.collect { msg ->
            snackHostState.showSnackbar(msg)
        }
    }

    // Full-screen Media3 player overlay
    playingItem?.let { item ->
        PlayerScreen(
            item = item,
            onClose = viewModel::closePlayer
        )
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackHostState) },
        bottomBar = {
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp
                ) {
                    val itemColors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    NavigationBarItem(
                        selected = currentTab == NavDestination.HOME,
                        onClick = { viewModel.selectTab(NavDestination.HOME) },
                        icon = { Icon(Icons.Outlined.Home, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_home)) },
                        colors = itemColors
                    )
                    NavigationBarItem(
                        selected = currentTab == NavDestination.BROWSER,
                        onClick = { viewModel.selectTab(NavDestination.BROWSER) },
                        icon = { Icon(Icons.Outlined.Language, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_browser)) },
                        colors = itemColors
                    )
                    NavigationBarItem(
                        selected = currentTab == NavDestination.DOWNLOADS,
                        onClick = { viewModel.selectTab(NavDestination.DOWNLOADS) },
                        icon = { Icon(Icons.Outlined.Download, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_downloads)) },
                        colors = itemColors
                    )
                    NavigationBarItem(
                        selected = currentTab == NavDestination.SETTINGS,
                        onClick = { viewModel.selectTab(NavDestination.SETTINGS) },
                        icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_settings)) },
                        colors = itemColors
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (currentTab) {
                NavDestination.HOME -> HomeScreen(
                    urlInput = urlInput,
                    isFetching = isFetching,
                    fetchError = fetchError,
                    engineReady = engineReady,
                    engineInitError = engineInitError,
                    playlistMode = playlistMode,
                    clipboardSuggestion = clipboardSuggestion,
                    playlistPrompt = playlistPrompt,
                    onUrlChange = viewModel::updateUrlInput,
                    onClear = viewModel::clearUrlInput,
                    onFetch = { viewModel.fetchFromInput() },
                    onPlaylistModeChange = viewModel::setPlaylistMode,
                    onCheckClipboard = viewModel::checkClipboardText,
                    onAcceptClipboard = viewModel::acceptClipboardSuggestion,
                    onDismissClipboard = viewModel::dismissClipboardSuggestion,
                    onResolvePlaylist = viewModel::resolvePlaylistPrompt,
                    onDismissPlaylist = viewModel::dismissPlaylistPrompt
                )

                NavDestination.BROWSER -> BrowserScreen(
                    isFetching = isFetching,
                    onFetchUrl = { pageUrl ->
                        viewModel.updateUrlInput(pageUrl)
                        viewModel.selectTab(NavDestination.HOME)
                        viewModel.fetchFromInput(pageUrl)
                    }
                )

                NavDestination.DOWNLOADS -> DownloadsScreen(
                    downloads = downloads,
                    onPause = viewModel::pauseDownload,
                    onResumeOrRetry = viewModel::resumeOrRetryDownload,
                    onCancel = viewModel::cancelDownload,
                    onPlay = viewModel::openPlayer,
                    onRename = viewModel::renameDownload,
                    onDelete = viewModel::deleteDownload
                )

                NavDestination.SETTINGS -> SettingsScreen(
                    defaultQuality = defaultQuality,
                    wifiOnly = wifiOnly,
                    installedVersion = installedVersion,
                    isUpdatingEngine = isUpdatingEngine,
                    engineUpdateStatus = engineUpdateStatus,
                    hasCookies = hasCookies,
                    themeMode = themeMode,
                    language = language,
                    onDefaultQualityChange = viewModel::setDefaultQuality,
                    onWifiOnlyChange = viewModel::setWifiOnly,
                    onUpdateEngine = viewModel::updateYtDlpEngine,
                    onImportCookies = viewModel::importCookiesFile,
                    onClearCookies = viewModel::clearCookiesFile,
                    onClearBrowserData = viewModel::clearBrowserData,
                    onThemeChange = viewModel::setThemeMode,
                    onLanguageChange = onLanguageSelected
                )
            }
        }
    }

    activeMetadata?.let { metadata ->
        QualityPickerSheet(
            metadata = metadata,
            onDismiss = viewModel::dismissQualityPicker,
            onConfirm = { format, embedThumb, downloadSubs ->
                viewModel.enqueueDownload(
                    metadata = metadata,
                    format = format,
                    embedThumbnailAndMetadata = embedThumb,
                    downloadSubtitles = downloadSubs
                )
            }
        )
    }
}
```

## 27. `app/src/main/java/com/clean/mediagrab/ui/MediaGrabViewModel.kt`

```kotlin
package com.clean.mediagrab.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.clean.mediagrab.MediaGrabApp
import com.clean.mediagrab.core.AppLanguage
import com.clean.mediagrab.core.DefaultQuality
import com.clean.mediagrab.core.FormatKind
import com.clean.mediagrab.core.FormatOption
import com.clean.mediagrab.core.MediaMetadata
import com.clean.mediagrab.core.MediaUrlParser
import com.clean.mediagrab.core.ParsedMediaUrl
import com.clean.mediagrab.core.ThemeMode
import com.clean.mediagrab.core.YtDlpUpdateResult
import com.clean.mediagrab.data.local.DownloadEntity
import com.clean.mediagrab.service.DownloadForegroundService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class NavDestination {
    HOME, BROWSER, DOWNLOADS, SETTINGS
}

data class PlaylistPrompt(
    val parsedUrl: ParsedMediaUrl
)

class MediaGrabViewModel(
    private val app: MediaGrabApp
) : ViewModel() {

    val themeMode: StateFlow<ThemeMode> = app.settings.themeMode
    val language: StateFlow<AppLanguage> = app.settings.language
    val defaultQuality: StateFlow<DefaultQuality> = app.settings.defaultQuality
    val wifiOnly: StateFlow<Boolean> = app.settings.wifiOnly
    val playlistMode: StateFlow<Boolean> = app.settings.playlistMode
    val hasCookies: StateFlow<Boolean> = app.settings.hasCookies

    val engineReady: StateFlow<Boolean> = app.engine.isReady
    val engineInitError: StateFlow<String?> = app.engine.initError
    val installedVersion: StateFlow<String?> = app.engine.installedVersion

    val downloads: StateFlow<List<DownloadEntity>> = app.repository.observeDownloads()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _currentTab = MutableStateFlow(NavDestination.HOME)
    val currentTab: StateFlow<NavDestination> = _currentTab.asStateFlow()

    private val _urlInput = MutableStateFlow("")
    val urlInput: StateFlow<String> = _urlInput.asStateFlow()

    private val _isFetching = MutableStateFlow(false)
    val isFetching: StateFlow<Boolean> = _isFetching.asStateFlow()

    private val _fetchError = MutableStateFlow<String?>(null)
    val fetchError: StateFlow<String?> = _fetchError.asStateFlow()

    private val _clipboardSuggestion = MutableStateFlow<ParsedMediaUrl?>(null)
    val clipboardSuggestion: StateFlow<ParsedMediaUrl?> = _clipboardSuggestion.asStateFlow()

    private val _playlistPrompt = MutableStateFlow<PlaylistPrompt?>(null)
    val playlistPrompt: StateFlow<PlaylistPrompt?> = _playlistPrompt.asStateFlow()

    private val _activeMetadata = MutableStateFlow<MediaMetadata?>(null)
    val activeMetadata: StateFlow<MediaMetadata?> = _activeMetadata.asStateFlow()

    private val _activePlaylistChoice = MutableStateFlow(false)
    val activePlaylistChoice: StateFlow<Boolean> = _activePlaylistChoice.asStateFlow()

    private val _isUpdatingEngine = MutableStateFlow(false)
    val isUpdatingEngine: StateFlow<Boolean> = _isUpdatingEngine.asStateFlow()

    private val _engineUpdateStatus = MutableStateFlow<String?>(null)
    val engineUpdateStatus: StateFlow<String?> = _engineUpdateStatus.asStateFlow()

    private val _playingItem = MutableStateFlow<DownloadEntity?>(null)
    val playingItem: StateFlow<DownloadEntity?> = _playingItem.asStateFlow()

    private val _snackMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackMessages = _snackMessages.asSharedFlow()

    private var lastClipboardIgnored: String? = null

    fun selectTab(tab: NavDestination) {
        _currentTab.value = tab
    }

    fun updateUrlInput(value: String) {
        _urlInput.value = value
        _fetchError.value = null
    }

    fun clearUrlInput() {
        _urlInput.value = ""
        _fetchError.value = null
    }

    fun onSharedTextReceived(sharedText: String) {
        val parsed = MediaUrlParser.parse(sharedText)
        _currentTab.value = NavDestination.HOME
        if (parsed != null) {
            _urlInput.value = parsed.normalizedUrl
            fetchFromInput(parsed.normalizedUrl)
        } else {
            _urlInput.value = sharedText.trim()
            _fetchError.value = "No supported YouTube or Facebook link found in shared text."
        }
    }

    fun checkClipboardText(clipText: String?) {
        if (clipText.isNullOrBlank()) {
            _clipboardSuggestion.value = null
            return
        }
        if (clipText == lastClipboardIgnored) return
        val parsed = MediaUrlParser.parse(clipText)
        if (parsed != null && parsed.normalizedUrl != _urlInput.value.trim()) {
            _clipboardSuggestion.value = parsed
        }
    }

    fun dismissClipboardSuggestion() {
        lastClipboardIgnored = _clipboardSuggestion.value?.normalizedUrl
        _clipboardSuggestion.value = null
    }

    fun acceptClipboardSuggestion() {
        val suggestion = _clipboardSuggestion.value ?: return
        _clipboardSuggestion.value = null
        _urlInput.value = suggestion.normalizedUrl
        fetchFromInput(suggestion.normalizedUrl)
    }

    fun fetchFromInput(rawInput: String = _urlInput.value) {
        val parsed = MediaUrlParser.parse(rawInput)
        if (parsed == null) {
            _fetchError.value = "Enter a valid YouTube or Facebook link."
            return
        }

        _urlInput.value = parsed.normalizedUrl
        _fetchError.value = null

        if (parsed.hasSingleVideoInPlaylist && !playlistMode.value) {
            _playlistPrompt.value = PlaylistPrompt(parsed)
            return
        }

        val usePlaylist = parsed.isPlaylistUrl && (playlistMode.value || !parsed.hasSingleVideoInPlaylist)
        performFetch(parsed, usePlaylist)
    }

    fun resolvePlaylistPrompt(downloadFullPlaylist: Boolean) {
        val prompt = _playlistPrompt.value ?: return
        _playlistPrompt.value = null
        performFetch(prompt.parsedUrl, downloadFullPlaylist)
    }

    fun dismissPlaylistPrompt() {
        _playlistPrompt.value = null
    }

    private fun performFetch(parsed: ParsedMediaUrl, usePlaylist: Boolean) {
        if (_isFetching.value) return
        _isFetching.value = true
        _fetchError.value = null
        _activePlaylistChoice.value = usePlaylist

        viewModelScope.launch {
            val result = app.engine.fetchMetadata(
                url = parsed.normalizedUrl,
                platform = parsed.platform,
                playlistMode = usePlaylist
            )
            _isFetching.value = false
            result.onSuccess { metadata ->
                val autoFormat = pickAutoFormat(metadata)
                if (autoFormat != null && defaultQuality.value != DefaultQuality.ASK) {
                    enqueueDownload(
                        metadata = metadata,
                        format = autoFormat,
                        embedThumbnailAndMetadata = true,
                        downloadSubtitles = false
                    )
                } else {
                    _activeMetadata.value = metadata
                }
            }.onFailure { err ->
                _fetchError.value = err.message ?: "Failed to fetch media info."
            }
        }
    }

    private fun pickAutoFormat(metadata: MediaMetadata): FormatOption? {
        val q = defaultQuality.value
        val formats = metadata.formats
        if (formats.isEmpty()) return null
        return when (q) {
            DefaultQuality.ASK -> null
            DefaultQuality.BEST -> formats.firstOrNull { it.id == "video_best" }
            DefaultQuality.P1080 -> formats.firstOrNull { it.id == "video_1080" }
                ?: formats.firstOrNull { it.kind == FormatKind.VIDEO }
            DefaultQuality.P720 -> formats.firstOrNull { it.id == "video_720" }
                ?: formats.firstOrNull { it.kind == FormatKind.VIDEO }
            DefaultQuality.AUDIO_M4A -> formats.firstOrNull { it.id == "audio_m4a" }
                ?: formats.firstOrNull { it.kind == FormatKind.AUDIO }
        }
    }

    fun dismissQualityPicker() {
        _activeMetadata.value = null
    }

    fun enqueueDownload(
        metadata: MediaMetadata,
        format: FormatOption,
        embedThumbnailAndMetadata: Boolean,
        downloadSubtitles: Boolean
    ) {
        if (wifiOnly.value && !isOnWifi(app)) {
            _snackMessages.tryEmit("Wi-Fi only mode is enabled. Connect to Wi-Fi to start downloads.")
            return
        }
        _activeMetadata.value = null
        viewModelScope.launch {
            app.repository.enqueueDownload(
                metadata = metadata,
                format = format,
                embedThumbnailAndMetadata = embedThumbnailAndMetadata,
                downloadSubtitles = downloadSubtitles,
                playlistMode = _activePlaylistChoice.value
            )
            DownloadForegroundService.enqueue(app)
            _currentTab.value = NavDestination.DOWNLOADS
        }
    }

    fun pauseDownload(entity: DownloadEntity) {
        DownloadForegroundService.pause(app, entity.id)
    }

    fun resumeOrRetryDownload(entity: DownloadEntity) {
        if (wifiOnly.value && !isOnWifi(app)) {
            _snackMessages.tryEmit("Wi-Fi only mode is enabled. Connect to Wi-Fi to resume.")
            return
        }
        DownloadForegroundService.resume(app, entity.id)
    }

    fun cancelDownload(entity: DownloadEntity) {
        DownloadForegroundService.cancel(app, entity.id)
    }

    fun renameDownload(entity: DownloadEntity, newTitle: String) {
        viewModelScope.launch {
            app.repository.renameDownload(entity, newTitle)
        }
    }

    fun deleteDownload(entity: DownloadEntity, deleteFile: Boolean) {
        viewModelScope.launch {
            app.repository.deleteDownload(entity, deleteFile)
        }
    }

    fun openPlayer(entity: DownloadEntity) {
        _playingItem.value = entity
    }

    fun closePlayer() {
        _playingItem.value = null
    }

    fun updateYtDlpEngine() {
        if (_isUpdatingEngine.value) return
        _isUpdatingEngine.value = true
        _engineUpdateStatus.value = "Updating yt-dlp…"
        viewModelScope.launch {
            when (val res = app.engine.updateEngine()) {
                is YtDlpUpdateResult.Updated -> {
                    val v = res.version?.let { " ($it)" }.orEmpty()
                    _engineUpdateStatus.value = "Updated successfully$v"
                }
                is YtDlpUpdateResult.AlreadyUpToDate -> {
                    val v = res.version?.let { " ($it)" }.orEmpty()
                    _engineUpdateStatus.value = "Already up to date$v"
                }
                is YtDlpUpdateResult.Error -> {
                    _engineUpdateStatus.value = "Update failed: ${res.message}"
                }
            }
            _isUpdatingEngine.value = false
        }
    }

    fun importCookiesFile(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val target = app.engine.cookiesFile
                target.parentFile?.mkdirs()
                app.contentResolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { out -> input.copyTo(out) }
                } ?: throw IllegalStateException("Unable to read selected file.")
                if (target.length() == 0L) {
                    target.delete()
                    throw IllegalStateException("Selected cookies file is empty.")
                }
            }
            withContext(Dispatchers.Main) {
                result.onSuccess {
                    app.settings.setHasCookies(true)
                    _snackMessages.tryEmit("Local cookies.txt imported.")
                }.onFailure { err ->
                    _snackMessages.tryEmit(err.message ?: "Failed to import cookies.txt.")
                }
            }
        }
    }

    fun clearCookiesFile() {
        app.engine.clearLocalCookies()
        app.settings.setHasCookies(false)
        _snackMessages.tryEmit("Local cookies.txt cleared.")
    }

    fun clearBrowserData() {
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            WebView(app).apply {
                clearCache(true)
                clearHistory()
                destroy()
            }
        }
        _snackMessages.tryEmit("Browser cache and cookies cleared.")
    }

    fun setThemeMode(mode: ThemeMode) = app.settings.setThemeMode(mode)
    fun setLanguage(lang: AppLanguage) = app.settings.setLanguage(lang)
    fun setDefaultQuality(quality: DefaultQuality) = app.settings.setDefaultQuality(quality)
    fun setWifiOnly(enabled: Boolean) = app.settings.setWifiOnly(enabled)
    fun setPlaylistMode(enabled: Boolean) = app.settings.setPlaylistMode(enabled)

    private fun isOnWifi(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    class Factory(private val app: MediaGrabApp) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MediaGrabViewModel(app) as T
        }
    }
}
```

## 28. `app/src/main/java/com/clean/mediagrab/ui/components/CommonComponents.kt`

```kotlin
package com.clean.mediagrab.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.clean.mediagrab.core.MediaPlatform
import com.clean.mediagrab.ui.theme.FacebookBadge
import com.clean.mediagrab.ui.theme.YouTubeBadge

/**
 * Flat opaque card with 1dp hairline border and zero elevation/drop shadow.
 */
@Composable
fun FlatCard(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outline,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = color,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, borderColor),
        content = content
    )
}

/**
 * Compact flat badge for platform or quality labels.
 */
@Composable
fun HairlineBadge(
    text: String,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(accentColor.copy(alpha = 0.12f))
            .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum"
            ),
            color = accentColor,
            maxLines = 1
        )
    }
}

@Composable
fun PlatformBadge(platform: MediaPlatform, modifier: Modifier = Modifier) {
    val color = when (platform) {
        MediaPlatform.YOUTUBE -> YouTubeBadge
        MediaPlatform.FACEBOOK -> FacebookBadge
    }
    HairlineBadge(text = platform.displayName, accentColor = color, modifier = modifier)
}

/**
 * Ensures URLs, technical paths, and filenames display safely in LTR even when app layout is Arabic RTL.
 */
@Composable
fun LtrText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Text(
            text = text,
            modifier = modifier,
            style = MaterialTheme.typography.bodySmall,
            color = color,
            maxLines = maxLines,
            overflow = overflow
        )
    }
}
```

## 29. `app/src/main/java/com/clean/mediagrab/ui/components/QualityPickerSheet.kt`

```kotlin
package com.clean.mediagrab.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults.SecondaryIndicator
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.clean.mediagrab.R
import com.clean.mediagrab.core.FormatKind
import com.clean.mediagrab.core.FormatOption
import com.clean.mediagrab.core.Formatting
import com.clean.mediagrab.core.MediaMetadata
import com.clean.mediagrab.ui.theme.TabularNumeralStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QualityPickerSheet(
    metadata: MediaMetadata,
    onDismiss: () -> Unit,
    onConfirm: (format: FormatOption, embedThumb: Boolean, downloadSubs: Boolean) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val videoFormats = remember(metadata) { metadata.formats.filter { it.kind == FormatKind.VIDEO } }
    val audioFormats = remember(metadata) { metadata.formats.filter { it.kind == FormatKind.AUDIO } }

    var selectedTab by remember { mutableIntStateOf(if (videoFormats.isNotEmpty()) 0 else 1) }
    var selectedFormat by remember(metadata) {
        mutableStateOf(videoFormats.firstOrNull() ?: audioFormats.firstOrNull())
    }
    var embedThumb by remember { mutableStateOf(true) }
    var downloadSubs by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header preview from real metadata
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 112.dp, height = 64.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (!metadata.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = metadata.thumbnailUrl,
                            contentDescription = metadata.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.VideoFile,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = metadata.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PlatformBadge(platform = metadata.platform)
                        val dur = Formatting.formatDuration(metadata.durationSeconds)
                        if (dur.isNotEmpty()) {
                            Text(
                                text = dur,
                                style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (!metadata.uploader.isNullOrBlank()) {
                        Text(
                            text = metadata.uploader,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Video / Audio tabs
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
                indicator = { tabPositions ->
                    SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                        color = MaterialTheme.colorScheme.primary,
                        height = 2.dp
                    )
                },
                divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outline) }
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = {
                        selectedTab = 0
                        if (selectedFormat?.kind != FormatKind.VIDEO) {
                            selectedFormat = videoFormats.firstOrNull()
                        }
                    },
                    text = { Text(stringResource(R.string.picker_video_tab)) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = {
                        selectedTab = 1
                        if (selectedFormat?.kind != FormatKind.AUDIO) {
                            selectedFormat = audioFormats.firstOrNull()
                        }
                    },
                    text = { Text(stringResource(R.string.picker_audio_tab)) }
                )
            }

            // Real available formats list
            val shownFormats = if (selectedTab == 0) videoFormats else audioFormats
            if (shownFormats.isEmpty()) {
                Text(
                    text = stringResource(R.string.picker_no_formats),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    shownFormats.forEach { option ->
                        val isSelected = selectedFormat?.id == option.id
                        val borderColor = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outline
                        }
                        val bgColor = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(bgColor)
                                .border(BorderStroke(1.dp, borderColor), RoundedCornerShape(10.dp))
                                .clickable { selectedFormat = option }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = if (option.kind == FormatKind.AUDIO) {
                                        Icons.Outlined.AudioFile
                                    } else {
                                        Icons.Outlined.VideoFile
                                    },
                                    contentDescription = null,
                                    tint = if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column {
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    val sizeLabel = Formatting.formatBytes(option.estimatedBytes)
                                        .ifEmpty { stringResource(R.string.picker_size_unknown) }
                                    Text(
                                        text = sizeLabel,
                                        style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else {
                                HairlineBadge(text = option.badge)
                            }
                        }
                    }
                }
            }

            // Clean post-processing options
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.picker_options),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.picker_embed_thumbnail),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(checked = embedThumb, onCheckedChange = { embedThumb = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.picker_download_subs),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (metadata.hasSubtitles) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        if (!metadata.hasSubtitles) {
                            Text(
                                text = stringResource(R.string.picker_no_subs),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = downloadSubs && metadata.hasSubtitles,
                        onCheckedChange = { if (metadata.hasSubtitles) downloadSubs = it },
                        enabled = metadata.hasSubtitles
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = {
                    val fmt = selectedFormat ?: return@Button
                    onConfirm(fmt, embedThumb, downloadSubs && metadata.hasSubtitles)
                },
                enabled = selectedFormat != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(10.dp),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = stringResource(R.string.action_download))
            }
        }
    }
}
```

## 30. `app/src/main/java/com/clean/mediagrab/ui/screens/BrowserScreen.kt`

```kotlin
package com.clean.mediagrab.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.clean.mediagrab.R
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    isFetching: Boolean,
    onFetchUrl: (String) -> Unit
) {
    var currentUrl by remember { mutableStateOf("https://m.youtube.com") }
    var addressInput by remember { mutableStateOf("https://m.youtube.com") }
    var pageProgress by remember { mutableIntStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.stopLoading()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    fun navigateTo(input: String) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return
        val destination = when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            '.' in trimmed && ' ' !in trimmed -> "https://$trimmed"
            else -> "https://duckduckgo.com/?q=" +
                URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name())
        }
        webViewRef?.loadUrl(destination)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Lightweight navigation + URL bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = { webViewRef?.goBack() },
                    enabled = canGoBack
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back"
                    )
                }
                IconButton(
                    onClick = { webViewRef?.goForward() },
                    enabled = canGoForward
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                        contentDescription = "Forward"
                    )
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = addressInput,
                        onValueChange = { addressInput = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text(stringResource(R.string.browser_url_hint)) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { navigateTo(addressInput) })
                    )
                }
                IconButton(onClick = { webViewRef?.reload() }) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Reload"
                    )
                }
            }

            // Quick shortcuts for supported platforms
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { navigateTo("https://m.youtube.com") },
                    modifier = Modifier.height(36.dp),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.browser_quick_youtube),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                OutlinedButton(
                    onClick = { navigateTo("https://m.facebook.com") },
                    modifier = Modifier.height(36.dp),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.browser_quick_facebook),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        if (pageProgress in 1..99) {
            LinearProgressIndicator(
                progress = { pageProgress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }

        // WebView canvas + single prominent Fetch Video action button
        Box(modifier = Modifier.weight(1f)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = true
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false

                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                if (!url.isNullOrBlank()) {
                                    currentUrl = url
                                    addressInput = url
                                }
                                canGoBack = view?.canGoBack() == true
                                canGoForward = view?.canGoForward() == true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (!url.isNullOrBlank()) {
                                    currentUrl = url
                                    addressInput = url
                                }
                                canGoBack = view?.canGoBack() == true
                                canGoForward = view?.canGoForward() == true
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                pageProgress = newProgress
                            }
                        }

                        loadUrl(currentUrl)
                        webViewRef = this
                    }
                }
            )

            Button(
                onClick = { onFetchUrl(currentUrl) },
                enabled = currentUrl.isNotBlank() && !isFetching,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .height(48.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)),
                shape = RoundedCornerShape(12.dp),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.action_fetch_video))
            }
        }
    }
}
```

## 31. `app/src/main/java/com/clean/mediagrab/ui/screens/DownloadsScreen.kt`

```kotlin
package com.clean.mediagrab.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.clean.mediagrab.R
import com.clean.mediagrab.core.DownloadPhase
import com.clean.mediagrab.core.DownloadStatus
import com.clean.mediagrab.core.Formatting
import com.clean.mediagrab.data.local.DownloadEntity
import com.clean.mediagrab.ui.components.FlatCard
import com.clean.mediagrab.ui.components.HairlineBadge
import com.clean.mediagrab.ui.components.PlatformBadge
import com.clean.mediagrab.ui.theme.StatusSuccess
import com.clean.mediagrab.ui.theme.TabularNumeralStyle

private enum class LibraryFilter { ALL, IN_PROGRESS, COMPLETED, FAILED }

@Composable
fun DownloadsScreen(
    downloads: List<DownloadEntity>,
    onPause: (DownloadEntity) -> Unit,
    onResumeOrRetry: (DownloadEntity) -> Unit,
    onCancel: (DownloadEntity) -> Unit,
    onPlay: (DownloadEntity) -> Unit,
    onRename: (DownloadEntity, String) -> Unit,
    onDelete: (DownloadEntity, Boolean) -> Unit
) {
    val context = LocalContext.current
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var renamingItem by remember { mutableStateOf<DownloadEntity?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deletingItem by remember { mutableStateOf<DownloadEntity?>(null) }
    var deleteFileAlso by remember { mutableStateOf(true) }

    val filtered = remember(downloads, filter) {
        when (filter) {
            LibraryFilter.ALL -> downloads
            LibraryFilter.IN_PROGRESS -> downloads.filter {
                it.statusEnum == DownloadStatus.QUEUED ||
                    it.statusEnum == DownloadStatus.RUNNING ||
                    it.statusEnum == DownloadStatus.PAUSED
            }
            LibraryFilter.COMPLETED -> downloads.filter { it.statusEnum == DownloadStatus.COMPLETED }
            LibraryFilter.FAILED -> downloads.filter {
                it.statusEnum == DownloadStatus.FAILED || it.statusEnum == DownloadStatus.CANCELED
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Filter chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = filter == LibraryFilter.ALL,
                onClick = { filter = LibraryFilter.ALL },
                label = { Text(stringResource(R.string.filter_all)) }
            )
            FilterChip(
                selected = filter == LibraryFilter.IN_PROGRESS,
                onClick = { filter = LibraryFilter.IN_PROGRESS },
                label = { Text(stringResource(R.string.filter_in_progress)) }
            )
            FilterChip(
                selected = filter == LibraryFilter.COMPLETED,
                onClick = { filter = LibraryFilter.COMPLETED },
                label = { Text(stringResource(R.string.filter_completed)) }
            )
            FilterChip(
                selected = filter == LibraryFilter.FAILED,
                onClick = { filter = LibraryFilter.FAILED },
                label = { Text(stringResource(R.string.filter_failed)) }
            )
        }

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (downloads.isEmpty()) stringResource(R.string.downloads_empty)
                    else stringResource(R.string.downloads_empty_filtered),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filtered, key = { it.id }) { item ->
                    DownloadItemCard(
                        item = item,
                        onPause = { onPause(item) },
                        onResumeOrRetry = { onResumeOrRetry(item) },
                        onCancel = { onCancel(item) },
                        onPlay = { onPlay(item) },
                        onShare = { shareMedia(context, item) },
                        onOpen = { openMedia(context, item) },
                        onRename = {
                            renameText = item.title
                            renamingItem = item
                        },
                        onDelete = {
                            deleteFileAlso = item.statusEnum == DownloadStatus.COMPLETED
                            deletingItem = item
                        }
                    )
                }
                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }

    // Rename dialog
    renamingItem?.let { item ->
        AlertDialog(
            onDismissRequest = { renamingItem = null },
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.rename_dialog_title)) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRename(item, renameText)
                        renamingItem = null
                    },
                    enabled = renameText.isNotBlank()
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingItem = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // Delete dialog
    deletingItem?.let { item ->
        AlertDialog(
            onDismissRequest = { deletingItem = null },
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.delete_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.delete_dialog_body))
                    if (!item.outputUri.isNullOrBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = deleteFileAlso,
                                onCheckedChange = { deleteFileAlso = it }
                            )
                            Text(
                                text = stringResource(R.string.delete_with_file),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(item, deleteFileAlso)
                        deletingItem = null
                    }
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingItem = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun DownloadItemCard(
    item: DownloadEntity,
    onPause: () -> Unit,
    onResumeOrRetry: () -> Unit,
    onCancel: () -> Unit,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val status = item.statusEnum
    val phase = item.phaseEnum

    FlatCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 88.dp, height = 56.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (!item.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = item.thumbnailUrl,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize()
                        )
                    } else {
                        Icon(
                            imageVector = if (item.isAudio) Icons.Outlined.AudioFile
                            else Icons.Outlined.VideoFile,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PlatformBadge(platform = item.platformEnum)
                        HairlineBadge(text = item.qualityBadge)
                        val sizeText = Formatting.formatBytes(item.sizeBytes)
                        if (sizeText.isNotEmpty()) {
                            Text(
                                text = sizeText,
                                style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Progress bar & live phase stats
            if (status == DownloadStatus.RUNNING || status == DownloadStatus.QUEUED || status == DownloadStatus.PAUSED) {
                val isIndeterminate = status == DownloadStatus.RUNNING &&
                    (phase == DownloadPhase.PREPARING || phase == DownloadPhase.MERGING || phase == DownloadPhase.SAVING)

                if (isIndeterminate) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { (item.progress / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = phaseLabel(phase),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val metrics = buildList {
                        add(String.format(java.util.Locale.US, "%.0f%%", item.progress))
                        item.speedText?.let { add(it) }
                        item.etaText?.let { add("ETA $it") }
                    }.joinToString(" • ")
                    Text(
                        text = metrics,
                        style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            } else if (status == DownloadStatus.COMPLETED) {
                Text(
                    text = stringResource(R.string.phase_completed),
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusSuccess
                )
            } else if (status == DownloadStatus.FAILED || status == DownloadStatus.CANCELED) {
                Text(
                    text = item.errorReason ?: phaseLabel(phase),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Action row (48dp touch targets)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (status) {
                    DownloadStatus.RUNNING -> {
                        IconButton(onClick = onPause) {
                            Icon(Icons.Outlined.Pause, contentDescription = stringResource(R.string.action_pause))
                        }
                        IconButton(onClick = onCancel) {
                            Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.action_cancel))
                        }
                    }
                    DownloadStatus.QUEUED -> {
                        IconButton(onClick = onPause) {
                            Icon(Icons.Outlined.Pause, contentDescription = stringResource(R.string.action_pause))
                        }
                        IconButton(onClick = onCancel) {
                            Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.action_cancel))
                        }
                    }
                    DownloadStatus.PAUSED -> {
                        IconButton(onClick = onResumeOrRetry) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = stringResource(R.string.action_resume))
                        }
                        IconButton(onClick = onCancel) {
                            Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.action_cancel))
                        }
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                    DownloadStatus.FAILED, DownloadStatus.CANCELED -> {
                        IconButton(onClick = onResumeOrRetry) {
                            Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.action_retry))
                        }
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                    DownloadStatus.COMPLETED -> {
                        IconButton(onClick = onPlay) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = stringResource(R.string.action_play))
                        }
                        IconButton(onClick = onShare) {
                            Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.action_share))
                        }
                        IconButton(onClick = onOpen) {
                            Icon(Icons.Outlined.OpenInNew, contentDescription = stringResource(R.string.action_open))
                        }
                        IconButton(onClick = onRename) {
                            Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.action_rename))
                        }
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun phaseLabel(phase: DownloadPhase): String = when (phase) {
    DownloadPhase.QUEUED -> stringResource(R.string.phase_queued)
    DownloadPhase.PREPARING -> stringResource(R.string.phase_preparing)
    DownloadPhase.DOWNLOADING_VIDEO -> stringResource(R.string.phase_downloading_video)
    DownloadPhase.DOWNLOADING_AUDIO -> stringResource(R.string.phase_downloading_audio)
    DownloadPhase.MERGING -> stringResource(R.string.phase_merging)
    DownloadPhase.SAVING -> stringResource(R.string.phase_saving)
    DownloadPhase.COMPLETED -> stringResource(R.string.phase_completed)
    DownloadPhase.PAUSED -> stringResource(R.string.phase_paused)
    DownloadPhase.CANCELED -> stringResource(R.string.phase_canceled)
    DownloadPhase.FAILED -> stringResource(R.string.phase_failed)
}

private fun shareMedia(context: android.content.Context, item: DownloadEntity) {
    val uriStr = item.outputUri ?: return
    runCatching {
        val uri = Uri.parse(uriStr)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = item.mimeType ?: if (item.isAudio) "audio/*" else "video/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, item.title))
    }
}

private fun openMedia(context: android.content.Context, item: DownloadEntity) {
    val uriStr = item.outputUri ?: return
    runCatching {
        val uri = Uri.parse(uriStr)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, item.mimeType ?: if (item.isAudio) "audio/*" else "video/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }
}
```

## 32. `app/src/main/java/com/clean/mediagrab/ui/screens/HomeScreen.kt`

```kotlin
package com.clean.mediagrab.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.clean.mediagrab.R
import com.clean.mediagrab.core.MediaPlatform
import com.clean.mediagrab.core.ParsedMediaUrl
import com.clean.mediagrab.ui.PlaylistPrompt
import com.clean.mediagrab.ui.components.FlatCard
import com.clean.mediagrab.ui.components.PlatformBadge

@Composable
fun HomeScreen(
    urlInput: String,
    isFetching: Boolean,
    fetchError: String?,
    engineReady: Boolean,
    engineInitError: String?,
    playlistMode: Boolean,
    clipboardSuggestion: ParsedMediaUrl?,
    playlistPrompt: PlaylistPrompt?,
    onUrlChange: (String) -> Unit,
    onClear: () -> Unit,
    onFetch: () -> Unit,
    onPlaylistModeChange: (Boolean) -> Unit,
    onCheckClipboard: (String?) -> Unit,
    onAcceptClipboard: () -> Unit,
    onDismissClipboard: () -> Unit,
    onResolvePlaylist: (Boolean) -> Unit,
    onDismissPlaylist: () -> Unit
) {
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(Unit) {
        onCheckClipboard(clipboard.getText()?.text)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.home_headline),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = stringResource(R.string.home_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Engine warm-up status (honest state, no fake readiness)
        if (!engineReady) {
            FlatCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (engineInitError == null) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = stringResource(R.string.engine_initializing),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = engineInitError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // Optional clipboard prompt
        if (clipboardSuggestion != null) {
            FlatCard(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primaryContainer,
                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(
                                R.string.clipboard_detected,
                                clipboardSuggestion.platform.displayName
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = clipboardSuggestion.normalizedUrl,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = onDismissClipboard) {
                            Text(stringResource(R.string.action_dismiss))
                        }
                        Button(
                            onClick = onAcceptClipboard,
                            shape = RoundedCornerShape(8.dp),
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp)
                        ) {
                            Text(stringResource(R.string.clipboard_use))
                        }
                    }
                }
            }
        }

        // Main URL input card
        FlatCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = onUrlChange,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(stringResource(R.string.url_placeholder)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Link,
                                contentDescription = null
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        isError = fetchError != null
                    )
                }

                if (fetchError != null) {
                    Text(
                        text = fetchError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val text = clipboard.getText()?.text
                            if (!text.isNullOrBlank()) onUrlChange(text)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentPaste,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_paste))
                    }

                    OutlinedButton(
                        onClick = onClear,
                        enabled = urlInput.isNotEmpty(),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Clear,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_clear))
                    }
                }

                Button(
                    onClick = onFetch,
                    enabled = urlInput.isNotBlank() && !isFetching,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(10.dp),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp)
                ) {
                    if (isFetching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.fetching_metadata))
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.action_fetch))
                    }
                }
            }
        }

        // Playlist preference
        FlatCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.playlist_mode),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                )
                Switch(
                    checked = playlistMode,
                    onCheckedChange = onPlaylistModeChange
                )
            }
        }

        // Supported sources summary
        FlatCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.supported_sources),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlatformBadge(platform = MediaPlatform.YOUTUBE)
                    PlatformBadge(platform = MediaPlatform.FACEBOOK)
                }
                Text(
                    text = "YouTube videos, Shorts, Music, live clips • Facebook Watch, Reels, Share links • MP4 video & M4A/MP3 audio extraction.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (playlistPrompt != null) {
        AlertDialog(
            onDismissRequest = onDismissPlaylist,
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.playlist_detected_title)) },
            text = { Text(stringResource(R.string.playlist_detected_body)) },
            confirmButton = {
                TextButton(onClick = { onResolvePlaylist(false) }) {
                    Text(stringResource(R.string.playlist_single_video))
                }
            },
            dismissButton = {
                TextButton(onClick = { onResolvePlaylist(true) }) {
                    Text(stringResource(R.string.playlist_full))
                }
            }
        )
    }
}
```

## 33. `app/src/main/java/com/clean/mediagrab/ui/screens/PlayerScreen.kt`

```kotlin
package com.clean.mediagrab.ui.screens

import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.clean.mediagrab.data.local.DownloadEntity

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    item: DownloadEntity,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val mediaUri = remember(item.outputUri) { item.outputUri?.let { Uri.parse(it) } }

    val exoPlayer = remember(mediaUri) {
        ExoPlayer.Builder(context).build().apply {
            if (mediaUri != null) {
                setMediaItem(MediaItem.fromUri(mediaUri))
                prepare()
                playWhenReady = true
            }
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0A0C10))
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White
                )
            }
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            if (mediaUri == null) {
                Text(
                    text = "Media file URI is missing.",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = true
                        }
                    }
                )
            }
        }
    }
}
```

## 34. `app/src/main/java/com/clean/mediagrab/ui/screens/SettingsScreen.kt`

```kotlin
package com.clean.mediagrab.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.clean.mediagrab.R
import com.clean.mediagrab.core.AppLanguage
import com.clean.mediagrab.core.DefaultQuality
import com.clean.mediagrab.core.ThemeMode
import com.clean.mediagrab.ui.components.FlatCard

@Composable
fun SettingsScreen(
    defaultQuality: DefaultQuality,
    wifiOnly: Boolean,
    installedVersion: String?,
    isUpdatingEngine: Boolean,
    engineUpdateStatus: String?,
    hasCookies: Boolean,
    themeMode: ThemeMode,
    language: AppLanguage,
    onDefaultQualityChange: (DefaultQuality) -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
    onUpdateEngine: () -> Unit,
    onImportCookies: (android.net.Uri) -> Unit,
    onClearCookies: () -> Unit,
    onClearBrowserData: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit
) {
    val cookiesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportCookies(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // yt-dlp Engine section
        SectionTitle(stringResource(R.string.settings_engine))
        FlatCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (!installedVersion.isNullOrBlank()) {
                        stringResource(R.string.settings_engine_version, installedVersion)
                    } else {
                        stringResource(R.string.settings_engine_unknown)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (!engineUpdateStatus.isNullOrBlank()) {
                    Text(
                        text = engineUpdateStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = onUpdateEngine,
                    enabled = !isUpdatingEngine,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(10.dp),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp)
                ) {
                    if (isUpdatingEngine) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.settings_updating_engine))
                    } else {
                        Text(stringResource(R.string.settings_update_engine))
                    }
                }
            }
        }

        // General preferences
        SectionTitle(stringResource(R.string.settings_general))
        FlatCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_wifi_only),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = stringResource(R.string.settings_wifi_only_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = wifiOnly, onCheckedChange = onWifiOnlyChange)
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                Text(
                    text = stringResource(R.string.settings_default_quality),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
                )
                DefaultQuality.entries.forEach { q ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = defaultQuality == q,
                            onClick = { onDefaultQualityChange(q) }
                        )
                        Text(
                            text = when (q) {
                                DefaultQuality.ASK -> stringResource(R.string.quality_ask)
                                DefaultQuality.BEST -> stringResource(R.string.quality_best)
                                DefaultQuality.P1080 -> stringResource(R.string.quality_1080p)
                                DefaultQuality.P720 -> stringResource(R.string.quality_720p)
                                DefaultQuality.AUDIO_M4A -> stringResource(R.string.quality_audio)
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }

        // Local-only cookies.txt (SAF)
        SectionTitle(stringResource(R.string.settings_cookies))
        FlatCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (hasCookies) stringResource(R.string.settings_cookies_imported)
                    else stringResource(R.string.settings_cookies_none),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = stringResource(R.string.settings_cookies_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { cookiesLauncher.launch(arrayOf("text/plain", "*/*")) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(stringResource(R.string.settings_cookies_import))
                    }
                    OutlinedButton(
                        onClick = onClearCookies,
                        enabled = hasCookies,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(stringResource(R.string.settings_cookies_clear))
                    }
                }
            }
        }

        // Browser data
        SectionTitle(stringResource(R.string.settings_browser_data))
        FlatCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                OutlinedButton(
                    onClick = onClearBrowserData,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(stringResource(R.string.settings_browser_clear))
                }
            }
        }

        // Theme & Language
        SectionTitle(stringResource(R.string.settings_appearance))
        FlatCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                Text(
                    text = stringResource(R.string.settings_theme),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
                ThemeMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = themeMode == mode,
                            onClick = { onThemeChange(mode) }
                        )
                        Text(
                            text = when (mode) {
                                ThemeMode.LIGHT -> stringResource(R.string.theme_light)
                                ThemeMode.DARK -> stringResource(R.string.theme_dark)
                                ThemeMode.AMOLED -> stringResource(R.string.theme_amoled)
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(vertical = 4.dp)
                )

                Text(
                    text = stringResource(R.string.settings_language),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
                AppLanguage.entries.forEach { lang ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = language == lang,
                            onClick = { onLanguageChange(lang) }
                        )
                        Text(
                            text = when (lang) {
                                AppLanguage.ENGLISH -> stringResource(R.string.lang_english)
                                AppLanguage.ARABIC -> stringResource(R.string.lang_arabic)
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary
    )
}
```

## 35. `app/src/main/java/com/clean/mediagrab/ui/theme/Color.kt`

```kotlin
package com.clean.mediagrab.ui.theme

import androidx.compose.ui.graphics.Color

// 60-30-10 Palette — Flat, opaque, zero decorative gradients
// Primary 10% Accent: Clean Teal
val AccentLight = Color(0xFF0F766E)
val AccentDark = Color(0xFF14B8A6)
val AccentOnLight = Color(0xFFFFFFFF)
val AccentOnDark = Color(0xFF06201E)

val AccentContainerLight = Color(0xFFE6F4F2)
val AccentContainerDark = Color(0xFF122C2A)

// Light Theme (60% canvas / 30% surface)
val LightBackground = Color(0xFFF6F7F9)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFEEF0F4)
val LightBorder = Color(0xFFDFE3E8)
val LightTextPrimary = Color(0xFF111827)
val LightTextSecondary = Color(0xFF4B5563)
val LightError = Color(0xFFB91C1C)

// Dark Theme (60% canvas / 30% surface)
val DarkBackground = Color(0xFF0F1216)
val DarkSurface = Color(0xFF161B22)
val DarkSurfaceVariant = Color(0xFF1F2630)
val DarkBorder = Color(0xFF2B323C)
val DarkTextPrimary = Color(0xFFF3F4F6)
val DarkTextSecondary = Color(0xFF9CA3AF)
val DarkError = Color(0xFFEF4444)

// True Black AMOLED Theme (#000000 canvas)
val AmoledBackground = Color(0xFF000000)
val AmoledSurface = Color(0xFF0A0C10)
val AmoledSurfaceVariant = Color(0xFF14181F)
val AmoledBorder = Color(0xFF22272F)

// Semantic platform & status colors (flat badges only)
val StatusSuccess = Color(0xFF16A34A)
val StatusWarning = Color(0xFFD97706)
val YouTubeBadge = Color(0xFFDC2626)
val FacebookBadge = Color(0xFF2563EB)
```

## 36. `app/src/main/java/com/clean/mediagrab/ui/theme/Theme.kt`

```kotlin
package com.clean.mediagrab.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.clean.mediagrab.core.AppLanguage
import com.clean.mediagrab.core.ThemeMode

private val LightColorScheme = lightColorScheme(
    primary = AccentLight,
    onPrimary = AccentOnLight,
    primaryContainer = AccentContainerLight,
    onPrimaryContainer = AccentLight,
    secondary = LightTextSecondary,
    onSecondary = LightSurface,
    background = LightBackground,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightTextSecondary,
    outline = LightBorder,
    outlineVariant = LightBorder,
    error = LightError,
    onError = LightSurface
)

private val DarkColorScheme = darkColorScheme(
    primary = AccentDark,
    onPrimary = AccentOnDark,
    primaryContainer = AccentContainerDark,
    onPrimaryContainer = AccentDark,
    secondary = DarkTextSecondary,
    onSecondary = DarkBackground,
    background = DarkBackground,
    onBackground = DarkTextPrimary,
    surface = DarkSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkTextSecondary,
    outline = DarkBorder,
    outlineVariant = DarkBorder,
    error = DarkError,
    onError = DarkBackground
)

private val AmoledColorScheme = darkColorScheme(
    primary = AccentDark,
    onPrimary = AccentOnDark,
    primaryContainer = AccentContainerDark,
    onPrimaryContainer = AccentDark,
    secondary = DarkTextSecondary,
    onSecondary = AmoledBackground,
    background = AmoledBackground,
    onBackground = DarkTextPrimary,
    surface = AmoledSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = AmoledSurfaceVariant,
    onSurfaceVariant = DarkTextSecondary,
    outline = AmoledBorder,
    outlineVariant = AmoledBorder,
    error = DarkError,
    onError = AmoledBackground
)

@Composable
fun MediaGrabTheme(
    themeMode: ThemeMode,
    language: AppLanguage,
    content: @Composable () -> Unit
) {
    val colorScheme = when (themeMode) {
        ThemeMode.LIGHT -> LightColorScheme
        ThemeMode.DARK -> DarkColorScheme
        ThemeMode.AMOLED -> AmoledColorScheme
    }

    val direction = if (language == AppLanguage.ARABIC) {
        LayoutDirection.Rtl
    } else {
        LayoutDirection.Ltr
    }

    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MediaGrabTypography,
            content = content
        )
    }
}
```

## 37. `app/src/main/java/com/clean/mediagrab/ui/theme/Type.kt`

```kotlin
package com.clean.mediagrab.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val MediaGrabTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium
    )
)

val TabularNumeralStyle = TextStyle(
    fontFeatureSettings = "tnum"
)
```

## 38. `app/src/main/res/drawable/ic_launcher_background.xml`

```xml
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path
        android:fillColor="#0E1116"
        android:pathData="M0,0h108v108h-108z" />
</vector>
```

## 39. `app/src/main/res/drawable/ic_launcher_foreground.xml`

```xml
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path
        android:fillColor="#14B8A6"
        android:pathData="M50,28h8v30h10L54,74L40,58h10V28z" />
    <path
        android:fillColor="#F8FAFC"
        android:pathData="M34,76h40v6H34z" />
</vector>
```

## 40. `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
```

## 41. `app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
```

## 42. `app/src/main/res/values-ar/strings.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="app_name">MediaGrab</string>
    <string name="nav_home">الرئيسية</string>
    <string name="nav_browser">المتصفح</string>
    <string name="nav_downloads">التنزيلات</string>
    <string name="nav_settings">الإعدادات</string>

    <string name="home_headline">حفظ الفيديو والصوت العام</string>
    <string name="home_subtitle">الصق رابط يوتيوب أو فيسبوك لعرض الجودات المتاحة.</string>
    <string name="url_placeholder">https://youtube.com/… أو facebook.com/…</string>
    <string name="action_paste">لصق</string>
    <string name="action_clear">مسح</string>
    <string name="action_fetch">جلب</string>
    <string name="action_fetch_video">جلب الفيديو</string>
    <string name="action_cancel">إلغاء</string>
    <string name="action_pause">إيقاف مؤقت</string>
    <string name="action_resume">استئناف</string>
    <string name="action_retry">إعادة المحاولة</string>
    <string name="action_play">تشغيل</string>
    <string name="action_share">مشاركة</string>
    <string name="action_open">فتح</string>
    <string name="action_rename">إعادة تسمية</string>
    <string name="action_delete">حذف</string>
    <string name="action_download">تنزيل</string>
    <string name="action_dismiss">إغلاق</string>
    <string name="action_confirm">تأكيد</string>

    <string name="clipboard_detected">تم اكتشاف رابط %1$s في الحافظة</string>
    <string name="clipboard_use">جلب</string>
    <string name="playlist_mode">تنزيل قائمة التشغيل كاملة عند وجودها في الرابط</string>
    <string name="playlist_detected_title">تم اكتشاف رابط قائمة تشغيل</string>
    <string name="playlist_detected_body">يحتوي هذا الرابط على قائمة تشغيل. هل تريد تنزيل هذا الفيديو فقط أم تفعيل وضع قائمة التشغيل؟</string>
    <string name="playlist_single_video">فيديو واحد</string>
    <string name="playlist_full">القائمة كاملة</string>

    <string name="supported_sources">المصادر المدعومة</string>
    <string name="fetching_metadata">جارٍ جلب بيانات الوسائط…</string>
    <string name="engine_initializing">جارٍ تهيئة محرك yt-dlp…</string>
    <string name="engine_not_ready">المحرك لا يزال قيد التهيئة. حاول بعد لحظة.</string>
    <string name="error_invalid_url">أدخل رابط يوتيوب أو فيسبوك صالحاً.</string>
    <string name="error_wifi_only">وضع واي فاي فقط مفعّل. اتصل بشبكة واي فاي أو عطّل الخيار من الإعدادات.</string>

    <string name="picker_video_tab">فيديو</string>
    <string name="picker_audio_tab">صوت</string>
    <string name="picker_options">خيارات</string>
    <string name="picker_embed_thumbnail">تضمين الصورة المصغرة والبيانات</string>
    <string name="picker_download_subs">تنزيل الترجمة</string>
    <string name="picker_no_subs">لا توجد ترجمات متاحة لهذا الفيديو</string>
    <string name="picker_no_formats">لم يتم إرجاع أي صيغ قابلة للتنزيل.</string>
    <string name="picker_size_unknown">الحجم غير محدد</string>

    <string name="browser_url_hint">ابحث أو أدخل رابطاً</string>
    <string name="browser_quick_youtube">يوتيوب</string>
    <string name="browser_quick_facebook">فيسبوك</string>

    <string name="filter_all">الكل</string>
    <string name="filter_in_progress">قيد التنزيل</string>
    <string name="filter_completed">مكتملة</string>
    <string name="filter_failed">فشلت</string>
    <string name="downloads_empty">لا توجد تنزيلات بعد.</string>
    <string name="downloads_empty_filtered">لا توجد عناصر تطابق هذا المرشح.</string>
    <string name="rename_dialog_title">إعادة تسمية الملف</string>
    <string name="delete_dialog_title">حذف التنزيل؟</string>
    <string name="delete_dialog_body">إزالة هذا العنصر من السجل. يمكنك أيضاً حذف الملف المحفوظ إن وجد.</string>
    <string name="delete_with_file">حذف الملف أيضاً</string>

    <string name="phase_queued">في الانتظار</string>
    <string name="phase_preparing">جارٍ التحضير…</string>
    <string name="phase_downloading_video">جارٍ تنزيل الفيديو</string>
    <string name="phase_downloading_audio">جارٍ تنزيل الصوت</string>
    <string name="phase_merging">جارٍ الدمج عبر FFmpeg</string>
    <string name="phase_saving">جارٍ الحفظ في المكتبة</string>
    <string name="phase_completed">مكتمل</string>
    <string name="phase_paused">متوقف مؤقتاً</string>
    <string name="phase_canceled">ملغى</string>
    <string name="phase_failed">فشل</string>

    <string name="settings_general">عام</string>
    <string name="settings_default_quality">الجودة الافتراضية</string>
    <string name="settings_wifi_only">واي فاي فقط</string>
    <string name="settings_wifi_only_desc">منع التنزيل عبر بيانات الجوال</string>
    <string name="settings_engine">محرك yt-dlp</string>
    <string name="settings_engine_version">الإصدار المثبّت: %1$s</string>
    <string name="settings_engine_unknown">لم تتم التهيئة بعد</string>
    <string name="settings_update_engine">تحديث المحرك</string>
    <string name="settings_updating_engine">جارٍ التحديث…</string>
    <string name="settings_cookies">ملف cookies.txt محلي</string>
    <string name="settings_cookies_none">غير مستورد (روابط عامة فقط)</string>
    <string name="settings_cookies_imported">مستورد محلياً على الجهاز</string>
    <string name="settings_cookies_import">استيراد</string>
    <string name="settings_cookies_clear">مسح</string>
    <string name="settings_cookies_note">يُحفظ محلياً فقط ولا يُمرّر إلا لمحرك yt-dlp نحو النطاق المطلوب.</string>
    <string name="settings_browser_data">بيانات المتصفح</string>
    <string name="settings_browser_clear">مسح ذاكرة المتصفح وملفات الارتباط</string>
    <string name="settings_browser_cleared">تم مسح بيانات المتصفح وملفات الارتباط.</string>
    <string name="settings_appearance">المظهر</string>
    <string name="settings_theme">السمة</string>
    <string name="theme_light">فاتح</string>
    <string name="theme_dark">داكن</string>
    <string name="theme_amoled">أسود AMOLED</string>
    <string name="settings_language">اللغة</string>
    <string name="lang_english">English</string>
    <string name="lang_arabic">العربية (RTL)</string>

    <string name="quality_ask">السؤال في كل مرة</string>
    <string name="quality_best">أفضل جودة</string>
    <string name="quality_1080p">1080p</string>
    <string name="quality_720p">720p</string>
    <string name="quality_audio">صوت فقط (M4A)</string>

    <string name="notif_channel_name">التنزيلات</string>
    <string name="notif_channel_desc">يعرض تقدم التنزيل وحالة الاكتمال</string>
    <string name="notif_permission_title">الإشعارات</string>
    <string name="notif_permission_desc">اسمح بالإشعارات لمتابعة تقدم التنزيل في الخلفية.</string>
</resources>
```

## 43. `app/src/main/res/values/strings.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="app_name">MediaGrab</string>
    <string name="nav_home">Home</string>
    <string name="nav_browser">Browser</string>
    <string name="nav_downloads">Downloads</string>
    <string name="nav_settings">Settings</string>

    <string name="home_headline">Save public videos &amp; audio</string>
    <string name="home_subtitle">Paste a YouTube or Facebook link to fetch available formats.</string>
    <string name="url_placeholder">https://youtube.com/… or facebook.com/…</string>
    <string name="action_paste">Paste</string>
    <string name="action_clear">Clear</string>
    <string name="action_fetch">Fetch</string>
    <string name="action_fetch_video">Fetch Video</string>
    <string name="action_cancel">Cancel</string>
    <string name="action_pause">Pause</string>
    <string name="action_resume">Resume</string>
    <string name="action_retry">Retry</string>
    <string name="action_play">Play</string>
    <string name="action_share">Share</string>
    <string name="action_open">Open</string>
    <string name="action_rename">Rename</string>
    <string name="action_delete">Delete</string>
    <string name="action_download">Download</string>
    <string name="action_dismiss">Dismiss</string>
    <string name="action_confirm">Confirm</string>

    <string name="clipboard_detected">Detected %1$s link in clipboard</string>
    <string name="clipboard_use">Fetch</string>
    <string name="playlist_mode">Download full playlist when URL contains one</string>
    <string name="playlist_detected_title">Playlist link detected</string>
    <string name="playlist_detected_body">This URL includes a playlist parameter. Download just this video or enable playlist mode.</string>
    <string name="playlist_single_video">Single video</string>
    <string name="playlist_full">Full playlist</string>

    <string name="supported_sources">Supported sources</string>
    <string name="fetching_metadata">Fetching media metadata…</string>
    <string name="engine_initializing">Initializing yt-dlp engine…</string>
    <string name="engine_not_ready">Engine is still initializing. Please try again in a moment.</string>
    <string name="error_invalid_url">Enter a valid YouTube or Facebook link.</string>
    <string name="error_wifi_only">Wi-Fi only mode is enabled. Connect to Wi-Fi or turn off Wi-Fi only in Settings.</string>

    <string name="picker_video_tab">Video</string>
    <string name="picker_audio_tab">Audio</string>
    <string name="picker_options">Options</string>
    <string name="picker_embed_thumbnail">Embed thumbnail &amp; metadata</string>
    <string name="picker_download_subs">Download subtitles</string>
    <string name="picker_no_subs">No subtitles reported for this video</string>
    <string name="picker_no_formats">No downloadable formats were returned.</string>
    <string name="picker_size_unknown">Size varies</string>

    <string name="browser_url_hint">Search or enter URL</string>
    <string name="browser_quick_youtube">YouTube</string>
    <string name="browser_quick_facebook">Facebook</string>

    <string name="filter_all">All</string>
    <string name="filter_in_progress">In Progress</string>
    <string name="filter_completed">Completed</string>
    <string name="filter_failed">Failed</string>
    <string name="downloads_empty">No downloads yet.</string>
    <string name="downloads_empty_filtered">No items match this filter.</string>
    <string name="rename_dialog_title">Rename file</string>
    <string name="delete_dialog_title">Delete download?</string>
    <string name="delete_dialog_body">Remove this entry from history. You can also delete the saved media file if it exists.</string>
    <string name="delete_with_file">Also delete file</string>

    <string name="phase_queued">Queued</string>
    <string name="phase_preparing">Preparing…</string>
    <string name="phase_downloading_video">Downloading video</string>
    <string name="phase_downloading_audio">Downloading audio</string>
    <string name="phase_merging">Merging with FFmpeg</string>
    <string name="phase_saving">Saving to library</string>
    <string name="phase_completed">Completed</string>
    <string name="phase_paused">Paused</string>
    <string name="phase_canceled">Canceled</string>
    <string name="phase_failed">Failed</string>

    <string name="settings_general">General</string>
    <string name="settings_default_quality">Default quality</string>
    <string name="settings_wifi_only">Wi-Fi only</string>
    <string name="settings_wifi_only_desc">Prevent downloads over mobile data</string>
    <string name="settings_engine">yt-dlp Engine</string>
    <string name="settings_engine_version">Installed version: %1$s</string>
    <string name="settings_engine_unknown">Not initialized yet</string>
    <string name="settings_update_engine">Update engine</string>
    <string name="settings_updating_engine">Updating…</string>
    <string name="settings_cookies">Local cookies.txt</string>
    <string name="settings_cookies_none">Not imported (public links only)</string>
    <string name="settings_cookies_imported">Imported locally on-device</string>
    <string name="settings_cookies_import">Import</string>
    <string name="settings_cookies_clear">Clear</string>
    <string name="settings_cookies_note">Stored strictly on-device and only passed to yt-dlp for the requested media domain.</string>
    <string name="settings_browser_data">Browser data</string>
    <string name="settings_browser_clear">Clear browser cache &amp; cookies</string>
    <string name="settings_browser_cleared">Browser cache and cookies cleared.</string>
    <string name="settings_appearance">Appearance</string>
    <string name="settings_theme">Theme</string>
    <string name="theme_light">Light</string>
    <string name="theme_dark">Dark</string>
    <string name="theme_amoled">True Black AMOLED</string>
    <string name="settings_language">Language</string>
    <string name="lang_english">English</string>
    <string name="lang_arabic">العربية (RTL)</string>

    <string name="quality_ask">Ask every time</string>
    <string name="quality_best">Best</string>
    <string name="quality_1080p">1080p</string>
    <string name="quality_720p">720p</string>
    <string name="quality_audio">Audio only (M4A)</string>

    <string name="notif_channel_name">Downloads</string>
    <string name="notif_channel_desc">Shows live download progress and completion status</string>
    <string name="notif_permission_title">Notifications</string>
    <string name="notif_permission_desc">Allow notifications to see live download progress while the app is in the background.</string>
</resources>
```

## 44. `app/src/main/res/values/themes.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="Theme.MediaGrab" parent="Theme.AppCompat.DayNight.NoActionBar">
        <item name="android:statusBarColor">@android:color/transparent</item>
        <item name="android:navigationBarColor">@android:color/transparent</item>
    </style>
</resources>
```

## 45. `app/src/main/res/xml/file_paths.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<paths>
    <cache-path name="shared_cache" path="/" />
    <files-path name="internal_files" path="/" />
    <external-path name="external_files" path="." />
</paths>
```

## 46. `app/src/main/res/xml/locales_config.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<locale-config xmlns:android="http://schemas.android.com/apk/res/android">
    <locale android:name="en" />
    <locale android:name="ar" />
</locale-config>
```

## 47. `app/src/test/java/com/clean/mediagrab/core/FilenameSanitizerTest.kt`

```kotlin
package com.clean.mediagrab.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilenameSanitizerTest {

    @Test
    fun preservesArabicAndEnglishTitlesAndStripsIllegalChars() {
        val result = FilenameSanitizer.sanitize(
            title = "  درس برمجة: Kotlin/Android <2026>?*\"|  "
        )
        assertEquals("درس برمجة Kotlin Android 2026", result)
    }

    @Test
    fun fallsBackToPlatformAndIdWhenTitleIsBlankOrIllegal() {
        val result = FilenameSanitizer.sanitize(
            title = "///:::***",
            fallbackId = "abc123",
            platform = MediaPlatform.YOUTUBE
        )
        assertEquals("youtube_abc123", result)
    }

    @Test
    fun capsLengthWithoutSplittingSurrogatePairs() {
        val longTitle = "A".repeat(95) + "🎬" + "B".repeat(20)
        val result = FilenameSanitizer.sanitize(title = longTitle, maxLength = 96)
        assertTrue(result.length <= 96)
        assertFalse(Character.isHighSurrogate(result.last()))
    }

    @Test
    fun removesBidiOverrideCharacters() {
        val spoofed = "video\u202Egp4.exe"
        val result = FilenameSanitizer.sanitize(spoofed)
        assertFalse(result.contains('\u202E'))
    }
}
```

## 48. `app/src/test/java/com/clean/mediagrab/core/FormatBuilderTest.kt`

```kotlin
package com.clean.mediagrab.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatBuilderTest {

    @Test
    fun buildsDynamicFormatsFromMetadataJsonAndFiltersDrm() {
        val sampleJson = """
            WARNING: some non-json noise
            {
              "id": "vid_42",
              "title": "Sample Real Clip",
              "uploader": "Demo Channel",
              "duration": 125.0,
              "thumbnail": "https://i.ytimg.com/vi/vid_42/hqdefault.jpg",
              "subtitles": {
                "en": [{"ext": "vtt", "url": "https://example.com/en.vtt"}]
              },
              "formats": [
                {"format_id": "140", "ext": "m4a", "vcodec": "none", "acodec": "mp4a.40.2", "filesize": 2000000},
                {"format_id": "136", "ext": "mp4", "vcodec": "avc1", "acodec": "none", "height": 720, "tbr": 1500.0, "filesize": 10000000},
                {"format_id": "137", "ext": "mp4", "vcodec": "avc1", "acodec": "none", "height": 1080, "tbr": 3000.0, "filesize": 20000000},
                {"format_id": "drm99", "ext": "mp4", "vcodec": "avc1", "acodec": "none", "height": 2160, "has_drm": true, "filesize": 50000000}
              ]
            }
        """.trimIndent()

        val metadata = FormatBuilder.parseMetadata(
            rawOutput = sampleJson,
            sourceUrl = "https://www.youtube.com/watch?v=vid_42",
            platform = MediaPlatform.YOUTUBE
        )

        assertEquals("vid_42", metadata.id)
        assertEquals("Sample Real Clip", metadata.title)
        assertEquals("Demo Channel", metadata.uploader)
        assertEquals(125L, metadata.durationSeconds)
        assertTrue(metadata.hasSubtitles)

        val ids = metadata.formats.map { it.id }
        assertTrue("video_best" in ids)
        assertTrue("video_1080" in ids)
        assertTrue("video_720" in ids)
        assertTrue("audio_m4a" in ids)
        assertTrue("audio_mp3" in ids)
        // 2160p was DRM-only and 480p/360p were not present, so none of them should appear
        assertNull(metadata.formats.firstOrNull { it.id == "video_2160" })
        assertNull(metadata.formats.firstOrNull { it.id == "video_480" })
        assertNull(metadata.formats.firstOrNull { it.id == "video_360" })

        val best = metadata.formats.first { it.id == "video_best" }
        assertEquals(22000000L, best.estimatedBytes)
        val audioM4a = metadata.formats.first { it.id == "audio_m4a" }
        assertNotNull(audioM4a.estimatedBytes)
        assertEquals(2000000L, audioM4a.estimatedBytes)
    }

    @Test(expected = IllegalArgumentException::class)
    fun throwsWhenOutputContainsNoJsonObject() {
        FormatBuilder.parseMetadata(
            rawOutput = "ERROR: Video unavailable",
            sourceUrl = "https://youtu.be/bad",
            platform = MediaPlatform.YOUTUBE
        )
    }
}
```

## 49. `app/src/test/java/com/clean/mediagrab/core/MediaUrlParserTest.kt`

```kotlin
package com.clean.mediagrab.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaUrlParserTest {

    @Test
    fun parsesStandardYouTubeWatchUrl() {
        val result = MediaUrlParser.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertNotNull(result)
        assertEquals(MediaPlatform.YOUTUBE, result?.platform)
        assertEquals("dQw4w9WgXcQ", result?.mediaId)
        assertFalse(result?.isPlaylistUrl ?: true)
    }

    @Test
    fun parsesYouTuBeShortUrlAndShareCaption() {
        val caption = "Watch this cool video! https://youtu.be/abc123XYZ?si=sharetoken). #awesome"
        val result = MediaUrlParser.parse(caption)
        assertNotNull(result)
        assertEquals(MediaPlatform.YOUTUBE, result?.platform)
        assertEquals("abc123XYZ", result?.mediaId)
        assertTrue(result?.normalizedUrl?.startsWith("https://youtu.be/abc123XYZ") == true)
    }

    @Test
    fun parsesYouTubeShortsMobileAndMusicUrls() {
        val shorts = MediaUrlParser.parse("https://youtube.com/shorts/shortId99?feature=share")
        assertEquals("shortId99", shorts?.mediaId)
        assertEquals(MediaPlatform.YOUTUBE, shorts?.platform)

        val mobile = MediaUrlParser.parse("https://m.youtube.com/watch?v=mob123")
        assertEquals("mob123", mobile?.mediaId)

        val music = MediaUrlParser.parse("https://music.youtube.com/watch?v=mus456")
        assertEquals("mus456", music?.mediaId)
    }

    @Test
    fun detectsPlaylistAndStripsPlaylistParams() {
        val url = "https://www.youtube.com/watch?v=vid1&list=PL999&index=2"
        val parsed = MediaUrlParser.parse(url)
        assertNotNull(parsed)
        assertTrue(parsed?.isPlaylistUrl == true)
        assertTrue(parsed?.hasSingleVideoInPlaylist == true)
        val stripped = MediaUrlParser.stripPlaylistParams(url)
        assertEquals("https://www.youtube.com/watch?v=vid1", stripped)
    }

    @Test
    fun parsesFacebookWatchReelAndShareUrls() {
        assertEquals(
            MediaPlatform.FACEBOOK,
            MediaUrlParser.parse("https://fb.watch/ab12CD34/")?.platform
        )
        assertEquals(
            "987654321",
            MediaUrlParser.parse("https://www.facebook.com/watch/?v=987654321")?.mediaId
        )
        assertEquals(
            "reel555",
            MediaUrlParser.parse("https://m.facebook.com/reel/reel555")?.mediaId
        )
        assertEquals(
            "reel777",
            MediaUrlParser.parse("https://web.facebook.com/reels/reel777/")?.mediaId
        )
        assertEquals(
            "1234567890",
            MediaUrlParser.parse("https://www.facebook.com/somepage/videos/1234567890/")?.mediaId
        )
        assertEquals(
            "shareVid",
            MediaUrlParser.parse("https://www.facebook.com/share/v/shareVid/")?.mediaId
        )
        assertEquals(
            "shareReel",
            MediaUrlParser.parse("https://www.facebook.com/share/r/shareReel/")?.mediaId
        )
    }

    @Test
    fun parsesMessyArabicShareCaption() {
        val caption = "شاهد هذا المقطع الرائع: https://www.facebook.com/reel/44556677، رائع جداً!"
        val result = MediaUrlParser.parse(caption)
        assertNotNull(result)
        assertEquals(MediaPlatform.FACEBOOK, result?.platform)
        assertEquals("44556677", result?.mediaId)
    }

    @Test
    fun rejectsNonMediaAndInvalidLinks() {
        assertNull(MediaUrlParser.parse("hello world"))
        assertNull(MediaUrlParser.parse("https://www.google.com/search?q=videos"))
        assertNull(MediaUrlParser.parse("https://www.youtube.com/results?search_query=music"))
        assertNull(MediaUrlParser.parse("https://www.facebook.com/share/p/post123"))
        assertNull(MediaUrlParser.parse("   "))
    }
}
```

## 50. `app/src/test/java/com/clean/mediagrab/core/YtDlpOutputParserTest.kt`

```kotlin
package com.clean.mediagrab.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YtDlpOutputParserTest {

    @Test
    fun parsesVideoDestinationAndProgressLine() {
        val destEvent = YtDlpOutputParser.parseLine(
            "[download] Destination: /data/user/0/app/files/video.f137.mp4"
        )
        assertEquals(DownloadPhase.DOWNLOADING_VIDEO, destEvent.phase)

        val progressEvent = YtDlpOutputParser.parseLine(
            "[download]  42.3% of   15.20MiB at    2.14MiB/s ETA 00:04"
        )
        assertEquals(42.3f, progressEvent.percent ?: -1f, 0.01f)
        assertEquals("2.14MiB/s", progressEvent.speedText)
        assertEquals("00:04", progressEvent.etaText)
    }

    @Test
    fun parsesAudioDestinationPhase() {
        val event = YtDlpOutputParser.parseLine(
            "[download] Destination: /data/user/0/app/files/video.f140.m4a"
        )
        assertEquals(DownloadPhase.DOWNLOADING_AUDIO, event.phase)
    }

    @Test
    fun parsesFfmpegMergeAndExtractStages() {
        val mergeEvent = YtDlpOutputParser.parseLine(
            "[Merger] Merging formats into \"/tmp/output.mp4\""
        )
        assertEquals(DownloadPhase.MERGING, mergeEvent.phase)
        assertEquals(100f, mergeEvent.percent ?: -1f, 0.01f)

        val extractEvent = YtDlpOutputParser.parseLine(
            "[ExtractAudio] Destination: /tmp/output.mp3"
        )
        assertEquals(DownloadPhase.MERGING, extractEvent.phase)
    }

    @Test
    fun humanizesCommonRealFailureMessages() {
        val privateErr = YtDlpOutputParser.parseLine("ERROR: [youtube] xyz: Private video")
        assertEquals(DownloadPhase.FAILED, privateErr.phase)
        assertTrue(privateErr.errorMessage?.contains("private", ignoreCase = true) == true)

        val botErr = YtDlpOutputParser.parseLine(
            "ERROR: Sign in to confirm you're not a bot. Use --cookies-from-browser"
        )
        assertNotNull(botErr.errorMessage)
        assertTrue(botErr.errorMessage!!.contains("cookies.txt", ignoreCase = true))

        val drmErr = YtDlpOutputParser.parseLine("ERROR: This video is DRM protected")
        assertTrue(drmErr.errorMessage?.contains("DRM", ignoreCase = true) == true)

        val rateErr = YtDlpOutputParser.parseLine("ERROR: HTTP Error 429: Too Many Requests")
        assertTrue(rateErr.errorMessage?.contains("429", ignoreCase = true) == true)
    }
}
```
