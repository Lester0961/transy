plugins {
    id("com.android.library")
}

val rustTargets = listOf("aarch64-linux-android", "x86_64-linux-android")
val rustSource = layout.projectDirectory.dir("native/tinyasr")
val rustOutput = layout.buildDirectory.dir("rust").get().asFile

// A static library needs no Android linker, so plain cargo is enough.
val cargoBuilds = rustTargets.map { target ->
    tasks.register<Exec>("cargoBuild-$target") {
        workingDir = rustSource.asFile
        commandLine(
            "cargo", "build", "--release", "--features", "c-api",
            "--target", target, "--target-dir", rustOutput.absolutePath,
        )
        inputs.dir(rustSource.dir("src"))
        inputs.files(rustSource.file("Cargo.toml"), rustSource.file("rust-toolchain.toml"))
        outputs.file(rustOutput.resolve("$target/release/libtinyasr.a"))
    }
}
tasks.configureEach {
    if (name.startsWith("configureCMake") || name.startsWith("buildCMake")) dependsOn(cargoBuilds)
}

android {
    namespace = "app.transy.asr"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    ndkVersion = "28.2.13676358"
    defaultConfig {
        minSdk = 29
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += "-DTINYASR_LIB_DIR=${rustOutput.invariantSeparatorsPath}"
            }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

dependencies {
    api(project(":core"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20251224")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
