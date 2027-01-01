
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Properties
import java.util.TimeZone

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "fansirsqi.xposed.sesame"
    compileSdk = 36

    defaultConfig {
        vectorDrawables.useSupportLibrary = true
        applicationId = "fansirsqi.xposed.sesame"
        minSdk = 24
        targetSdk = 36

        val buildDate = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).apply {
            timeZone = TimeZone.getTimeZone("GMT+8")
        }.format(Date())

        val includeBuildTime = gradle.startParameter.taskNames.any {
            it.contains("assemble", ignoreCase = true) || it.contains("bundle", ignoreCase = true)
        } || project.findProperty("includeBuildTime") == "true"
        val buildTime = if (includeBuildTime) {
            SimpleDateFormat("HH:mm", Locale.CHINA).apply {
                timeZone = TimeZone.getTimeZone("GMT+8")
            }.format(Date())
        } else {
            "dev"
        }

        val buildTargetCode = try {
//            buildDate.replace("-", ".") + "." + buildTime.replace(":", ".")
            buildDate.replace("-", ".")
        } catch (_: Exception) {
            "0000"
        }


        val versionNumber = "0.6.3"
        val dateString = SimpleDateFormat("yyMMdd", Locale.CHINA).apply {
            timeZone = TimeZone.getTimeZone("GMT+8")
        }.format(Date())
        versionCode = 49
        val buildTag = "beta"
        versionName = "$versionNumber-$dateString"

        buildConfigField("String", "BUILD_DATE", "\"$buildDate\"")
        buildConfigField("String", "BUILD_TIME", "\"$buildTime\"")
        buildConfigField("String", "BUILD_NUMBER", "\"$buildTargetCode\"")
        buildConfigField("String", "BUILD_TAG", "\"$buildTag\"")
        buildConfigField("String", "VERSION", "\"$versionName\"")

        ndk {
            abiFilters.addAll(listOf("arm64-v8a", "x86_64"))
        }

        testOptions {
            unitTests.isReturnDefaultValues = true
            unitTests.all {
                it.enabled = true
            }
        }
    }

    packaging {
        // 原生库以压缩形式存入 APK，减小 CDN 分发体积
        jniLibs {
            useLegacyPackaging = true
        }
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    flavorDimensions += "default"
    productFlavors {
        create("normal") {
            dimension = "default"
            extra.set("applicationType", "Normal")
        }
    }
    compileOptions {
        // 全局默认设置
        isCoreLibraryDesugaringEnabled = true // 启用脱糖
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
        }
    }

    productFlavors.all {
        when (name) {
            "normal" -> {
                compileOptions {
                    sourceCompatibility = JavaVersion.VERSION_17
                    targetCompatibility = JavaVersion.VERSION_17
                }
                kotlin {
                    compilerOptions {
                        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
                    }
                }
            }
        }
    }

    signingConfigs {
        getByName("debug") {
        }
        val keyFile = rootProject.file("key/ycKey.jks")
        val localProps = Properties().apply {
            val propFile = rootProject.file("local.properties")
            if (propFile.exists()) {
                propFile.inputStream().use { load(it) }
            }
        }

        // CI 环境变量优先；本地打包从 local.properties 读取
        val storePass = System.getenv("ANDROID_SIGNING_PASSWORD") ?: localProps.getProperty("ANDROID_SIGNING_PASSWORD")
        val keyAlias = System.getenv("ANDROID_KEY_ALIAS") ?: localProps.getProperty("ANDROID_KEY_ALIAS")
        val keyPass = System.getenv("ANDROID_KEY_PASSWORD") ?: localProps.getProperty("ANDROID_KEY_PASSWORD")

        if (keyFile.exists() && !storePass.isNullOrBlank() && !keyAlias.isNullOrBlank() && !keyPass.isNullOrBlank()) {
            create("release") {
                storeFile = keyFile
                storePassword = storePass
                this.keyAlias = keyAlias
                keyPassword = keyPass
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        getByName("debug") {
            isDebuggable = true
            versionNameSuffix = "-debug"
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
        getByName("release") {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    applicationVariants.all {
        val variant = this
        variant.outputs.all {
            val flavorName = variant.flavorName.replaceFirstChar { it.uppercase() }
            // 未配置 release 签名时，release 产物实际回退使用 debug 签名，在文件名上注明以便区分
            val signSuffix =
                if (variant.buildType.name == "release" && signingConfigs.findByName("release") == null) "-debugSigned" else ""
            val fileName = "Sesame-TK-$flavorName-${variant.versionName}$signSuffix.apk"
            (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName = fileName
        }
    }
}
dependencies {
    // Updater 模块接入
    implementation(project(":updater"))

    // libxposed 现代入口（仅编译期生命周期接口，运行期由框架提供；module.prop target=101 保留 de.robv 可用性）
    compileOnly(libs.libxposed.api)

    // Shizuku
    implementation(libs.rikka.shizuku.api)

    // Compose
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    // Lifecycle
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.viewmodel.ktx)

    // Coroutines
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.android)

    // Coil for image loading
    implementation(libs.coil.compose)
    implementation(libs.coil.svg)

    implementation(libs.nanohttpd)

    implementation(libs.androidx.constraintlayout)

    implementation(libs.activity.compose)

    implementation(libs.core.ktx)
    implementation(libs.kotlin.stdlib)
    implementation(libs.slf4j.api)
    implementation(libs.logback.android)
    implementation(libs.appcompat)
    implementation(libs.recyclerview)
    implementation(libs.viewpager2)
    implementation(libs.material)
    implementation(libs.webkit)

    compileOnly(files("libs/api-82.jar"))

//    compileOnly(files("libs/api-100.aar"))
//    implementation(files("libs/service-100-1.0.0.aar"))

    compileOnly(libs.lombok)
    annotationProcessor(libs.lombok)
    implementation(libs.okhttp)
    implementation(libs.dexkit)
    implementation(libs.jackson.kotlin)

    implementation(libs.mmkv)
    implementation(libs.zip4j)
    implementation(libs.documentfile)

    coreLibraryDesugaring(libs.desugar)

    testImplementation("junit:junit:4.13.2")
}