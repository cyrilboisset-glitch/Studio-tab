import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Moteur audio en Kotlin pur (aucune dépendance Android) : séparation par morceaux, rééchantillonnage,
// fichiers PCM. Testable sur ordinateur, avec le vrai modèle.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // L'API est identique sur Android (onnxruntime-android, fourni par :app) et sur ordinateur.
    compileOnly(libs.onnxruntime.jvm)

    testImplementation(libs.onnxruntime.jvm)
    testImplementation(libs.junit)
}

tasks.test {
    maxHeapSize = "3g"
    // Le test avec le vrai modèle est ignoré si le fichier n'est pas là (voir app:downloadModel).
    systemProperty(
        "stemModelPath",
        "${System.getProperty("user.home")}/.cache/studiotab-models/htdemucs_6s_fp16weights.onnx",
    )
    systemProperty(
        "notesModelPath",
        "${System.getProperty("user.home")}/.cache/studiotab-models/nmp.onnx",
    )
    testLogging { showStandardStreams = true }
}
