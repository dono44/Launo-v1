# LAUNO — Android ARM64

Application Android native en Kotlin, destinée notamment au Honor Magic5 Lite (MagicOS 7.1). Langue de l'interface et des réponses : français.

## Cible technique

- Package Android : `com.darko44.launo`
- ABI compilée : `arm64-v8a`
- Android minimum : API 26
- Java : 17
- Android SDK : 35
- Version actuelle du socle : 1.3 (versionCode 4)

## Ce qui est présent dans le dépôt

- Interface de conversation Android.
- Historique local de conversation stocké dans les préférences privées de l'application.
- Reconnaissance vocale à la demande via le service SpeechRecognizer fourni par Android.
- Lecture vocale via le moteur TextToSpeech fourni par Android.
- Recherche Web DuckDuckGo exécutée depuis l'application.
- Sélection d'un contact via le sélecteur Android.
- Ouverture du composeur téléphonique avec le numéro saisi.
- Préparation d'un SMS dans l'application SMS par défaut ; l'utilisateur confirme l'envoi.
- Ouverture de l'application calendrier pour préparer un événement.
- Visage graphique animé en particules.
- Correspondance des mots « LAUNO » et « LONO » dans une transcription vocale.
- Téléchargement Wi-Fi du fichier Qwen3-8B Q4_K_M et contrôle de son empreinte SHA-256.

## Limites techniques actuelles — à ne pas confondre avec des fonctions terminées

**Le modèle Qwen3 n'est pas encore un moteur conversationnel utilisable dans l'application.** Le code télécharge et vérifie le fichier GGUF, mais le runtime natif `llama.cpp`, le pont JNI et la génération de texte ne sont pas encore connectés.

- La reconnaissance vocale n'est pas encore Vosk/sherpa-onnx et n'est pas garantie hors ligne.
- La synthèse vocale n'est pas encore Piper/sherpa TTS ; elle utilise le moteur Android.
- « LAUNO » / « LONO » ne déclenchent pas une écoute permanente. La reconnaissance commence lorsque l'utilisateur appuie sur « Parler ».
- Il n'existe pas encore de service foreground de détection du mot-clé.
- L'historique est conservé localement, mais il n'existe pas encore de mémoire structurée avec recherche/rappel.
- Les actions téléphone, SMS et calendrier utilisent les applications Android et nécessitent une confirmation de l'utilisateur. LAUNO n'envoie pas de SMS silencieusement et ne passe pas d'appel en arrière-plan.
- Le visage est une animation graphique en particules, pas un modèle facial photoréaliste.

La présence d'une permission, d'un composant ou d'un bouton ne prouve pas qu'une fonctionnalité est opérationnelle.

## Modèle Qwen3

Fichier prévu : `Qwen3-8B-Q4_K_M.gguf`, environ 5,03 Go. Le téléchargement est limité au Wi-Fi et le fichier est vérifié par SHA-256. Prévoir au moins 7 à 8 Go libres.

Le téléchargement du GGUF ne garantit pas que le téléphone pourra exécuter le modèle. La mémoire disponible, la taille du contexte et les performances devront être mesurées sur le Honor Magic5 Lite. Aucun modèle alternatif ne sera substitué sans validation explicite.

## Compilation GitHub Actions

Le workflow `.github/workflows/android-arm64.yml` compile l'APK debug ARM64. Les APK sont publiés comme artefacts du run GitHub Actions.

1. Ouvrir l'onglet **Actions** du dépôt.
2. Lancer **Build LAUNO Android ARM64** ou pousser un commit sur une branche surveillée.
3. Ouvrir le run terminé et télécharger `launo-debug-apk`.

Une compilation réussie sur GitHub Actions ne constitue pas un test sur téléphone. L'installation et les tests réels doivent être effectués sur l'appareil cible.

## Confidentialité et sécurité

Ne jamais commiter de token, mot de passe, clé privée ou secret. Les permissions sensibles doivent être demandées au moment utile, expliquées et révocables. Toute écoute en arrière-plan devra respecter les restrictions Android et afficher la notification de service requise.

## État du travail d'intégration

La branche `integration-launo-complete` sert à intégrer les modules progressivement sans casser `main`. Les étapes restantes sont :

1. Intégrer et compiler `llama.cpp` pour ARM64 avec NDK/CMake, puis connecter le GGUF Qwen3 via JNI.
2. Ajouter un moteur STT local Vosk ou sherpa-onnx.
3. Ajouter un moteur TTS local Piper ou sherpa-onnx.
4. Mettre en place une activation vocale en arrière-plan avec service foreground, permissions et gestion des contraintes Android.
5. Améliorer la mémoire persistante et le rappel du contexte.
6. Tester les fonctions et la consommation mémoire sur l'appareil cible.

Chaque étape doit être compilée et vérifiée avant d'être annoncée comme terminée.


## État actuel de dev1 — reste à faire et à tester

> Mise à jour : 1er janvier 2027. Cette liste distingue le code ajouté, la compilation et les essais réels sur le téléphone. Une compilation réussie ne valide pas le fonctionnement sur le Honor Magic5 Lite.

### Voix neuronale française

- [x] Ajouter le moteur TTS sherpa-onnx et le modèle Piper français `fr_FR-siwis-medium` (voix féminine SIWIS).
- [x] Ajouter le téléchargement automatique du modèle et son extraction locale.
- [x] Corriger le chargement du modèle pour qu'il se fasse en arrière-plan.
- [x] Ajouter un diagnostic affiché si le chargement du moteur vocal échoue.
- [ ] Confirmer que le téléchargement de l'archive aboutit sur le téléphone et que sa taille est complète.
- [ ] Vérifier que l'archive contient bien le modèle ONNX, `tokens.txt` et `espeak-ng-data` à l'emplacement attendu.
- [ ] Vérifier que sherpa-onnx initialise réellement le moteur sur ARM64 et que la synthèse produit du son.
- [ ] Vérifier le volume, la qualité, la prononciation française, les longues phrases et l'arrêt/reprise de l'écoute.
- [ ] Confirmer que LAUNO utilise la voix SIWIS et non le moteur vocal Android après installation.
- [ ] Tester le premier lancement, un redémarrage du téléphone, une installation sans réseau puis une utilisation hors ligne après téléchargement.
- [ ] Décider ultérieurement si une voix exclusive entraînée spécialement pour LAUNO est souhaitée. La voix SIWIS actuelle est un modèle pré-entraîné, pas une voix exclusive créée sur mesure.

### Autres fonctions à tester sur le Honor Magic5 Lite

- [ ] Installation et démarrage de l'APK ARM64 sur le Honor Magic5 Lite / MagicOS.
- [ ] Microphone, reconnaissance en français et reprise de l'écoute après une réponse.
- [ ] Reconnaissance des deux mots d'activation « Launo » et « Lono » ; tester les faux déclenchements. L'écoute permanente écran éteint n'est pas considérée comme terminée.
- [ ] Téléchargement, vérification et chargement du modèle Qwen3 ; confirmer que le runtime IA répond réellement. Le téléchargement du GGUF seul ne prouve pas que le chat local fonctionne.
- [ ] Contacts, appels, SMS avec confirmation, notifications, agenda et permissions Android.
- [ ] Recherche Web, affichage des résultats et gestion des erreurs réseau.
- [ ] Conservation de l'historique, mémoire locale et rappel des informations.
- [ ] Musique : vérifier la bibliothèque et noter que les commandes complètes lecture/pause/suivant/précédent ne sont pas encore validées.
- [ ] Mesurer la RAM, le CPU, la température, l'autonomie et la stabilité pendant une utilisation prolongée.

### Règle de validation

Une case ne doit être cochée qu'après un test correspondant. Les éléments marqués « à tester » ne sont pas annoncés comme fonctionnels. Pour chaque APK, noter le commit exact, le résultat GitHub Actions et les résultats des essais sur le téléphone.
