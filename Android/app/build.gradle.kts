import java.io.File
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val localProperties = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

val releaseKeystorePropertiesFile = rootProject.file("keystore/keystore.properties")
val releaseKeystoreProperties = Properties().apply {
    if (releaseKeystorePropertiesFile.exists()) {
        releaseKeystorePropertiesFile.inputStream().use { load(it) }
    }
}
val releaseStoreFile = releaseKeystoreProperties.getProperty("storeFile")
    ?.let { path ->
        val configured = rootProject.file(path)
        when {
            configured.isFile -> configured
            else -> rootProject.file("keystore/${configured.name}").takeIf { it.isFile }
        }
    }
val hasReleaseSigning =
    releaseStoreFile != null &&
        !releaseKeystoreProperties.getProperty("storePassword").isNullOrBlank() &&
        !releaseKeystoreProperties.getProperty("keyAlias").isNullOrBlank() &&
        !releaseKeystoreProperties.getProperty("keyPassword").isNullOrBlank()
if (hasReleaseSigning) {
    logger.lifecycle("Release signing: ${releaseStoreFile!!.name} (Android/keystore)")
    logger.lifecycle("Debug uses the same keystore so Studio Run can overlay the daily install")
}

/**
 * 音乐核心 / 社区默认地址：只从 `Android/local.properties` 读取（勿入库）。
 * 缺省时 BuildConfig 为空串，开源克隆不会内置可白嫖的公网地址；复制
 * `local.properties.example` 填好后再编即可给普通用户发正式包。
 */
val ncmApiBaseUrl: String =
    localProperties.getProperty("ncm.api.base.url")?.trim()?.trimEnd('/').orEmpty()
val communityServerHost: String =
    localProperties.getProperty("community.server.host")?.trim().orEmpty()
val communityServerPort: Int =
    localProperties.getProperty("community.server.port")?.trim()?.toIntOrNull()
        ?.takeIf { it in 1..65535 }
        ?: 80
val uapiProBaseUrl: String =
    localProperties.getProperty("uapipro.base.url")?.trim()?.trimEnd('/').orEmpty()
val uapiProApiKey: String =
    localProperties.getProperty("uapipro.api.key")?.trim().orEmpty()
val betterNcmMarketBaseUrl: String =
    localProperties.getProperty("betterncm.market.base.url")?.trim().orEmpty()

if (ncmApiBaseUrl.isEmpty() || communityServerHost.isEmpty()) {
    logger.lifecycle(
        "ZMusic servers: missing ncm.api.base.url and/or community.server.host in " +
            "Android/local.properties — BuildConfig defaults are blank. " +
            "Copy local.properties.example and fill both hosts for a shippable build.",
    )
} else {
    logger.lifecycle("ZMusic servers: music + community defaults loaded from local.properties")
}
if (uapiProBaseUrl.isEmpty() || uapiProApiKey.isEmpty()) {
    logger.lifecycle(
        "UApiPro: missing uapipro.base.url and/or uapipro.api.key in " +
            "Android/local.properties — provider defaults are blank until configured.",
    )
} else {
    logger.lifecycle("UApiPro: defaults loaded from local.properties")
}

android {
    namespace = "com.kite.zmusic"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.kite.zmusic"
        minSdk = 29
        targetSdk = 36
        versionCode = 22
        versionName = "1.4.5"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        fun escapeBc(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "NCM_API_BASE_URL", "\"${escapeBc(ncmApiBaseUrl)}\"")
        buildConfigField("String", "COMMUNITY_SERVER_HOST", "\"${escapeBc(communityServerHost)}\"")
        buildConfigField("int", "COMMUNITY_SERVER_PORT", "$communityServerPort")
        buildConfigField("String", "UAPIPRO_BASE_URL", "\"${escapeBc(uapiProBaseUrl)}\"")
        buildConfigField("String", "UAPIPRO_API_KEY", "\"${escapeBc(uapiProApiKey)}\"")
        buildConfigField("String", "BETTERNCM_MARKET_BASE_URL", "\"${escapeBc(betterNcmMarketBaseUrl)}\"")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseKeystoreProperties.getProperty("storePassword")
                keyAlias = releaseKeystoreProperties.getProperty("keyAlias")
                keyPassword = releaseKeystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // 本机有正式密钥时，debug 也用同一把钥匙。
            // 开发者即日常用户：Studio Run 可覆盖安装，登录/队列/显示偏好不会因换签名被清掉。
            // 开源克隆无 keystore 时仍走默认 debug 签名。
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        release {
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                // 开源默认：无 keystore.properties 时用 debug 签名，克隆即可编译
                signingConfigs.getByName("debug")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        // 同一版本的未压缩包：不混淆、不缩资源，dex 与 so 以存储方式放进 APK。
        create("uncompressed") {
            initWith(getByName("release"))
            isMinifyEnabled = false
            isShrinkResources = false
            matchingFallbacks += listOf("release")
        }
    }
    packaging {
        resources {
            // 依赖里常有同名 META-INF/LICENSE|NOTICE，合并会失败。
            // 许可证全文与致谢集中放在 assets/legal/NOTICES.txt，设置 → 关于 → 开源许可可阅读。
            excludes += setOf(
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
            )
        }
        jniLibs {
            // 这些预编译 .so 没有可剥离符号，AGP 默认 strip 会打警告。
            keepDebugSymbols.addAll(
                listOf(
                    "**/libandroidx.graphics.path.so",
                    "**/libimage_processing_util_jni.so",
                    "**/libsurface_util_jni.so",
                    "**/libquickjs-android-wrapper.so",
                    "**/libgojni.so",
                ),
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
    }
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/pluginProbe"))
    sourceSets.getByName("test").java.srcDir("src/testShared/java")
    sourceSets.getByName("test").java.srcDir("src/sharedTest/java")
    sourceSets.getByName("androidTest").java.srcDir("src/sharedTest/java")
    testOptions {
        unitTests.isReturnDefaultValues = true
        animationsDisabled = true
    }
    androidComponents {
        onVariants { variant ->
            // release：dex / so 按旧式打进压缩包，体积才是真正压过的。
            // uncompressed：条目存储不压缩，安装包更大，便于对照。
            val compressEntries = !variant.name.equals("uncompressed", ignoreCase = true)
            variant.packaging.jniLibs.useLegacyPackaging.set(compressEntries)
            variant.packaging.dex.useLegacyPackaging.set(compressEntries)
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

val packPluginProbe = tasks.register<Zip>("packPluginProbe") {
    group = "plugin"
    description = "Pack src/main/plugin-probe into assets as probe.zpp"
    val probeDir = file("src/main/plugin-probe")
    archiveFileName.set("probe.zpp")
    destinationDirectory.set(layout.buildDirectory.dir("generated/pluginProbe/plugin-engine"))
    from(probeDir) {
        include("*")
    }
    doFirst {
        val files = probeDir.listFiles()?.filter { it.isFile }.orEmpty()
        if (files.isEmpty()) {
            throw GradleException("missing plugin-probe files at ${probeDir.canonicalPath}")
        }
    }
}

tasks.named("preBuild") {
    dependsOn(packPluginProbe)
}

tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }.configureEach {
    dependsOn(packPluginProbe)
}

dependencies {
    implementation(files("libs/ncmfp.aar"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.navigation.compose)
    implementation(libs.haze)
    // Kyant Backdrop 1.0.6：真正的液体玻璃（lens 折射）。排除其 Compose 1.10，沿用工程 BOM。
    implementation(libs.backdrop) {
        exclude(group = "androidx.compose.ui")
        exclude(group = "androidx.compose.foundation")
        exclude(group = "org.jetbrains.kotlin")
    }
    implementation(libs.compose.material.icons.extended)
    implementation(libs.zxing.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    implementation(libs.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.core)
    implementation(libs.lifecycle.service)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.okhttp)
    implementation(libs.security.crypto)
    implementation(libs.markdown.renderer)
    implementation(libs.markdown.renderer.m3)
    implementation(libs.xaiop)
    implementation(libs.androidsvg)
    implementation(libs.quickjs.android)
    implementation(libs.eddsa)
    implementation(libs.bouncycastle.bcprov)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.ui)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    androidTestImplementation(libs.ext.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    debugImplementation(libs.compose.ui.tooling)
}

// ---------------------------------------------------------------------------
// Distribution: copy release APK/AAB into repo-level artifacts/android/
// (same top-level artifacts/ tree used by Windows Setup/MSI; gitignored)
//
// Installer name is fixed:
//   ZMusic-Android-Version-{versionName}-Release.apk
//   ZMusic-Android-Version-{versionName}-Release-Uncompressed.apk
//   ZMusic-Android-Version-{versionName}-Release.aab
//   ZMusic-Android-Version-{versionName}-Test.apk
// ---------------------------------------------------------------------------
val releaseArtifactsDir = rootProject.file("../artifacts/android")
val releaseVersionName = android.defaultConfig.versionName ?: "0.0"

fun androidInstallChannel(buildType: String): String = when (buildType.lowercase()) {
    "release" -> "Release"
    "uncompressed" -> "Release-Uncompressed"
    else -> "Test"
}

fun androidInstallFileName(versionName: String, buildType: String, ext: String): String =
    "ZMusic-Android-Version-$versionName-${androidInstallChannel(buildType)}.$ext"

android.applicationVariants.configureEach {
    val version = versionName ?: releaseVersionName
    val typeName = buildType.name
    outputs.configureEach {
        (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName =
            androidInstallFileName(version, typeName, "apk")
    }
}

fun copyBuiltApkToArtifacts(buildType: String) {
    val srcDir = layout.buildDirectory.dir("outputs/apk/$buildType").get().asFile
    val apk =
        srcDir.listFiles()
            ?.filter { it.isFile && it.extension.equals("apk", ignoreCase = true) }
            ?.maxByOrNull { it.length() }
            ?: return
    releaseArtifactsDir.mkdirs()
    val dest = File(releaseArtifactsDir, androidInstallFileName(releaseVersionName, buildType, "apk"))
    apk.copyTo(dest, overwrite = true)
    logger.lifecycle("Install package → ${dest.canonicalPath}")
}

tasks.configureEach {
    if (name == "assembleRelease") {
        doLast { copyBuiltApkToArtifacts("release") }
    }
    if (name == "assembleDebug") {
        doLast { copyBuiltApkToArtifacts("debug") }
    }
    if (name == "assembleUncompressed") {
        doLast { copyBuiltApkToArtifacts("uncompressed") }
    }
}

tasks.register("publishReleaseToArtifacts") {
    group = "distribution"
    description =
        "Assemble compressed release APK, uncompressed release APK, and AAB into ../artifacts/android/"
    dependsOn("assembleRelease", "assembleUncompressed", "bundleRelease")

    doLast {
        releaseArtifactsDir.mkdirs()
        copyBuiltApkToArtifacts("release")
        copy {
            from(layout.buildDirectory.dir("outputs/bundle/release"))
            include("*.aab")
            into(releaseArtifactsDir)
            rename { _ -> androidInstallFileName(releaseVersionName, "release", "aab") }
        }
        logger.lifecycle("Release artifacts → ${releaseArtifactsDir.canonicalPath}")
        releaseArtifactsDir.listFiles()?.forEach { logger.lifecycle("  ${it.name}") }
    }
}
