package com.darko44.launo.ai

/**
 * Pont JNI vers llama.cpp. Le chargement du modèle est paresseux :
 * le fichier GGUF doit avoir été téléchargé et vérifié avant l'appel.
 */
object LaunoLlamaRuntime {
    @Volatile private var libraryLoaded = false

    @Synchronized
    private fun ensureLibrary() {
        if (!libraryLoaded) {
            System.loadLibrary("launo_llama")
            libraryLoaded = true
        }
    }

    fun generate(modelPath: String, prompt: String): String {
        ensureLibrary()
        return nativeGenerate(modelPath, prompt)
    }

    private external fun nativeGenerate(modelPath: String, prompt: String): String
}
