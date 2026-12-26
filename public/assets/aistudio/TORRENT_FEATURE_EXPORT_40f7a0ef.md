# التصدير الكامل لخاصية تحميل التورنت (FluxGet — BitTorrent Download-Only)

يحتوي هذا الملف على **الكود المصدري الكامل والحرفي** لخاصية تحميل التورنت في مشروع **FluxGet** كما هي حالياً، مع كل الإعدادات والاعتماديات والتكامل والاختبارات، لتتمكن من نقلها إلى أي مشروع Android (Kotlin + Jetpack Compose) آخر مباشرة.

> **ملاحظة:** جميع المقاطع البرمجية أدناه منسوخة حرفياً من ملفات المشروع الحالية بدون تعديل أو اختصار.

---

## الفهرس

1. [ملخص المعمارية والثوابت الأساسية](#1-ملخص-المعمارية-والثوابت-الأساسية)
2. [الاعتماديات وإعدادات Gradle و ProGuard](#2-الاعتماديات-وإعدادات-gradle-و-proguard)
3. [إعدادات AndroidManifest.xml](#3-إعدادات-androidmanifestxml)
4. [ملفات محرك التورنت (Engine Layer — كاملة)](#4-ملفات-محرك-التورنت-engine-layer--كاملة)
   - `BencodeReader.kt`
   - `TorrentCompletionPolicy.kt`
   - `TorrentLinkParser.kt`
   - `TorrentPreviewSupport.kt`
   - `TorrentEngine.kt`
   - `TorrentDownloadAdapter.kt`
5. [ملفات الواجهة وتحميل الحمولة (Feature / UI Layer — كاملة)](#5-ملفات-الواجهة-وتحميل-الحمولة-feature--ui-layer--كاملة)
   - `TorrentPayloadLoader.kt`
   - `TorrentPreviewSheet.kt`
6. [الموارد (الأيقونة والنصوص EN / AR)](#6-الموارد-الأيقونة-والنصوص-en--ar)
7. [ملفات الدعم والتكامل المطلوبة (Supporting Dependencies)](#7-ملفات-الدعم-والتكامل-المطلوبة-supporting-dependencies)
   - `SpeedEtaEstimator.kt`
   - `StorageProbe.kt`
   - `DownloadEngineAdapter.kt`
   - `DownloadModels.kt`
   - مقتطفات `DownloadDao.kt`
   - مقتطفات `FluxGetPreferences.kt`
   - مقتطفات `DownloadStorageManager.kt` (`getStagingDirectory`, `getShareableUri`)
   - مقتطفات `DownloadQueueManager.kt` (تحديث بيانات swarm)
   - `AppContainer.kt` (الربط الكامل للمحرك)
   - مقتطفات `MainActivity.kt` (الاستقبال + المعاينة + الإضافة للطابور)
   - `IntentRouter.kt` (تحليل روابط magnet / .torrent / content://)
   - ملاحظات مكونات الواجهة المشتركة المستخدمة في `TorrentPreviewSheet.kt`
8. [الاختبارات (JVM Unit Tests — كاملة)](#8-الاختبارات-jvm-unit-tests--كاملة)
   - `BencodeReaderTest.kt`
   - `TorrentCompletionPolicyTest.kt`
   - `TorrentLinkParserTest.kt`
   - `TorrentPreviewSupportTest.kt`
9. [قائمة تحقق سريعة للنقل لمشروع آخر](#9-قائمة-تحقق-سريعة-للنقل-لمشروع-آخر)

---

## 1. ملخص المعمارية والثوابت الأساسية

- **المكتبة الأساسية:** `org.libtorrent4j:libtorrent4j:2.1.0-38` مع الحزم الأصلية (`arm64`, `arm`, `x86_64`).
- **تحميل فقط بدون Seeding بعد الاكتمال (Zero Post-Completion Seeding):**
  - يتم تعطيل `active_seeds = 0` و `seeding_outgoing_connections = false`.
  - فور تحقق شرط الاكتمال (`totalWantedBytes > 0 && totalWantedDone >= totalWantedBytes`) عبر `TorrentCompletionPolicy`، يقوم قفل إكتمال متكرر وآمن (`completionLocks`) بإزالة `AUTO_MANAGED`، إيقاف التورنت مؤقتاً، حذفه من الجلسة عبر `sm.remove(handle)` **بدون حذف الملفات**، ثم حذف ملف `.fastresume`.
- **جلسة دافئة واحدة (Warm Singleton `SessionManager`):**
  - تبقى الجلسة نشطة عند إغلاق نافذة المعاينة (`TorrentPreviewSheet`) حتى تظل عقد DHT جاهزة وممتلئة.
  - يتم ضبط `validate_https_trackers = false` داخل libtorrent لتفادي مشاكل OpenSSL/Conscrypt BIO مع بعض المتعقبات على أندرويد.
- **قراءة آمنة لملفات `.torrent`:**
  - حد أقصى لحجم ملف التورنت `10 MB` عبر `TorrentPreviewSupport.readStreamBounded`.
  - محلل Bencode نقي بلغة Kotlin (`BencodeReader`) بدون اعتماد على Android SDK لحساب SHA-1 info-hash من المقطع الخام `info` مع حدود حماية (عمق تداخل `32`، حجم `16 MiB`، عدد عناصر `100_000`).
- **تحليل روابط Magnet نقي (`TorrentLinkParser`):**
  - يدعم `urn:btih:` بصيغة 40 حرف Hex أو 32 حرف Base32، ويفك تشفير `+` كمسافة في `dn=`، بدون اعتماد على `android.net.Uri`.
- **التورنتات الخاصة (Private Torrents):**
  - يحافظ المحرك على جميع المتعقبات الموجودة في ملف `.torrent` أو رابط Magnet ولا يحقن متعقبات خارجية أبداً إذا كان التورنت `isPrivate`.
- **توافق APIs مع `libtorrent4j:2.1.0-38`:**
  - لا يستخدم أي APIs غير متوفرة أو مسببة للانهيار في هذا الإصدار مثل `PERFORMANCE_WARNING` أو `loadState` أو `TorrentInfo.trackers()` أو `TorrentInfo.bencode()` أو `Sha1Hash(String)` أو `.nonZero()`.

---

## 2. الاعتماديات وإعدادات Gradle و ProGuard

### `gradle/libs.versions.toml` (أسطر `libtorrent4j`)

```toml
[versions]
libtorrent4j = "2.1.0-38"
[libraries]
libtorrent4j = { group = "org.libtorrent4j", name = "libtorrent4j", version.ref = "libtorrent4j" }
libtorrent4j-android-arm64 = { group = "org.libtorrent4j", name = "libtorrent4j-android-arm64", version.ref = "libtorrent4j" }
libtorrent4j-android-arm = { group = "org.libtorrent4j", name = "libtorrent4j-android-arm", version.ref = "libtorrent4j" }
libtorrent4j-android-x64 = { group = "org.libtorrent4j", name = "libtorrent4j-android-x86_64", version.ref = "libtorrent4j" }
```

### `app/build.gradle.kts` (SDK + ABI Splits + Packaging + Dependencies)

```kotlin
// --- SDK Versions ---
    namespace = "com.fluxget.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.fluxget.app"
        minSdk = 26
        targetSdk = 35
        versionCode = requestedVersionCode
        versionName = requestedVersionName

// --- ABI Splits ---
    splits {
        abi {
            isEnable = onlyAbi != null
            reset()
            if (onlyAbi != null) {
                include(onlyAbi)
            }
            isUniversalApk = onlyAbi == null
        }
    }

    bundle {
        language {
            enableSplit = false
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",

// --- libtorrent4j Dependencies ---
    implementation(libs.youtubedl.ffmpeg)
    implementation(libs.libtorrent4j)
    implementation(libs.libtorrent4j.android.arm64)
    implementation(libs.libtorrent4j.android.arm)
    implementation(libs.libtorrent4j.android.x64)

    implementation(platform(libs.androidx.compose.bom))
```

> تأكد من تفعيل `useLegacyPackaging = true` داخل `packaging.jniLibs` و `android:extractNativeLibs="true"` داخل `AndroidManifest.xml` حتى يتم تحميل مكتبات `libtorrent4j` الأصلية (`.so`) بشكل صحيح على أجهزة Android 14/15/16.

### `app/proguard-rules.pro` (قواعد الاحتفاظ لـ `libtorrent4j`)

```proguard
# Engine keep rules (libtorrent4j, youtubedl-android, ffmpeg).
-keep class org.libtorrent4j.** { *; }
-dontwarn org.libtorrent4j.**
-keep class com.yausername.youtubedl_android.** { *; }
```

---

## 3. إعدادات `AndroidManifest.xml`

الأذونات المطلوبة + `extractNativeLibs="true"` + `usesCleartextTraffic="true"` (لمتعقبات HTTP) + `intent-filter` لاستقبال روابط `magnet:` وملفات `application/x-bittorrent` والنصوص المشتركة:

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />
    <uses-permission android:name="android.permission.WAKE_LOCK" />
    <uses-permission
        android:name="android.permission.WRITE_EXTERNAL_STORAGE"
        android:maxSdkVersion="29" />
    <uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />

    <application
        android:name=".FluxGetApp"
        android:allowBackup="false"
        android:extractNativeLibs="true"
        android:label="@string/app_name"
        android:supportsRtl="true"
        android:theme="@style/Theme.AppCompat.DayNight.NoActionBar"
        android:usesCleartextTraffic="true">

        <activity
            android:name=".MainActivity"
            android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboardHidden|uiMode"
            android:exported="true"
            android:launchMode="singleTask">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
            <intent-filter>
                <action android:name="android.intent.action.VIEW" />
                <category android:name="android.intent.category.DEFAULT" />
                <category android:name="android.intent.category.BROWSABLE" />
                <data android:scheme="magnet" />
            </intent-filter>
            <intent-filter>
                <action android:name="android.intent.action.VIEW" />
                <category android:name="android.intent.category.DEFAULT" />
                <data android:scheme="content" />
                <data android:mimeType="application/x-bittorrent" />
            </intent-filter>
            <intent-filter>
                <action android:name="android.intent.action.VIEW" />
                <category android:name="android.intent.category.DEFAULT" />
                <data android:scheme="file" />
                <data android:mimeType="application/x-bittorrent" />
            </intent-filter>
            <intent-filter>
                <action android:name="android.intent.action.VIEW" />
                <category android:name="android.intent.category.DEFAULT" />
                <category android:name="android.intent.category.BROWSABLE" />
                <data android:scheme="http" />
                <data android:scheme="https" />
                <data android:mimeType="application/x-bittorrent" />
            </intent-filter>
            <intent-filter>
                <action android:name="android.intent.action.SEND" />
                <category android:name="android.intent.category.DEFAULT" />
                <data android:mimeType="text/plain" />
            </intent-filter>
        </activity>

        <provider
            android:name="androidx.core.content.FileProvider"
            android:authorities="${applicationId}.fileprovider"
            android:exported="false"
            android:grantUriPermissions="true">
            <meta-data
                android:name="android.support.FILE_PROVIDER_PATHS"
                android:resource="@xml/file_paths" />
        </provider>

        <service
```

---

## 4. ملفات محرك التورنت (Engine Layer — كاملة)

المسار في المشروع: `app/src/main/java/com/fluxget/app/engine/torrent/`


### `app/src/main/java/com/fluxget/app/engine/torrent/BencodeReader.kt`
محلل Bencode نقي لحساب SHA-1 info-hash واستخراج الاسم والملفات والمتعقبات وحالة isPrivate.

```kotlin
package com.fluxget.app.engine.torrent

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

sealed interface BencodeValue {
    data class IntValue(val value: Long) : BencodeValue
    data class BytesValue(val bytes: ByteArray) : BencodeValue {
        fun asUtf8(): String = String(bytes, StandardCharsets.UTF_8)

        override fun equals(other: Any?): Boolean =
            this === other || (other is BytesValue && bytes.contentEquals(other.bytes))

        override fun hashCode(): Int = bytes.contentHashCode()
    }
    data class ListValue(val items: List<BencodeValue>) : BencodeValue
    data class DictValue(val entries: Map<String, BencodeValue>) : BencodeValue
}

data class TorrentFileEntry(
    val index: Int,
    val path: String,
    val lengthBytes: Long
)

data class ParsedTorrentMetadata(
    val infoHashHex: String,
    val name: String,
    val trackers: List<String>,
    val isPrivate: Boolean,
    val pieceLength: Long,
    val files: List<TorrentFileEntry>,
    val totalLengthBytes: Long
)

/**
 * Pure-Kotlin strict bencode decoder and `.torrent` metadata extractor.
 * Avoids `TorrentInfo.bencode()` and `TorrentInfo.trackers()` which are unavailable in libtorrent4j 2.1.0-38.
 */
object BencodeReader {

    private const val MAX_NESTING_DEPTH = 32
    private const val MAX_BYTES_LENGTH = 16 * 1024 * 1024 // 16 MiB cap against malformed payloads
    private const val MAX_COLLECTION_ITEMS = 100_000

    fun decode(data: ByteArray): BencodeValue {
        val decoder = Decoder(data)
        val value = decoder.readValue(depth = 0)
        return value
    }

    fun parseTorrentFile(data: ByteArray): ParsedTorrentMetadata {
        val decoder = Decoder(data)
        val rootResult = decoder.readRootDictCapturingInfoSpan()
        val root = rootResult.root
        val infoStart = rootResult.infoStart
        val infoEnd = rootResult.infoEnd

        val infoDict = root.entries["info"] as? BencodeValue.DictValue
            ?: throw IllegalArgumentException("Torrent missing 'info' dictionary")

        val infoHashHex = if (infoStart >= 0 && infoEnd > infoStart && infoEnd <= data.size) {
            val digest = MessageDigest.getInstance("SHA-1")
            digest.update(data, infoStart, infoEnd - infoStart)
            digest.digest().joinToString("") { b -> "%02x".format(b) }
        } else {
            throw IllegalArgumentException("Unable to compute info-hash from 'info' dictionary")
        }

        val trackers = LinkedHashSet<String>()
        (root.entries["announce"] as? BencodeValue.BytesValue)?.asUtf8()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let(trackers::add)

        (root.entries["announce-list"] as? BencodeValue.ListValue)?.items?.forEach { tier ->
            (tier as? BencodeValue.ListValue)?.items?.forEach { entry ->
                (entry as? BencodeValue.BytesValue)?.asUtf8()?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let(trackers::add)
            }
        }

        val isPrivate = (infoDict.entries["private"] as? BencodeValue.IntValue)?.value == 1L
        val pieceLength = (infoDict.entries["piece length"] as? BencodeValue.IntValue)?.value ?: 0L
        val name = (infoDict.entries["name.utf-8"] as? BencodeValue.BytesValue)?.asUtf8()
            ?: (infoDict.entries["name"] as? BencodeValue.BytesValue)?.asUtf8()
            ?: infoHashHex

        val files = mutableListOf<TorrentFileEntry>()
        val multiFiles = infoDict.entries["files"] as? BencodeValue.ListValue
        if (multiFiles != null) {
            multiFiles.items.forEachIndexed { idx, item ->
                val fileDict = item as? BencodeValue.DictValue
                    ?: throw IllegalArgumentException("Malformed entry in 'info.files'")
                val length = (fileDict.entries["length"] as? BencodeValue.IntValue)?.value
                    ?: throw IllegalArgumentException("File entry missing 'length'")
                if (length < 0L) throw IllegalArgumentException("Negative file length")

                val pathList = (fileDict.entries["path.utf-8"] as? BencodeValue.ListValue)
                    ?: (fileDict.entries["path"] as? BencodeValue.ListValue)
                    ?: throw IllegalArgumentException("File entry missing 'path'")
                val joinedPath = pathList.items
                    .mapNotNull { (it as? BencodeValue.BytesValue)?.asUtf8() }
                    .joinToString("/")
                files.add(TorrentFileEntry(index = idx, path = joinedPath, lengthBytes = length))
            }
        } else {
            val singleLength = (infoDict.entries["length"] as? BencodeValue.IntValue)?.value
                ?: throw IllegalArgumentException("Single-file torrent missing 'length'")
            if (singleLength < 0L) throw IllegalArgumentException("Negative file length")
            files.add(TorrentFileEntry(index = 0, path = name, lengthBytes = singleLength))
        }

        val totalLength = files.sumOf { it.lengthBytes }
        return ParsedTorrentMetadata(
            infoHashHex = infoHashHex,
            name = name,
            trackers = trackers.toList(),
            isPrivate = isPrivate,
            pieceLength = pieceLength,
            files = files,
            totalLengthBytes = totalLength
        )
    }

    private data class RootCapture(
        val root: BencodeValue.DictValue,
        val infoStart: Int,
        val infoEnd: Int
    )

    private class Decoder(private val data: ByteArray) {
        private var pos = 0

        fun readRootDictCapturingInfoSpan(): RootCapture {
            requireByte('d'.code.toByte())
            val map = LinkedHashMap<String, BencodeValue>()
            var infoStart = -1
            var infoEnd = -1
            var count = 0
            while (peek() != 'e'.code.toByte()) {
                if (++count > MAX_COLLECTION_ITEMS) throw IllegalArgumentException("Dict too large")
                val key = readBytesValue().asUtf8()
                val valStart = pos
                val value = readValue(depth = 1)
                val valEnd = pos
                if (key == "info") {
                    infoStart = valStart
                    infoEnd = valEnd
                }
                map[key] = value
            }
            pos++ // consume 'e'
            return RootCapture(BencodeValue.DictValue(map), infoStart, infoEnd)
        }

        fun readValue(depth: Int): BencodeValue {
            if (depth > MAX_NESTING_DEPTH) {
                throw IllegalArgumentException("Bencode nesting depth exceeded")
            }
            val b = peek()
            return when {
                b == 'i'.code.toByte() -> readIntValue()
                b == 'l'.code.toByte() -> readListValue(depth)
                b == 'd'.code.toByte() -> readDictValue(depth)
                b in '0'.code.toByte()..'9'.code.toByte() -> readBytesValue()
                else -> throw IllegalArgumentException("Unexpected bencode byte $b at index $pos")
            }
        }

        private fun readIntValue(): BencodeValue.IntValue {
            requireByte('i'.code.toByte())
            val start = pos
            while (pos < data.size && data[pos] != 'e'.code.toByte()) {
                pos++
            }
            if (pos >= data.size) throw IllegalArgumentException("Unterminated bencode integer")
            val text = String(data, start, pos - start, StandardCharsets.US_ASCII)
            pos++ // consume 'e'
            val value = text.toLongOrNull() ?: throw IllegalArgumentException("Invalid integer: $text")
            return BencodeValue.IntValue(value)
        }

        private fun readBytesValue(): BencodeValue.BytesValue {
            val start = pos
            while (pos < data.size && data[pos] != ':'.code.toByte()) {
                pos++
            }
            if (pos >= data.size) throw IllegalArgumentException("Unterminated byte string length")
            val lenText = String(data, start, pos - start, StandardCharsets.US_ASCII)
            val length = lenText.toIntOrNull()
                ?: throw IllegalArgumentException("Invalid byte string length: $lenText")
            if (length < 0 || length > MAX_BYTES_LENGTH) {
                throw IllegalArgumentException("Byte string length out of bounds: $length")
            }
            pos++ // consume ':'
            if (pos + length > data.size) {
                throw IllegalArgumentException("Truncated bencode byte string")
            }
            val bytes = data.copyOfRange(pos, pos + length)
            pos += length
            return BencodeValue.BytesValue(bytes)
        }

        private fun readListValue(depth: Int): BencodeValue.ListValue {
            requireByte('l'.code.toByte())
            val list = ArrayList<BencodeValue>()
            var count = 0
            while (peek() != 'e'.code.toByte()) {
                if (++count > MAX_COLLECTION_ITEMS) throw IllegalArgumentException("List too large")
                list.add(readValue(depth + 1))
            }
            pos++ // consume 'e'
            return BencodeValue.ListValue(list)
        }

        private fun readDictValue(depth: Int): BencodeValue.DictValue {
            requireByte('d'.code.toByte())
            val map = LinkedHashMap<String, BencodeValue>()
            var count = 0
            while (peek() != 'e'.code.toByte()) {
                if (++count > MAX_COLLECTION_ITEMS) throw IllegalArgumentException("Dict too large")
                val key = readBytesValue().asUtf8()
                map[key] = readValue(depth + 1)
            }
            pos++ // consume 'e'
            return BencodeValue.DictValue(map)
        }

        private fun peek(): Byte {
            if (pos >= data.size) throw IllegalArgumentException("Unexpected end of bencode input")
            return data[pos]
        }

        private fun requireByte(expected: Byte) {
            val actual = peek()
            if (actual != expected) {
                throw IllegalArgumentException("Expected byte $expected but found $actual at index $pos")
            }
            pos++
        }
    }
}
```

### `app/src/main/java/com/fluxget/app/engine/torrent/TorrentCompletionPolicy.kt`
سياسة الاكتمال لمنع الإكمال المبكر أثناء جلب الـ metadata.

```kotlin
package com.fluxget.app.engine.torrent

/**
 * Pure-Kotlin completion guard for download-only BitTorrent.
 * Prevents premature completion / removal during metadata fetch when `totalWantedBytes == 0`.
 */
object TorrentCompletionPolicy {

    fun isDownloadComplete(
        totalWantedBytes: Long,
        totalWantedDoneBytes: Long
    ): Boolean {
        if (totalWantedBytes <= 0L) return false
        return totalWantedDoneBytes >= totalWantedBytes
    }
}
```

### `app/src/main/java/com/fluxget/app/engine/torrent/TorrentLinkParser.kt`
محلل روابط magnet: (Hex 40 / Base32 32) وروابط .torrent.

```kotlin
package com.fluxget.app.engine.torrent

import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

data class ParsedMagnetLink(
    val rawUri: String,
    val infoHashHex: String,
    val displayName: String?,
    val trackers: List<String>,
    val exactLengthBytes: Long?
)

/**
 * Pure-Kotlin magnet URI parser (zero Android `Uri` dependency).
 * Supports both 40-char hex and 32-char Base32 `urn:btih:` hashes and decodes query
 * parameters with `URLDecoder.decode` directly (so `+` in `dn=` decodes to space!).
 */
object TorrentLinkParser {

    private const val MAGNET_PREFIX = "magnet:?"
    private const val BTIH_PREFIX = "urn:btih:"
    private const val HEX_HASH_LENGTH = 40
    private const val BASE32_HASH_LENGTH = 32
    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    private val HEX_REGEX = Regex("^[0-9a-fA-F]{40}$")
    private val BASE32_REGEX = Regex("^[A-Za-z2-7]{32}$")

    fun isMagnetUri(raw: String?): Boolean {
        val trimmed = raw?.trim() ?: return false
        return trimmed.startsWith(MAGNET_PREFIX, ignoreCase = true)
    }

    fun parseMagnet(raw: String?): ParsedMagnetLink? {
        val trimmed = raw?.trim() ?: return null
        if (!trimmed.startsWith(MAGNET_PREFIX, ignoreCase = true)) return null

        val query = trimmed.substring(MAGNET_PREFIX.length)
        if (query.isBlank()) return null

        var infoHashHex: String? = null
        var displayName: String? = null
        var exactLength: Long? = null
        val trackers = LinkedHashSet<String>()

        query.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val eqIndex = pair.indexOf('=')
            if (eqIndex <= 0) return@forEach
            val key = decodeComponent(pair.substring(0, eqIndex)).lowercase(Locale.ROOT)
            val rawValue = pair.substring(eqIndex + 1)
            val value = decodeComponent(rawValue).trim()
            if (value.isEmpty()) return@forEach

            when (key) {
                "xt" -> {
                    if (infoHashHex == null) {
                        infoHashHex = extractBtihHex(value)
                    }
                }
                "dn" -> {
                    if (displayName == null) {
                        displayName = value
                    }
                }
                "tr" -> trackers.add(value)
                "xl" -> {
                    if (exactLength == null) {
                        exactLength = value.toLongOrNull()?.takeIf { it >= 0L }
                    }
                }
            }
        }

        val resolvedHash = infoHashHex ?: return null
        return ParsedMagnetLink(
            rawUri = trimmed,
            infoHashHex = resolvedHash,
            displayName = displayName,
            trackers = trackers.toList(),
            exactLengthBytes = exactLength
        )
    }

    private fun extractBtihHex(xtValue: String): String? {
        if (!xtValue.startsWith(BTIH_PREFIX, ignoreCase = true)) return null
        val candidate = xtValue.substring(BTIH_PREFIX.length).trim()
        return when {
            candidate.length == HEX_HASH_LENGTH && HEX_REGEX.matches(candidate) -> {
                candidate.lowercase(Locale.ROOT)
            }
            candidate.length == BASE32_HASH_LENGTH && BASE32_REGEX.matches(candidate) -> {
                decodeBase32ToHex(candidate)
            }
            else -> null
        }
    }

    private fun decodeBase32ToHex(base32: String): String? {
        val upper = base32.uppercase(Locale.ROOT)
        var buffer = 0
        var bitsLeft = 0
        val out = ByteArray(20)
        var outPos = 0

        for (ch in upper) {
            val idx = BASE32_ALPHABET.indexOf(ch)
            if (idx < 0) return null
            buffer = (buffer shl 5) or idx
            bitsLeft += 5
            if (bitsLeft >= 8) {
                bitsLeft -= 8
                if (outPos >= out.size) return null
                out[outPos++] = ((buffer shr bitsLeft) and 0xFF).toByte()
            }
        }
        if (outPos != 20) return null
        return out.joinToString("") { b -> "%02x".format(b) }
    }

    private fun decodeComponent(raw: String): String {
        return runCatching {
            // Do NOT pre-replace '+' with '%2B': '+' encodes spaces in magnet dn= names.
            URLDecoder.decode(raw, StandardCharsets.UTF_8.name())
        }.getOrDefault(raw)
    }
}
```

### `app/src/main/java/com/fluxget/app/engine/torrent/TorrentPreviewSupport.kt`
قراءة محدودة الحجم (10 MB)، منطق اختيار الملفات، منع التكرار، وتسلسل/فك الفهارس المختارة كـ JSON.

```kotlin
package com.fluxget.app.engine.torrent

import com.fluxget.app.data.model.DownloadStatus
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI
import java.util.Locale

enum class TorrentDuplicateAction {
    NONE,
    OPEN_EXISTING,
    WARN_COMPLETED
}

class TorrentPayloadTooLargeException(val maxBytes: Long) :
    IllegalArgumentException("Torrent file exceeds maximum size of $maxBytes bytes")

/**
 * Pure-Kotlin helpers supporting BitTorrent preview, duplicate detection, file selection,
 * and bounded `.torrent` stream reading (zero Android imports for fast JVM unit tests).
 */
object TorrentPreviewSupport {
    const val MAX_TORRENT_FILE_BYTES: Long = 10L * 1024L * 1024L
    private const val STREAM_BUFFER_SIZE = 8 * 1024

    private val EXCLUDED_VIDEO_HOSTS = listOf(
        "youtube.com",
        "youtu.be",
        "facebook.com",
        "fb.watch",
        "fb.com"
    )

    fun resolveDuplicateAction(existingStatus: DownloadStatus?): TorrentDuplicateAction {
        return when (existingStatus) {
            DownloadStatus.COMPLETED -> TorrentDuplicateAction.WARN_COMPLETED
            DownloadStatus.QUEUED,
            DownloadStatus.CONNECTING,
            DownloadStatus.FETCHING_METADATA,
            DownloadStatus.DOWNLOADING,
            DownloadStatus.MERGING,
            DownloadStatus.PAUSED -> TorrentDuplicateAction.OPEN_EXISTING
            DownloadStatus.FAILED,
            DownloadStatus.CANCELLED,
            null -> TorrentDuplicateAction.NONE
        }
    }

    fun computeSelectedBytes(
        files: List<TorrentFileEntry>,
        selectedIndices: Set<Int>
    ): Long {
        if (selectedIndices.isEmpty() || files.isEmpty()) return 0L
        var total = 0L
        for (file in files) {
            if (file.index in selectedIndices && file.lengthBytes > 0L) {
                total += file.lengthBytes
            }
        }
        return total
    }

    /**
     * Serializes selected file indices as a deterministic sorted JSON integer array
     * matching [TorrentDownloadAdapter]'s parser.
     */
    fun serializeSelectedIndices(indices: Set<Int>): String {
        return indices.filter { it >= 0 }.sorted().joinToString(prefix = "[", postfix = "]", separator = ",")
    }

    fun formatElapsedSeconds(seconds: Long): String {
        val safe = seconds.coerceAtLeast(0L)
        val minutes = safe / 60L
        val remSeconds = safe % 60L
        return String.format(Locale.US, "%d:%02d", minutes, remSeconds)
    }

    fun isTorrentExcludedHost(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val host = runCatching { URI(url.trim()).host?.lowercase(Locale.ROOT) }.getOrNull() ?: return false
        return EXCLUDED_VIDEO_HOSTS.any { excluded ->
            host == excluded || host.endsWith(".$excluded")
        }
    }

    fun isSafeTorrentHttpUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val trimmed = url.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        return !isTorrentExcludedHost(trimmed)
    }

    /**
     * Reads at most [maxBytes] from [input] to prevent OOM on malformed or oversized `.torrent` payloads.
     */
    fun readStreamBounded(
        input: InputStream,
        maxBytes: Long = MAX_TORRENT_FILE_BYTES
    ): Result<ByteArray> = runCatching {
        require(maxBytes > 0L) { "maxBytes must be positive" }
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        var totalRead = 0L

        while (true) {
            val remainingAllowed = (maxBytes - totalRead).coerceAtLeast(0L)
            val toRead = minOf(buffer.size.toLong(), remainingAllowed + 1L).toInt()
            val read = input.read(buffer, 0, toRead)
            if (read == -1) break
            totalRead += read
            if (totalRead > maxBytes) {
                throw TorrentPayloadTooLargeException(maxBytes)
            }
            output.write(buffer, 0, read)
        }

        val bytes = output.toByteArray()
        if (bytes.isEmpty()) {
            throw IllegalArgumentException("Torrent file is empty")
        }
        bytes
    }
}
```

### `app/src/main/java/com/fluxget/app/engine/torrent/TorrentEngine.kt`
المحرك الكامل فوق libtorrent4j:2.1.0-38 بجلسة دافئة واحدة وبدون Seeding بعد الاكتمال.

```kotlin
package com.fluxget.app.engine.torrent

import android.content.Context
import android.util.Log
import com.fluxget.app.engine.http.SpeedEtaEstimator
import com.fluxget.app.storage.StorageProbe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.AlertListener
import org.libtorrent4j.AnnounceEntry
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.Vectors
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.FileErrorAlert
import org.libtorrent4j.alerts.ListenFailedAlert
import org.libtorrent4j.alerts.MetadataReceivedAlert
import org.libtorrent4j.alerts.SaveResumeDataAlert
import org.libtorrent4j.alerts.TorrentAlert
import org.libtorrent4j.alerts.TorrentErrorAlert
import org.libtorrent4j.alerts.TorrentFinishedAlert
import org.libtorrent4j.swig.add_torrent_params
import org.libtorrent4j.swig.error_code
import org.libtorrent4j.swig.libtorrent
import org.libtorrent4j.swig.settings_pack
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class TorrentLiveProgress(
    val infoHashHex: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val etaSeconds: Long?,
    val swarmSeeds: Int,
    val swarmPeers: Int,
    val dhtNodes: Int
)

data class TorrentMetadataResult(
    val infoHashHex: String,
    val name: String,
    val totalLengthBytes: Long,
    val files: List<TorrentFileEntry>,
    val trackers: List<String>,
    val isPrivate: Boolean
)

sealed interface TorrentRunResult {
    data class Completed(
        val infoHashHex: String,
        val name: String,
        val saveDirectory: File,
        val totalWantedBytes: Long,
        val primaryFile: File?
    ) : TorrentRunResult

    data class Paused(val fastResumeFile: File?) : TorrentRunResult

    data class Error(val message: String, val isFileError: Boolean = false) : TorrentRunResult
}

data class TorrentDownloadSpec(
    val infoHashHex: String,
    val magnetUri: String? = null,
    val torrentFileBytes: ByteArray? = null,
    val fastResumeFile: File? = null,
    val saveDirectory: File? = null,
    val selectedFileIndices: Set<Int>? = null,
    val sequentialDownload: Boolean = false
)

/**
 * Clean-room, warm-session, download-only BitTorrent engine over `libtorrent4j:2.1.0-38`.
 *
 * Key invariants:
 * - Active downloads keep normal peer exchange enabled so swarms never starve.
 * - Immediately upon reaching `totalWantedBytes > 0 && totalWantedDone >= totalWantedBytes`,
 *   an idempotent per-hash completion lock unsets `AUTO_MANAGED`, pauses, removes the handle
 *   (without deleting downloaded files), deletes `.fastresume`, and completes with zero post-completion seeding.
 * - Keeps the singleton `SessionManager` warm across preview closes so DHT stays populated.
 * - Uses only verified `libtorrent4j:2.1.0-38` APIs (zero `PERFORMANCE_WARNING`, `loadState`,
 *   `TorrentInfo.trackers()`, `TorrentInfo.bencode()`, `Sha1Hash(String)`, `.nonZero()`, or `forceDhtAnnounce()`).
 */
class TorrentEngine(context: Context) {
    private val appContext = context.applicationContext
    private val sessionLock = Any()

    @Volatile
    private var sessionManager: SessionManager? = null

    private val metadataWaiters = ConcurrentHashMap<String, CompletableDeferred<TorrentMetadataResult>>()
    private val resumeWaiters = ConcurrentHashMap<String, CompletableDeferred<ByteArray?>>()
    private val completionLocks = ConcurrentHashMap<String, Boolean>()
    private val finishedEvents = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val errorMessages = ConcurrentHashMap<String, String>()
    private val pausedHashes = ConcurrentHashMap<String, Boolean>()

    private val alertListener = object : AlertListener {
        override fun types(): IntArray = VERIFIED_ALERT_TYPES

        override fun alert(alert: Alert<*>) {
            when (alert.type()) {
                AlertType.LISTEN_FAILED -> {
                    val listenFailed = alert as? ListenFailedAlert ?: return
                    val msg = listenFailed.message().orEmpty()
                    if (msg.contains("enum_route", ignoreCase = true) ||
                        msg.contains("Operation not supported on transport endpoint", ignoreCase = true)
                    ) {
                        // Benign on Android 15/16 due to SELinux restricting NETLINK_ROUTE.
                        Log.d(TAG, "Benign Android route socket notice: $msg")
                    } else {
                        Log.w(TAG, "Listen notice: $msg")
                    }
                }

                AlertType.LISTEN_SUCCEEDED,
                AlertType.DHT_BOOTSTRAP,
                AlertType.DHT_STATS,
                AlertType.TRACKER_REPLY,
                AlertType.TRACKER_WARNING,
                AlertType.TRACKER_ERROR,
                AlertType.PEER_ERROR,
                AlertType.PEER_DISCONNECTED -> Unit

                AlertType.METADATA_RECEIVED -> {
                    val metaAlert = alert as? MetadataReceivedAlert ?: return
                    val handle = metaAlert.handle()
                    if (!handle.isValid) return
                    val hashHex = handle.infoHash().toHex().lowercase()
                    val ti = handle.torrentFile() ?: return
                    val result = buildMetadataFromTorrentInfo(hashHex, ti, emptyList(), false)
                    metadataWaiters.remove(hashHex)?.complete(result)
                }

                AlertType.SAVE_RESUME_DATA -> {
                    val saveAlert = alert as? SaveResumeDataAlert ?: return
                    val hashHex = saveAlert.handle().infoHash().toHex().lowercase()
                    val bytes = runCatching {
                        AddTorrentParams.writeResumeDataBuf(saveAlert.params())
                    }.getOrNull()
                    resumeWaiters.remove(hashHex)?.complete(bytes)
                }

                AlertType.TORRENT_FINISHED -> {
                    val finishedAlert = alert as? TorrentFinishedAlert ?: return
                    val handle = finishedAlert.handle()
                    if (!handle.isValid) return
                    val hashHex = handle.infoHash().toHex().lowercase()
                    val status = handle.status()
                    if (TorrentCompletionPolicy.isDownloadComplete(status.totalWanted(), status.totalWantedDone())) {
                        finishedEvents[hashHex]?.complete(Unit)
                    }
                }

                AlertType.FILE_ERROR -> {
                    val fileErr = alert as? FileErrorAlert ?: return
                    val hashHex = fileErr.handle().infoHash().toHex().lowercase()
                    errorMessages[hashHex] = fileErr.message().ifBlank { "File I/O error" }
                }

                AlertType.TORRENT_ERROR -> {
                    val torrentErr = alert as? TorrentErrorAlert ?: return
                    val hashHex = torrentErr.handle().infoHash().toHex().lowercase()
                    // Verified API: use alert.message(), never torrentErr.error().message().
                    errorMessages[hashHex] = torrentErr.message().ifBlank { "Torrent error" }
                }

                else -> {
                    if (alert is TorrentAlert<*>) {
                        Log.d(TAG, "Torrent alert: ${alert.type()}")
                    }
                }
            }
        }
    }

    fun dhtNodeCount(): Int {
        val sm = sessionManager ?: return 0
        return runCatching { sm.stats().dhtNodes().toInt() }.getOrDefault(0)
    }

    fun ensureWarmSession(): SessionManager {
        sessionManager?.let { return it }
        synchronized(sessionLock) {
            sessionManager?.let { return it }
            val settings = SettingsPack().apply {
                setInteger(settings_pack.int_types.active_downloads.swigValue(), 4)
                setInteger(settings_pack.int_types.active_seeds.swigValue(), 0)
                setInteger(settings_pack.int_types.active_limit.swigValue(), 8)
                setInteger(settings_pack.int_types.connections_limit.swigValue(), 200)

                setBoolean(settings_pack.bool_types.enable_dht.swigValue(), true)
                setBoolean(settings_pack.bool_types.enable_lsd.swigValue(), true)
                setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), true)
                setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), true)
                setBoolean(settings_pack.bool_types.enable_incoming_tcp.swigValue(), true)
                setBoolean(settings_pack.bool_types.enable_outgoing_tcp.swigValue(), true)
                setBoolean(settings_pack.bool_types.enable_incoming_utp.swigValue(), true)
                setBoolean(settings_pack.bool_types.enable_outgoing_utp.swigValue(), true)
                setBoolean(settings_pack.bool_types.seeding_outgoing_connections.swigValue(), false)
                // Scoped strictly to libtorrent to avoid Android OpenSSL/Conscrypt tracker BIO failures.
                setBoolean(settings_pack.bool_types.validate_https_trackers.swigValue(), false)

                setString(settings_pack.string_types.dht_bootstrap_nodes.swigValue(), DHT_BOOTSTRAP_NODES)
                setString(settings_pack.string_types.listen_interfaces.swigValue(), LISTEN_INTERFACES)
            }

            val sm = SessionManager()
            sm.addListener(alertListener)
            sm.start(SessionParams(settings))
            sessionManager = sm
            return sm
        }
    }

    fun getDefaultTorrentSaveDirectory(): File {
        return StorageProbe.selectPosixDirectory(appContext, "Torrents")
            ?: File(appContext.filesDir, "Torrents").also { it.mkdirs() }
    }

    /**
     * Resolves metadata for a `.torrent` payload (synchronously via pure-Kotlin BencodeReader)
     * or a magnet URI (warm DHT/tracker fetch with 60s timeout).
     * Never tears down the warm SessionManager on completion or cancel.
     */
    suspend fun fetchMetadata(
        magnetUri: String? = null,
        torrentFileBytes: ByteArray? = null,
        timeoutMs: Long = METADATA_TIMEOUT_MS
    ): Result<TorrentMetadataResult> = withContext(Dispatchers.IO) {
        if (torrentFileBytes != null && torrentFileBytes.isNotEmpty()) {
            return@withContext runCatching {
                val parsed = BencodeReader.parseTorrentFile(torrentFileBytes)
                TorrentMetadataResult(
                    infoHashHex = parsed.infoHashHex,
                    name = parsed.name,
                    totalLengthBytes = parsed.totalLengthBytes,
                    files = parsed.files,
                    trackers = parsed.trackers,
                    isPrivate = parsed.isPrivate
                )
            }
        }

        val parsedMagnet = TorrentLinkParser.parseMagnet(magnetUri)
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid magnet URI"))
        val hashHex = parsedMagnet.infoHashHex
        val sm = ensureWarmSession()

        val existing = findHandle(sm, hashHex)
        if (existing != null && existing.isValid) {
            existing.torrentFile()?.let { ti ->
                return@withContext Result.success(
                    buildMetadataFromTorrentInfo(hashHex, ti, parsedMagnet.trackers, false)
                )
            }
        }

        val waiter = CompletableDeferred<TorrentMetadataResult>()
        metadataWaiters[hashHex] = waiter
        var createdHandle = false
        try {
            val params = AddTorrentParams.parseMagnetUri(parsedMagnet.rawUri).apply {
                setSavePath(getDefaultTorrentSaveDirectory().absolutePath)
                swig().setFlags(swig().getFlags().and_(TorrentFlags.STOP_WHEN_READY.inv()))
            }
            val ec = error_code()
            val raw = sm.swig().add_torrent(params.swig(), ec)
            if (ec.value() != 0 || !raw.is_valid()) {
                return@withContext Result.failure(IllegalStateException(ec.message().ifBlank { "Unable to add magnet" }))
            }
            createdHandle = true
            val handle = TorrentHandle(raw)
            parsedMagnet.trackers.forEach { tracker ->
                runCatching { handle.addTracker(AnnounceEntry(tracker)) }
            }
            handle.resume()
            handle.forceReannounce()
            handle.forceDHTAnnounce()

            val meta = withTimeoutOrNull(timeoutMs) { waiter.await() }
                ?: return@withContext Result.failure(IllegalStateException("Metadata fetch timed out"))
            Result.success(meta.copy(trackers = (meta.trackers + parsedMagnet.trackers).distinct()))
        } finally {
            metadataWaiters.remove(hashHex)
            // Keep warm SessionManager alive; only clean temporary metadata-only handle if not actively tracked.
            if (createdHandle && !completionLocks.containsKey(hashHex)) {
                findHandle(sm, hashHex)?.let { h ->
                    if (h.isValid && h.status().totalWantedDone() <= 0L) {
                        runCatching {
                            h.unsetFlags(TorrentFlags.AUTO_MANAGED)
                            h.pause()
                            sm.remove(h)
                        }
                    }
                }
            }
        }
    }

    suspend fun download(
        spec: TorrentDownloadSpec,
        onProgress: suspend (TorrentLiveProgress) -> Unit
    ): TorrentRunResult = withContext(Dispatchers.IO) {
        val hashHex = spec.infoHashHex.trim().lowercase()
        if (hashHex.length != 40) {
            return@withContext TorrentRunResult.Error("Invalid torrent info-hash")
        }

        val sm = ensureWarmSession()
        val saveDir = spec.saveDirectory ?: getDefaultTorrentSaveDirectory()
        if (!saveDir.exists()) saveDir.mkdirs()

        pausedHashes.remove(hashHex)
        errorMessages.remove(hashHex)
        completionLocks.remove(hashHex)
        val finishDeferred = CompletableDeferred<Unit>()
        finishedEvents[hashHex] = finishDeferred

        val parsedTorrent = spec.torrentFileBytes?.let { bytes ->
            runCatching { BencodeReader.parseTorrentFile(bytes) }.getOrNull()
        }
        val parsedMagnet = TorrentLinkParser.parseMagnet(spec.magnetUri)
        val isPrivate = parsedTorrent?.isPrivate == true

        val handle = try {
            resolveOrAddHandle(
                sm = sm,
                hashHex = hashHex,
                saveDir = saveDir,
                spec = spec,
                parsedTorrent = parsedTorrent,
                parsedMagnet = parsedMagnet
            )
        } catch (e: Exception) {
            finishedEvents.remove(hashHex)
            return@withContext TorrentRunResult.Error(e.message ?: "Failed to start torrent")
        }

        // Preserve 100% of .torrent and magnet trackers; NEVER inject external trackers into private torrents.
        val trackersToAdd = buildSet {
            parsedTorrent?.trackers?.let(::addAll)
            parsedMagnet?.trackers?.let(::addAll)
        }
        if (!isPrivate || trackersToAdd.isNotEmpty()) {
            trackersToAdd.forEach { tracker ->
                runCatching { handle.addTracker(AnnounceEntry(tracker)) }
            }
        }

        if (spec.sequentialDownload) {
            handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
        } else {
            handle.unsetFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
        }
        handle.unsetFlags(TorrentFlags.STOP_WHEN_READY)

        // Apply file priority selection once torrent info is available.
        var prioritiesApplied = applyFilePrioritiesIfReady(handle, spec.selectedFileIndices)

        handle.resume()
        handle.forceReannounce()
        handle.forceDHTAnnounce()

        val estimator = SpeedEtaEstimator()
        estimator.reset(0L, System.currentTimeMillis())

        try {
            while (handle.isValid) {
                if (pausedHashes[hashHex] == true) {
                    val savedResume = requestAndPersistResume(handle, hashHex, spec.fastResumeFile)
                    handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
                    handle.pause()
                    return@withContext TorrentRunResult.Paused(savedResume)
                }

                if (!prioritiesApplied) {
                    prioritiesApplied = applyFilePrioritiesIfReady(handle, spec.selectedFileIndices)
                }

                val status = handle.status()
                val totalWanted = status.totalWanted()
                val totalWantedDone = status.totalWantedDone()
                val now = System.currentTimeMillis()
                val smooth = estimator.sample(totalWantedDone, totalWanted, now)
                val seeds = status.swig().getList_seeds()
                val peers = status.swig().getList_peers()
                val dhtNodes = dhtNodeCount()

                onProgress(
                    TorrentLiveProgress(
                        infoHashHex = hashHex,
                        downloadedBytes = totalWantedDone,
                        totalBytes = if (totalWanted > 0L) totalWanted else -1L,
                        speedBytesPerSec = smooth.speedBytesPerSec,
                        etaSeconds = smooth.etaSeconds,
                        swarmSeeds = seeds,
                        swarmPeers = peers,
                        dhtNodes = dhtNodes
                    )
                )

                val complete = TorrentCompletionPolicy.isDownloadComplete(totalWanted, totalWantedDone)
                if (complete && (finishDeferred.isCompleted || status.isFinished || status.isSeeding || totalWantedDone >= totalWanted)) {
                    val ti = handle.torrentFile()
                    val displayName = ti?.name()?.takeIf { it.isNotBlank() }
                        ?: parsedTorrent?.name
                        ?: parsedMagnet?.displayName
                        ?: hashHex
                    val primaryFile = resolvePrimaryCompletedFile(saveDir, ti, spec.selectedFileIndices)

                    // Idempotent completion lock: immediately detach and stop any post-completion sharing.
                    completeAndDetach(sm, handle, hashHex, spec.fastResumeFile)

                    return@withContext TorrentRunResult.Completed(
                        infoHashHex = hashHex,
                        name = displayName,
                        saveDirectory = saveDir,
                        totalWantedBytes = totalWanted,
                        primaryFile = primaryFile
                    )
                }

                errorMessages[hashHex]?.let { err ->
                    // File errors abort cleanly; tracker notices never fail the active download.
                    if (err.contains("File I/O", ignoreCase = true) || err.contains("No space", ignoreCase = true)) {
                        return@withContext TorrentRunResult.Error(err, isFileError = true)
                    }
                }

                delay(PROGRESS_POLL_INTERVAL_MS)
            }
            TorrentRunResult.Error(errorMessages[hashHex] ?: "Torrent handle became invalid")
        } finally {
            finishedEvents.remove(hashHex)
        }
    }

    fun requestPause(infoHashHex: String) {
        pausedHashes[infoHashHex.trim().lowercase()] = true
    }

    fun setSequentialDownload(infoHashHex: String, enabled: Boolean) {
        val sm = sessionManager ?: return
        val handle = findHandle(sm, infoHashHex.trim().lowercase()) ?: return
        if (!handle.isValid) return
        if (enabled) {
            handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
        } else {
            handle.unsetFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
        }
    }

    fun removeTorrent(infoHashHex: String, deleteFiles: Boolean, fastResumeFile: File? = null) {
        val hashHex = infoHashHex.trim().lowercase()
        pausedHashes.remove(hashHex)
        completionLocks.remove(hashHex)
        val sm = sessionManager
        if (sm != null) {
            val handle = findHandle(sm, hashHex)
            if (handle != null && handle.isValid) {
                runCatching {
                    handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
                    handle.pause()
                    if (deleteFiles) {
                        sm.remove(handle, SessionHandle.DELETE_FILES)
                    } else {
                        sm.remove(handle)
                    }
                }
            }
        }
        if (fastResumeFile != null && fastResumeFile.exists()) {
            runCatching { fastResumeFile.delete() }
        }
    }

    fun shutdown() {
        synchronized(sessionLock) {
            val sm = sessionManager ?: return
            sessionManager = null
            runCatching {
                sm.removeListener(alertListener)
                sm.stop()
            }
        }
    }

    private fun resolveOrAddHandle(
        sm: SessionManager,
        hashHex: String,
        saveDir: File,
        spec: TorrentDownloadSpec,
        parsedTorrent: ParsedTorrentMetadata?,
        parsedMagnet: ParsedMagnetLink?
    ): TorrentHandle {
        findHandle(sm, hashHex)?.let { existing ->
            if (existing.isValid) return existing
        }

        val loadedResume: add_torrent_params? = if (spec.fastResumeFile != null && spec.fastResumeFile.isFile) {
            runCatching {
                val data = spec.fastResumeFile.readBytes()
                val ec = error_code()
                val loaded = libtorrent.read_resume_data_ex(Vectors.bytes2byte_vector(data), ec)
                if (ec.value() == 0) loaded else null
            }.getOrNull()
        } else {
            null
        }

        val rawParams: add_torrent_params = when {
            loadedResume != null -> {
                if (spec.torrentFileBytes != null && spec.torrentFileBytes.isNotEmpty()) {
                    loadedResume.set_ti(TorrentInfo(spec.torrentFileBytes).swig())
                }
                loadedResume.setSave_path(saveDir.absolutePath)
                loadedResume.setFlags(loadedResume.getFlags().and_(TorrentFlags.STOP_WHEN_READY.inv()))
                loadedResume
            }
            spec.torrentFileBytes != null && spec.torrentFileBytes.isNotEmpty() -> {
                AddTorrentParams().apply {
                    setTorrentInfo(TorrentInfo(spec.torrentFileBytes))
                    setSavePath(saveDir.absolutePath)
                    swig().setFlags(swig().getFlags().and_(TorrentFlags.STOP_WHEN_READY.inv()))
                }.swig()
            }
            parsedMagnet != null -> {
                AddTorrentParams.parseMagnetUri(parsedMagnet.rawUri).apply {
                    setSavePath(saveDir.absolutePath)
                    swig().setFlags(swig().getFlags().and_(TorrentFlags.STOP_WHEN_READY.inv()))
                }.swig()
            }
            else -> error("No magnet URI or .torrent payload supplied for $hashHex")
        }

        val ec = error_code()
        val raw = sm.swig().add_torrent(rawParams, ec)
        if (ec.value() != 0 || !raw.is_valid()) {
            error(ec.message().ifBlank { "Unable to add torrent (${parsedTorrent?.name ?: hashHex})" })
        }
        return TorrentHandle(raw)
    }

    private fun completeAndDetach(
        sm: SessionManager,
        handle: TorrentHandle,
        hashHex: String,
        fastResumeFile: File?
    ) {
        if (completionLocks.putIfAbsent(hashHex, true) != null) return
        runCatching {
            if (handle.isValid) {
                handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
                handle.pause()
                // NEVER pass SessionHandle.DELETE_FILES on completion!
                sm.remove(handle)
            }
        }
        if (fastResumeFile != null && fastResumeFile.exists()) {
            runCatching { fastResumeFile.delete() }
        }
    }

    private suspend fun requestAndPersistResume(
        handle: TorrentHandle,
        hashHex: String,
        fastResumeFile: File?
    ): File? {
        if (fastResumeFile == null || !handle.isValid) return null
        val waiter = CompletableDeferred<ByteArray?>()
        resumeWaiters[hashHex] = waiter
        return try {
            handle.saveResumeData()
            val bytes = withTimeoutOrNull(RESUME_SAVE_TIMEOUT_MS) { waiter.await() } ?: return null
            fastResumeFile.parentFile?.mkdirs()
            fastResumeFile.writeBytes(bytes)
            fastResumeFile
        } finally {
            resumeWaiters.remove(hashHex)
        }
    }

    private fun applyFilePrioritiesIfReady(
        handle: TorrentHandle,
        selectedIndices: Set<Int>?
    ): Boolean {
        val ti = handle.torrentFile() ?: return false
        val numFiles = ti.numFiles()
        if (numFiles <= 0) return false
        val priorities = Array(numFiles) { idx ->
            if (selectedIndices == null || idx in selectedIndices) {
                Priority.DEFAULT
            } else {
                Priority.IGNORE
            }
        }
        handle.prioritizeFiles(priorities)
        return true
    }

    private fun resolvePrimaryCompletedFile(
        saveDir: File,
        ti: TorrentInfo?,
        selectedIndices: Set<Int>?
    ): File? {
        if (ti == null || ti.numFiles() <= 0) return null
        val files = ti.files()
        val chosenIndex = (0 until ti.numFiles()).firstOrNull { idx ->
            selectedIndices == null || idx in selectedIndices
        } ?: 0
        val relative = files.filePath(chosenIndex)
        val candidate = File(saveDir, relative)
        return if (candidate.isFile) candidate else null
    }

    private fun findHandle(sm: SessionManager, hashHex: String): TorrentHandle? {
        return runCatching {
            val sha1 = Sha1Hash.parseHex(hashHex)
            sm.find(sha1)
        }.getOrNull()
    }

    private fun buildMetadataFromTorrentInfo(
        hashHex: String,
        ti: TorrentInfo,
        trackers: List<String>,
        isPrivate: Boolean
    ): TorrentMetadataResult {
        val fs = ti.files()
        val count = ti.numFiles()
        val entries = (0 until count).map { idx ->
            TorrentFileEntry(
                index = idx,
                path = fs.filePath(idx),
                lengthBytes = fs.fileSize(idx)
            )
        }
        return TorrentMetadataResult(
            infoHashHex = hashHex,
            name = ti.name().ifBlank { hashHex },
            totalLengthBytes = ti.totalSize(),
            files = entries,
            trackers = trackers,
            isPrivate = isPrivate
        )
    }

    companion object {
        private const val TAG = "TorrentEngine"
        private const val METADATA_TIMEOUT_MS = 60_000L
        private const val RESUME_SAVE_TIMEOUT_MS = 3_000L
        private const val PROGRESS_POLL_INTERVAL_MS = 500L
        private const val LISTEN_INTERFACES = "0.0.0.0:0,[::]:0"
        private const val DHT_BOOTSTRAP_NODES =
            "router.bittorrent.com:6881,router.utorrent.com:6881,dht.transmissionbt.com:6881,dht.aelitis.com:6881"

        private val VERIFIED_ALERT_TYPES = intArrayOf(
            AlertType.LISTEN_SUCCEEDED.swig(),
            AlertType.LISTEN_FAILED.swig(),
            AlertType.DHT_BOOTSTRAP.swig(),
            AlertType.DHT_STATS.swig(),
            AlertType.TRACKER_REPLY.swig(),
            AlertType.TRACKER_WARNING.swig(),
            AlertType.TRACKER_ERROR.swig(),
            AlertType.METADATA_RECEIVED.swig(),
            AlertType.SAVE_RESUME_DATA.swig(),
            AlertType.TORRENT_FINISHED.swig(),
            AlertType.FILE_ERROR.swig(),
            AlertType.TORRENT_ERROR.swig(),
            AlertType.PEER_ERROR.swig(),
            AlertType.PEER_DISCONNECTED.swig()
        )
    }
}
```

### `app/src/main/java/com/fluxget/app/engine/torrent/TorrentDownloadAdapter.kt`
محوّل ربط TorrentEngine بنظام طابور التحميل الموحد.

```kotlin
package com.fluxget.app.engine.torrent

import android.webkit.MimeTypeMap
import com.fluxget.app.data.model.DownloadEntity
import com.fluxget.app.data.model.DownloadStatus
import com.fluxget.app.data.model.FailureKind
import com.fluxget.app.engine.queue.DownloadEngineAdapter
import com.fluxget.app.engine.queue.EngineExecutionResult
import com.fluxget.app.engine.queue.EngineProgressUpdate
import com.fluxget.app.storage.DownloadStorageManager
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Bridges [TorrentEngine] cleanly into FluxGet's unified DownloadQueueManager.
 * Exposes strictly download-only progress metrics (swarm seeds, peers, DHT nodes).
 */
class TorrentDownloadAdapter(
    private val engine: TorrentEngine,
    private val storageManager: DownloadStorageManager
) : DownloadEngineAdapter {

    override val supportsPauseResume: Boolean = true

    private val activeHashes = ConcurrentHashMap<Long, String>()
    private val activeResumeFiles = ConcurrentHashMap<Long, File>()

    override suspend fun start(
        item: DownloadEntity,
        onUpdate: suspend (EngineProgressUpdate) -> Unit
    ): EngineExecutionResult {
        val hashHex = resolveInfoHash(item)
            ?: return EngineExecutionResult.Failed(
                failureKind = FailureKind.UNSUPPORTED,
                message = "Missing valid torrent info-hash"
            )

        activeHashes[item.id] = hashHex
        val resumeFile = item.fastResumePath?.let(::File)
            ?: File(storageManager.getStagingDirectory("fastresume"), "$hashHex.fastresume")
        activeResumeFiles[item.id] = resumeFile

        val torrentBytes = item.torrentFilePath?.let(::File)
            ?.takeIf { it.isFile }
            ?.let { runCatching { it.readBytes() }.getOrNull() }

        val selectedIndices = parseSelectedIndices(item.selectedFileIndicesJson)

        try {
            onUpdate(
                EngineProgressUpdate(
                    id = item.id,
                    generation = item.generation,
                    status = DownloadStatus.FETCHING_METADATA,
                    downloadedBytes = item.downloadedBytes,
                    totalBytes = item.totalBytes,
                    speedBytesPerSec = 0L,
                    etaSeconds = null,
                    dhtNodes = engine.dhtNodeCount()
                )
            )

            val result = engine.download(
                spec = TorrentDownloadSpec(
                    infoHashHex = hashHex,
                    magnetUri = item.url.takeIf(TorrentLinkParser::isMagnetUri),
                    torrentFileBytes = torrentBytes,
                    fastResumeFile = resumeFile,
                    saveDirectory = engine.getDefaultTorrentSaveDirectory(),
                    selectedFileIndices = selectedIndices,
                    sequentialDownload = item.sequentialDownload
                ),
                onProgress = { progress ->
                    onUpdate(
                        EngineProgressUpdate(
                            id = item.id,
                            generation = item.generation,
                            status = if (progress.totalBytes > 0L) {
                                DownloadStatus.DOWNLOADING
                            } else {
                                DownloadStatus.FETCHING_METADATA
                            },
                            downloadedBytes = progress.downloadedBytes,
                            totalBytes = progress.totalBytes,
                            speedBytesPerSec = progress.speedBytesPerSec,
                            etaSeconds = progress.etaSeconds,
                            swarmSeeds = progress.swarmSeeds,
                            swarmPeers = progress.swarmPeers,
                            dhtNodes = progress.dhtNodes
                        )
                    )
                }
            )

            return when (result) {
                is TorrentRunResult.Completed -> {
                    val primary = result.primaryFile
                    val mime = primary?.extension?.lowercase()?.let { ext ->
                        MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                    }
                    val shareableUri = primary?.let { file ->
                        runCatching { storageManager.getShareableUri(file).toString() }.getOrNull()
                    }
                    EngineExecutionResult.Completed(
                        finalFilename = result.name,
                        mimeType = mime,
                        totalBytes = result.totalWantedBytes,
                        exportedPublicUri = shareableUri
                    )
                }

                is TorrentRunResult.Paused -> EngineExecutionResult.Paused("Paused by user")

                is TorrentRunResult.Error -> EngineExecutionResult.Failed(
                    failureKind = if (result.isFileError) FailureKind.DISK_FULL else FailureKind.TRANSIENT,
                    message = result.message
                )
            }
        } finally {
            activeHashes.remove(item.id, hashHex)
        }
    }

    override suspend fun pause(id: Long) {
        activeHashes[id]?.let(engine::requestPause)
    }

    override suspend fun cancel(id: Long, deleteFiles: Boolean) {
        val hashHex = activeHashes.remove(id)
        val resumeFile = activeResumeFiles.remove(id)
        if (hashHex != null) {
            engine.removeTorrent(
                infoHashHex = hashHex,
                deleteFiles = deleteFiles,
                fastResumeFile = resumeFile
            )
        }
    }

    private fun resolveInfoHash(item: DownloadEntity): String? {
        DownloadEntity.normalizeInfoHash(item.infoHash)?.takeIf { it.length == 40 }?.let { return it }
        return TorrentLinkParser.parseMagnet(item.url)?.infoHashHex
    }

    private fun parseSelectedIndices(json: String?): Set<Int>? {
        if (json.isNullOrBlank()) return null
        val digits = Regex("[0-9]+").findAll(json).mapNotNull { it.value.toIntOrNull() }.toSet()
        return digits.takeIf { it.isNotEmpty() }
    }
}
```

---

## 5. ملفات الواجهة وتحميل الحمولة (Feature / UI Layer — كاملة)

المسار في المشروع: `app/src/main/java/com/fluxget/app/feature/torrent/`


### `app/src/main/java/com/fluxget/app/feature/torrent/TorrentPayloadLoader.kt`
تحميل ملفات `.torrent` من روابط HTTP/HTTPS أو `content://` بحد أقصى 10 MB وحفظها في التخزين المؤقت.

```kotlin
package com.fluxget.app.feature.torrent

import android.content.Context
import android.net.Uri
import com.fluxget.app.engine.torrent.TorrentPayloadTooLargeException
import com.fluxget.app.engine.torrent.TorrentPreviewSupport
import com.fluxget.app.storage.DownloadStorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Safely fetches `.torrent` payloads from HTTP/HTTPS URLs or single-file `content://` intents
 * with a strict 10 MiB cap to prevent out-of-memory errors.
 */
object TorrentPayloadLoader {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun loadFromUrl(
        url: String,
        referer: String? = null,
        maxBytes: Long = TorrentPreviewSupport.MAX_TORRENT_FILE_BYTES
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        if (!TorrentPreviewSupport.isSafeTorrentHttpUrl(url)) {
            return@withContext Result.failure(
                IllegalArgumentException("Unsupported or excluded torrent host")
            )
        }
        runCatching {
            val requestBuilder = Request.Builder()
                .url(url.trim())
                .header("Accept", "application/x-bittorrent, application/octet-stream;q=0.9, */*;q=0.5")
            if (!referer.isNullOrBlank()) {
                requestBuilder.header("Referer", referer)
            }
            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code} while fetching torrent file")
                }
                val body = response.body
                val declaredLength = body.contentLength()
                if (declaredLength > maxBytes) {
                    throw TorrentPayloadTooLargeException(maxBytes)
                }
                body.byteStream().use { stream ->
                    TorrentPreviewSupport.readStreamBounded(stream, maxBytes).getOrThrow()
                }
            }
        }
    }

    suspend fun loadFromContentUri(
        context: Context,
        uri: Uri,
        maxBytes: Long = TorrentPreviewSupport.MAX_TORRENT_FILE_BYTES
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val stream = resolver.openInputStream(uri)
                ?: throw IOException("Unable to open selected torrent file")
            stream.use { input ->
                TorrentPreviewSupport.readStreamBounded(input, maxBytes).getOrThrow()
            }
        }
    }

    fun persistTorrentPayload(
        storageManager: DownloadStorageManager,
        infoHashHex: String,
        bytes: ByteArray
    ): File {
        val safeHash = infoHashHex.trim().lowercase().replace(Regex("[^0-9a-f]"), "")
        val dir = storageManager.getStagingDirectory("torrents")
        if (!dir.exists()) dir.mkdirs()
        val target = File(dir, "$safeHash.torrent")
        target.writeBytes(bytes)
        return target
    }
}
```

### `app/src/main/java/com/fluxget/app/feature/torrent/TorrentPreviewSheet.kt`
واجهة المعاينة الكاملة (Jetpack Compose): جلب الـ metadata، عرض عقد DHT، اختيار الملفات، التحميل التسلسلي، وكشف التكرار.

```kotlin
package com.fluxget.app.feature.torrent

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fluxget.app.R
import com.fluxget.app.core.format.FluxFormatters
import com.fluxget.app.data.db.DownloadDao
import com.fluxget.app.data.model.DownloadEntity
import com.fluxget.app.designsystem.components.FluxBadgeTone
import com.fluxget.app.designsystem.components.FluxBottomSheet
import com.fluxget.app.designsystem.components.FluxStatusBadge
import com.fluxget.app.designsystem.theme.FluxMetricTextStyles
import com.fluxget.app.designsystem.theme.FluxSpacing
import com.fluxget.app.engine.torrent.TorrentDuplicateAction
import com.fluxget.app.engine.torrent.TorrentEngine
import com.fluxget.app.engine.torrent.TorrentFileEntry
import com.fluxget.app.engine.torrent.TorrentMetadataResult
import com.fluxget.app.engine.torrent.TorrentPayloadTooLargeException
import com.fluxget.app.engine.torrent.TorrentPreviewSupport
import kotlinx.coroutines.delay

sealed interface TorrentPreviewRequest {
    data class Magnet(val magnetUri: String) : TorrentPreviewRequest
    data class TorrentUrl(val url: String, val referer: String? = null) : TorrentPreviewRequest
    data class TorrentBytes(val bytes: ByteArray, val displayName: String? = null) : TorrentPreviewRequest {
        override fun equals(other: Any?): Boolean =
            this === other || (other is TorrentBytes && displayName == other.displayName && bytes.contentEquals(other.bytes))

        override fun hashCode(): Int = 31 * bytes.contentHashCode() + (displayName?.hashCode() ?: 0)
    }
}

data class TorrentQueuePayload(
    val metadata: TorrentMetadataResult,
    val magnetUri: String?,
    val torrentFileBytes: ByteArray?,
    val selectedIndices: Set<Int>,
    val selectedBytes: Long,
    val sequentialDownload: Boolean,
    val replacingExistingId: Long?
)

private sealed interface TorrentPreviewLoadState {
    data object Loading : TorrentPreviewLoadState
    data class Ready(
        val metadata: TorrentMetadataResult,
        val torrentBytes: ByteArray?,
        val magnetUri: String?,
        val existing: DownloadEntity?,
        val duplicateAction: TorrentDuplicateAction
    ) : TorrentPreviewLoadState
    data class Error(val messageResId: Int) : TorrentPreviewLoadState
}

/**
 * Download-only BitTorrent preview and file-selection sheet backed by the warm [TorrentEngine].
 * Canceling or closing the sheet NEVER shuts down the warm SessionManager so DHT stays populated.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TorrentPreviewSheet(
    request: TorrentPreviewRequest,
    torrentEngine: TorrentEngine,
    downloadDao: DownloadDao,
    onStartDownload: (TorrentQueuePayload) -> Unit,
    onOpenExisting: (Long) -> Unit,
    onDismissRequest: () -> Unit
) {
    var retryToken by remember(request) { mutableIntStateOf(0) }
    var loadState by remember(request, retryToken) {
        mutableStateOf<TorrentPreviewLoadState>(TorrentPreviewLoadState.Loading)
    }
    var dhtNodes by remember(request, retryToken) { mutableIntStateOf(torrentEngine.dhtNodeCount()) }
    var elapsedSeconds by remember(request, retryToken) { mutableLongStateOf(0L) }
    var selectedIndices by remember(request, retryToken) { mutableStateOf<Set<Int>>(emptySet()) }
    var sequentialDownload by remember(request) { mutableStateOf(false) }

    LaunchedEffect(request, retryToken, loadState is TorrentPreviewLoadState.Loading) {
        if (loadState !is TorrentPreviewLoadState.Loading) return@LaunchedEffect
        val startMs = System.currentTimeMillis()
        while (loadState is TorrentPreviewLoadState.Loading) {
            dhtNodes = torrentEngine.dhtNodeCount()
            elapsedSeconds = (System.currentTimeMillis() - startMs) / 1000L
            delay(1_000L)
        }
    }

    LaunchedEffect(request, retryToken) {
        loadState = TorrentPreviewLoadState.Loading
        when (request) {
            is TorrentPreviewRequest.Magnet -> {
                val result = torrentEngine.fetchMetadata(magnetUri = request.magnetUri)
                result.fold(
                    onSuccess = { meta ->
                        val existing = downloadDao.findByInfoHash(meta.infoHashHex.lowercase())
                        selectedIndices = meta.files.map { it.index }.toSet()
                        loadState = TorrentPreviewLoadState.Ready(
                            metadata = meta,
                            torrentBytes = null,
                            magnetUri = request.magnetUri,
                            existing = existing,
                            duplicateAction = TorrentPreviewSupport.resolveDuplicateAction(existing?.status)
                        )
                    },
                    onFailure = {
                        loadState = TorrentPreviewLoadState.Error(R.string.torrent_error_metadata)
                    }
                )
            }

            is TorrentPreviewRequest.TorrentUrl -> {
                if (!TorrentPreviewSupport.isSafeTorrentHttpUrl(request.url)) {
                    loadState = TorrentPreviewLoadState.Error(R.string.torrent_error_excluded_host)
                    return@LaunchedEffect
                }
                val bytesResult = TorrentPayloadLoader.loadFromUrl(request.url, request.referer)
                val bytes = bytesResult.getOrElse { err ->
                    val resId = if (err is TorrentPayloadTooLargeException) {
                        R.string.torrent_error_too_large
                    } else {
                        R.string.torrent_error_download_failed
                    }
                    loadState = TorrentPreviewLoadState.Error(resId)
                    return@LaunchedEffect
                }
                val metaResult = torrentEngine.fetchMetadata(torrentFileBytes = bytes)
                metaResult.fold(
                    onSuccess = { meta ->
                        val existing = downloadDao.findByInfoHash(meta.infoHashHex.lowercase())
                        selectedIndices = meta.files.map { it.index }.toSet()
                        loadState = TorrentPreviewLoadState.Ready(
                            metadata = meta,
                            torrentBytes = bytes,
                            magnetUri = null,
                            existing = existing,
                            duplicateAction = TorrentPreviewSupport.resolveDuplicateAction(existing?.status)
                        )
                    },
                    onFailure = {
                        loadState = TorrentPreviewLoadState.Error(R.string.torrent_error_invalid_file)
                    }
                )
            }

            is TorrentPreviewRequest.TorrentBytes -> {
                val metaResult = torrentEngine.fetchMetadata(torrentFileBytes = request.bytes)
                metaResult.fold(
                    onSuccess = { meta ->
                        val existing = downloadDao.findByInfoHash(meta.infoHashHex.lowercase())
                        selectedIndices = meta.files.map { it.index }.toSet()
                        loadState = TorrentPreviewLoadState.Ready(
                            metadata = meta,
                            torrentBytes = request.bytes,
                            magnetUri = null,
                            existing = existing,
                            duplicateAction = TorrentPreviewSupport.resolveDuplicateAction(existing?.status)
                        )
                    },
                    onFailure = {
                        loadState = TorrentPreviewLoadState.Error(R.string.torrent_error_invalid_file)
                    }
                )
            }
        }
    }

    val title = when (val state = loadState) {
        is TorrentPreviewLoadState.Ready -> state.metadata.name
        else -> stringResource(id = R.string.torrent_preview_title)
    }

    val subtitle = when (val state = loadState) {
        is TorrentPreviewLoadState.Loading -> stringResource(id = R.string.torrent_fetching_metadata)
        is TorrentPreviewLoadState.Ready -> stringResource(
            id = R.string.torrent_files_summary,
            state.metadata.files.size,
            FluxFormatters.formatBytes(state.metadata.totalLengthBytes)
        )
        is TorrentPreviewLoadState.Error -> null
    }

    FluxBottomSheet(
        onDismissRequest = onDismissRequest,
        title = title,
        subtitle = subtitle
    ) {
        when (val state = loadState) {
            is TorrentPreviewLoadState.Loading -> {
                TorrentLoadingContent(
                    dhtNodes = dhtNodes,
                    elapsedSeconds = elapsedSeconds,
                    onCancel = onDismissRequest
                )
            }

            is TorrentPreviewLoadState.Error -> {
                TorrentErrorContent(
                    message = stringResource(id = state.messageResId),
                    onRetry = { retryToken++ },
                    onCancel = onDismissRequest
                )
            }

            is TorrentPreviewLoadState.Ready -> {
                val selectedBytes = remember(state.metadata.files, selectedIndices) {
                    TorrentPreviewSupport.computeSelectedBytes(state.metadata.files, selectedIndices)
                }

                if (state.metadata.isPrivate) {
                    FluxStatusBadge(
                        label = stringResource(id = R.string.torrent_private_badge),
                        tone = FluxBadgeTone.WARNING
                    )
                    Spacer(modifier = Modifier.height(FluxSpacing.sm))
                }

                if (state.duplicateAction == TorrentDuplicateAction.OPEN_EXISTING && state.existing != null) {
                    TorrentDuplicateBanner(
                        title = stringResource(id = R.string.torrent_duplicate_active_title),
                        description = stringResource(id = R.string.torrent_duplicate_active_desc)
                    )
                    Spacer(modifier = Modifier.height(FluxSpacing.md))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(FluxSpacing.sm)
                    ) {
                        OutlinedButton(
                            onClick = onDismissRequest,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(text = stringResource(id = R.string.action_cancel))
                        }
                        Button(
                            onClick = { onOpenExisting(state.existing.id) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(text = stringResource(id = R.string.torrent_action_open_existing))
                        }
                    }
                    return@FluxBottomSheet
                }

                if (state.duplicateAction == TorrentDuplicateAction.WARN_COMPLETED) {
                    TorrentDuplicateBanner(
                        title = stringResource(id = R.string.torrent_duplicate_completed_title),
                        description = stringResource(id = R.string.torrent_duplicate_completed_desc)
                    )
                    Spacer(modifier = Modifier.height(FluxSpacing.sm))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(
                            id = R.string.torrent_selected_summary,
                            selectedIndices.size,
                            FluxFormatters.formatBytes(selectedBytes)
                        ),
                        style = FluxMetricTextStyles.metadata,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row {
                        TextButton(
                            onClick = { selectedIndices = state.metadata.files.map { it.index }.toSet() }
                        ) {
                            Text(text = stringResource(id = R.string.torrent_select_all))
                        }
                        TextButton(
                            onClick = { selectedIndices = emptySet() }
                        ) {
                            Text(text = stringResource(id = R.string.torrent_select_none))
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                ) {
                    items(
                        items = state.metadata.files,
                        key = { it.index }
                    ) { file ->
                        TorrentFileSelectionRow(
                            entry = file,
                            checked = file.index in selectedIndices,
                            onToggle = {
                                selectedIndices = if (file.index in selectedIndices) {
                                    selectedIndices - file.index
                                } else {
                                    selectedIndices + file.index
                                }
                            }
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(FluxSpacing.sm))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { sequentialDownload = !sequentialDownload }
                        .padding(vertical = FluxSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(id = R.string.torrent_sequential_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(id = R.string.torrent_sequential_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(FluxSpacing.sm))
                    Switch(
                        checked = sequentialDownload,
                        onCheckedChange = { sequentialDownload = it }
                    )
                }

                Spacer(modifier = Modifier.height(FluxSpacing.md))

                val actionLabelRes = if (state.duplicateAction == TorrentDuplicateAction.WARN_COMPLETED) {
                    R.string.torrent_action_redownload
                } else {
                    R.string.torrent_action_start
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(FluxSpacing.sm)
                ) {
                    OutlinedButton(
                        onClick = onDismissRequest,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(text = stringResource(id = R.string.action_cancel))
                    }
                    Button(
                        onClick = {
                            onStartDownload(
                                TorrentQueuePayload(
                                    metadata = state.metadata,
                                    magnetUri = state.magnetUri,
                                    torrentFileBytes = state.torrentBytes,
                                    selectedIndices = selectedIndices,
                                    selectedBytes = selectedBytes,
                                    sequentialDownload = sequentialDownload,
                                    replacingExistingId = state.existing?.id
                                )
                            )
                        },
                        enabled = selectedIndices.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(text = stringResource(id = actionLabelRes))
                    }
                }
            }
        }
    }
}

@Composable
private fun TorrentLoadingContent(
    dhtNodes: Int,
    elapsedSeconds: Long,
    onCancel: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = FluxSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator(modifier = Modifier.size(36.dp))
        Spacer(modifier = Modifier.height(FluxSpacing.md))
        Text(
            text = stringResource(
                id = R.string.torrent_fetching_stats,
                dhtNodes,
                TorrentPreviewSupport.formatElapsedSeconds(elapsedSeconds)
            ),
            style = FluxMetricTextStyles.metadata,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(FluxSpacing.xl))
        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = stringResource(id = R.string.action_cancel))
        }
    }
}

@Composable
private fun TorrentErrorContent(
    message: String,
    onRetry: () -> Unit,
    onCancel: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = FluxSpacing.md)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(FluxSpacing.md)
            )
        }
        Spacer(modifier = Modifier.height(FluxSpacing.lg))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FluxSpacing.sm)
        ) {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.weight(1f)
            ) {
                Text(text = stringResource(id = R.string.action_cancel))
            }
            Button(
                onClick = onRetry,
                modifier = Modifier.weight(1f)
            ) {
                Text(text = stringResource(id = R.string.action_retry))
            }
        }
    }
}

@Composable
private fun TorrentDuplicateBanner(
    title: String,
    description: String
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(FluxSpacing.md)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Spacer(modifier = Modifier.height(FluxSpacing.xxs))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun TorrentFileSelectionRow(
    entry: TorrentFileEntry,
    checked: Boolean,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = FluxSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = { onToggle() }
        )
        Spacer(modifier = Modifier.width(FluxSpacing.xs))
        Text(
            text = entry.path,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(FluxSpacing.sm))
        Text(
            text = FluxFormatters.formatBytes(entry.lengthBytes),
            style = FluxMetricTextStyles.metadata,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}
```

---

## 6. الموارد (الأيقونة والنصوص EN / AR)

### `app/src/main/res/drawable/ic_torrent.xml`

```xml
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
    <path
        android:fillColor="#FF000000"
        android:pathData="M4,4h4v9c0,2.21 1.79,4 4,4s4,-1.79 4,-4V4h4v9c0,4.42 -3.58,8 -8,8s-8,-3.58 -8,-8V4zM4,2h4v2H4V2zM16,2h4v2h-4V2z" />
</vector>
```

### النصوص الإنجليزية — `app/src/main/res/values/strings.xml`

```xml
    <string name="category_torrent">Torrents</string>
    <string name="browser_download_queued">Added to queue: %1$s</string>
    <string name="torrent_preview_title">Torrent preview</string>
    <string name="torrent_fetching_metadata">Fetching torrent metadata…</string>
    <string name="torrent_fetching_stats">DHT nodes: %1$d · %2$s</string>
    <string name="torrent_private_badge">Private</string>
    <string name="torrent_files_summary">%1$d files · %2$s</string>
    <string name="torrent_select_all">All</string>
    <string name="torrent_select_none">None</string>
    <string name="torrent_selected_summary">%1$d selected · %2$s</string>
    <string name="torrent_sequential_title">Sequential download</string>
    <string name="torrent_sequential_desc">Download pieces in stream order</string>
    <string name="torrent_duplicate_active_title">Already in your queue</string>
    <string name="torrent_duplicate_active_desc">This torrent already exists in Downloads. Open it instead of adding a duplicate.</string>
    <string name="torrent_duplicate_completed_title">Already downloaded</string>
    <string name="torrent_duplicate_completed_desc">This torrent previously completed. Starting again will re-download the selected files.</string>
    <string name="torrent_action_open_existing">Open existing</string>
    <string name="torrent_action_start">Start download</string>
    <string name="torrent_action_redownload">Download again</string>
    <string name="torrent_error_metadata">Unable to fetch torrent metadata. Check your connection and retry.</string>
    <string name="torrent_error_too_large">Torrent file exceeds the 10 MB safety limit.</string>
    <string name="torrent_error_invalid_file">This torrent file is invalid or corrupted.</string>
    <string name="torrent_error_excluded_host">Torrent capture is skipped on supported video sites.</string>
    <string name="torrent_error_download_failed">Unable to load the torrent file from this link.</string>
    <string name="downloads_add_url_hint">Paste HTTP, video, magnet, or .torrent link</string>
    <string name="downloads_pick_torrent_file">Choose .torrent file</string>
    <string name="downloads_kind_magnet">Magnet link</string>
    <string name="downloads_kind_torrent">Torrent file</string>
    <string name="downloads_empty_desc">Add a link, pick a .torrent file, or browse the web to capture media.</string>
    <string name="intent_error_unsupported_link">No supported download link was found.</string>
    <string name="settings_group_torrent">BitTorrent (Download-Only)</string>
    <string name="settings_torrent_max_active">Max active torrents</string>
    <string name="settings_torrent_download_only_note">Zero seeding — torrents stop and detach automatically upon completion.</string>
```

### النصوص العربية — `app/src/main/res/values-ar/strings.xml`

```xml
    <string name="category_torrent">تورنت</string>
    <string name="browser_download_queued">أُضيف إلى القائمة: %1$s</string>
    <string name="torrent_preview_title">معاينة التورنت</string>
    <string name="torrent_fetching_metadata">جارٍ جلب بيانات التورنت…</string>
    <string name="torrent_fetching_stats">عُقد DHT: %1$d · %2$s</string>
    <string name="torrent_private_badge">خاص</string>
    <string name="torrent_files_summary">%1$d ملف · %2$s</string>
    <string name="torrent_select_all">الكل</string>
    <string name="torrent_select_none">لا شيء</string>
    <string name="torrent_selected_summary">تم تحديد %1$d · %2$s</string>
    <string name="torrent_sequential_title">تنزيل متسلسل</string>
    <string name="torrent_sequential_desc">تنزيل الأجزاء بترتيب التشغيل</string>
    <string name="torrent_duplicate_active_title">موجود بالفعل في القائمة</string>
    <string name="torrent_duplicate_active_desc">هذا التورنت موجود مسبقاً في التنزيلات. افتحه بدلاً من إضافة نسخة مكررة.</string>
    <string name="torrent_duplicate_completed_title">تم تنزيله مسبقاً</string>
    <string name="torrent_duplicate_completed_desc">اكتمل هذا التورنت سابقاً. البدء من جديد سيعيد تنزيل الملفات المحددة.</string>
    <string name="torrent_action_open_existing">فتح الموجود</string>
    <string name="torrent_action_start">بدء التنزيل</string>
    <string name="torrent_action_redownload">إعادة التنزيل</string>
    <string name="torrent_error_metadata">تعذّر جلب بيانات التورنت. تحقّق من الاتصال وأعد المحاولة.</string>
    <string name="torrent_error_too_large">حجم ملف التورنت يتجاوز حد الأمان (10 ميجابايت).</string>
    <string name="torrent_error_invalid_file">ملف التورنت غير صالح أو تالف.</string>
    <string name="torrent_error_excluded_host">يتم تخطي التقاط التورنت في مواقع الفيديو المدعومة.</string>
    <string name="torrent_error_download_failed">تعذّر تحميل ملف التورنت من هذا الرابط.</string>
    <string name="downloads_add_url_hint">الصق رابط HTTP أو فيديو أو magnet أو ‎.torrent</string>
    <string name="downloads_pick_torrent_file">اختيار ملف ‎.torrent</string>
    <string name="downloads_kind_magnet">رابط Magnet</string>
    <string name="downloads_kind_torrent">ملف تورنت</string>
    <string name="downloads_empty_desc">أضف رابطاً أو اختر ملف ‎.torrent أو تصفّح الويب لالتقاط الوسائط.</string>
    <string name="intent_error_unsupported_link">لم يُعثر على رابط تنزيل مدعوم.</string>
    <string name="settings_group_torrent">BitTorrent (تنزيل فقط)</string>
    <string name="settings_torrent_max_active">أقصى عدد تورنت نشطة</string>
    <string name="settings_torrent_download_only_note">بدون seeding نهائياً — تتوقف ملفات التورنت وتُفصل تلقائياً عند اكتمال التنزيل.</string>
```

---

## 7. ملفات الدعم والتكامل المطلوبة (Supporting Dependencies)

هذه الملفات خارج مجلد التورنت لكن يعتمد عليها المحرك أو واجهة المعاينة بشكل مباشر.

### `app/src/main/java/com/fluxget/app/engine/http/SpeedEtaEstimator.kt`
يستخدمه `TorrentEngine` لتنعيم سرعة التحميل وحساب الوقت المتبقي (ETA).

```kotlin
package com.fluxget.app.engine.http

import kotlin.math.abs
import kotlin.math.ceil

data class SpeedEtaSnapshot(
    val speedBytesPerSec: Long,
    val etaSeconds: Long?
)

/**
 * Single unified speed and ETA calculator combining a short sliding-window throughput
 * ring buffer with asymmetric EMA smoothing and stall decay.
 *
 * Always invoke [sample] on a fixed timer tick (e.g. 250ms–500ms) rather than only when
 * a byte threshold completes, so speed and ETA stay steady and agree at all times.
 */
class SpeedEtaEstimator(
    private val windowMs: Long = DEFAULT_WINDOW_MS,
    private val warmupMs: Long = DEFAULT_WARMUP_MS,
    private val stallZeroSnapMs: Long = DEFAULT_STALL_SNAP_MS,
    private val maxSamples: Int = DEFAULT_MAX_SAMPLES
) {
    private data class Point(val timeMs: Long, val bytes: Long)

    private val ring = ArrayDeque<Point>(maxSamples)
    private var startTimeMs: Long = -1L
    private var lastTimeMs: Long = -1L
    private var lastBytes: Long = -1L
    private var lastProgressTimeMs: Long = -1L
    private var smoothedSpeed: Double = 0.0
    private var smoothedEta: Double = -1.0

    fun reset(initialBytes: Long = 0L, nowMs: Long = -1L) {
        ring.clear()
        startTimeMs = nowMs
        lastTimeMs = nowMs
        lastBytes = initialBytes.coerceAtLeast(0L)
        lastProgressTimeMs = nowMs
        smoothedSpeed = 0.0
        smoothedEta = -1.0
        if (nowMs >= 0L) {
            ring.addLast(Point(nowMs, lastBytes))
        }
    }

    fun sample(downloadedBytes: Long, totalBytes: Long, nowMs: Long): SpeedEtaSnapshot {
        val safeBytes = downloadedBytes.coerceAtLeast(0L)

        // First observation or restarted download resets history cleanly.
        if (startTimeMs < 0L || safeBytes < lastBytes || nowMs < lastTimeMs) {
            reset(safeBytes, nowMs)
            val doneEta = if (totalBytes > 0L && safeBytes >= totalBytes) 0L else null
            return SpeedEtaSnapshot(speedBytesPerSec = 0L, etaSeconds = doneEta)
        }

        val tickDeltaBytes = safeBytes - lastBytes
        val tickDeltaMs = nowMs - lastTimeMs

        if (tickDeltaBytes > 0L) {
            lastProgressTimeMs = nowMs
        }

        if (tickDeltaMs > 0L || ring.isEmpty()) {
            ring.addLast(Point(nowMs, safeBytes))
            while (ring.size > maxSamples) {
                ring.removeFirst()
            }
            while (ring.size > 2 && (nowMs - ring.first().timeMs) > windowMs) {
                ring.removeFirst()
            }
            lastTimeMs = nowMs
            lastBytes = safeBytes
        }

        val oldest = ring.first()
        val spanMs = (nowMs - oldest.timeMs).coerceAtLeast(0L)
        val spanBytes = (safeBytes - oldest.bytes).coerceAtLeast(0L)
        val windowRate = if (spanMs > 0L) {
            (spanBytes.toDouble() * 1000.0) / spanMs.toDouble()
        } else {
            0.0
        }

        val idleMs = (nowMs - lastProgressTimeMs).coerceAtLeast(0L)
        smoothedSpeed = when {
            idleMs >= stallZeroSnapMs -> 0.0
            tickDeltaBytes == 0L && tickDeltaMs > 0L -> {
                val decayed = smoothedSpeed * (1.0 - IDLE_DECAY_ALPHA) + windowRate * IDLE_DECAY_ALPHA
                if (decayed < MIN_DISPLAY_SPEED_BPS) 0.0 else decayed
            }
            smoothedSpeed <= 0.0 -> windowRate
            else -> {
                val relativeChange = abs(windowRate - smoothedSpeed) / smoothedSpeed.coerceAtLeast(1.0)
                val alpha = if (relativeChange > TREND_CHANGE_THRESHOLD) TREND_ALPHA else STEADY_ALPHA
                smoothedSpeed * (1.0 - alpha) + windowRate * alpha
            }
        }

        val displaySpeed = smoothedSpeed.toLong().coerceAtLeast(0L)

        val etaSeconds = computeEtaSeconds(
            downloadedBytes = safeBytes,
            totalBytes = totalBytes,
            speedBps = displaySpeed,
            elapsedMs = nowMs - startTimeMs
        )

        return SpeedEtaSnapshot(
            speedBytesPerSec = displaySpeed,
            etaSeconds = etaSeconds
        )
    }

    private fun computeEtaSeconds(
        downloadedBytes: Long,
        totalBytes: Long,
        speedBps: Long,
        elapsedMs: Long
    ): Long? {
        if (totalBytes <= 0L) return null
        if (downloadedBytes >= totalBytes) {
            smoothedEta = 0.0
            return 0L
        }
        if (elapsedMs < warmupMs || speedBps <= 0L) {
            return null
        }

        val remainingBytes = (totalBytes - downloadedBytes).toDouble()
        val rawEta = remainingBytes / speedBps.toDouble()
        if (!rawEta.isFinite() || rawEta < 0.0) return null

        smoothedEta = if (smoothedEta <= 0.0) {
            rawEta
        } else {
            val ratio = abs(rawEta - smoothedEta) / smoothedEta.coerceAtLeast(1.0)
            val etaAlpha = if (ratio > ETA_BIG_SHIFT_THRESHOLD) ETA_SHIFT_ALPHA else ETA_STEADY_ALPHA
            smoothedEta * (1.0 - etaAlpha) + rawEta * etaAlpha
        }

        return ceil(smoothedEta).toLong().coerceAtLeast(1L)
    }

    companion object {
        const val DEFAULT_WINDOW_MS = 4_000L
        const val DEFAULT_WARMUP_MS = 2_000L
        const val DEFAULT_STALL_SNAP_MS = 3_500L
        const val DEFAULT_MAX_SAMPLES = 32

        private const val STEADY_ALPHA = 0.20
        private const val TREND_ALPHA = 0.42
        private const val IDLE_DECAY_ALPHA = 0.30
        private const val TREND_CHANGE_THRESHOLD = 0.35
        private const val MIN_DISPLAY_SPEED_BPS = 64.0

        private const val ETA_STEADY_ALPHA = 0.22
        private const val ETA_SHIFT_ALPHA = 0.45
        private const val ETA_BIG_SHIFT_THRESHOLD = 0.40
    }
}
```

### `app/src/main/java/com/fluxget/app/storage/StorageProbe.kt`
يستخدمه `TorrentEngine.getDefaultTorrentSaveDirectory()` لاختيار مجلد حفظ آمن للتورنت.

```kotlin
package com.fluxget.app.storage

import android.content.Context
import android.os.Build
import android.os.Environment
import android.util.Log
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.UUID

/**
 * Verifies real random-access POSIX writability (write -> seek(4096) -> write -> read back -> delete)
 * instead of trusting File.canWrite(), which lies on Android 11-16 Scoped Storage paths.
 */
object StorageProbe {
    private const val TAG = "StorageProbe"
    private const val SEEK_OFFSET = 4096L
    private val HEAD_SIGNATURE = "FXGT_HEAD_PROBE".toByteArray(Charsets.US_ASCII)
    private val TAIL_SIGNATURE = "FXGT_TAIL_PROBE".toByteArray(Charsets.US_ASCII)

    /**
     * Pure JVM random-access writability check safe to call directly in unit tests.
     * Always deletes the temporary probe file in finally.
     */
    fun isRandomAccessWritable(directory: File): Boolean {
        if (!directory.exists() && !directory.mkdirs()) {
            return false
        }
        if (!directory.isDirectory) {
            return false
        }

        val probeFile = File(directory, ".fluxget_probe_${UUID.randomUUID()}.tmp")
        return try {
            RandomAccessFile(probeFile, "rw").use { raf ->
                raf.seek(0L)
                raf.write(HEAD_SIGNATURE)
                raf.seek(SEEK_OFFSET)
                raf.write(TAIL_SIGNATURE)
                raf.fd.sync()
            }

            RandomAccessFile(probeFile, "r").use { raf ->
                if (raf.length() < SEEK_OFFSET + TAIL_SIGNATURE.size) {
                    return false
                }
                val headRead = ByteArray(HEAD_SIGNATURE.size)
                val tailRead = ByteArray(TAIL_SIGNATURE.size)
                raf.seek(0L)
                raf.readFully(headRead)
                raf.seek(SEEK_OFFSET)
                raf.readFully(tailRead)
                headRead.contentEquals(HEAD_SIGNATURE) && tailRead.contentEquals(TAIL_SIGNATURE)
            }
        } catch (e: IOException) {
            Log.w(TAG, "Random-access probe failed for ${directory.absolutePath}: ${e.message}")
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Random-access probe denied for ${directory.absolutePath}: ${e.message}")
            false
        } finally {
            if (probeFile.exists() && !probeFile.delete()) {
                probeFile.deleteOnExit()
            }
        }
    }

    /**
     * Selects a verified random-access writable directory for POSIX engines
     * (HTTP segments, yt-dlp staging, BitTorrent).
     * On Android 11+ (R+), avoids public /Download/ paths where direct POSIX writes fail with EACCES.
     */
    fun selectPosixDirectory(context: Context, subdir: String): File? {
        val safeSubdir = FilenameSanitizer.sanitize(subdir, fallbackBase = "downloads")
        val candidates = buildList {
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { extDownloads ->
                add(File(extDownloads, safeSubdir))
            }
            add(File(context.filesDir, "downloads/$safeSubdir"))
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                @Suppress("DEPRECATION")
                val publicDownloads = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS
                )
                add(File(publicDownloads, "FluxGet/$safeSubdir"))
            }
        }
        return candidates.firstOrNull(::isRandomAccessWritable)
    }
}
```

### `app/src/main/java/com/fluxget/app/engine/queue/DownloadEngineAdapter.kt`
الواجهة التي ينفذها `TorrentDownloadAdapter`.

```kotlin
package com.fluxget.app.engine.queue

import com.fluxget.app.data.model.DownloadEntity
import com.fluxget.app.data.model.DownloadStatus
import com.fluxget.app.data.model.FailureKind

data class EngineProgressUpdate(
    val id: Long,
    val generation: Long,
    val status: DownloadStatus,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val etaSeconds: Long?,
    val swarmSeeds: Int = 0,
    val swarmPeers: Int = 0,
    val dhtNodes: Int = 0
)

sealed interface EngineExecutionResult {
    data class Completed(
        val finalFilename: String,
        val mimeType: String?,
        val totalBytes: Long,
        val exportedPublicUri: String?
    ) : EngineExecutionResult

    data class Paused(val reason: String? = null) : EngineExecutionResult

    data class Failed(
        val failureKind: FailureKind,
        val message: String
    ) : EngineExecutionResult
}

/**
 * Uniform contract implemented identically by HTTP, yt-dlp, and download-only BitTorrent engines.
 */
interface DownloadEngineAdapter {
    val supportsPauseResume: Boolean

    suspend fun start(
        item: DownloadEntity,
        onUpdate: suspend (EngineProgressUpdate) -> Unit
    ): EngineExecutionResult

    suspend fun pause(id: Long)

    suspend fun cancel(id: Long, deleteFiles: Boolean)
}
```

### `app/src/main/java/com/fluxget/app/data/model/DownloadModels.kt`
نموذج قاعدة البيانات (Room) وحقول التورنت (`infoHash` بفهرس فريد `unique = true`, `selectedFileIndicesJson`, `sequentialDownload`, `isPrivateTorrent`, `torrentFilePath`, `fastResumePath`, `swarmSeeds`, `swarmPeers`, `dhtNodes`) وحالة `FETCHING_METADATA` و `DownloadEngineType.TORRENT`.

```kotlin
package com.fluxget.app.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.fluxget.app.storage.DownloadCategory

enum class DownloadEngineType {
    HTTP,
    YTDLP,
    TORRENT
}

/**
 * Strictly download-only lifecycle states.
 * Completed downloads detach immediately with zero post-completion seeding.
 */
enum class DownloadStatus {
    QUEUED,
    CONNECTING,
    FETCHING_METADATA,
    DOWNLOADING,
    MERGING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED;

    val isActive: Boolean
        get() = this == CONNECTING ||
            this == FETCHING_METADATA ||
            this == DOWNLOADING ||
            this == MERGING

    val isRunnable: Boolean
        get() = this == QUEUED || isActive

    val isTerminal: Boolean
        get() = this == COMPLETED || this == CANCELLED
}

enum class FailureKind {
    NONE,
    TRANSIENT,
    NETWORK_OFFLINE,
    RATE_LIMITED,
    AUTH_OR_LOGIN,
    LINK_EXPIRED,
    DISK_FULL,
    PERMISSION_DENIED,
    UNSUPPORTED,
    DRM,
    INVALID_OUTPUT,
    UNKNOWN
}

/**
 * Single Room record representing an HTTP, yt-dlp, or download-only BitTorrent task.
 * Note: Long-lived session cookies are never persisted in plaintext here; only the
 * opt-in boolean flag is stored.
 */
@Entity(
    tableName = "downloads",
    indices = [
        Index(value = ["infoHash"], unique = true),
        Index(value = ["status"]),
        Index(value = ["queueOrder"]),
        Index(value = ["createdAt"])
    ]
)
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    // Core metadata
    val engineType: DownloadEngineType,
    val url: String,
    val finalFilename: String,
    val category: DownloadCategory = DownloadCategory.OTHER,
    val mimeType: String? = null,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val failureKind: FailureKind = FailureKind.NONE,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val completedAt: Long? = null,

    // Progress (speed persisted as 0 when inactive)
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val supportsRange: Boolean = false,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,

    // Storage
    val tempPath: String? = null,
    val destinationUri: String? = null,
    val exportedPublicUri: String? = null,
    val stagingDir: String? = null,

    // HTTP metadata
    val etag: String? = null,
    val lastModified: String? = null,
    val referer: String? = null,
    val userAgent: String? = null,
    val useOptInCookies: Boolean = false,
    val headersJson: String? = null,
    val retryCount: Int = 0,
    val maxRetries: Int = 5,
    val segmentMapJson: String? = null,
    val plannedConnections: Int = 4,
    val maxConnections: Int = 8,

    // yt-dlp metadata
    val mediaTitle: String? = null,
    val thumbnailUrl: String? = null,
    val formatSelector: String? = null,
    val targetExtension: String? = null,
    val extractAudioFormat: String? = null,
    val durationSeconds: Long? = null,

    // BitTorrent metadata (strictly download-only)
    val infoHash: String? = null,
    val selectedFileIndicesJson: String? = null,
    val sequentialDownload: Boolean = false,
    val isPrivateTorrent: Boolean = false,
    val torrentFilePath: String? = null,
    val fastResumePath: String? = null,
    val swarmSeeds: Int = 0,
    val swarmPeers: Int = 0,
    val dhtNodes: Int = 0,

    // Queue controls & stale-callback guard
    val queueOrder: Long = 0L,
    val wifiOnly: Boolean = false,
    val pausedByUser: Boolean = false,
    val priority: Int = 0,
    val generation: Long = 0L
) {
    companion object {
        fun normalizeInfoHash(raw: String?): String? {
            val cleaned = raw?.trim()?.lowercase()?.takeIf(String::isNotEmpty) ?: return null
            return cleaned
        }
    }
}
```

### مقتطفات `app/src/main/java/com/fluxget/app/data/db/DownloadDao.kt`
الاستعلامات الخاصة بالتورنت في Room DAO:

```kotlin

    @Query("SELECT * FROM downloads WHERE infoHash = :normalizedHash LIMIT 1")
    suspend fun findByInfoHash(normalizedHash: String): DownloadEntity?

    ): Int

    @Query(
        """
        UPDATE downloads
        SET swarmSeeds = :swarmSeeds,
            swarmPeers = :swarmPeers,
            dhtNodes = :dhtNodes,
            updatedAt = :updatedAt
        WHERE id = :id
          AND generation = :expectedGeneration
          AND status IN ('FETCHING_METADATA', 'DOWNLOADING')
        """
    )
    suspend fun updateTorrentSwarmIfCurrent(
        id: Long,
        expectedGeneration: Long,
        swarmSeeds: Int,
        swarmPeers: Int,
        dhtNodes: Int,
        updatedAt: Long
    ): Int
```

### مقتطفات `app/src/main/java/com/fluxget/app/data/prefs/FluxGetPreferences.kt`
تفضيلات التورنت (`TorrentPrefs`):

```kotlin
data class TorrentPrefs(
    val sequentialDownloadDefault: Boolean = false,
    val maxActiveTorrents: Int = 2
)

    suspend fun setTorrentSequentialDefault(enabled: Boolean) {
        dataStore.edit { it[KEY_TORRENT_SEQUENTIAL_DEFAULT] = enabled }
    }

    suspend fun setMaxActiveTorrents(count: Int) {
        dataStore.edit { it[KEY_MAX_ACTIVE_TORRENTS] = count.coerceIn(1, 4) }
    }

    private fun readTorrentPrefs(prefs: Preferences): TorrentPrefs = TorrentPrefs(
        sequentialDownloadDefault = prefs[KEY_TORRENT_SEQUENTIAL_DEFAULT] ?: false,
        maxActiveTorrents = (prefs[KEY_MAX_ACTIVE_TORRENTS] ?: 2).coerceIn(1, 4)
    )
```

### مقتطفات `app/src/main/java/com/fluxget/app/storage/DownloadStorageManager.kt`
الدالتان اللتان يستدعيهما `TorrentPayloadLoader` و `TorrentDownloadAdapter`:

```kotlin
    fun getStagingDirectory(subdir: String = "staging"): File {
        return StorageProbe.selectPosixDirectory(appContext, subdir)
            ?: File(appContext.filesDir, "downloads/$subdir").also { it.mkdirs() }
    }

    fun getAppManagedDownloadsDir(
        category: DownloadCategory? = null,
        useCategorySubfolder: Boolean = false
    ): File {

    fun getShareableUri(file: File): Uri {
        return FileProvider.getUriForFile(appContext, fileProviderAuthority(), file)
    }

    fun createOpenFileIntent(uri: Uri, mimeType: String?): Intent {
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType ?: DEFAULT_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
```

### مقتطف `app/src/main/java/com/fluxget/app/engine/queue/DownloadQueueManager.kt`
كيفية تحديث إحصائيات swarm للتورنت أثناء التقدم:

```kotlin

    override suspend fun updateProgressIfCurrent(update: EngineProgressUpdate): Int {
        val rows = dao.updateProgressIfCurrent(
            id = update.id,
            expectedGeneration = update.generation,
            status = update.status,
            downloadedBytes = update.downloadedBytes,
            totalBytes = update.totalBytes,
            speedBytesPerSec = update.speedBytesPerSec,
            etaSeconds = update.etaSeconds,
            updatedAt = System.currentTimeMillis()
        )
        if (rows > 0 && (update.swarmSeeds > 0 || update.swarmPeers > 0 || update.dhtNodes > 0)) {
            dao.updateTorrentSwarmIfCurrent(
                id = update.id,
                expectedGeneration = update.generation,
                swarmSeeds = update.swarmSeeds,
                swarmPeers = update.swarmPeers,
                dhtNodes = update.dhtNodes,
                updatedAt = System.currentTimeMillis()
            )
        }
        return rows
    }
```

### `app/src/main/java/com/fluxget/app/core/container/AppContainer.kt`
طريقة إنشاء وربط `TorrentEngine` و `TorrentDownloadAdapter` داخل `DownloadQueueManager`:

```kotlin
package com.fluxget.app.core.container

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import com.fluxget.app.core.ui.UiEventBus
import com.fluxget.app.data.db.DownloadDao
import com.fluxget.app.data.db.FluxGetDatabase
import com.fluxget.app.data.model.DownloadEngineType
import com.fluxget.app.data.model.DownloadEntity
import com.fluxget.app.data.model.FailureKind
import com.fluxget.app.data.prefs.FluxGetPreferences
import com.fluxget.app.engine.http.TokenBucketSpeedLimiter
import com.fluxget.app.engine.queue.DownloadEngineAdapter
import com.fluxget.app.engine.queue.DownloadForegroundService
import com.fluxget.app.engine.queue.DownloadNotificationHelper
import com.fluxget.app.engine.queue.DownloadQueueManager
import com.fluxget.app.engine.queue.EngineProgressUpdate
import com.fluxget.app.engine.queue.HttpDownloadAdapter
import com.fluxget.app.engine.queue.NetworkConnectivityMonitor
import com.fluxget.app.engine.queue.QueuePlatformHooks
import com.fluxget.app.engine.queue.RoomQueuePersistence
import com.fluxget.app.engine.torrent.TorrentDownloadAdapter
import com.fluxget.app.engine.torrent.TorrentEngine
import com.fluxget.app.engine.ytdlp.YtDlpDownloadAdapter
import com.fluxget.app.engine.ytdlp.YtDlpEngine
import com.fluxget.app.storage.DownloadStorageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Manual constructor-injected dependency container attached to FluxGetApp.
 * Strictly retains applicationContext only — never Activity or View references.
 */
class AppContainer(context: Context) {
    val applicationContext: Context = context.applicationContext
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val preferences: FluxGetPreferences by lazy { FluxGetPreferences(applicationContext) }
    val database: FluxGetDatabase by lazy { FluxGetDatabase.getInstance(applicationContext) }
    val downloadDao: DownloadDao by lazy { database.downloadDao() }
    val uiEventBus: UiEventBus by lazy { UiEventBus() }
    val storageManager: DownloadStorageManager by lazy { DownloadStorageManager(applicationContext) }
    val speedLimiter: TokenBucketSpeedLimiter by lazy { TokenBucketSpeedLimiter() }
    val notificationHelper: DownloadNotificationHelper by lazy {
        DownloadNotificationHelper(applicationContext)
    }

    private val titleCache = ConcurrentHashMap<Long, String>()

    @Volatile
    private var lastServiceActive: Boolean = false

    val httpAdapter: HttpDownloadAdapter by lazy {
        HttpDownloadAdapter(
            dao = downloadDao,
            storageManager = storageManager,
            preferences = preferences,
            speedLimiter = speedLimiter
        )
    }

    val ytDlpEngine: YtDlpEngine by lazy {
        YtDlpEngine(applicationContext)
    }

    val ytDlpAdapter: YtDlpDownloadAdapter by lazy {
        YtDlpDownloadAdapter(
            engine = ytDlpEngine,
            storageManager = storageManager,
            preferences = preferences
        )
    }

    val torrentEngine: TorrentEngine by lazy {
        TorrentEngine(applicationContext)
    }

    val torrentAdapter: TorrentDownloadAdapter by lazy {
        TorrentDownloadAdapter(
            engine = torrentEngine,
            storageManager = storageManager
        )
    }

    private val queueHooks = object : QueuePlatformHooks {
        override fun onActiveStateChanged(hasActiveDownloads: Boolean) {
            if (hasActiveDownloads == lastServiceActive) return
            lastServiceActive = hasActiveDownloads
            if (hasActiveDownloads) {
                DownloadForegroundService.startOrUpdate(
                    context = applicationContext,
                    activeCount = 1,
                    totalSpeedBps = 0L
                )
            } else {
                notificationHelper.clearAllActiveNotifications()
                DownloadForegroundService.stop(applicationContext)
            }
        }

        override fun onProgressTick(activeItems: List<EngineProgressUpdate>, totalSpeedBps: Long) {
            if (activeItems.isEmpty()) return
            notificationHelper.updateActiveNotifications(
                items = activeItems,
                titleLookup = { id -> titleCache[id] ?: "FluxGet" },
                totalSpeedBps = totalSpeedBps
            )
        }

        override fun onDownloadCompleted(item: DownloadEntity, exportedUri: String?) {
            notificationHelper.postCompleted(item, exportedUri)
        }

        override fun onDownloadFailed(item: DownloadEntity, failureKind: FailureKind, message: String) {
            notificationHelper.postFailed(item, message)
        }
    }

    val queueManager: DownloadQueueManager by lazy {
        val adapters = mutableMapOf<DownloadEngineType, DownloadEngineAdapter>(
            DownloadEngineType.HTTP to httpAdapter,
            DownloadEngineType.YTDLP to ytDlpAdapter,
            DownloadEngineType.TORRENT to torrentAdapter
        )
        DownloadQueueManager(
            persistence = RoomQueuePersistence(downloadDao),
            adapters = adapters,
            platformHooks = queueHooks,
            scope = appScope
        )
    }

    val networkMonitor: NetworkConnectivityMonitor by lazy {
        NetworkConnectivityMonitor(applicationContext) { connected, wifi ->
            queueManager.updateNetworkState(networkConnected = connected, wifiConnected = wifi)
        }
    }

    fun startBackgroundObservers() {
        networkMonitor.start()
        appScope.launch {
            preferences.downloadPrefs
                .map { it.maxConcurrentDownloads to it.speedLimitBytesPerSec }
                .distinctUntilChanged()
                .collect { (maxConcurrent, speedLimit) ->
                    queueManager.setMaxConcurrentDownloads(maxConcurrent)
                    speedLimiter.setLimitBytesPerSec(speedLimit)
                }
        }
        appScope.launch {
            downloadDao.observeAll().collect { items ->
                titleCache.clear()
                for (item in items) {
                    titleCache[item.id] = item.finalFilename
                }
            }
        }
        appScope.launch {
            queueManager.onAppStartupRecovery(autoStartQueued = true)
        }
    }
}

val LocalAppContainer = staticCompositionLocalOf<AppContainer> {
    error("AppContainer has not been provided via LocalAppContainer.")
}
```

### مقتطفات `app/src/main/java/com/fluxget/app/MainActivity.kt`
عرض `TorrentPreviewSheet`، تحميل ملفات `.torrent` من `content://`، وإضافة التورنت للطابور مع إعادة استخدام الصف الحالي عند تطابق `infoHash`:

```kotlin
// --- State ---
    private var externalRequestSeq = 0L
    private var pendingTorrentPreview by mutableStateOf<TorrentPreviewRequest?>(null)
    private var pendingExternalLink by mutableStateOf<ExternalLinkRequest?>(null)

// --- Preview Sheet Host ---
                    pendingTorrentPreview?.let { previewRequest ->
                        TorrentPreviewSheet(
                            request = previewRequest,
                            torrentEngine = appContainer.torrentEngine,
                            downloadDao = appContainer.downloadDao,
                            onStartDownload = { payload ->
                                pendingTorrentPreview = null
                                enqueueTorrentPayload(payload, appContainer)
                            },
                            onOpenExisting = {
                                pendingTorrentPreview = null
                                openDownloadsTrigger++
                            },
                            onDismissRequest = {
                                // Closing preview sheet keeps warm SessionManager alive.
                                pendingTorrentPreview = null
                            }
                        )
                    }
                }

// --- Intent Routing (torrent branches) ---
            is IntentRoute.OpenTorrentMagnet -> {
                pendingTorrentPreview = TorrentPreviewRequest.Magnet(route.magnetUri)
            }
            is IntentRoute.OpenTorrentHttpUrl -> {
                pendingTorrentPreview = TorrentPreviewRequest.TorrentUrl(route.url)
            }
            is IntentRoute.OpenTorrentContentUri -> {
                val parsedUri = runCatching { Uri.parse(route.uriString) }.getOrNull()
                if (parsedUri != null) {
                    loadTorrentContentUri(parsedUri, appContainer)
                } else {
                    lifecycleScope.launch {
                        appContainer.uiEventBus.emit(UiEvent.ShowMessage(R.string.torrent_error_invalid_file))
                    }
                }
            }
            IntentRoute.ExcludedTorrentHost -> {
                lifecycleScope.launch {
                    appContainer.uiEventBus.emit(UiEvent.ShowMessage(R.string.torrent_error_excluded_host))
                }
            }
            IntentRoute.Unsupported -> {

// --- Load content:// & Enqueue ---
    private fun loadTorrentContentUri(uri: Uri, appContainer: AppContainer) {
        lifecycleScope.launch {
            val result = TorrentPayloadLoader.loadFromContentUri(this@MainActivity, uri)
            result.fold(
                onSuccess = { bytes ->
                    pendingTorrentPreview = TorrentPreviewRequest.TorrentBytes(
                        bytes = bytes,
                        displayName = uri.lastPathSegment
                    )
                },
                onFailure = { err ->
                    val msgRes = if (err is TorrentPayloadTooLargeException) {
                        R.string.torrent_error_too_large
                    } else {
                        R.string.torrent_error_invalid_file
                    }
                    appContainer.uiEventBus.emit(UiEvent.ShowMessage(msgRes))
                }
            )
        }
    }

    private fun enqueueTorrentPayload(payload: TorrentQueuePayload, appContainer: AppContainer) {
        lifecycleScope.launch {
            val normalizedHash = payload.metadata.infoHashHex.trim().lowercase()
            val selectedJson = TorrentPreviewSupport.serializeSelectedIndices(payload.selectedIndices)
            val savedTorrentPath = withContext(Dispatchers.IO) {
                payload.torrentFileBytes?.let { bytes ->
                    runCatching {
                        TorrentPayloadLoader.persistTorrentPayload(
                            storageManager = appContainer.storageManager,
                            infoHashHex = normalizedHash,
                            bytes = bytes
                        ).absolutePath
                    }.getOrNull()
                }
            }

            val existing = appContainer.downloadDao.findByInfoHash(normalizedHash)
            val downloadId: Long = if (existing != null) {
                // Reuse existing terminal/completed/failed row to satisfy UNIQUE(infoHash) cleanly.
                val now = System.currentTimeMillis()
                val reset = existing.copy(
                    engineType = DownloadEngineType.TORRENT,
                    url = payload.magnetUri ?: existing.url,
                    finalFilename = payload.metadata.name,
                    category = DownloadCategory.TORRENT,
                    mimeType = "application/x-bittorrent",
                    status = DownloadStatus.QUEUED,
                    failureKind = FailureKind.NONE,
                    errorMessage = null,
                    downloadedBytes = 0L,
                    totalBytes = payload.selectedBytes,
                    speedBytesPerSec = 0L,
                    etaSeconds = null,
                    completedAt = null,
                    exportedPublicUri = null,
                    selectedFileIndicesJson = selectedJson,
                    sequentialDownload = payload.sequentialDownload,
                    isPrivateTorrent = payload.metadata.isPrivate,
                    torrentFilePath = savedTorrentPath ?: existing.torrentFilePath,
                    fastResumePath = null,
                    swarmSeeds = 0,
                    swarmPeers = 0,
                    dhtNodes = appContainer.torrentEngine.dhtNodeCount(),
                    pausedByUser = false,
                    generation = existing.generation + 1L,
                    updatedAt = now
                )
                appContainer.downloadDao.update(reset)
                existing.id
            } else {
                val entity = DownloadEntity(
                    engineType = DownloadEngineType.TORRENT,
                    url = payload.magnetUri ?: "magnet:?xt=urn:btih:$normalizedHash",
                    finalFilename = payload.metadata.name,
                    category = DownloadCategory.TORRENT,
                    mimeType = "application/x-bittorrent",
                    totalBytes = payload.selectedBytes,
                    infoHash = normalizedHash,
                    selectedFileIndicesJson = selectedJson,
                    sequentialDownload = payload.sequentialDownload,
                    isPrivateTorrent = payload.metadata.isPrivate,
                    torrentFilePath = savedTorrentPath,
                    dhtNodes = appContainer.torrentEngine.dhtNodeCount()
                )
                appContainer.downloadDao.insert(entity)
            }

            appContainer.queueManager.enqueue(downloadId)
            appContainer.uiEventBus.emit(
                UiEvent.ShowMessage(
                    messageResId = R.string.browser_download_queued,
                    formatArgs = listOf(payload.metadata.name)
                )
            )
        }
    }
```

### `app/src/main/java/com/fluxget/app/navigation/IntentRouter.kt`
ملف تحليل الروابط والـ Intents الخارجية (يتضمن تحويل روابط `magnet:` وملفات `.torrent` وروابط HTTP/HTTPS الخاصة بالتورنت إلى مسارات واضحة):

```kotlin
package com.fluxget.app.navigation

import com.fluxget.app.browser.AddressBarParser
import com.fluxget.app.engine.torrent.TorrentLinkParser
import com.fluxget.app.engine.ytdlp.YtDlpUrlMatcher
import com.fluxget.app.feature.downloads.DetectedLinkKind
import com.fluxget.app.feature.downloads.DownloadsFilterSort
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

/**
 * Raw, framework-free snapshot of an incoming Android Intent so URL extraction,
 * routing, and deduplication are 100% JVM unit-testable.
 */
data class IntentRouteInput(
    val action: String? = null,
    val dataUri: String? = null,
    val mimeType: String? = null,
    val sharedText: String? = null,
    val sharedSubject: String? = null,
    val openDestination: String? = null,
    val browserUrl: String? = null,
    val downloadId: Long? = null,
    val intentToken: String? = null,
    val alreadyHandled: Boolean = false,
    val launchedFromHistory: Boolean = false
)

/**
 * Typed navigation/action destination resolved from an external or notification intent.
 */
sealed interface IntentRoute {
    data object None : IntentRoute
    data class OpenDownloadsTab(val downloadId: Long? = null) : IntentRoute
    data class OpenBrowserTab(val url: String? = null) : IntentRoute
    data class AddHttpDownload(val url: String, val suggestedTitle: String? = null) : IntentRoute
    data class OpenYtDlpVideo(val url: String) : IntentRoute
    data class OpenTorrentMagnet(val magnetUri: String) : IntentRoute
    data class OpenTorrentHttpUrl(val url: String) : IntentRoute
    data class OpenTorrentContentUri(
        val uriString: String,
        val mimeType: String? = null,
        val displayName: String? = null
    ) : IntentRoute
    data object ExcludedTorrentHost : IntentRoute
    data object Unsupported : IntentRoute
}

/**
 * Thread-safe bounded deduplicator preventing configuration changes, activity recreation,
 * or duplicate intent deliveries from reopening sheets or dialogs twice.
 */
class IntentDeduplicator(private val maxEntries: Int = DEFAULT_MAX_ENTRIES) {

    private val lock = Any()
    private val handledKeys = LinkedHashSet<String>()

    /**
     * Atomically marks [input]'s key as handled and returns true only on its first delivery.
     */
    fun shouldConsume(input: IntentRouteInput): Boolean {
        if (input.alreadyHandled || input.launchedFromHistory) return false
        val key = IntentRouter.computeIntentKey(input) ?: return false
        return markIfNew(key)
    }

    /**
     * Atomically records [key] if absent. Returns true when newly recorded, false if duplicate.
     */
    fun markIfNew(key: String): Boolean {
        val normalized = key.trim()
        if (normalized.isEmpty()) return false
        synchronized(lock) {
            if (normalized in handledKeys) return false
            while (handledKeys.size >= maxEntries.coerceAtLeast(1)) {
                val oldest = handledKeys.iterator()
                if (!oldest.hasNext()) break
                oldest.next()
                oldest.remove()
            }
            handledKeys.add(normalized)
            return true
        }
    }

    fun hasHandled(key: String): Boolean {
        synchronized(lock) {
            return key.trim() in handledKeys
        }
    }

    fun saveState(): ArrayList<String> {
        synchronized(lock) {
            return ArrayList(handledKeys)
        }
    }

    fun restoreState(keys: Collection<String>?) {
        if (keys.isNullOrEmpty()) return
        synchronized(lock) {
            for (raw in keys) {
                val key = raw.trim()
                if (key.isEmpty() || key in handledKeys) continue
                while (handledKeys.size >= maxEntries.coerceAtLeast(1)) {
                    val oldest = handledKeys.iterator()
                    if (!oldest.hasNext()) break
                    oldest.next()
                    oldest.remove()
                }
                handledKeys.add(key)
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            handledKeys.clear()
        }
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 32
    }
}

/**
 * Pure-Kotlin external intent and deep-link router.
 *
 * Handles:
 * - `ACTION_SEND` (`text/plain`): extracts the first valid `magnet:` or `http(s)://` URL
 *   from noisy share text (titles, newlines, Arabic/English prose, surrounding punctuation).
 * - `ACTION_VIEW`: `magnet:`, `application/x-bittorrent` (`http`/`https`/`content`/`file`),
 *   and validated direct/video HTTP(S) links.
 * - Notification / internal tab deep-links (`downloads`, `browser`).
 *
 * Zero Android framework imports so unit tests execute directly on the JVM.
 */
object IntentRouter {
    const val ACTION_VIEW = "android.intent.action.VIEW"
    const val ACTION_SEND = "android.intent.action.SEND"

    // Must match DownloadNotificationHelper.EXTRA_OPEN_DESTINATION / DESTINATION_DOWNLOADS.
    const val EXTRA_OPEN_DESTINATION = "com.fluxget.app.OPEN_DESTINATION"
    const val DESTINATION_DOWNLOADS = "downloads"
    const val DESTINATION_BROWSER = "browser"
    const val EXTRA_BROWSER_URL = "com.fluxget.app.BROWSER_URL"
    const val EXTRA_DOWNLOAD_ID = "com.fluxget.app.DOWNLOAD_ID"
    const val EXTRA_INTENT_HANDLED = "com.fluxget.app.INTENT_HANDLED"
    const val EXTRA_INTENT_TOKEN = "com.fluxget.app.INTENT_TOKEN"

    private const val TORRENT_MIME = "application/x-bittorrent"
    private const val TRAILING_PUNCTUATION = ".,;!?]>\"'"

    // Combined pattern picks whichever valid magnet or http(s) URL appears first, keeping
    // `&tr=http://...` tracker URLs intact inside magnet links.
    private val SHARED_URL_REGEX = Regex(
        pattern = """(magnet:\?[^\s<>"']+|https?://[^\s<>"']+)""",
        options = setOf(RegexOption.IGNORE_CASE)
    )

    /**
     * Resolves an intent snapshot and atomically suppresses duplicates via [deduplicator].
     *
     * When [allowDuplicateNavigation] is true, fresh `onNewIntent` tab deep-links
     * (`OpenDownloadsTab` / `OpenBrowserTab`) remain navigable even if tapped again later.
     */
    fun resolveAndConsume(
        input: IntentRouteInput,
        deduplicator: IntentDeduplicator,
        allowDuplicateNavigation: Boolean = false
    ): IntentRoute {
        val route = resolveRoute(input)
        if (route is IntentRoute.None) return IntentRoute.None

        val isTabNavigation = route is IntentRoute.OpenDownloadsTab || route is IntentRoute.OpenBrowserTab
        if (isTabNavigation && allowDuplicateNavigation) {
            computeIntentKey(input)?.let { deduplicator.markIfNew(it) }
            return route
        }

        return if (deduplicator.shouldConsume(input)) route else IntentRoute.None
    }

    fun resolveRoute(input: IntentRouteInput): IntentRoute {
        if (input.alreadyHandled || input.launchedFromHistory) return IntentRoute.None

        // Internal/notification deep-link extras take precedence over action.
        val destination = input.openDestination?.trim()?.lowercase(Locale.ROOT)
        if (!destination.isNullOrEmpty()) {
            return when (destination) {
                DESTINATION_DOWNLOADS -> IntentRoute.OpenDownloadsTab(
                    downloadId = input.downloadId?.takeIf { it > 0L }
                )
                DESTINATION_BROWSER -> {
                    val safeUrl = input.browserUrl?.trim()?.takeIf { isValidHttpUrl(it) }
                    IntentRoute.OpenBrowserTab(url = safeUrl)
                }
                else -> IntentRoute.None
            }
        }

        return when (input.action) {
            ACTION_SEND -> resolveSendIntent(input)
            ACTION_VIEW -> resolveViewIntent(input)
            else -> IntentRoute.None
        }
    }

    /**
     * Extracts the first valid `magnet:` or `http(s)://` URL from arbitrary shared text.
     */
    fun extractSharedUrl(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        for (match in SHARED_URL_REGEX.findAll(rawText)) {
            val cleaned = cleanTrailingPunctuation(match.value)
            if (cleaned.isEmpty()) continue
            if (TorrentLinkParser.isMagnetUri(cleaned)) {
                if (TorrentLinkParser.parseMagnet(cleaned) != null) return cleaned
            } else if (isValidHttpUrl(cleaned)) {
                return cleaned
            }
        }
        return null
    }

    /**
     * Produces a compact deterministic SHA-256 key (32 hex chars) for intent deduplication.
     * Returns null when the intent carries no actionable deep-link or share payload.
     */
    fun computeIntentKey(input: IntentRouteInput): String? {
        if (input.alreadyHandled || input.launchedFromHistory) return null

        val action = input.action?.trim().orEmpty()
        val destination = input.openDestination?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val dataUri = input.dataUri?.trim().orEmpty()
        val sharedText = input.sharedText?.trim().orEmpty()
        val browserUrl = input.browserUrl?.trim().orEmpty()
        val token = input.intentToken?.trim().orEmpty()

        val hasActionableContent = destination.isNotEmpty() ||
            action == ACTION_SEND ||
            action == ACTION_VIEW ||
            dataUri.isNotEmpty() ||
            sharedText.isNotEmpty() ||
            browserUrl.isNotEmpty() ||
            token.isNotEmpty()

        if (!hasActionableContent) return null

        val normalizedMime = normalizeMimeType(input.mimeType).orEmpty()
        val downloadId = input.downloadId?.takeIf { it > 0L }?.toString().orEmpty()
        val rawFingerprint = listOf(
            action,
            destination,
            dataUri,
            normalizedMime,
            sharedText,
            browserUrl,
            downloadId,
            token
        ).joinToString(separator = "\u0000")

        return sha256ShortHex(rawFingerprint)
    }

    fun isValidHttpUrl(rawUrl: String?): Boolean {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        if (scheme != "http" && scheme != "https") return false
        val host = uri.host?.trim().orEmpty()
        return host.isNotEmpty() && !host.any(Char::isWhitespace)
    }

    private fun resolveSendIntent(input: IntentRouteInput): IntentRoute {
        val sharedText = input.sharedText
        if (sharedText.isNullOrBlank()) return IntentRoute.None
        val extracted = extractSharedUrl(sharedText) ?: return IntentRoute.Unsupported
        val suggestedTitle = input.sharedSubject?.trim()?.takeIf { it.isNotEmpty() }
        return classifyUrl(extracted, suggestedTitle = suggestedTitle)
    }

    private fun resolveViewIntent(input: IntentRouteInput): IntentRoute {
        val data = input.dataUri?.trim()?.takeIf { it.isNotEmpty() } ?: return IntentRoute.None
        if (TorrentLinkParser.isMagnetUri(data)) {
            return if (TorrentLinkParser.parseMagnet(data) != null) {
                IntentRoute.OpenTorrentMagnet(data)
            } else {
                IntentRoute.Unsupported
            }
        }

        val scheme = data.substringBefore(':', missingDelimiterValue = "").lowercase(Locale.ROOT)
        val mime = normalizeMimeType(input.mimeType)

        return when (scheme) {
            "content", "file" -> {
                val pathWithoutQuery = data.substringBefore('#').substringBefore('?')
                val displayName = pathWithoutQuery.substringAfterLast('/').takeIf { it.isNotBlank() }
                val looksLikeTorrent = mime == TORRENT_MIME ||
                    pathWithoutQuery.lowercase(Locale.ROOT).endsWith(".torrent")
                if (!looksLikeTorrent) {
                    IntentRoute.Unsupported
                } else {
                    IntentRoute.OpenTorrentContentUri(
                        uriString = data,
                        mimeType = mime,
                        displayName = displayName
                    )
                }
            }
            "http", "https" -> {
                if (!isValidHttpUrl(data)) return IntentRoute.Unsupported
                if (mime == TORRENT_MIME) {
                    if (AddressBarParser.isTorrentExcludedHost(data)) {
                        IntentRoute.ExcludedTorrentHost
                    } else {
                        IntentRoute.OpenTorrentHttpUrl(data)
                    }
                } else {
                    val suggestedTitle = input.sharedSubject?.trim()?.takeIf { it.isNotEmpty() }
                    classifyUrl(data, suggestedTitle = suggestedTitle)
                }
            }
            else -> IntentRoute.Unsupported
        }
    }

    private fun classifyUrl(url: String, suggestedTitle: String? = null): IntentRoute {
        val cleanPath = url.substringBefore('#').substringBefore('?').lowercase(Locale.ROOT)
        if (cleanPath.endsWith(".torrent") && AddressBarParser.isTorrentExcludedHost(url)) {
            return IntentRoute.ExcludedTorrentHost
        }

        return when (DownloadsFilterSort.detectInputKind(url)) {
            DetectedLinkKind.MAGNET -> IntentRoute.OpenTorrentMagnet(url)
            DetectedLinkKind.TORRENT_URL -> {
                if (AddressBarParser.isTorrentExcludedHost(url)) {
                    IntentRoute.ExcludedTorrentHost
                } else {
                    IntentRoute.OpenTorrentHttpUrl(url)
                }
            }
            DetectedLinkKind.YTDLP_VIDEO -> IntentRoute.OpenYtDlpVideo(YtDlpUrlMatcher.normalizeUrl(url))
            DetectedLinkKind.DIRECT_HTTP -> {
                if (isValidHttpUrl(url)) {
                    IntentRoute.AddHttpDownload(url = url, suggestedTitle = suggestedTitle)
                } else {
                    IntentRoute.Unsupported
                }
            }
            DetectedLinkKind.INVALID -> IntentRoute.Unsupported
        }
    }

    private fun normalizeMimeType(rawMime: String?): String? {
        return rawMime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
    }

    private fun cleanTrailingPunctuation(raw: String): String {
        var result = raw.trim()
        while (result.isNotEmpty()) {
            val last = result.last()
            val shouldTrim = when {
                last in TRAILING_PUNCTUATION -> true
                last == ')' -> result.count { it == ')' } > result.count { it == '(' }
                else -> false
            }
            if (!shouldTrim) break
            result = result.dropLast(1)
        }
        return result
    }

    private fun sha256ShortHex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(StandardCharsets.UTF_8))
        val sb = StringBuilder(32)
        for (i in 0 until 16) {
            val b = digest[i].toInt() and 0xFF
            if (b < 0x10) sb.append('0')
            sb.append(b.toString(16))
        }
        return sb.toString()
    }
}
```

### مكونات الواجهة المشتركة المستخدمة في `TorrentPreviewSheet.kt`
تعتمد شاشة `TorrentPreviewSheet.kt` على مكونات التصميم التالية من `com.fluxget.app.designsystem` و `core.format`:
- `FluxFormatters.formatBytes(bytes)` / `FluxFormatters.formatSpeed(bps)` — يمكنك استبدالها بأي دالة تنسيق أحجام لديك.
- `FluxBottomSheet` — غلاف `ModalBottomSheet` بسيط في Material 3.
- `FluxStatusBadge` + `FluxBadgeTone` — شارة صغيرة لعرض `Private` أو حالة التكرار.
- `FluxSpacing` و `FluxMetricTextStyles` — ثوابت المسافات والخطوط الرقمية.

---

## 8. الاختبارات (JVM Unit Tests — كاملة)

المسار في المشروع: `app/src/test/java/com/fluxget/app/engine/torrent/`


### `app/src/test/java/com/fluxget/app/engine/torrent/BencodeReaderTest.kt`

```kotlin
package com.fluxget.app.engine.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class BencodeReaderTest {

    private fun bstr(value: String): String = "${value.toByteArray(StandardCharsets.UTF_8).size}:$value"

    @Test
    fun parseTorrentFile_singleFileWithAnnounceList() {
        val info = "d${bstr("length")}i4096e${bstr("name")}${bstr("ubuntu.iso")}${bstr("piece length")}i16384e${bstr("pieces")}${bstr("12345678901234567890")}e"
        val raw = "d" +
            "${bstr("announce")}${bstr("udp://tracker.example.com:6969/announce")}" +
            "${bstr("announce-list")}ll${bstr("udp://tracker.example.com:6969/announce")}el${bstr("https://tracker2.example.org/announce")}ee" +
            "${bstr("info")}$info" +
            "e"

        val meta = BencodeReader.parseTorrentFile(raw.toByteArray(StandardCharsets.UTF_8))
        assertEquals("ubuntu.iso", meta.name)
        assertEquals(40, meta.infoHashHex.length)
        assertFalse(meta.isPrivate)
        assertEquals(16384L, meta.pieceLength)
        assertEquals(4096L, meta.totalLengthBytes)
        assertEquals(1, meta.files.size)
        assertEquals("ubuntu.iso", meta.files[0].path)
        assertEquals(
            listOf(
                "udp://tracker.example.com:6969/announce",
                "https://tracker2.example.org/announce"
            ),
            meta.trackers
        )
    }

    @Test
    fun parseTorrentFile_multiFilePrivateTorrent() {
        val file1 = "d${bstr("length")}i1000e${bstr("path")}l${bstr("dir")}${bstr("a.bin")}ee"
        val file2 = "d${bstr("length")}i2500e${bstr("path")}l${bstr("dir")}${bstr("b.bin")}ee"
        val info = "d" +
            "${bstr("files")}l$file1${file2}e" +
            "${bstr("name")}${bstr("pack")}" +
            "${bstr("piece length")}i32768e" +
            "${bstr("pieces")}${bstr("12345678901234567890")}" +
            "${bstr("private")}i1e" +
            "e"
        val raw = "d${bstr("announce")}${bstr("https://private.example.net/passkey")}${bstr("info")}$info" + "e"

        val meta = BencodeReader.parseTorrentFile(raw.toByteArray(StandardCharsets.UTF_8))
        assertTrue(meta.isPrivate)
        assertEquals(2, meta.files.size)
        assertEquals("dir/a.bin", meta.files[0].path)
        assertEquals("dir/b.bin", meta.files[1].path)
        assertEquals(3500L, meta.totalLengthBytes)
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseTorrentFile_truncatedPayloadThrowsCleanly() {
        BencodeReader.parseTorrentFile("d4:infod6:lengthi100".toByteArray(StandardCharsets.UTF_8))
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseTorrentFile_missingInfoDictThrowsCleanly() {
        BencodeReader.parseTorrentFile("d8:announce3:abce".toByteArray(StandardCharsets.UTF_8))
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseTorrentFile_deeplyNestedInputThrowsCleanly() {
        val nested = "l".repeat(40) + "e".repeat(40)
        BencodeReader.parseTorrentFile(nested.toByteArray(StandardCharsets.UTF_8))
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseTorrentFile_outOfBoundsByteStringThrowsCleanly() {
        BencodeReader.parseTorrentFile("d4:info999:abce".toByteArray(StandardCharsets.UTF_8))
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseTorrentFile_negativeSingleFileLengthThrowsCleanly() {
        val info = "d${bstr("length")}i-10e${bstr("name")}${bstr("bad.bin")}${bstr("piece length")}i16384e${bstr("pieces")}${bstr("12345678901234567890")}e"
        val raw = "d${bstr("info")}$info" + "e"
        BencodeReader.parseTorrentFile(raw.toByteArray(StandardCharsets.UTF_8))
    }
}
```

### `app/src/test/java/com/fluxget/app/engine/torrent/TorrentCompletionPolicyTest.kt`

```kotlin
package com.fluxget.app.engine.torrent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentCompletionPolicyTest {

    @Test
    fun zeroTotalWanted_neverCompletesPrematurely() {
        assertFalse(TorrentCompletionPolicy.isDownloadComplete(totalWantedBytes = 0L, totalWantedDoneBytes = 0L))
        assertFalse(TorrentCompletionPolicy.isDownloadComplete(totalWantedBytes = 0L, totalWantedDoneBytes = 100L))
        assertFalse(TorrentCompletionPolicy.isDownloadComplete(totalWantedBytes = -1L, totalWantedDoneBytes = 0L))
    }

    @Test
    fun partialDownload_returnsFalse() {
        assertFalse(TorrentCompletionPolicy.isDownloadComplete(totalWantedBytes = 1000L, totalWantedDoneBytes = 0L))
        assertFalse(TorrentCompletionPolicy.isDownloadComplete(totalWantedBytes = 1000L, totalWantedDoneBytes = 999L))
    }

    @Test
    fun exactMatchOrGreater_returnsTrue() {
        assertTrue(TorrentCompletionPolicy.isDownloadComplete(totalWantedBytes = 1000L, totalWantedDoneBytes = 1000L))
        assertTrue(TorrentCompletionPolicy.isDownloadComplete(totalWantedBytes = 1000L, totalWantedDoneBytes = 1024L))
    }
}
```

### `app/src/test/java/com/fluxget/app/engine/torrent/TorrentLinkParserTest.kt`

```kotlin
package com.fluxget.app.engine.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentLinkParserTest {

    @Test
    fun parseMagnet_decodesHexHashDisplayNamePlusAsSpaceAndMultipleTrackers() {
        val magnet = "  magnet:?xt=urn:btih:0123456789ABCDEF0123456789abcdef01234567" +
            "&dn=Ubuntu+24.04+Desktop+ISO" +
            "&xl=6123456789" +
            "&tr=udp%3A%2F%2Ftracker1.example.com%3A6969%2Fannounce" +
            "&tr=https%3A%2F%2Ftracker2.example.org%2Fannounce  "

        assertTrue(TorrentLinkParser.isMagnetUri(magnet))
        val parsed = TorrentLinkParser.parseMagnet(magnet)
        assertNotNull(parsed)
        assertEquals("0123456789abcdef0123456789abcdef01234567", parsed!!.infoHashHex)
        assertEquals("Ubuntu 24.04 Desktop ISO", parsed.displayName)
        assertEquals(6_123_456_789L, parsed.exactLengthBytes)
        assertEquals(
            listOf(
                "udp://tracker1.example.com:6969/announce",
                "https://tracker2.example.org/announce"
            ),
            parsed.trackers
        )
    }

    @Test
    fun parseMagnet_decodesBase32BtihToLowercaseHex() {
        // Known RFC 4648 Base32 for 20 bytes: 0x00..0x13 => AAAQEAYEAUDAOCAJBIFQYDIOB4
        // Use 32-char Base32 of 20 zero bytes: "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
        val magnet = "magnet:?xt=urn:btih:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA&dn=ZeroTest"
        val parsed = TorrentLinkParser.parseMagnet(magnet)
        assertNotNull(parsed)
        assertEquals("0".repeat(40), parsed!!.infoHashHex)
        assertEquals("ZeroTest", parsed.displayName)
    }

    @Test
    fun parseMagnet_rejectsMalformedInputs() {
        assertFalse(TorrentLinkParser.isMagnetUri("https://example.com/file.torrent"))
        assertNull(TorrentLinkParser.parseMagnet("magnet:?"))
        assertNull(TorrentLinkParser.parseMagnet("magnet:?xt=urn:btih:SHORT"))
        assertNull(TorrentLinkParser.parseMagnet("magnet:?dn=NoHashAtAll"))
    }
}
```

### `app/src/test/java/com/fluxget/app/engine/torrent/TorrentPreviewSupportTest.kt`

```kotlin
package com.fluxget.app.engine.torrent

import com.fluxget.app.data.model.DownloadStatus
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class TorrentPreviewSupportTest {

    @Test
    fun resolveDuplicateAction_handlesAllStatuses() {
        assertEquals(TorrentDuplicateAction.NONE, TorrentPreviewSupport.resolveDuplicateAction(null))
        assertEquals(TorrentDuplicateAction.NONE, TorrentPreviewSupport.resolveDuplicateAction(DownloadStatus.FAILED))
        assertEquals(TorrentDuplicateAction.NONE, TorrentPreviewSupport.resolveDuplicateAction(DownloadStatus.CANCELLED))
        assertEquals(TorrentDuplicateAction.WARN_COMPLETED, TorrentPreviewSupport.resolveDuplicateAction(DownloadStatus.COMPLETED))
        assertEquals(TorrentDuplicateAction.OPEN_EXISTING, TorrentPreviewSupport.resolveDuplicateAction(DownloadStatus.QUEUED))
        assertEquals(TorrentDuplicateAction.OPEN_EXISTING, TorrentPreviewSupport.resolveDuplicateAction(DownloadStatus.CONNECTING))
        assertEquals(TorrentDuplicateAction.OPEN_EXISTING, TorrentPreviewSupport.resolveDuplicateAction(DownloadStatus.FETCHING_METADATA))
        assertEquals(TorrentDuplicateAction.OPEN_EXISTING, TorrentPreviewSupport.resolveDuplicateAction(DownloadStatus.DOWNLOADING))
        assertEquals(TorrentDuplicateAction.OPEN_EXISTING, TorrentPreviewSupport.resolveDuplicateAction(DownloadStatus.MERGING))
        assertEquals(TorrentDuplicateAction.OPEN_EXISTING, TorrentPreviewSupport.resolveDuplicateAction(DownloadStatus.PAUSED))
    }

    @Test
    fun computeSelectedBytes_sumsOnlySelectedEntries() {
        val files = listOf(
            TorrentFileEntry(index = 0, path = "video.mp4", lengthBytes = 500L),
            TorrentFileEntry(index = 1, path = "subs.srt", lengthBytes = 50L),
            TorrentFileEntry(index = 2, path = "readme.txt", lengthBytes = 10L)
        )
        assertEquals(0L, TorrentPreviewSupport.computeSelectedBytes(files, emptySet()))
        assertEquals(510L, TorrentPreviewSupport.computeSelectedBytes(files, setOf(0, 2, 99)))
        assertEquals(560L, TorrentPreviewSupport.computeSelectedBytes(files, setOf(0, 1, 2)))
    }

    @Test
    fun serializeSelectedIndices_sortsAndFiltersNegative() {
        assertEquals("[0,2,5]", TorrentPreviewSupport.serializeSelectedIndices(setOf(5, 0, 2, -1)))
        assertEquals("[]", TorrentPreviewSupport.serializeSelectedIndices(emptySet()))
    }

    @Test
    fun readStreamBounded_allowsExactLimitAndRejectsOverflow() {
        val exact = ByteArray(64) { it.toByte() }
        val okResult = TorrentPreviewSupport.readStreamBounded(ByteArrayInputStream(exact), maxBytes = 64L)
        assertTrue(okResult.isSuccess)
        assertArrayEquals(exact, okResult.getOrNull())

        val tooBig = ByteArray(65) { it.toByte() }
        val failResult = TorrentPreviewSupport.readStreamBounded(ByteArrayInputStream(tooBig), maxBytes = 64L)
        assertTrue(failResult.isFailure)
        assertTrue(failResult.exceptionOrNull() is TorrentPayloadTooLargeException)

        val emptyResult = TorrentPreviewSupport.readStreamBounded(ByteArrayInputStream(ByteArray(0)), maxBytes = 64L)
        assertTrue(emptyResult.isFailure)
    }

    @Test
    fun isSafeTorrentHttpUrl_skipsVideoHostsAndNonHttpSchemes() {
        assertTrue(TorrentPreviewSupport.isSafeTorrentHttpUrl("https://releases.ubuntu.com/ubuntu.torrent"))
        assertTrue(TorrentPreviewSupport.isSafeTorrentHttpUrl("http://example.org/file.torrent?dl=1"))
        assertFalse(TorrentPreviewSupport.isSafeTorrentHttpUrl("https://www.youtube.com/watch?v=abc.torrent"))
        assertFalse(TorrentPreviewSupport.isSafeTorrentHttpUrl("https://m.facebook.com/file.torrent"))
        assertFalse(TorrentPreviewSupport.isSafeTorrentHttpUrl("https://fb.watch/xyz/"))
        assertFalse(TorrentPreviewSupport.isSafeTorrentHttpUrl("https://youtu.be/abc"))
        assertFalse(TorrentPreviewSupport.isSafeTorrentHttpUrl("ftp://example.org/file.torrent"))
        assertFalse(TorrentPreviewSupport.isSafeTorrentHttpUrl("content://com.android.providers/file.torrent"))
    }

    @Test
    fun formatElapsedSeconds_formatsMinutesAndSeconds() {
        assertEquals("0:00", TorrentPreviewSupport.formatElapsedSeconds(-5L))
        assertEquals("0:09", TorrentPreviewSupport.formatElapsedSeconds(9L))
        assertEquals("1:05", TorrentPreviewSupport.formatElapsedSeconds(65L))
    }
}
```

---

## 9. قائمة تحقق سريعة للنقل لمشروع آخر

1. **تغيير اسم الحزمة (Package Name):** استبدل `com.fluxget.app` باسم حزمة مشروعك في كل الملفات المنسوخة.
2. **Gradle & JNI:** أضف `libtorrent4j:2.1.0-38` والحزم الأصلية (`arm64`, `arm`, `x86_64`) وفَعّل `packaging.jniLibs.useLegacyPackaging = true`.
3. **Manifest:** أضف `INTERNET`, `ACCESS_NETWORK_STATE`, `android:extractNativeLibs="true"`, `android:usesCleartextTraffic="true"`, و`intent-filter` لروابط `magnet:` وملفات `application/x-bittorrent`، وإعداد `FileProvider` إذا كنت ستستخدم `getShareableUri`.
4. **ProGuard / R8:** انسخ قواعد `-keep class org.libtorrent4j.** { *; }` و `-dontwarn org.libtorrent4j.**`.
5. **قاعدة البيانات / الطابور:** احرص على وجود فهرس فريد (`UNIQUE`) على `infoHash` (بأحرف صغيرة `lowercase`)، وعلى دعم الحالة `FETCHING_METADATA` وتمرير `maxActiveTorrents`.
6. **دورة حياة الجلسة:** احتفظ بكائن `TorrentEngine` كـ Singleton واحد طوال عمر التطبيق (مثلاً داخل `AppContainer`) ولا توقفه عند إغلاق `TorrentPreviewSheet` حتى تبقى عقد DHT دافئة.
7. **عدم الرفع (Zero Seeding):** لا تعدّل `active_seeds = 0` أو `seeding_outgoing_connections = false` أو منطق `completionLocks` الذي يستدعي `sm.remove(handle)` فور الاكتمال بدون حذف الملفات.
8. **التحقق:** انسخ ملفات الاختبارات الأربعة وشغّل `./gradlew testDebugUnitTest --tests "com.yourpkg.engine.torrent.*"` للتأكد من سلامة التحليل وسياسة الاكتمال.

