import com.android.build.api.instrumentation.AsmClassVisitorFactory
import com.android.build.api.instrumentation.ClassContext
import com.android.build.api.instrumentation.ClassData
import com.android.build.api.instrumentation.FramesComputationMode
import com.android.build.api.instrumentation.InstrumentationParameters
import com.android.build.api.instrumentation.InstrumentationScope
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes

/*
 * Library code (e.g. NewPipeExtractor) is built against a newer JDK and calls methods that Android 10 (API 29) does
 * not have -> NoSuchMethodError at runtime (D8/R8 + core-library desugaring do not cover them). This rewrites those
 * static calls to equivalents in com.tjshea.tube.compat.Compat. Defined HERE (not buildSrc) so it shares AGP's/ASM's
 * classloader. To find more offenders after a dependency change run:  python3 tools/apicheck.py
 */
abstract class ApiCompatFactory : AsmClassVisitorFactory<InstrumentationParameters.None> {
    override fun createClassVisitor(classContext: ClassContext, nextClassVisitor: ClassVisitor): ClassVisitor =
        object : ClassVisitor(Opcodes.ASM9, nextClassVisitor) {
            override fun visitMethod(access: Int, name: String?, descriptor: String?, signature: String?, exceptions: Array<out String>?): MethodVisitor {
                val mv = super.visitMethod(access, name, descriptor, signature, exceptions)
                return object : MethodVisitor(Opcodes.ASM9, mv) {
                    override fun visitMethodInsn(opcode: Int, owner: String, name: String, descriptor: String, isInterface: Boolean) {
                        val target = if (opcode == Opcodes.INVOKESTATIC) STATIC_REWRITES["$owner.$name$descriptor"] else null
                        if (target != null) super.visitMethodInsn(Opcodes.INVOKESTATIC, COMPAT, target, descriptor, false)
                        else super.visitMethodInsn(opcode, owner, name, descriptor, isInterface)
                    }
                }
            }
        }

    // Never rewrite the compat class itself (it must call the real, old API).
    override fun isInstrumentable(classData: ClassData): Boolean = !classData.className.startsWith("com.tjshea.tube.compat.")

    private companion object {
        const val COMPAT = "com/tjshea/tube/compat/Compat"
        // "owner.name+descriptor" of a static JDK method  ->  method with the same descriptor in Compat
        val STATIC_REWRITES = mapOf(
            "java/net/URLDecoder.decode(Ljava/lang/String;Ljava/nio/charset/Charset;)Ljava/lang/String;" to "urlDecode",
            "java/net/URLEncoder.encode(Ljava/lang/String;Ljava/nio/charset/Charset;)Ljava/lang/String;" to "urlEncode",
        )
    }
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Apply the Android-10 compat rewrite to every variant (project + dependency classes).
androidComponents {
    onVariants { variant ->
        variant.instrumentation.transformClassesWith(ApiCompatFactory::class.java, InstrumentationScope.ALL) {}
        variant.instrumentation.setAsmFramesComputationMode(FramesComputationMode.COPY_FRAMES)
    }
}

android {
    namespace = "com.tjshea.tube"
    compileSdk { version = release(37) { minorApiLevel = 1 } }   // Compose 1.13 needs 37.1

    defaultConfig {
        applicationId = "com.tjshea.tube"
        minSdk = 29          // Android 10 (the Go tablet)
        targetSdk = 36
        versionCode = 3
        versionName = "0.2.0"
    }

    // Only English strings/resources: libraries drag in dozens of locales we never show.
    androidResources { localeFilters += listOf("en") }

    signingConfigs {
        // Non-secret, committed key so every build (local, CI) is signed identically
        // and a new APK installs OVER the old one without uninstalling.
        create("tube") {
            storeFile = rootProject.file("signing/tube-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            signingConfig = signingConfigs.getByName("tube")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("tube")
            // The tablet is 32-bit ARM. Pure-JVM app, but Compose ships a tiny native lib:
            // keep only the ABI we run on to shrink the APK.
            ndk { abiFilters += listOf("armeabi-v7a") }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true   // NewPipeExtractor uses newer java.* APIs
    }
    kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

    buildFeatures { compose = true; buildConfig = true }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}", "/META-INF/DEPENDENCIES", "/META-INF/INDEX.LIST",
                "/META-INF/*.kotlin_module", "/META-INF/versions/**", "/META-INF/licenses/**",
                "DebugProbesKt.bin", "kotlin-tooling-metadata.json", "**/*.kotlin_builtins",
            )
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // forward -Plive=true to the test JVM (live YouTube smoke tests are opt-in)
        unitTests.all { it.systemProperty("live", providers.gradleProperty("live").getOrElse("false")) }
    }
    lint { abortOnError = false; checkReleaseBuilds = false }
}

dependencies {
    coreLibraryDesugaring(libs.desugar)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons.core)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.coroutines.android)
    implementation(libs.androidx.profileinstaller)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.hls)
    implementation(libs.media3.dash)
    implementation(libs.media3.datasource.okhttp)

    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    implementation(libs.newpipe.extractor)

    testImplementation(libs.junit)
}
