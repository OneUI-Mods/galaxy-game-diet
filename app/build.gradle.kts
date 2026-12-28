import java.util.Properties

plugins {
    id("com.android.application")
}

val moduleDir = rootProject.file("module")
val moduleProps = Properties().apply {
    moduleDir.resolve("module.prop").reader(Charsets.UTF_8).use { load(it) }
}
val moduleId = requireNotNull(moduleProps.getProperty("id"))
val moduleVersion = requireNotNull(moduleProps.getProperty("version"))
val moduleVersionCode = moduleProps.getProperty("versionCode").toInt()
require(moduleId.matches(Regex("[a-zA-Z][a-zA-Z0-9._-]*")))

val moduleAssetsDir = layout.buildDirectory.dir("generated/moduleAssets").get().asFile
val moduleZip = moduleAssetsDir.resolve("module/$moduleId.zip")
val zipScript = rootProject.file("scripts/build-zip.py")
val packageModuleAsset = tasks.register<Exec>("packageModuleAsset") {
    inputs.dir(moduleDir)
    inputs.file(zipScript)
    outputs.file(moduleZip)
    commandLine("python3", zipScript, "--asset-only", moduleZip)
}

// lint も生成した assets を直接参照するため、依存関係を明示する。
tasks.matching {
    (it.name.startsWith("merge") && it.name.endsWith("Assets")) ||
        (it.name.startsWith("lint") && it.name.contains("Analyze")) ||
        (it.name.startsWith("generate") && it.name.contains("Lint"))
}.configureEach {
    dependsOn(packageModuleAsset)
}

val signingPropsPath =
    System.getenv("GALAXY_GAME_DIET_SIGNING_PROPS")
        ?: "${System.getProperty("user.home")}/.android/keystores/galaxy-game-diet-signing.properties"
val signingPropsFile = file(signingPropsPath)
val releaseSigningProps = Properties().apply {
    if (signingPropsFile.isFile) {
        signingPropsFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "net.ryuya_dev.galaxygamediet"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "net.ryuya_dev.galaxygamediet"
        minSdk = 37
        targetSdk = 37
        versionCode = 115
        versionName = "1.0.15"
        require(versionCode == moduleVersionCode && "v$versionName" == moduleVersion) {
            "アプリとモジュールのバージョンが一致していません"
        }
        buildConfigField("String", "BUNDLED_MODULE_ID", "\"$moduleId\"")
        buildConfigField("String", "BUNDLED_MODULE_VERSION_NAME", "\"$moduleVersion\"")
        buildConfigField("int", "BUNDLED_MODULE_VERSION_CODE", moduleVersionCode.toString())
    }

    sourceSets.getByName("main").assets.directories.add(moduleAssetsDir.path)

    androidResources {
        localeFilters += listOf("ja", "en", "ko", "zh-rCN", "zh-rTW", "ru", "pt-rBR", "in", "tr", "es")
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        if (signingPropsFile.isFile) {
            create("release") {
                storeFile = file(releaseSigningProps.getProperty("storeFile"))
                storePassword = releaseSigningProps.getProperty("storePassword")
                keyAlias = releaseSigningProps.getProperty("keyAlias")
                keyPassword = releaseSigningProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            vcsInfo { include = false }
            if (signingPropsFile.isFile) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    packaging {
        resources {
            // 実行時に不要なメタファイルのみ除外（META-INF/services/ は保持）
            excludes +=
                listOf(
                    "DebugProbesKt.bin",
                    "kotlin/**",
                    "META-INF/*.version",
                    "META-INF/androidx/**",
                    "META-INF/LICENSE*",
                    "META-INF/NOTICE*",
                    "META-INF/*.kotlin_module",
                    "META-INF/AL2.0",
                    "META-INF/LGPL2.1",
                )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
    }
}

dependencies {
    implementation("com.google.android.material:material:1.14.0")
    testImplementation("junit:junit:4.13.2")
}
