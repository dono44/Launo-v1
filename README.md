# LAUNO v1 — Android ARM64

Base native Android en Kotlin pour l'assistante LAUNO.

## Cible
- Android ARM64 : `arm64-v8a`
- Android minimum : API 26
- Interface WebView locale pour le visage animé
- Permissions demandées à l'exécution pour microphone, contacts, calendrier et appels/SMS selon les modules activés
- Construction APK debug par GitHub Actions

## État
Cette première base de dépôt prépare le squelette Android et la compilation automatisée. Elle ne contient pas encore le runtime Qwen3/llama.cpp ni les fonctions effectives d'envoi/réception SMS et de gestion des appels. Ces intégrations exigent leurs dépendances natives, configurations de permissions et tests sur appareil.

## Compiler
Ouvrir l'onglet **Actions**, lancer **Build LAUNO Android ARM64**, puis télécharger l'artefact `launo-debug-apk`.

## Confidentialité
Aucun token GitHub, mot de passe, clé privée ou secret SMTP ne doit être ajouté au dépôt. L'accès aux SMS/appels doit rester explicite, révocable et conforme aux règles Android et Google Play.
