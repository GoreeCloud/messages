import javax.inject.Inject
import org.gradle.process.ExecOperations

plugins {
    id("com.android.library")
}

val oldestAndroid = 26

android {
    namespace = "com.goreecloud.messages.carrier"
    compileSdk = 36
    ndkVersion = "28.2.13676358"
    defaultConfig {
        minSdk = oldestAndroid
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { targetSdk = 36 }
    lint {
        targetSdk = 36
        warningsAsErrors = true
        // Versions are raised on purpose, together with their checksums, and not because a check found a newer one.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    // The library itself uses nothing but Android, the Kotlin standard library and our own Rust code.
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
}

/** Builds the Rust admission rules for each supported processor, with the exact toolchain in rust-toolchain.toml. */
abstract class CargoBuild @Inject constructor(private val processes: ExecOperations) : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val rustSources: ConfigurableFileCollection

    @get:Internal
    abstract val workspace: DirectoryProperty

    @get:Internal
    abstract val ndk: DirectoryProperty

    @get:Input
    abstract val ndkVersion: Property<String>

    @get:Input
    abstract val minSdk: Property<Int>

    @get:Internal
    abstract val cargoTarget: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun build() {
        val tools = ndk.get().dir("toolchains/llvm/prebuilt/linux-x86_64/bin").asFile
        check(tools.isDirectory) { "The Rust part builds on 64-bit Linux with NDK ${ndkVersion.get()} installed." }
        val libraries = output.get().asFile
        libraries.deleteRecursively()
        for ((abi, target) in mapOf("arm64-v8a" to "aarch64-linux-android", "x86_64" to "x86_64-linux-android")) {
            val linker = tools.resolve("$target${minSdk.get()}-clang")
            processes.exec {
                workingDir(workspace.get().asFile)
                environment("CARGO_TARGET_${target.uppercase().replace('-', '_')}_LINKER", linker.path)
                // Newer phones use 16 KB memory pages and refuse a library that is not laid out for them.
                environment("RUSTFLAGS", "-C link-arg=-Wl,-z,max-page-size=16384")
                commandLine(
                    "cargo", "build", "--locked", "--release", "--lib", "--package", "messages-android",
                    "--target", target, "--target-dir", cargoTarget.get().asFile.path,
                )
            }
            val built = cargoTarget.get().file("$target/release/libmessages_android.so").asFile
            built.copyTo(libraries.resolve("$abi/libmessages_android.so"), overwrite = true)
        }
    }
}

val root = rootProject.layout.projectDirectory.dir("..")
val cargoBuild = tasks.register<CargoBuild>("cargoBuild") {
    rustSources.from(
        root.files("Cargo.toml", "Cargo.lock", "rust-toolchain.toml", "android/native/Cargo.toml"),
        root.dir("src"),
        root.dir("android/native/src"),
    )
    workspace.set(root)
    ndk.set(androidComponents.sdkComponents.ndkDirectory)
    ndkVersion.set(android.ndkVersion)
    minSdk.set(oldestAndroid)
    cargoTarget.set(layout.buildDirectory.dir("cargo"))
}
androidComponents.onVariants { variant ->
    variant.sources.jniLibs?.addGeneratedSourceDirectory(cargoBuild, CargoBuild::output)
}
