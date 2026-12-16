plugins {
    id("com.android.application")
    id("com.google.protobuf")
    id("kotlin-parcelize")
}

dependencies {
    implementation("androidx.core:core:1.19.0")
    implementation("androidx.annotation:annotation:1.10.0")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.coordinatorlayout:coordinatorlayout:1.3.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("com.google.protobuf:protobuf-javalite:4.36.1")

    // Kaio Mods: tests that walk the home screen like a person would (Robolectric, on the PC; also save
    // screenshots of each screen to fusionApp/build/telas for a visual check without a phone).
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.test.ext:junit:1.2.1")
}

android {
    namespace = "dev.allofus.fusioncore"
    compileSdk = 37
    // Kaio Mods: fixa o NDK que o workflow do GitHub Actions já instala, pra o AGP não
    // tentar baixar o NDK padrão dele (28.2) no meio da compilação — esse download já
    // veio corrompido uma vez e derrubou a run #4.
    ndkVersion = "27.0.12077973"

    buildFeatures {
        prefab = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // the PC has little free memory while other builds run
                it.maxHeapSize = "1280m"
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
            }
        }
    }

    defaultConfig {
        minSdk = 24
        targetSdk = 36
        // Kaio Mods: o applicationId é permanente depois de publicado.
        applicationId = "br.com.kaio.mods"
        versionCode = 3
        versionName = "1.2.0"
        // Google Play forbids downloading executable code at run time (Device and Network Abuse policy), so a Play
        // build never fetches the unstripped libunity and the Unity base libraries. Builds fora da Play podem passar
        // -PkaioPermitirDownloads=true (o nome antigo da propriedade ainda é aceito).
        buildConfigField("boolean", "ALLOW_RUNTIME_DOWNLOADS", (project.findProperty("kaioPermitirDownloads") ?: project.findProperty("cricriPermitirDownloads") ?: "false").toString())
        // The only game this launcher starts.
        buildConfigField("String", "TARGET_PACKAGE", "\"com.innersloth.spacemafia\"")
        // GPL-3.0: where people get the source of the exact build they have. Preencher antes de distribuir;
        // vazio por enquanto (a tela "Sobre" avisa que ainda não há endereço público).
        buildConfigField("String", "SOURCE_URL", "\"${project.findProperty("kaioSourceUrl") ?: ""}\"")
        // Kaio Mods não tem site nem catálogo remoto: nenhum mod é baixado automaticamente.
        // SITE_URL/MODS_URL ficam vazios de propósito (o código antigo que os lia não é mais chamado).
        buildConfigField("String", "SITE_URL", "\"\"")
        buildConfigField("String", "MODS_URL", "\"\"")
        ndk {
            abiFilters.add("arm64-v8a")
            // abiFilters.add("armeabi-v7a")
        }
    }

    externalNativeBuild {
        cmake {
            path = File("./src/main/jni/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        create("release") {
            storeFile = file(System.getenv("KEYSTORE_PATH") ?: "keystore.jks")
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            // we don't need minify tbh
            isMinifyEnabled = false
            //noinspection NotShrinkingResources
            isShrinkResources = false
            proguardFiles("proguard-unity.txt", getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    // Kaio Mods: os zips do runtime (BepInEx/.NET) ja sao comprimidos; guardar
    // sem comprimir de novo permite openFd (tamanho do asset pro carimbo de
    // extracao) e evita trabalho a toa na instalacao.
    androidResources {
        noCompress += listOf("zip")
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += listOf("*/armeabi-v7a/*.so", "*/arm64-v8a/*.so")
        }
    }

    lint {
        abortOnError = false
    }
}


protobuf {
    protoc {
        artifact = "com.google.protobuf:protoc:4.35.1"
    }
    generateProtoTasks {
        all().forEach { task ->
            task.builtins {
                create("java") {
                    option("lite")
                }
            }
        }
    }
}