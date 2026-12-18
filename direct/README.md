# TikClip Direct · 0.4.0

Le lecteur natif fait partie de TikClip. L’option `./gradlew -Pdirect=true :app:assembleDebug` conserve le paquet fr.tikclip.direct pour les installations de test. Les deux utilisent les mêmes sources. Voir [Utilisation](../README.md).

## Essai

- Découvrir charge les pages publiques par lots de trois sources. Mes comptes utilise exclusivement les profils saisis. Une publication partagée peut être ouverte manuellement. Les liens du fil sont temporaires. Actualiser le fil recharge les sources.
- Le son est coupé initialement. Le menu **•••** permet de l’activer et d’accéder explicitement au fil web de TikTok. Le bouton Retour revient au lecteur natif.
- Toucher la vidéo pour basculer entre lecture et pause. Les boutons ±33 ms déplacent le lecteur en pause par pas temporels. La précision dépend des images disponibles. **PNG** enregistre uniquement la texture vidéo dans Pictures/TikClip, dans la limite de quatre millions de pixels. Les textes ou filigranes incrustés dans le fichier restent visibles.
- **Stats → Exporter CSV** enregistre le journal dans l’emplacement choisi. Événements par vidéo, horodatage Unix en ms, durée depuis l’ouverture, durée de résolution et délai total avant la première image en ms, octets du média lus sur le réseau et en mémoire, position, images rendues, largeur et hauteur. −1 représente une durée non mesurée. La résolution inclut le démarrage de Python à froid. Les octets excluent les requêtes de métadonnées et les en-têtes HTTP. Le journal local tourne à environ 2 Mo et inclut les identifiants des publications.

## Architecture et limites

Chaquopy 17.2.0 exécute yt-dlp 2026.12.12 dans le processus Android. La même session anonyme résout la publication et fournit les octets au lecteur Media3 ExoPlayer 1.5.1. Les adresses de lecture temporaires ne sont pas envoyées au serveur TikClip. Cette voie ne réutilise ni la WebView ni une session de navigateur et ne fait pas de repli silencieux. Le site TikTok peut refuser l’accès. Utiliser uniquement des publications dont la lecture et la capture sont autorisées.

Un tampon RAM conserve seulement la vidéo en cours de taille connue inférieure ou égale à 12 Mio. Les relectures depuis le tampon ne commencent qu’une fois la copie complète. Les autres clips ne bouclent pas automatiquement. La session est abandonnée au changement de clip ou à l’arrêt de l’activité. Les tests de performance sur émulateur ne garantissent pas les résultats sur un appareil physique.

Le lecteur peut préparer la session suivante sans télécharger son flux avant le balayage.

## Diffusion de test

Depuis Actions sur main, lancer « Publier TikClip Direct (test) » pour signer et distribuer la version du module dans [la liste des APK](https://tikclip.deloffre.fr/apk/). Incrémenter versionCode et versionName pour chaque nouvelle livraison. Le dépôt reçoit le nom de version avec le code au format 0.4.0+5 pour exclure Direct des mises à jour de fr.tikclip. Direct consulte index.json et contrôle le paquet, la version, la taille, le SHA-256 et la signature avant installation. Une installation de débogage de Direct utilise un autre certificat et doit être désinstallée avant installation de la version signée. Exporter ses statistiques au préalable.
