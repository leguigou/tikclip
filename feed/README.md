# TikClip Lab 0.1

Module Android autonome pour tester des vidéos TikTok publiques intégrables.
Compiler avec JDK 17 ou 21 et le SDK Android 35 via `gradlew.bat :feed:assembleDebug :feed:testDebugUnitTest`.
Installer `feed/build/outputs/apk/debug/feed-debug.apk` sur Android 11 ou ultérieur avec Android System WebView récent. Le paquet `fr.tikclip.feed` cohabite avec TikClip.

## Essai

- Balayer vers le haut ou le bas pour changer de vidéo. Le fil boucle sur dix exemples et les liens ajoutés. Il ne consulte aucun compte ni fil personnalisé.
- Coller des liens HTTPS dans **+ Lien**, ou partager depuis TikTok vers TikClip Lab. Les liens courts sont résolus uniquement sur les domaines TikTok acceptés. Jusqu’à 12 liens par ajout et 100 vidéos dans le fil local.
- Attendre la lecture, puis toucher **Pause**. Parcourir les copies avec **−1** et **+1**, puis toucher **PNG**. Android enregistre dans `Pictures/TikClip`. **Lire** reprend au point de pause. Changer de vidéo vide le tampon.
- **Stats** affiche les mesures depuis la dernière ouverture de la vidéo. **Exporter CSV** copie le journal courant à l’emplacement choisi. Les identifiants de vidéo et horodatages figurent dans ce fichier. Les journaux restent locaux avec rotation vers 2 Mo. Le lecteur TikTok et les liens nécessitent Internet.

## Interpréter le test

Le lecteur officiel est intégré dans une WebView. La disponibilité, les commandes et la lecture automatique dépendent de TikTok. Une vidéo inaccessible peut être passée ou rechargée en touchant le texte sous le lecteur. WebView 83 ne sait pas exécuter le lecteur observé en décembre 2026.

PixelCopy échantillonne la zone affichée du lecteur toutes les 50 ms au mieux, avec une seule copie en vol. Le tampon en RAM conserve environ 32 Mio au maximum, jusqu’à 60 copies de 320 000 pixels chacune. Les copies peuvent inclure les commandes TikTok, être noires ou se répéter. Une copie réussie ne garantit pas une nouvelle image. Le PNG reprend cette résolution. Aucun MP4 n’est extrait. Les délais sous l’image mesurent les instants de demande de copie, pas les horodatages du fichier vidéo.

Dans le CSV, session et epoch_ms sont en millisecondes Unix. elapsed_ms part de la sélection de la vidéo. playing_ms correspond au premier état de lecture observé par sondage toutes les 250 ms, sans garantie de première image visible. Les états 1, 2 et 3 indiquent lecture, pause et chargement. Les états internes -2 et -3 signalent attente et erreur. copies, errors et copy_total_ms cumulent les réussites, échecs et délais des copies réussies depuis la sélection. Diviser la différence de copies par la durée entre deux lignes sample en lecture continue pour estimer les copies par seconde. Ce débit ne mesure pas les FPS du flux. Les pauses et passages en arrière-plan sont journalisés.

## Vérification du prototype

Les dix exemples ont démarré dans Chrome récent. Sur émulateur Android 11 avec WebView 83, le script TikTok a échoué. Un compteur HTML temporaire a permis de tester séparément la capture, la navigation et les exports Android. Il est absent du module livré. La lecture TikTok et les captures combinées restent à valider sur téléphone.
