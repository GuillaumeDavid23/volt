# Android Auto et VoltNav

VoltNav garde l'intégration Android Auto d'Organic Maps telle quelle (service `AndroidAutoService`, catégorie navigation, carte dessinée sur la surface fournie par la voiture, écrans de recherche, de catégories, de favoris et de guidage). Volt n'y ajoute que de petites touches, listées plus bas. Le rapport détaillé pour contre-expertise est dans `ANDROID_AUTO_REVIEW_REPORT.md`.

## État au 16/12/2026

| Élément | Implémenté | Compilé | Testé (JVM / Robolectric) | Vu sur DHU | Validé en voiture |
|---|---|---|---|---|---|
| App visible et activable dans le lanceur Android Auto (nom, icône VoltNav) | ✅ hérité | ✅ | — | ⬜ | 🟡 lanceur du S26 Ultra seulement (installation King Installer) |
| Carte, recherche, itinéraire, guidage (code Organic Maps) | ✅ hérité | ✅ | ✅ tests upstream | ⬜ | ⬜ |
| Voix de guidage sur les haut-parleurs (`USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`) | ✅ hérité | ✅ | — | ⬜ | ⬜ |
| Batterie dans la barre d'actions (« 62 % → ≈ 18 % ») | ✅ | ✅ | ✅ | ⬜ | ⬜ |
| Texte VE près de l'heure d'arrivée (« Arrivée ≈ 18 % », « ⚡ Recharge dans 85 km ») | ✅ | ✅ | ✅ distance au prochain arrêt | ⬜ | ⬜ |
| Catégorie « Borne de recharge » (à la place du carburant) | ✅ | ✅ | — | ⬜ | ⬜ |
| Bandeau de manœuvre marine, bouton « Démarrer » bleu VoltNav | ✅ | ✅ | — | ⬜ | ⬜ |
| Textes VoltNav à la place d'Organic Maps sur l'écran voiture (localisation, écran pris par le téléphone, erreur de stockage) | ✅ | ✅ | — | ⬜ | ⬜ |
| Diagnostic « Données fournies par la voiture » (modèle, batterie, autonomie via Android Auto) dans Aide | ✅ | ✅ | — | ⬜ | ⬜ |
| Alpha 4 : tuiles Domicile et Travail en tête de l'écran carte, un appui lance le calcul de l'itinéraire (`reviews/ALPHA4_ANDROID_AUTO.md`) | ✅ | ✅ | ✅ ordre, limite de l'hôte, textes | ⬜ | ⬜ |

## Ce que Volt affiche dans la voiture

- Écran carte (Alpha 4) : tuiles « Domicile » et « Travail » avant Rechercher, Catégories, Favoris et Paramètres. Lieu défini : distance à vol d'oiseau (ou son nom sans position), un appui ouvre la préparation de l'itinéraire. Lieu non défini : « À définir », un appui rappelle de le choisir sur le téléphone (aucun formulaire dans la voiture). Si l'hôte limite la grille à moins de 6 tuiles, les lieux non définis disparaissent d'abord, puis Catégories, puis Favoris.
- Écran carte : une action « 62 % » dans la barre d'actions (« Batterie ? » sans niveau récent). Un appui ouvre « Véhicule et batterie » (Alpha 6, voir plus bas).
- Navigation :
  - barre d'actions : « 62 % → ≈ 18 % » (ou « → ⚠ ≈ 8 % », « → ⚠ ≈ −12 % », « → ⚡ »), à la place du bouton de simulation des versions debug ;
  - à côté de l'heure d'arrivée (texte de trajet du `TravelEstimate`), en version longue et courte ; l'hôte choisit celle qui tient :

    | Cas | Long | Court |
    |---|---|---|
    | Arrivée normale | Arrivée ≈ 18 % | ≈ 18 % |
    | Arrivée basse | ⚠ Arrivée ≈ 8 % | ⚠ ≈ 8 % |
    | Batterie insuffisante | ⚠ Arrivée ≈ −12 %, recharge nécessaire | ⚠ ≈ −12 % |
    | Arrêt VoltNav devant | ⚡ Recharge dans 85 km | ⚡ 85 km |
    | Arrêt, distance inconnue | ⚡ Recharge prévue | ⚡ |

    Préfixe selon l'origine du niveau de départ : aucun si mesuré (OBD2), « SIM » si simulé, « ✎ » sinon (saisie manuelle de la PR #9, estimation). Le « ≈ » est toujours là : le niveau à l'arrivée est une estimation, même si le niveau de départ est mesuré. La barre d'actions suit la même règle : « 62 % → ≈ 18 % ».

  Le texte disparaît dès que la lecture batterie a plus de 2 minutes, même voiture immobile : le trajet est reconstruit toutes les 30 s sans attendre une position GPS.
- Données simulées : préfixe « SIM ». Lecture de plus de 2 minutes : rien n'est estimé (« ? » dans la barre d'actions, pas de texte près de l'heure d'arrivée). La batterie affichée vient uniquement de l'adaptateur OBD2 ou du simulateur. Android Auto prévoit un niveau de batterie fourni par la voiture (`CarInfo.addEnergyLevelListener`), mais sa présence dépend du constructeur : VoltNav l'affiche seulement dans le diagnostic ci-dessous.
- Réglages > Aide > « Données fournies par la voiture » : ce que la voiture transmet elle-même à Android Auto (marque, modèle, année, batterie, autonomie). Une valeur n'est affichée que si elle est récente (moins de 2 minutes), numérique et plausible (batterie entre 0 et 100 %, autonomie positive ou nulle). Sinon le statut est affiché, chacun avec son libellé : « en attente », « non fournie par la voiture », « momentanément indisponible », « trop ancienne », « valeur invalide », « permission refusée », « non prise en charge par Android Auto ». C'est un diagnostic : ces valeurs ne servent ni à l'affichage batterie ni au planificateur tant qu'un essai n'a pas montré qu'elles sont fiables sur la e-208. Permission ajoutée : `com.google.android.gms.permission.CAR_FUEL`.
- Catégories : « Borne de recharge » en premier. Les résultats viennent des données OpenStreetMap des cartes téléchargées, pas encore du pack IRVE. Leur disponibilité n'est pas connue.

## Alpha 6 : recherche vocale (P0), micro VoltNav, véhicule et batterie

État : développé et testé en JVM / Robolectric. **Rien vu sur DHU ni en voiture.**

### Recherche vocale : ce qui est établi et ce qui ne l'est pas

Constat de Guillaume : sur l'écran de recherche, le micro d'Android Auto écoute, puis ni texte ni résultat. Dans un `SearchTemplate`, c'est l'hôte (Android Auto) qui écoute et transcrit ; VoltNav ne reçoit que du texte par `onSearchTextChanged` et `onSearchSubmitted`. Deux familles de causes restent donc possibles : l'hôte n'envoie rien, ou VoltNav perd ce qu'il reçoit. **La cause en voiture n'est pas prouvée**, et rien ne démontre que King Installer soit en cause.

Côté VoltNav, l'audit a trouvé des défauts réels, corrigés (`SearchScreen`, `CarSearchInput`) :

| Défaut | Effet possible |
|---|---|
| Texte reçu pendant que la dictée masque l'écran : résultats arrivés sans personne pour les écouter | ni texte ni résultat |
| Écran masqué puis repris : recherche annulée, jamais relancée, même en redisant le même texte | aucun résultat |
| Champ vidé par l'hôte juste après la dictée, pris pour un effacement par le conducteur | texte et résultats effacés |
| Écran renvoyé à l'hôte pendant que le conducteur parle (résultats partiels, changement de mode de position) | dictée interrompue (comportement de l'hôte non documenté par Google ; constaté par un autre projet avec le clavier) |
| Recherche terminée sans réponse | attente sans fin |

Au passage, une ligne touchée ouvre le lieu affiché et non celui qui occupe le même rang dans une liste plus récente.

### Micro VoltNav (secours)

Bouton micro en haut de l'écran de recherche, indépendant de la dictée du champ : `VoltCarVoice` lit le micro de la voiture (`CarAudioRecord`) et donne le son au moteur de reconnaissance du téléphone, hors ligne si la langue y est installée, sinon le moteur par défaut du téléphone, qui peut utiliser Internet. Aucun fichier audio. Android 13 minimum, sinon le bouton est absent. Autorisation `RECORD_AUDIO`, **nouvelle**, demandée au premier appui, à l'arrêt, sur le téléphone. À déclarer dans la fiche Google Play si le bouton est conservé. Inconnu : le moteur du S26 accepte-t-il un son fourni par l'app (`EXTRA_AUDIO_SOURCE`) ? Le diagnostic le dira.

### Diagnostic

Paramètres > Aide sur l'écran de la voiture, ligne « Dernière recherche en voiture » : aucun texte reçu d'Android Auto / texte reçu, pas de réponse / aucun résultat / résultats trouvés, et l'application qui a installé VoltNav. Le détail (`aa.search`, `aa.voice` : durées, longueurs, nombre d'envois, codes d'erreur, version de l'hôte) va dans le diagnostic local du téléphone. Le texte recherché n'est jamais enregistré.

### Véhicule et batterie

Un appui sur la batterie ouvre : véhicule utilisé, niveau avec son origine et son âge, autonomie, « Corriger le niveau » (absent si l'OBD2 mesure en direct). Choisir un véhicule ou corriger le niveau n'est possible qu'à l'arrêt (`ParkedOnlyOnClickListener`), et changer de véhicule est refusé pendant un guidage. Les données sont celles du téléphone (`VoltGarage`, `VoltSetup.enterManual`). Confirmation après une pause, actualisation après une recharge, recharge à destination et recharge proposée : en attente de la logique commune du chantier batterie.

### Protocole d'essai (voiture à l'arrêt, 5 minutes)

1. Recherche > micro **du champ** > dire « Abbeville ». Noter : texte affiché ? résultats ?
2. Paramètres > Aide : relever la ligne « Dernière recherche en voiture ».
3. Recherche > **bouton micro VoltNav** en haut. Au premier appui, autoriser le micro sur le téléphone, puis toucher de nouveau et dire « Abbeville ».
4. Relever de nouveau la ligne d'Aide, puis partager le diagnostic depuis le téléphone.
5. Batterie > Corriger le niveau, enregistrer, vérifier que le téléphone affiche la même valeur.

| Ligne d'Aide après l'étape 1 | Conclusion |
|---|---|
| aucun texte reçu d'Android Auto | l'hôte n'a rien transmis : comparer avec la même révision installée par Google Play |
| texte reçu, pas de réponse / aucun résultat | défaut côté VoltNav, à corriger avec le diagnostic |
| texte reçu, résultats trouvés, mais écran vide | défaut d'affichage du template |

Comparaison King Installer / Google Play : même commit, même téléphone, même voiture, étapes 1 et 2 seulement, une installation après l'autre. Google Play re-signe l'APK : l'installation précédente doit être désinstallée, donc exporter les données avant.

## Limites des templates (vérifiées dans `androidx.car.app` 1.8.0-alpha02)

- `NavigationTemplate` et `MapWithContentTemplate` limitent leur barre d'actions à 4 actions (une seule primaire, couleur de fond réservée à la primaire). En navigation, Organic Maps occupe 3 places (voix, réglages, arrêt) ; la 4e sert à la batterie, ou à la simulation de route en debug si la batterie est inconnue.
- `NavigationTemplate` n'a pas de zone de texte libre. Le seul texte libre près de l'arrivée est le texte de trajet du `TravelEstimate` ; Google indique qu'il s'affiche « à côté ou à la place » de l'heure d'arrivée, selon l'hôte. À vérifier sur DHU et sur l'écran Peugeot.
- La carte est une surface dessinée entièrement par l'app (`ACCESS_SURFACE`) : le style de carte Volt et le marqueur voiture y passent par le même moteur que sur le téléphone.
- Les écrans de liste sont limités en nombre d'éléments et bloqués en roulant selon l'hôte. VoltNav ne contourne pas ces règles.

## Méthodes de test

### 1. Desktop Head Unit (DHU) : à faire en premier

Sur un PC Windows avec le téléphone en USB (sous WSL2, la DHU ne voit ni l'écran ni l'USB : la lancer depuis Windows).

1. Android Studio > SDK Manager > SDK Tools > « Android Auto Desktop Head Unit Emulator ». Il s'installe dans `%LOCALAPPDATA%\Android\Sdk\extras\google\auto\`.
2. Téléphone : Paramètres > Applications > Android Auto > « Paramètres supplémentaires dans l'application » > À propos > toucher 10 fois « Version et autorisations » > OK. Puis menu ⋮ > « Démarrer le serveur de l'unité principale ».
3. Installer l'APK VoltNav Debug (`adb install -r VoltNav-*-google-debug.apk`), écran du téléphone déverrouillé.
4. PowerShell :
   ```
   adb forward tcp:5277 tcp:5277
   cd $env:LOCALAPPDATA\Android\Sdk\extras\google\auto
   .\desktop-head-unit.exe
   ```
   Variante recommandée par Google pour la DHU 2.x : `.\desktop-head-unit.exe --usb` (peut nécessiter le pilote WinUSB et gêner adb ; revenir à `adb forward` en cas de souci).
5. Résolution de la Peugeot (à confirmer) : fichier `%USERPROFILE%\.android\headunit.ini` avec `[general]`, `resolution = 1280x720` (ou `800x480`), `dpi = 160`. Modèles dans `extras\google\auto\config\`.
6. Touches utiles : `N` bascule jour/nuit, `Shift+N` jour, `Ctrl+N` nuit.

Si VoltNav n'apparaît pas dans la DHU, c'est probablement la règle de source d'installation décrite au point 3 : installer avec King Installer ou passer par le partage interne Play.

Simulation de trajet sans rouler (n'importe quelle version, une fois le guidage lancé) :

```
adb shell dumpsys activity service fr.hexoria.volt.debug/app.organicmaps.car.AndroidAutoService AUTO_DRIVE
```

C'est le rappel officiel `onAutoDriveEnabled` d'Android Auto : la position suit l'itinéraire entre 25 et 50 km/h jusqu'à la fin de la session. Il remplace le bouton « Simulate Route » quand la batterie occupe la 4e place.

### 2. Installation locale (adb, fichier APK)

Suffisante pour le téléphone et normalement pour la DHU. **Pas pour la voiture** : selon la documentation Google (« Test Android apps for cars », section « Allow unknown sources »), l'option « Sources inconnues » d'Android Auto vaut pour les apps média, messagerie et stationnement, mais **pas pour les apps construites avec la Car App Library**, dont VoltNav. Pour un écran de voiture, l'app doit venir d'une source de confiance comme Google Play. L'ancienne version de ce document disait le contraire ; elle était fausse.

### 3. King Installer : méthode expérimentale actuelle

King Installer installe un APK en se déclarant comme le Play Store ; Android Auto considère alors l'app comme fiable. C'est ainsi que VoltNav Debug est apparu dans le lanceur Android Auto du S26 Ultra le 16/12/2026.

- Aucune dépendance dans le code : VoltNav ne détecte ni n'exige King Installer.
- Contournement côté téléphone uniquement, à usage personnel. Android Auto peut le bloquer à tout moment par une mise à jour.
- Mettre à jour VoltNav avec la même méthode (une installation adb remet la source à « inconnue »).
- L'APK debug de la CI est toujours signé avec `android/app/debug.keystore` : une nouvelle version s'installe par-dessus sans perdre les cartes.

### 4. Google Play : partage interne d'application (méthode officielle la plus rapide)

- Compte Google Play Console (frais d'inscription uniques, vérification d'identité).
- Créer une app dans la Console, puis Configuration > Partage interne d'application. Google accepte les APK et AAB **debug** et n'impose pas de versionCode nouveau ; pas d'examen Google.
- Le fichier est re-signé avec un certificat de test Google : il ne peut pas remplacer une installation signée avec la clé debug. Désinstaller d'abord (les cartes sont à retélécharger).
- Sur le téléphone : Play Store > Paramètres > À propos > toucher 7 fois la version > activer « Partage interne d'application », puis ouvrir le lien.
- Liens valables 60 jours, 100 téléchargements par lien.
- À vérifier lors de la création : l'id du paquet envoyé doit sans doute être celui de l'app de la Console. Le build debug est `fr.hexoria.volt.debug`, la future version publique `fr.hexoria.volt`.

### 5. Google Play : test interne (étape suivante)

Piste de test interne, jusqu'à 100 testeurs, sans examen préalable. Exige un AAB **release** (non debug), donc une clé de signature d'envoi et la signature d'application Play. VoltNav n'a pas encore de clé release : à créer sur le PC de Guillaume, jamais dans le dépôt. En release, `CarAppServiceBase` n'accepte que les hôtes de la liste d'Android Auto (`hosts_allowlist_sample`) ; en debug, il accepte tout hôte, comme upstream.

À noter : la vérification des développeurs Android (applications installées hors adb sur les appareils certifiés) s'étend au monde entier en 2027 ; adb reste exempté. Un compte Play Console vérifié couvre aussi ce point.

## Essai dans la Peugeot

Procédure pas à pas : `ANDROID_AUTO_REVIEW_REPORT.md`, section « Protocole d'essai en voiture ».

## Points encore inconnus

- Affichage réel du texte près de l'heure d'arrivée sur l'écran Peugeot.
- Cohabitation Bluetooth OBD + Android Auto filaire (coupure audio, perte de liaison).
- Comportement téléphone verrouillé et déconnexion/reconnexion du câble (le code upstream gère la reprise ; jamais vérifié avec VoltNav).
- Vulkan ou OpenGL sur la surface de la voiture : la carte Android Auto est rendue par le même moteur que le téléphone, sur un écran virtuel. Le plantage Vulkan corrigé en 3771137d concernait les deux.
