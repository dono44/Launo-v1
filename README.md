# LAUNO v1 — Android ARM64

Base native Android en Kotlin pour l'assistante LAUNO.

## Cible
- Android ARM64 : `arm64-v8a`
- Android minimum : API 26
- Téléphone de test prévu : Honor Magic5 Lite / MagicOS 7.1
- Permissions demandées à l'exécution pour microphone, contacts, calendrier et appels/SMS selon les modules activés
- Construction APK debug par GitHub Actions

## Identité vocale et mots d'activation
Les deux mots d'activation officiels sont :
- **LAUNO**
- **LONO**

Le composant `WakeWordMatcher` analyse une transcription texte et reconnaît ces deux mots comme mots isolés, sans tenir compte des majuscules/minuscules ni des accents. Il ne constitue pas à lui seul un moteur de reconnaissance vocale.

## État réel du projet
Cette base prépare le squelette Android et la compilation automatisée. Elle ne contient pas encore :
- le runtime IA local Qwen3/llama.cpp ;
- un moteur de reconnaissance vocale (STT) qui écoute le microphone ;
- un service d'écoute permanente ou de détection des mots d'activation écran éteint ;
- la synthèse vocale française ;
- les fonctions effectives de lecture/envoi SMS et de gestion des appels.

Ces modules devront être intégrés et testés séparément sur appareil. Android peut limiter l'écoute en arrière-plan et l'accès SMS/appels ; les autorisations et rôles système requis devront être demandés explicitement. Aucune écoute permanente n'est active dans cette version.

## Compiler
Ouvrir l'onglet **Actions**, lancer **Build LAUNO Android ARM64**, puis télécharger l'artefact `launo-debug-apk`.

## Confidentialité
Aucun token GitHub, mot de passe, clé privée ou secret SMTP ne doit être ajouté au dépôt. L'accès aux SMS/appels doit rester explicite, révocable et conforme aux règles Android et Google Play.
