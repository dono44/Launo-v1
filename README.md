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


## Fonctions actuellement ajoutées
- Écran de conversation simple avec historique local conservé sur le téléphone.
- Saisie de messages et réponses de base (ce n'est pas encore un modèle IA).
- Bouton de reconnaissance vocale en français utilisant le service de reconnaissance installé sur Android.
- Synthèse vocale française via le moteur Android installé.
- Recherche Internet : ouverture d'une recherche DuckDuckGo dans le navigateur du téléphone.
- Les mots « Launo » et « Lono » sont reconnus par le composant de correspondance lorsqu'ils sont présents dans une transcription.

## Limites importantes
- L'accès Internet est utilisé pour ouvrir des recherches Web. LAUNO n'analyse pas encore elle-même les pages et ne possède pas encore un moteur de recherche intégré.
- La reconnaissance vocale actuelle dépend du service STT Android et peut utiliser un service réseau selon la configuration du téléphone ; elle n'est pas garantie hors ligne.
- Il n'y a pas encore de moteur conversationnel Qwen3/llama.cpp embarqué, d'écoute permanente du mot d'activation, ni d'intégration fonctionnelle des SMS/appels.
- Le bouton « Parler » lance une session de reconnaissance à la demande ; il ne garde pas le microphone ouvert en arrière-plan.


## Interface animée Android
- Un visage graphique LAUNO dessiné nativement sur Android avec 35 316 particules.
- Animation de pulsation et variation lumineuse pendant les réponses vocales.
- Le rendu est effectué avec Canvas et ne nécessite pas de ressource graphique distante.

## État de la reconstruction ARM64
Le visage animé et l'interface Android sont en cours d'intégration. Le moteur de langage local, la reconnaissance Vosk, la synthèse Piper, l'écoute du mot-clé en arrière-plan et les intégrations SMS/appels restent des chantiers séparés. La présence d'un composant ou d'une permission dans le projet ne signifie pas que la fonction est déjà opérationnelle.


## Recherche Web intégrée (version 1.2 en préparation)
Le bouton de recherche utilise Jsoup pour interroger la page HTML de DuckDuckGo, afficher jusqu'à cinq liens et tenter d'extraire un court texte de la première page. La recherche et l'extraction sont exécutées hors du thread UI. Cette fonction nécessite Internet. Elle ne constitue pas encore une synthèse par le modèle IA local : Qwen/llama.cpp n'est pas intégré.


## Actions Android intégrées — version 1.2
- Sélection d'un contact via le sélecteur Android, sans demander un accès permanent au carnet d'adresses.
- Ouverture du composeur téléphonique avec le numéro saisi (l'utilisateur confirme l'appel).
- Préparation d'un SMS dans l'application SMS par défaut (l'utilisateur vérifie et envoie).
- Ouverture de l'agenda Android pour créer un événement (l'utilisateur choisit date et heure).
- Ces actions passent par les applications système Android ; LAUNO ne lit pas les SMS, n'envoie pas de SMS silencieusement et ne gère pas les appels en arrière-plan.


## Modèle Qwen3 — téléchargement automatique (version 1.3)
- Modèle prévu : `Qwen3-8B-Q4_K_M.gguf` (environ 5,03 Go).
- Téléchargement automatique au premier lancement avec Android DownloadManager.
- Réseau Wi-Fi uniquement ; le téléchargement continue en arrière-plan avec notification Android.
- Fichier placé dans le stockage privé externe de l'application.
- Vérification SHA-256 avant de déclarer le modèle prêt.
- Si l'empreinte ne correspond pas, le fichier est supprimé et le téléchargement est relancé.
- Prévoir au moins 7 à 8 Go d'espace libre pour le téléchargement et les opérations temporaires.

**Important :** le téléchargement et la vérification du fichier ne signifient pas que Qwen3 est déjà utilisé pour générer les réponses. Le runtime natif `llama.cpp`, son interface JNI et les tests de mémoire/performance sur le Honor Magic5 Lite restent à intégrer. La version actuelle répond encore avec des messages de base.

## Prochaine étape technique
Intégrer `llama.cpp` pour ARM64 avec une compilation NDK/CMake reproductible dans GitHub Actions, puis connecter le modèle vérifié au flux de conversation. Le modèle Qwen3 8B peut dépasser les capacités mémoire réellement disponibles du téléphone ; cette compatibilité devra être mesurée avant de promettre une exécution stable. Aucun modèle alternatif ne sera substitué sans validation.
