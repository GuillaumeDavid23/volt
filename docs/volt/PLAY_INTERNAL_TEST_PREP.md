# Test interne Google Play

Mis à jour le 22/12/2026 pour l'Alpha 6, sur la base de l'Alpha 5 de référence (`b458f0dd`). **Rien n'est envoyé à
Google, aucune clé réelle n'existe pour Play, rien n'a été essayé depuis Play sur un téléphone ou dans une voiture.**

**Ce qui bloque aujourd'hui, étape par étape : [ALPHA6_RELEASE_GATES.md](ALPHA6_RELEASE_GATES.md).**

Textes et captures de la fiche, en brouillon : [PLAY_STORE_LISTING.md](PLAY_STORE_LISTING.md).

## 1. Décision : trois applications qui ne se gênent pas

| | Développement (Guillaume) | Test (proches) | Production |
|---|---|---|---|
| Variante | `googleDebug` | **`googlePlaytest`** (nouvelle) | `googleRelease` |
| Identifiant | `fr.hexoria.volt.debug` | `fr.hexoria.volt` | `fr.hexoria.volt` |
| Clé de l'application | K0 publique, puis K1 | gardée par Google (Play App Signing) | la même |
| Clé de Guillaume | K1 | **clé d'envoi K2**, à créer | la même K2 |
| Mises à jour | serveur privé `/updates` | Google Play seulement | Google Play seulement |
| Programme de testeurs, télémétrie choisie | oui | oui, tout éteint au départ | absent |
| Laboratoires, simulateur | oui | non | non |
| Débogable | oui | non, réduite et optimisée | non, réduite et optimisée |

Conséquences :

- **La bascule K0 → K1 ne bloque plus les proches.** Leur application est signée par Google. K1 ne concerne plus que
  l'application de développement sur le téléphone de Guillaume : utile, mais sans urgence. Ne jamais donner l'APK
  `.debug` à un proche.
- Les deux applications **s'installent côte à côte** : deux icônes, deux jeux de données. Rien n'est repris de l'une à
  l'autre ; les favoris s'exportent et s'importent, le véhicule et les réglages sont à refaire. Un boîtier OBD2
  Bluetooth ne parle qu'à une application à la fois : couper l'OBD2 dans celle qui ne sert pas.
- Une version de test ne se transforme pas en production : on n'utilise pas « Promouvoir » dans la Console, on envoie un
  bundle `googleRelease`. `play_bundle.py --production` refuse un bundle qui contient le programme de testeurs.
- Perdre K2 n'est pas grave : Google [remplace une clé d'envoi](https://support.google.com/googleplay/android-developer/answer/9842756?hl=en)
  sur demande. Perdre K1 le serait.
- L'identifiant `fr.hexoria.volt` est définitif dès le premier envoi.

## 1 bis. Ce que Google demande (lu le 22/12)

| Sujet | Règle | Source |
|---|---|---|
| Testeurs | 100 au plus, par adresse de compte Google ; tous pays | [Tests](https://support.google.com/googleplay/android-developer/answer/9845334?hl=en) |
| Examen | « peut ne pas être soumis » aux examens habituels ; mises à jour en quelques minutes, premier lien parfois en quelques heures | même page |
| Sécurité des données | une application seulement en test interne en est exemptée | même page |
| Suspendre | Test interne > Gérer le canal > Suspendre : plus d'envoi, l'application déjà installée reste | même page |
| Android Auto en voiture | l'application doit venir d'une source fiable comme Play ; le test interne convient, sans examen. L'option « sources inconnues » ne vaut pas pour une application de navigation | [Essais en voiture](https://developer.android.com/training/cars/testing), [Distribution](https://developer.android.com/training/cars/distribute) |
| Android 16 (API 36) visé | exigé depuis le 31/08/2026 : c'est le cas (`propTargetSdkVersion=36`) | [Niveau cible](https://developer.android.com/google/play/requirements/target-sdk) |
| Compte personnel créé après le 13/11/2023 | 12 testeurs pendant 14 jours en test fermé avant la production ; ne concerne pas le test interne | [Exigence](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en) |
| Compte d'organisation | numéro D-U-N-S, site, téléphone ; **nom légal, adresse, e-mail et téléphone de contact publics** | [Informations demandées](https://support.google.com/googleplay/android-developer/answer/13628312?hl=en) |
| Coût | 25 $ une seule fois, pas de carte prépayée | [Inscription](https://support.google.com/googleplay/android-developer/answer/6112435?hl=en) |

Non établi : si la Console demandera les formulaires « services de premier plan » dès le test interne. Les textes du §5
sont prêts ; les vidéos ne sont à tourner que si elle les demande.

## 1 ter. Produire et envoyer un bundle

Sur le PC, dans WSL, au commit validé :

```bash
cd android && ./gradlew :app:bundleGooglePlaytest -Parm64 -Pvolt.mapsBaseUrl=https://volt.hexoria.fr/
python3 ../tools/volt/play_bundle.py app/build/outputs/bundle/googlePlaytest/*.aab
```

Le contrôle refuse un mauvais identifiant, une version débogable, l'installateur privé, un numéro de version trop bas,
une bibliothèque mal alignée (16 Ko), l'absence de signature ou la clé publique. Il lance aussi `release_content.py`,
commun à toutes les livraisons Android et iOS : origine et licence de chaque fichier binaire
(`tools/volt/release_content.tsv`), aucun serveur de cartes d'Organic Maps, mentions obligatoires présentes.

Gradle produit un bundle **non signé** ; ajouter `--unsigned` au contrôle à cette étape. Guillaume le signe sur son PC
avec `Signer-Google-Play.ps1`, qui refuse toute autre clé que celle dont le certificat est dans `RELEASES.json`
(`play_upload_certificate`). Relancer ensuite le contrôle sur le fichier signé :
`play_bundle.py <fichier signé> --commit <SHA de la candidate> --previous <plus haut numéro de la Console> --report <archive>.json`.
Il refuse un autre commit, un numéro déjà remis (registre et Console), une signature invalide ou partielle, un autre certificat.
Avant chaque remise, deux contrôles de plus :
- `--served https://volt.hexoria.fr/` demande au serveur, sans identifiant, chaque carte de la liste embarquée. Une version
  Google Play ne connaît que cette liste : une version de cartes réservée aux testeurs laisserait les autres sans carte.
- une installation neuve d'une variante allégée par R8 du même commit, jusqu'à la carte, puis une relance. R8 retire les
  images que le code cherche par leur nom si `res/raw/keep.xml` ne les garde pas, et une APK de débogage ne le montre pas.
Sans `-Pvolt.mapsBaseUrl`, Gradle refuse la variante.

`-Parm64` couvre les téléphones récents. Un proche sur un ancien téléphone 32 bits ne verrait pas l'application.

Le bundle doit aussi contenir symboles C++, table R8 et commit ([ANDROID_VITALS.md](ANDROID_VITALS.md)).

**Protection automatique Play** : la Console refuse le bundle (« nécessite le SDK 24 », vu au premier dépôt) car VoltNav garde
Android 6 (`propMinSdkVersion=23`). Sur la page de la version, section des améliorations de l'app bundle, la désactiver
**pour cette version**, à refaire à chaque dépôt ([aide Google](https://support.google.com/googleplay/android-developer/answer/10183279)).
Google déconseille une version non protégée en test ouvert ou en production : avant cela, Guillaume choisit entre passer à
Android 7 au minimum et rester sans cette protection. On ne change pas `minSdk` pour un test interne.

Ensuite : import à la main dans la Console, notes de version (§8), entrée dans `RELEASES.json` avec
`"line": "play-internal"`, archive du bundle, de `mapping.txt` et des bibliothèques non réduites. Enfin
`manage.py release` avec `"channel": "play"` pour que le back-office suive la version.

## 2. Licence et attributions

Guillaume a décidé le 22/12 que VoltNav ne dépend plus des fichiers ni des serveurs d'Organic Maps, et que rien n'est
distribué sur Google Play avant cette conformité. Aucune demande d'accord n'est donc à envoyer. Le code reste sous
Apache-2.0 : la mention d'Organic Maps et celle d'OpenStreetMap restent obligatoires.

| Point | État au 22/12 au soir |
|---|---|
| Serveurs de cartes et de réglages d'Organic Maps | Coupés dans les variantes Play et dans le code natif (`independence_check.py`) |
| `World.mwm`, `WorldCoasts.mwm`, `packed_polygons.bin` | Remplacés dans `googlePlaytest` par ceux de `data/volt-france` (`build_world_fr.sh`, OSM France du 17/12, ODbL, France seule). Rendu et démarrage sans carte régionale : **non essayés** |
| `twm_grid.json` | Vide dans `data/volt-france` : aucun relief d'Organic Maps n'est proposé |
| `countries.json` | Liste France de `data/volt-france`, version 261223 : 89 régions, World et WorldCoasts, toutes produites par nous (`publish.sh france-only`). **Les cartes ne se téléchargeront qu'une fois 261223 publiée sur le VPS**, avec l'accord de Guillaume |
| Police `06_code2000.ttf` (partagiciel) | Retirée ; `release_content.py` la refuse |
| Dessins de `organic_maps_emoji.ttf` | Origine à confirmer |
| Relief et courbes de niveau | Affichage coupé dans la première version Play. Énergie et itinéraires gardent leurs altitudes (IGN pour la France) |
| Régions hors de nos cartes | Absentes de la liste, sans repli vers un autre serveur |

Vérifié ou ajouté dans cette branche :

| Endroit | Contenu |
|---|---|
| À propos, carte « Données » | « Données cartographiques : © contributeurs OpenStreetMap (lien `openstreetmap.org/copyright`), licence ODbL. Fichiers de cartes : © Organic Maps (lien `organicmaps.app`) ». Les liens sont cliquables. Avant, seul © OpenStreetMap figurait. |
| À propos, rubrique « Projet » | Lignes « Organic Maps » (`organicmaps.app`) et « OpenStreetMap » (`openstreetmap.org/about`). La mention « VoltNav est construit sur Organic Maps… sans lien avec l'équipe » est conservée. |
| Réglages (fin de l'écran principal) | « Données cartographiques © contributeurs OpenStreetMap et © Organic Maps ». Ouvre À propos. |
| Licences open source | `copyright.html` (amont), qui nomme Organic Maps. |
| Cartes autour de vous | « Les cartes viennent des serveurs Organic Maps, avec les données OpenStreetMap ». |
| **Sur la carte** | **Hors périmètre de ce chantier** : `MwmActivity` / accueil. La maquette d'accueil prévoit « © OpenStreetMap · Organic Maps » au-dessus du volet. Elle reste à intégrer et à vérifier sur l'émulateur. |
| **Menu « Plus »** | Pas de mention aujourd'hui (`MwmActivity.getMenuBottomSheetItems`, hors périmètre). |

## 3. Liens « Organic Maps » encore présents

| Lien | Visible ? | État |
|---|---|---|
| `HelpActivity` / `HelpFragment` : site, actualités, Telegram, Instagram, X, Mastodon, FAQ, conditions, confidentialité, don, e-mail « Organic Maps » | **Non** : `pref_help` n'est plus dans `prefs_main.xml`, et le bouton logo de la carte ouvre À propos VoltNav. | Code mort atteignable seulement par un intent explicite. À supprimer ou rebrander plus tard (fichiers amont). |
| `DonationView`, entrée « Faire un don » du menu | Non (retirée du menu « Plus » ; vue seulement dans `HelpFragment`) | OK |
| `PlacePageProductsFragment` (dons Organic Maps sur la fiche d'un lieu) | **À vérifier** : dépend de la configuration « products » servie par le serveur de métadonnées Organic Maps | Hors périmètre (fiche lieu). À tester sur l'émulateur avant l'envoi. |
| Partage de position | Liens `https://volt.hexoria.fr/l/` dans l'application (PR 72) ; les générateurs `omaps.app` du C++ amont restent dans le code | À contrôler une fois sur la version installée |
| Commandes de recherche `?emulateBadStorage`, `?emulateJavaCrash`, `?emulateNativeCrash`, `?pushToken` | Non hors debug (`SearchFragment.java`, `VoltDevTools`) | Réglé |
| Éditeur OSM | Non : retiré de l'application (P1, PR 72) | Réglé |
| Rapport de bug / retour | Non : objet « VoltNav Feedback », `SUPPORT_MAIL` vide, feuille de partage sans destinataire | Déjà Volt. Aucune adresse de support VoltNav pour l'instant (à créer par Guillaume pour la fiche Play). |
| Noter l'app | `REVIEW_URL` = `market://details?id=fr.hexoria.volt` | Déjà Volt |
| Code source | `github.com/GuillaumeDavid23/volt` | Déjà Volt |

Aucun lien purement Volt pointant vers Organic Maps n'a été trouvé dans les écrans de ce chantier : il n'y avait donc rien à corriger dans ce périmètre.

## 4. Outils de développement masqués hors debug

`BuildConfig.VOLT_DEV_TOOLS` vaut `false` par défaut et `true` dans le buildType `debug`. Il est donc `false` en `release`, `playtest`, `beta` et `profileable`. Rien n'est supprimé en debug.

| Outil | Hors debug |
|---|---|
| Laboratoire OBD2 (`ObdLabActivity`) | Lignes masquées (tableau de bord véhicule, écran adaptateur OBD2). L'activité se ferme si un intent l'ouvre quand même. |
| Laboratoire énergétique (`EnergyLabActivity`) | Même chose |
| Laboratoires de voix et VoltNav Natural | Boutons masqués ; l'essai de la voix intégrée ouvre encore l'écran de VoltNav Natural, qui sert d'aperçu |
| Simulateur OBD2 (interrupteur « Simulation ») | Ligne masquée |
| Données de test (télémétrie brute) | Ligne retirée des réglages. La version de test garde les quatre partages choisis du programme de testeurs. |

Ce qui reste visible hors debug, hors périmètre de ce chantier (fichiers non modifiés) :
- **Préférence de simulation déjà active** : `VoltSetup.isSimulation` n'est pas filtrée par le drapeau. En pratique, aucune installation Play ne peut l'avoir activée, puisque l'identifiant et la signature diffèrent de debug. `ObdSetupActivity` l'éteint aussi à la configuration d'un vrai adaptateur.
- **Moteur de routage expérimental** (Réglages > Navigation) : fonction, pas outil de développement. Il est conservé.

## 5. Permissions déclarées et justification Play

Permissions de l'APK `googlePlaytest` (relues le 22/12 dans l'APK produite ; mêmes que `googleRelease`), d'après la liste blanche de `app/build.gradle` et les manifestes `app`, `sdk`, `sdk/car`, `libs/car` et `libs/routing` :

| Permission | Usage VoltNav | Déclaration Play |
|---|---|---|
| `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` | Position sur la carte, guidage, cartes autour de vous | Section « Sécurité des données » : position précise, traitée sur l'appareil. |
| `ACCESS_BACKGROUND_LOCATION` | **Non déclarée** | Aucune déclaration « position en arrière-plan ». Le guidage écran éteint passe par un service de premier plan. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION` | Guidage (`libs/routing` : service `location`) | **Formulaire « services de premier plan »** dans la Console : type `location`, cas « navigation ». Vidéo de démonstration à fournir. |
| `FOREGROUND_SERVICE_DATA_SYNC` | Téléchargement des cartes (`DownloaderService`) | Même formulaire, type `dataSync` (« transfert de données lancé par l'utilisateur »). Vidéo. |
| `POST_NOTIFICATIONS` | Notification de guidage, téléchargements, alertes de conduite | Aucune déclaration spéciale (permission d'exécution). |
| `POST_PROMOTED_NOTIFICATIONS` | Live Updates Android 16 de la notification de guidage | Permission normale |
| `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` (`neverForLocation`), `BLUETOOTH`/`BLUETOOTH_ADMIN` (≤ API 30) | Adaptateur OBD2 (lecture seule, services 01/09/22) | Aucun formulaire. Le scan ne sert pas à localiser. Avant Android 12, le scan BLE exige la position (déjà demandée). |
| `RECORD_AUDIO` | Absente. Le micro de secours d'Android Auto (PR 79, `7d1b4ad6`) ne la demande que dans la variante de développement ; `volt-public-apk-check.gradle` refuse une variante Play qui la contiendrait | Aucune |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Cartes, bornes, météo, modèles de voix | Section « Sécurité des données » |
| `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` | Bibliothèques AndroidX (JobIntentService, WorkManager) | Aucune |
| `READ_EXTERNAL_STORAGE` (≤ API 22) | Amont, anciens appareils | Aucune |
| `androidx.car.app.NAVIGATION_TEMPLATES`, `ACCESS_SURFACE` | Android Auto (catégorie NAVIGATION) | Opt-in Android Auto au premier envoi. Pas de revue en test interne. |
| `com.google.android.gms.permission.CAR_FUEL` | Absente (retirée le 22/12, après la relecture ci-dessus). Le diagnostic « Données fournies par la voiture » n'existe que dans la variante de développement ; `volt-public-apk-check.gradle` refuse une variante Play qui la contiendrait | Aucune |

## 6. Ce que Guillaume fait lui-même

Dans cet ordre. Personne d'autre ne peut le faire à sa place : ce sont son identité, son argent ou ses secrets.

1. **Compte Google Play Console** au nom d'Hexoria (organisation), 25 $. Vérifier d'abord si Hexoria a déjà un numéro
   D-U-N-S, sinon le demander : c'est l'étape dont le délai ne dépend pas de nous. Prévoir l'e-mail et le téléphone qui
   seront **publics**.
2. **Cartes** : rien à faire ni à envoyer à Organic Maps. Attendre que le contrôle accepte le bundle (§2).
3. **Créer l'application** dans la Console : nom « VoltNav », français, application, gratuite. Accepter la signature
   d'application par Google (choix par défaut).
4. **Clé d'envoi K2 et signature** : double-cliquer sur `Signer.cmd` sur son PC, à côté du bundle contrôlé, de son `.sha256` et de `Signer-Google-Play.ps1` (lancé seul, un `.ps1` téléchargé est bloqué par Windows). `Signer.cmd -Enregistrer` garde le mot de passe, chiffré par Windows pour son compte. La clé
   existe depuis le 24/12 ; le script signe et vérifie. La clé et le mot de passe restent sur le PC ; en faire une copie hors ligne.
5. **Importer le premier bundle** dans Test > Test interne, et enregistrer sans aller plus loin que le test interne.
6. **Liste des testeurs** : d'abord lui seul ; ensuite l'adresse Google de chaque proche.
7. **Transmettre deux éléments non secrets** : le lien de participation (Testeurs > Copier le lien) et l'empreinte
   SHA-256 du certificat de signature de l'application, pour que le lien d'invitation ouvre directement VoltNav.
8. **Accord pour le serveur** : mise en service de `voltnav-testers` sur le VPS et publication des pages du site
   ([TESTERS.md](TESTERS.md) §9).
9. **Essayer** sur son téléphone puis en voiture (§7), avant toute autre invitation.

## 7. Contrôles avant d'inviter un proche

- [ ] Plus aucun point bloquant au §2.
- [ ] Bundle accepté par `play_bundle.py`, installé depuis Play sur le S26.
- [ ] Première ouverture : « Continuer sans compte », véhicule, cartes ; puis inscription avec un code.
- [ ] Téléchargement des cartes proches, dont une région voisine et, si besoin, l'autre côté de la frontière.
- [ ] Aucun laboratoire, aucune simulation, aucune mention de mise à jour privée.
- [ ] Android Auto **dans la voiture** : l'icône apparaît, la carte s'affiche, le guidage parle.
- [ ] Une seconde version envoyée : le téléphone la reçoit et garde véhicule, favoris et cartes.
- [ ] Suspension du canal essayée une fois.
- [ ] Lien d'invitation : il ouvre VoltNav après l'ajout de l'empreinte dans `assetlinks.json`.

## 7 bis. Protocole émulateur (10 minutes, à grouper avec la campagne Alpha 6)

Compiler `:app:assembleGooglePlaytest` pour l'architecture de l'émulateur, avec `-Pvolt.mapsBaseUrl`. L'APK sort non signée : la signer avec une clé
jetable créée pour l'essai, puis la supprimer. **Cette APK ne sort pas du PC.**

1. Installer à côté de l'APK `.debug` : deux icônes, les favoris et le véhicule de `.debug` intacts.
2. Première ouverture : trois écrans, présentation, véhicule, cartes. « J'ai une invitation de testeur » mène au code et
   revient à la suite.
3. « Continuer sans compte » : véhicule et cartes sont proposés ; la carte s'ouvre ; rien n'est redemandé au
   redémarrage.
4. Ajouter une voiture diesel : aucun pourcentage de batterie, aucune recharge. Puis une électrique : l'autonomie revient.
5. Réglages : ni laboratoire, ni simulation, ni installateur privé. « Mises à jour » nomme Google Play.
6. `adb shell dumpsys package fr.hexoria.volt | grep -i "REQUEST_INSTALL\|RECORD_AUDIO\|DEBUGGABLE"` ne trouve rien.
7. Rechercher, calculer un itinéraire, lancer puis arrêter le guidage : c'est la première exécution du code réduit par
   R8, surveiller `NoSuchMethodError`, `ClassNotFoundException` et `UnsatisfiedLinkError` dans `logcat`.
8. Programme de testeurs, contre un serveur d'essai local : s'inscrire (aucun jeton de télémétrie demandé), choisir un
   niveau (jeton demandé), « Supprimer seulement ma télémétrie », puis « Quitter le test et tout effacer ».
9. Installer par-dessus une seconde compilation au numéro plus élevé : véhicule, favoris et cartes conservés.

## 8. Versions, défaut et notes

- **Une version défectueuse** : 1. suspendre le canal dans la Console, personne d'autre ne la reçoit ; 2. dans le
  back-office, « Signaler comme défectueuse » : l'application prévient ceux qui l'ont ; 3. envoyer un correctif avec un
  numéro plus élevé. Android ne sait pas revenir à une version plus basse.
- **Notes de version** : 500 caractères, pour un proche. Pas de nom de code ni de numéro de correctif.
  ```
  Nouveau : …
  Corrigé : …
  À essayer : …
  ```
- **Numéros** : `versionCode` augmente avec l'heure du commit, toutes variantes confondues. Deux bundles du même commit
  ont le même numéro et Play refuse le second : une correction demande un nouveau commit.
