import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// ── Modèles d'IA embarqués dans l'APK ───────────────────────────────────────────────────────────────
//  • htdemucs_6s (séparation des pistes, MIT d'après sa fiche) ;
//  • Basic Pitch de Spotify (transcription des notes, Apache 2.0), 230 Ko.
// Téléchargés une seule fois au moment de la compilation (jamais sur le téléphone), à une révision précise
// et vérifiés par empreinte SHA-256. Mis en cache dans ~/.cache/studiotab-models.
class EmbeddedModel(val fileName: String, val url: String, val sha256: String, val label: String)

val embeddedModels = listOf(
    EmbeddedModel(
        fileName = "htdemucs_6s_fp16weights.onnx",
        url = "https://huggingface.co/StemSplitio/htdemucs-6s-onnx/resolve/49df9b6989cf2150840ea65b0bef77a2e471b678/htdemucs_6s_fp16weights.onnx",
        sha256 = "7ce55792e2231c93fbf92de95f5fd5b3a5e6c89f7db690dfd693e8f1dce56869",
        label = "séparation des pistes, 136 Mo",
    ),
    EmbeddedModel(
        fileName = "nmp.onnx",
        url = "https://huggingface.co/daserge/basic-pitch-onnx/resolve/2633e680fb5a1c551cee4905410115b6715862f6/nmp.onnx",
        sha256 = "2c3c1d144bfa61ad236e92e169c13535c880469a12a047d4e73451f2c059a0ec",
        label = "transcription des notes, 230 Ko",
    ),
)
val modelCacheDir = File(System.getProperty("user.home"), ".cache/studiotab-models")
val modelAssetsDir = layout.buildDirectory.dir("generated/modelAssets")

fun sha256Of(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(1 shl 20)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

val downloadModel = tasks.register("downloadModel") {
    val assetsDir = modelAssetsDir
    outputs.dir(assetsDir)
    doLast {
        for (model in embeddedModels) {
            val cached = File(modelCacheDir, model.fileName)
            if (!cached.exists() || sha256Of(cached) != model.sha256) {
                cached.parentFile.mkdirs()
                val part = File(cached.parentFile, "${model.fileName}.part")
                logger.lifecycle("Téléchargement du modèle d'IA (${model.label}) : ${model.url}")
                URI(model.url).toURL().openStream().use { input -> part.outputStream().use { input.copyTo(it) } }
                check(sha256Of(part) == model.sha256) { "Empreinte SHA-256 incorrecte pour ${model.fileName} : fichier corrompu ou modifié." }
                part.renameTo(cached)
            }
            val target = File(assetsDir.get().asFile, "models/${model.fileName}")
            target.parentFile.mkdirs()
            if (!target.exists() || target.length() != cached.length()) cached.copyTo(target, overwrite = true)
        }
    }
}

tasks.configureEach {
    // Tout ce qui lit les « assets » doit attendre le modèle.
    if (name.startsWith("merge") && name.endsWith("Assets") || name.contains("Lint", ignoreCase = true)) {
        dependsOn(downloadModel)
    }
}

android {
    namespace = "com.studiotab.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.studiotab.app"
        minSdk = 35 // Appli personnelle : Xiaomi 14T sous Android 16 (le type de service « mediaProcessing » date d'Android 15).
        targetSdk = 36
        // Le numéro de build GitHub fait monter la version : chaque APK s'installe par-dessus le précédent.
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.4.2-phase4"

        // Où l'appli cherche sa mise à jour : la release que GitHub Actions republie à chaque envoi sur la branche.
        val repo = System.getenv("GITHUB_REPOSITORY") ?: "cyrilboisset-glitch/Studio-tab"
        val branch = System.getenv("GITHUB_REF_NAME") ?: "claude/relaxed-bohr-htwesk"
        buildConfigField("String", "UPDATE_REPO", "\"$repo\"")
        buildConfigField("String", "UPDATE_TAG", "\"apk-${branch.replace('/', '-')}\"")

        // Le 14T est en arm64 : on n'embarque qu'une version d'ONNX Runtime (APK plus léger).
        ndk { abiFilters += "arm64-v8a" }
    }

    // Le modèle (.onnx) est stocké tel quel dans l'APK : pas de compression, copie directe.
    androidResources {
        noCompress += "onnx"
    }

    // Clé de signature fixe (clé « debug » du dépôt, sans valeur secrète) : sans elle, chaque build
    // sur GitHub serait signé différemment et Android refuserait la mise à jour.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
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

    sourceSets["main"].java.srcDir("src/main/kotlin")
    sourceSets["main"].assets.srcDir(modelAssetsDir)
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.icons.core)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)

    implementation(project(":engine"))
    implementation(libs.onnxruntime.android)

    testImplementation(libs.junit)
}
