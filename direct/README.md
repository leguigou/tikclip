# TikClip Direct · 0.4.0-test

Ce module expérimental Android 11+ s’installe sous fr.tikclip.direct à côté de TikClip. Il ne consulte pas le dépôt de mises à jour de la version stable. Le module est exclu des compilations normales. Construire depuis la racine avec JDK 21, Android SDK 35, Python 3.11 sur le PATH et `./gradlew -Pdirect=true :direct:assembleDebug`.

## Essai

- Ouvrir TikClip Direct. Les trois publications publiques de départ se parcourent en balayant verticalement. Le fil direct boucle sur cette sélection. **+ Lien** permet de saisir une publication TikTok publique. La liste est temporaire, limitée à 50 entrées. Le partage Android de texte accepte le premier lien reconnu.
- Le son est coupé initialement. Le menu **•••** permet de l’activer et d’accéder explicitement au fil web de TikTok. Le bouton Retour revient au lecteur natif.
- Toucher la vidéo pour basculer entre lecture et pause. Les boutons ±33 ms déplacent le lecteur en pause par pas temporels. La précision dépend des images disponibles. **PNG** enregistre uniquement la texture vidéo dans Pictures/TikClip, dans la limite de quatre millions de pixels. Les textes ou filigranes incrustés dans le fichier restent visibles.
- **Stats → Exporter CSV** enregistre le journal dans l’emplacement choisi. Événements par vidéo, horodatage Unix en ms, durée depuis l’ouverture, durée de résolution et délai total avant la première image en ms, octets du média lus sur le réseau et en mémoire, position, images rendues, largeur et hauteur. −1 représente une durée non mesurée. La résolution inclut le démarrage de Python à froid. Les octets excluent les requêtes de métadonnées et les en-têtes HTTP. Le journal local tourne à environ 2 Mo et inclut les identifiants des publications.

## Architecture et limites

Chaquopy 17.2.0 exécute yt-dlp 2026.12.12 dans le processus Android. La même session anonyme résout la publication et fournit les octets au lecteur Media3 ExoPlayer 1.5.1. Les adresses de lecture temporaires ne sont pas envoyées au serveur TikClip. Cette voie ne réutilise ni la WebView ni une session de navigateur et ne fait pas de repli silencieux. Le site TikTok peut refuser l’accès. Utiliser uniquement des publications dont la lecture et la capture sont autorisées.

Un tampon RAM conserve seulement la vidéo en cours de taille connue inférieure ou égale à 12 Mio. Les relectures depuis le tampon ne commencent qu’une fois la copie complète. Les autres clips ne bouclent pas automatiquement. La session est abandonnée au changement de clip ou à l’arrêt de l’activité. Les tests de performance sur émulateur ne garantissent pas les résultats sur un appareil physique.

L’APK de débogage contient les dépendances Python et les quatre architectures Android. Avant une publication publique, examiner notamment les licences de redistribution et les conditions du fournisseur. Aucune signature de production requise pour le test local.

## Diffusion de test

Depuis Actions sur main, lancer « Publier TikClip Direct (test) » pour signer et distribuer la version du module dans [la liste des APK](https://tikclip.deloffre.fr/apk/). Incrémenter versionCode et versionName pour chaque nouvelle livraison. Le dépôt reçoit le nom de version sans code entre parenthèses pour exclure Direct des mises à jour de fr.tikclip. Une installation de débogage de Direct utilise un autre certificat et doit être désinstallée avant installation de la version signée. Exporter ses statistiques au préalable.
