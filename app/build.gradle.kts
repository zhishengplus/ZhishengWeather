import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

abstract class GenerateWidgetConfiguration : DefaultTask() {
    @get:Input abstract val applicationId: Property<String>
    @get:OutputDirectory abstract val outputDirectory: DirectoryProperty

    @TaskAction fun generate() {
        val target = outputDirectory.file("values/widget_configuration.xml").get().asFile
        target.parentFile.mkdirs()
        target.writeText("<resources><string name=\"widget_configure_class\" translatable=\"false\">${applicationId.get()}.WidgetConfigure</string></resources>")
    }
}

abstract class GenerateLauncherShortcuts : DefaultTask() {
    @get:Input abstract val applicationId: Property<String>
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val template: RegularFileProperty
    @get:OutputDirectory abstract val outputDirectory: DirectoryProperty

    @TaskAction fun generate() {
        val target = outputDirectory.file("xml/shortcuts.xml").get().asFile
        target.parentFile.mkdirs()
        target.writeText(template.get().asFile.readText().replace("__APPLICATION_ID__", applicationId.get()))
    }
}

// Optional, developer-supplied client credentials. Do not embed a server-side secret.
val localProps = Properties().apply {
    val source = rootProject.file("local.properties")
    if (source.isFile) source.inputStream().use { load(it) }
}
fun clientConstant(name: String): String {
    val value = localProps.getProperty(name, "").trim()
    require(value.matches(Regex("[a-zA-Z0-9=._+/~-]{0,512}"))) { "Invalid client value for $name" }
    return "\"$value\""
}

android {
    namespace = "com.zhisheng.weather"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.zhisheng.weather.archive219"
        minSdk = 26
        targetSdk = 34
        versionCode = 20261219
        versionName = "0.1.7"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }

        buildConfigField("String", "QW_HOST", "\"\"")
        buildConfigField("String", "QW_PROJECT_ID", "\"\"")
        buildConfigField("String", "QW_KID", "\"\"")
        buildConfigField("String", "QW_PRIVATE_KEY", "\"\"")
        buildConfigField("String", "TDT_TOKEN", clientConstant("tianditu.token"))
        buildConfigField("String", "XM_CLIENT_ID", clientConstant("xiaomi.appKey"))
        buildConfigField("String", "XM_CLIENT_SIGN", clientConstant("xiaomi.sign"))
        buildConfigField("boolean", "CAN_SELF_UPDATE", "false")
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
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources {
        noCompress += "mp4"
        // 地球云图暂时下架：随包 CesiumJS 资产不再打包（重新上线时删掉这一行即可）。
        ignoreAssetsPatterns += "globe"
    }
    packaging {
        // Bouncy Castle and JSpecify both ship this Java 9 OSGi descriptor; Android does not use it.
        resources.excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
    }
    testOptions {
        // android.util.Log 等在纯 JVM 单测中返回默认值而非抛「not mocked」
        //（SourceHealth 熔断等逻辑的日志路径进入单测，v0.0.4）
        unitTests.isReturnDefaultValues = true
    }
}

androidComponents.onVariants { variant ->
    val generateWidgetConfiguration = tasks.register<GenerateWidgetConfiguration>(
        "generate${variant.name.replaceFirstChar(Char::uppercase)}WidgetConfiguration",
    ) {
        applicationId.set(variant.applicationId)
        outputDirectory.set(layout.buildDirectory.dir("generated/widgetConfiguration/${variant.name}"))
    }
    variant.sources.res?.addGeneratedSourceDirectory(generateWidgetConfiguration, GenerateWidgetConfiguration::outputDirectory)
    val generateShortcuts = tasks.register<GenerateLauncherShortcuts>(
        "generate${variant.name.replaceFirstChar(Char::uppercase)}LauncherShortcuts",
    ) {
        applicationId.set(variant.applicationId)
        template.set(layout.projectDirectory.file("src/main/shortcuts.xml"))
        outputDirectory.set(layout.buildDirectory.dir("generated/launcherShortcuts/${variant.name}"))
    }
    variant.sources.res?.addGeneratedSourceDirectory(generateShortcuts, GenerateLauncherShortcuts::outputDirectory)
}

dependencies {
    implementation(libs.lunar)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    // The wardrobe same-anchor animation adapter targets the exact Material3 1.3.1 ABI.
    // Revisit that adapter and its gesture regression before upgrading either artifact.
    constraints {
        implementation("androidx.compose.material3:material3") { version { strictly("1.3.1") } }
        implementation("androidx.compose.material3:material3-android") { version { strictly("1.3.1") } }
    }
    implementation(libs.compose.foundation)
    implementation(libs.compose.tooling.preview)
    implementation(libs.core.ktx)
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.datastore.preferences)
    implementation(libs.coroutines.android)
    implementation(libs.bouncycastle)
    implementation("org.shredzone.commons:commons-suncalc:3.11")
    implementation(libs.maplibre.android)
    implementation(libs.webkit) // 地球云图：WebViewAssetLoader 以 https 域加载本地 CesiumJS
    testImplementation(libs.junit)
    debugImplementation(libs.compose.tooling)
}
