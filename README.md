# TikClip

Application Android indépendante pour parcourir le fil mobile TikTok et garder des captures PNG. Android 11 ou plus récent et Android System WebView à jour recommandés.

## Utilisation

Le démarrage ouvre directement https://www.tiktok.com/foryou. La personnalisation et les demandes de consentement dépendent de la session web TikTok, distincte de celle de son application. Balayer verticalement pour changer de vidéo.

- **Pause** fige la zone du lecteur. **−1** et **+1** parcourent les copies récentes. **PNG** écrit dans Pictures/TikClip. **Lire** reprend à la position du lecteur.
- Sur le fil **Pour toi**, en pause, **−33 ms** et **+33 ms** déplacent la vidéo depuis la position du lecteur, indépendamment de la copie sélectionnée. La position affichée vient du lecteur web. Un pas de 33 ms ne garantit pas une image exacte. En cas d’échec, la dernière capture reste disponible. Les liens intégrés conservent uniquement la navigation dans les copies.
- **•••** donne accès au fil, aux liens partagés, à une sélection de vidéos TikTok intégrées, aux mesures et aux mises à jour.
- **Performances et CSV** exporte les événements horodatés. Les compteurs de copies réussies, échecs et temps de copie cumulé en millisecondes repartent à zéro à chaque nouvelle vidéo détectée. Le fil utilise un numéro local par vidéo détectée. Les liens ajoutés utilisent leur identifiant TikTok. Pour un déplacement temporel, le champ event contient `seek_request_<pas>`, puis `seek_<pas>_<position>_<délai>` en millisecondes. Une position de −1 signale un échec. Les journaux tournent vers 2 Mo et restent locaux avant export.
- La zone affichée est échantillonnée avec PixelCopy toutes les 50 ms au mieux, avec une seule copie en vol. La mémoire tampon vise 32 Mio, dans la limite de 60 images de 320 000 pixels chacune. Le PNG peut inclure les commandes TikTok. Des copies peuvent manquer ou se répéter. Le temps de lecture est détecté par sondage toutes les 250 ms. Ce mécanisme dépend du lecteur web et ne donne pas les FPS du fichier original.

## Distribution

Téléchargement sur [le dépôt TikClip](https://tikclip.deloffre.fr/apk/). La version 0.1.0 propose les mises à jour dans Réglages. À partir de 0.2.0, l’application vérifie le dépôt au lancement et signale les nouvelles versions dans le menu. Le téléchargement est vérifié avant confirmation par Android (taille, SHA-256, identité du paquet, version et certificat).

Le module Android unique est **app**, paquet **fr.tikclip**. Les sources historiques sous archive/ sont exclues de la compilation et du site. Pour compiler avec le SDK Android 35 et JDK 21, utiliser `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`. Ne pas substituer un APK de débogage à une version signée du dépôt.

La fusion sur main avec une nouvelle version déclenche la signature et la publication par GitHub Actions. Voir [le fonctionnement du dépôt](docs/DEPOT-APK.md).
