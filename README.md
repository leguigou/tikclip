# TikClip

Application Android indépendante pour parcourir le fil mobile TikTok et garder des captures PNG. Android 11 ou plus récent et Android System WebView à jour recommandés.

## Utilisation

Depuis la 0.5.0, TikClip reprend le design de DigTube : thème clair ou sombre selon le téléphone, accent violet → rose, boutons arrondis avec icônes et menus en feuilles qui montent du bas.

La 0.6.0 ajoute le cœur J’aime et la page Mes j’aime, la barre de progression avec chrono, la croix pour effacer la recherche, Mes abonnements, Paramètres et l’image par image.

Depuis la 0.4.0, le lecteur natif ouvre **Découvrir** ou le dernier fil choisi. Découvrir combine les vidéos disponibles sur la page publique TikTok et une sélection de profils publics. Les lots sont chargés à l’approche de la fin et dédupliqués par identifiant. Le nombre de vidéos dépend des pages accessibles. Ce fil ne reproduit pas les recommandations personnelles.

- **Loupe** : chercher un compte par pseudo ou lien de profil. TikTok ne permet pas la recherche par mots-clés sans connexion. La loupe filtre aussi pendant la frappe les comptes suivis, des idées et les comptes vus dans le fil. **Suivre** ajoute le compte à Mes comptes, **Voir les vidéos** ouvre un fil limité à ce compte. Les comptes suivis sont enregistrés sur le téléphone dans une base locale, channels.db ; la liste des versions précédentes y est reprise.
- Le lecteur est en plein écran, avec les commandes posées sur la vidéo comme dans les Shorts de DigTube. Toucher la vidéo la met en pause. En pause, une barre **‹ appareil photo ›** apparaît en haut : ‹ et › reculent ou avancent d’une image, et maintenus ils défilent en continu. Glisser le doigt horizontalement sur la vidéo fait défiler plusieurs images (une image tous les 32 dp, vers la gauche pour avancer).
- Dans la colonne de droite, la photo du créateur porte une pastille **+** tant que le compte n’est pas suivi. La toucher ajoute le compte avec l’effet de DigTube, puis un bandeau propose **Annuler**. Toucher la photo ouvre les vidéos du compte.
- **PNG** : effet de déclencheur, flash, puis popin avec la miniature, **Voir** et **Partager**.
- **Chargement façon TikTok** : deux boules rose et turquoise qui tournent l’une autour de l’autre remplacent la roue de chargement (fil, profils, grille, connexion, photo en grand).
- **Télécharger** : enregistre la vidéo en MP4 dans Movies/TikClip (galerie). Un anneau montre l’avancement sans interrompre la lecture ; si la vidéo est déjà entièrement en mémoire, l’enregistrement est immédiat. Popin finale avec **Voir** et **Partager**.
- **Cœur J’aime** (colonne de droite, ou double toucher sur la vidéo) : la vidéo rejoint **Mes j’aime**, page en grille avec une vignette prise au moment du J’aime. Toucher une vignette relit les vidéos aimées à partir de celle-ci ; appui long pour retirer. Accès : appui long sur le cœur, menu ⋯, choix du fil ou Paramètres. Enregistré sur le téléphone (likes.db), rien n’est envoyé à TikTok.
- **Barre de progression** en bas de la vidéo avec le chrono ; elle grossit sous le doigt pour se déplacer dans la vidéo.
- **Croix** dans les champs de recherche pour effacer la saisie.
- **Grille des miniatures** (bouton 4 carrés) : les vidéos de toutes les chaînes suivies, deux par ligne, de la plus récente à la plus ancienne, avec vues et texte ; « Vue » sur celles déjà regardées. Défilement infini : la base d’abord, puis les pages plus anciennes demandées à TikTok. Toucher une miniature la lit dans le fil Mes comptes.
- **Base des vidéos** (profiles.db) : les vidéos de chaque chaîne sont enregistrées ; au démarrage et à l’ouverture de la grille, seules les nouveautés sont demandées (une chaîne au plus toutes les 20 minutes). Mes comptes lit depuis cette base.
- **Menu ⋯** : « Ne plus suivre @… » (ou « Suivre ») en un toucher, avec Annuler. Les boutons sur la vidéo n’ont plus de légende.
- **Pour toi** (compte TikTok connecté) : Découvrir devient le fil de recommandations de ton compte, récupéré dans une page TikTok invisible (son coupé, vidéos non téléchargées) ; repli sur les vidéos publiques si TikTok n’envoie rien.
- **Vidéos déjà vues masquées** dans Pour toi / Découvrir et Mes comptes (history.db, réglage et effacement dans Paramètres › Lecture).
- **Vidéos d’un compte en continu** : toucher une vidéo sur un profil la lit, puis on fait défiler toutes les vidéos du compte, chargées page par page jusqu’à la plus ancienne.
- **Mises à jour en popin** : au démarrage, une popin annonce chaque nouvelle version (taille, version installée) avec Mettre à jour ou Plus tard ; après « Plus tard », elle revient au plus une fois par jour.
- **Enchaînement sans temps mort** : la vidéo suivante est préparée et téléchargée d’avance en mémoire (12 Mo au plus, après la vidéo en cours) ; pendant un chargement, sa miniature s’affiche à la place d’un écran noir ; la roue n’apparaît que si l’attente dépasse 0,9 s.
- **« Pour toi » instantané** : les recommandations reçues sont gardées en base (7 jours) ; au lancement, le fil démarre aussitôt avec celles pas encore vues (complétées au besoin par des vidéos non vues de tes comptes), pendant que la page TikTok cachée cherche les nouvelles en arrière-plan. Jamais plus de 2 vidéos d’affilée du même profil (Pour toi, Découvrir, hashtags, recherche, similaires).
- **Anti-blocage TikTok** : requêtes d’arrière-plan une par une, espacées de 1,5 à 2,5 s, 150 par heure au plus ; comptes suivis relus selon leur activité (30 min si vidéo récente, 3 h, 12 h si endormi), 20 par mise à jour, fiche du compte une fois par jour ; profil non relu s’il l’a été il y a moins de 15 min ; photos des créateurs gardées 7 jours ; pause automatique (10 min à 2 h) après des refus de TikTok. Compteur dans Paramètres › Statistiques.
- **Chargement visible** : une roue au centre de la vidéo pendant la recherche du fil, la lecture du lien et l’attente de la première image ; message d’erreur clair (« TikTok a refusé la vidéo »…).
- **Infos techniques** (Paramètres › Lecture vidéo, désactivées par défaut) : résolution, temps de chargement et code d’erreur sur la vidéo.
- **Erreurs 403** : la vidéo est demandée avec l’en-tête attendu par TikTok ; si une adresse est refusée ou expirée, TikClip essaie les autres versions de la vidéo puis relit le lien.
- **Mise à jour** : barre de téléchargement avec pourcentage et Mo reçus.
- **Recherche de vidéos par mots-clés** : la loupe a deux onglets, « Comptes » et « Vidéos ». Dans « Vidéos », des mots-clés (ou un #hashtag) ouvrent un fil infini des résultats TikTok ; recherches récentes (retirables) et tes hashtags préférés en raccourcis. Lu par une page TikTok cachée, au mieux avec le compte connecté.
- **Hashtags et vidéos similaires** : la légende s’affiche sur la vidéo et ses #hashtags ouvrent un fil infini des vidéos du hashtag ; menu ⋯ › « Vidéos similaires » ouvre les vidéos que TikTok juge proches. Lu par une page TikTok cachée, au mieux avec le compte connecté.
- **Profils similaires** : menu ⋯ › « Profils similaires » propose des comptes proches de la vidéo que tu ne suis pas encore, une vidéo par compte. Un compte suivi (pastille « + ») disparaît de la suite ; quand la liste s’épuise, la recherche repart d’un profil découvert pour en trouver d’autres.
- **Mélange de tes goûts** : une fois sur trois, « Pour toi » reçoit aussi des vidéos similaires à tes j’aime et aux vidéos vues jusqu’au bout, ou de tes hashtags préférés (Paramètres › Recommandations, désactivable).
- **Photo de profil en grand** : toucher la photo sur une page profil (ou appui long sur la photo du créateur dans le fil) l’affiche en grand en popin, avec un bouton rond disquette pour l’enregistrer dans Pictures/TikClip.
- **Pseudo cliquable** : toucher « @pseudo » sous la vidéo ouvre le profil complet du créateur.
- **Profils masqués** : le pouce vers le bas, sur la vidéo d’un compte non suivi, masque ce profil avec un effet de refus (le pouce secoue la tête, la photo est barrée, la vidéo s’éteint en gris et glisse vers le bas), avec « Annuler » ; la liste noire se gère dans Paramètres › Profils masqués. Toutes les vidéos du profil masqué quittent le fil, y compris celles déjà vues (retour en arrière) ; le total diminue d’autant, et elles ne reviennent ni dans Pour toi, ni dans les hashtags, la recherche ou les vidéos similaires.
- **Stockage** (Paramètres › Stockage) : comme DigTube, limite du cache des miniatures (100 Mo à 1 Go, les moins récemment vues partent en premier), espace total avec barre colorée, détail par catégorie (miniatures, profils et vidéos enregistrés, navigateur TikTok, mises à jour, mesures, moteur de lecture, mémoire vive) avec « Vider » ligne par ligne et « Tout vider » ; tes données personnelles ne sont jamais touchées.
- **Bandeau de profil** : TikTok n’ayant pas de bannière, le profil affiche un bandeau composé des miniatures des dernières vidéos, avec la photo qui le chevauche.
- **Profil complet** (toucher la photo du créateur, ou un compte dans Mes abonnements) : nom, photo, Suivis / Abonnés / J’aime, bio, Suivre, et la grille de toutes ses vidéos avec le nombre de vues, chargée petit à petit en descendant. Profils et vidéos sont gardés sur le téléphone (profiles.db, vignettes en cache) : la page s’ouvre aussitôt et ne télécharge que les nouveautés.
- **Compte TikTok** (Paramètres) : connexion facultative sur la page officielle de TikTok pour voir aussi les comptes privés suivis et les profils réservés aux adultes. TikClip garde seulement la session, dans son stockage privé, jamais le mot de passe ; « Se déconnecter » l’efface.
- **Mes abonnements** (icône abonnements en haut ou menu ⋯) : page avec tous les comptes suivis et leur photo, tri Récents ou A → Z, filtre au-delà de 8 comptes, désabonnement avec confirmation et **Annuler**.
- **Paramètres** (menu ⋯) : comme DigTube, rubriques groupées (Ton compte, Ton expérience, Données et performances, Application) avec une barre « Rechercher un réglage », puis une sous-page par rubrique. Les statistiques de lecture (vidéos lues, temps médians, données) sont dans « Statistiques et mesures ».
- **Découvrir → Mes comptes** permet de saisir autant de pseudos ou liens de profil que voulu (aucune limite). **Modifier mes comptes** remplace cette liste locale. Les profils sont consultés auprès de TikTok sans connexion au compte de l’utilisateur. Le fil alterne les publications visibles de ces créateurs.
- Balayer pour changer de vidéo. **Lien** ouvre une publication partagée. **PNG** enregistre la vidéo seule dans Pictures/TikClip.
- **Stats** donne accès aux mesures et à l’export CSV. Le lecteur prépare le lien suivant en arrière-plan. Les durées de résolution au premier plan excluent cette préparation.
- **Menu (⋯) → Fil TikTok · WebView** conserve le lecteur web. Retour revient au lecteur natif. [Détails du lecteur](direct/README.md).

## Distribution

Téléchargement sur [le dépôt TikClip](https://tikclip.deloffre.fr/apk/). La version 0.1.0 propose les mises à jour dans Réglages. À partir de 0.2.0, l’application vérifie le dépôt au lancement et signale les nouvelles versions dans le menu. Le téléchargement est vérifié avant confirmation par Android (taille, SHA-256, identité du paquet, version et certificat).

Le module Android unique est **app**, paquet **fr.tikclip**. Les sources historiques sous archive/ sont exclues de la compilation et du site. Pour compiler avec le SDK Android 35, Python 3.11 et JDK 21, utiliser `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`. Ne pas substituer un APK de débogage à une version signée du dépôt.

La fusion sur main avec une nouvelle version déclenche la signature et la publication par GitHub Actions. Voir [le fonctionnement du dépôt](docs/DEPOT-APK.md).
