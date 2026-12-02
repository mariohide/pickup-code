import com.android.build.api.artifact.ArtifactTransformationRequest
import com.android.build.api.artifact.SingleArtifact
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Properties
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "app.pickup"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "app.pickup"
        minSdk = 29
        targetSdk = 37
        versionCode = 7
        versionName = "0.5.0"
    }

    val keystorePropsFile = rootProject.file("keystore.properties")
    val keystoreProps = Properties().apply {
        if (keystorePropsFile.exists()) {
            keystorePropsFile.inputStream().use { load(it) }
        }
    }

    signingConfigs {
        val storeFilePath = System.getenv("RELEASE_STORE_FILE")
            ?: keystoreProps.getProperty("storeFile")
        val storePasswordVal = System.getenv("RELEASE_STORE_PASSWORD")
            ?: keystoreProps.getProperty("storePassword")
        val keyAliasVal = System.getenv("RELEASE_KEY_ALIAS")
            ?: keystoreProps.getProperty("keyAlias")
        val keyPasswordVal = System.getenv("RELEASE_KEY_PASSWORD")
            ?: keystoreProps.getProperty("keyPassword")

        if (storeFilePath != null && storePasswordVal != null && keyAliasVal != null && keyPasswordVal != null) {
            val storeFileObj = file(storeFilePath)
            if (storeFileObj.exists()) {
                create("release") {
                    storeFile = storeFileObj
                    storePassword = storePasswordVal
                    keyAlias = keyAliasVal
                    keyPassword = keyPasswordVal
                    enableV1Signing = true
                    enableV2Signing = true
                }
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            // 本地没配发版密钥时用 debug 签名，方便自测；CI 发版缺密钥时在工作流里就失败
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        // 本地单测会构造 SQLiteException 等 framework 类，让 android.jar 桩返回默认值而不是抛错
        unitTests.isReturnDefaultValues = true
    }
}

@DisableCachingByDefault(because = "签名中使用本地或 CI 的密钥库")
abstract class RotateReleaseApkSignature @Inject constructor(
    private val execution: ExecOperations,
) : DefaultTask() {
    @get:InputDirectory abstract val inputApks: DirectoryProperty
    @get:OutputDirectory abstract val outputApks: DirectoryProperty
    @get:InputFile abstract val apksigner: RegularFileProperty
    @get:InputFile abstract val lineage: RegularFileProperty
    @get:InputFile abstract val keyStore: RegularFileProperty
    @get:Input abstract val keyAlias: Property<String>
    @get:Internal abstract val storePassword: Property<String>
    @get:Internal abstract val keyPassword: Property<String>
    @get:Internal abstract val transformation: Property<ArtifactTransformationRequest<RotateReleaseApkSignature>>

    @TaskAction
    fun sign() {
        val store = keyStore.get().asFile
        val alias = keyAlias.get()
        val certificate = KeyStore.getInstance(store, storePassword.get().toCharArray()).getCertificate(alias)
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(certificate.encoded).toHexString()
        check(fingerprint == "6b5e13d0d14982af1e743158bcfa7841dfd1877e62b950ff4598da3da6288bff") {
            "release 签名证书与轮换证明中的新证书不符"
        }

        val output = outputApks.get().asFile
        output.mkdirs()
        transformation.get().submit(this) { artifact ->
            val input = File(artifact.outputFile)
            val apk = output.resolve(input.name)
            execution.javaexec {
                classpath(apksigner)
                mainClass.set("com.android.apksigner.ApkSignerTool")
                environment("PICKUP_RELEASE_STORE_PASSWORD", storePassword.get())
                environment("PICKUP_RELEASE_KEY_PASSWORD", keyPassword.get())
                args(
                    "sign",
                    "--ks", store.absolutePath,
                    "--ks-key-alias", alias,
                    "--ks-pass", "env:PICKUP_RELEASE_STORE_PASSWORD",
                    "--key-pass", "env:PICKUP_RELEASE_KEY_PASSWORD",
                    "--lineage", lineage.get().asFile.absolutePath,
                    // 应用最低支持 API 29，v3 已能验证轮换。v1/v2 带轮换时仍需旧私钥。
                    "--rotation-min-sdk-version", "28",
                    "--v1-signing-enabled", "false",
                    "--v2-signing-enabled", "false",
                    "--v3-signing-enabled", "true",
                    "--v4-signing-enabled", "false",
                    "--out", apk.absolutePath,
                    input.absolutePath,
                )
            }
            apk
        }
    }
}

// 生成基线配置文件时 baselineprofile 插件建的构建类型：装成独立应用，
// 测试跑完卸载时不会连带卸掉测试机上真正在用的 app.pickup 和它的数据。
// 在 buildTypes 里设后缀会被插件按 release 覆盖，所以在变体上设
androidComponents {
    onVariants { variant ->
        if (variant.buildType == "nonMinifiedRelease" || variant.buildType == "benchmarkRelease") {
            variant.applicationId.set("app.pickup.benchmark")
        }
    }
    onVariants(selector().withBuildType("release")) { variant ->
        val releaseSigning = android.signingConfigs.findByName("release") ?: return@onVariants
        val buildTools = android.buildToolsVersion
        val signRelease = tasks.register<RotateReleaseApkSignature>("rotateReleaseApkSignature") {
            apksigner.set(sdkComponents.sdkDirectory.map { it.file("build-tools/$buildTools/lib/apksigner.jar") })
            lineage.set(layout.projectDirectory.file("signing/release.lineage"))
            keyStore.fileValue(releaseSigning.storeFile)
            keyAlias.set(releaseSigning.keyAlias)
            storePassword.set(releaseSigning.storePassword)
            keyPassword.set(releaseSigning.keyPassword)
        }
        val transformation = variant.artifacts.use(signRelease)
            .wiredWithDirectories(RotateReleaseApkSignature::inputApks, RotateReleaseApkSignature::outputApks)
            .toTransformMany(SingleArtifact.APK)
        signRelease.configure { this.transformation.set(transformation) }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
        )
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.kotlinx.serialization.core)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    // 安装时按基线配置文件预编译；配置文件由 :baselineprofile 生成，提交在 src/release/generated 下
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))

    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
