# VoltNav sur iPhone (Alpha 6, sections 12 et 13)

État au 22/12/2026. Compléments : `KMP.md` (partage du code Kotlin), `reviews/PORTABILITY_IOS.md` (inventaire du 16/12).
Rien ici n'a tourné sur un vrai iPhone, dans une voiture ou avec CarPlay.

## 1. État

| Élément | État | Preuve |
|---|---|---|
| Socle iOS d'Organic Maps (`iphone/`, `xcode/`, CarPlay) | présent, presque intact dans le fork | `git diff` avec `upstream/master` |
| Fichiers C++ VoltNav dans les projets Xcode | complets ; il manquait SQLite (packs Places et adresses), ajouté | `tools/volt/xcode_sources_check.py` |
| Compilation de l'app pour iPhone (sans signature) | workflow prêt, **pas encore exécuté** | `.github/workflows/volt-ios.yaml` |
| Démarrage dans le simulateur, captures | démarre et tient 60 s (22/12) ; jamais sur un vrai iPhone | `volt-ios.yaml`, écrans : `tools/volt/ios_screens.sh` |
| Modèle énergétique, planificateur, courbes de charge, décodage OBD2 en code natif | 1 049 tests d'Android réussis en natif sous Linux ; bibliothèques iPhone compilées | `android/libs/ev-kmp-poc` |
| Packs Places, adresses et index national : **mêmes fichiers** et même SQLite 3.55.0 qu'Android | lus dans le simulateur le 22/12, trois lieux trouvés ; jamais sur un vrai iPhone | `MWMPlacesPacks`, recherche contrôlée dans `volt-ios.yaml` |
| Installation des packs : reprise, SHA-256, remplacement atomique | même code qu'Android, tests réussis en natif | `DataPackInstaller`, `DataPackTest` |
| Mêmes entrées, mêmes résultats | 480 cas, 966 nombres identiques au dernier bit (JVM contre natif Linux) ; reste à faire sur le simulateur iOS | `tools/volt/compare_model_traces.py` |

## 2. Décision d'architecture : hybride

| Couche | Choix | Raison |
|---|---|---|
| Carte, recherche, routage, packs | C++ commun (`libs/`) | déjà partagé par Organic Maps |
| Énergie, batterie à l'arrivée, recharge, véhicules, OBD2 (décodage), apprentissage, météo | Kotlin de `libs/ev`, compilé aussi pour iOS | un seul moteur, aucune réécriture, mêmes tests |
| Écrans, Bluetooth, voix, stockage, CarPlay | natif (Swift sur iPhone) | imposé par les systèmes |

Écarté : tout descendre en C++ (réécrire environ 200 fichiers et leurs tests, avec un risque pour Android) ; tout réécrire en
Swift (deux moteurs à garder identiques).

Android ne change pas : `libs/ev` reste compilé comme avant. Le module iOS lit les mêmes fichiers et remplace les quelques
appels Java par des équivalents (`src/commonMain/kotlin/jvm`). Seule modification de `libs/ev` : `ObdTransport`, `ObdReading`
et `ObdStats` sont sortis de `ObdVehicleDataProvider.kt` vers `ObdTransport.kt`.

Bornes IRVE, tarifs, péages, catalogue de véhicules et garage : lus par le même code et depuis les mêmes fichiers.

Pas encore partagés (`jvm-only.txt`) : boucle OBD2 et ses verrous (threads), file de télémétrie, trafic, voix Natural,
mises à jour privées (inutiles sur iPhone : TestFlight s'en charge). La signature du catalogue (Ed25519) est vérifiée par
CryptoKit. La règle « pas de couche OSM sans son cœur » est commune (`PackLayers`), appelée sur iPhone aussi
(`PhonePacks.kt`).

Règle à tenir : `@Synchronized` ne protège rien sur iOS. L'app iPhone appelle le module depuis un seul thread.

## 3. Chaîne de compilation sans Mac

- 22/12/2026 : aucune machine arm64 attribuée, ni `xcode-27` ni `macos-26` (« not acquired by Runner », abandon après
  15 min, déjà signalé par d'autres projets). Les deux compilations de l'app passent donc sur `macos-26-intel` (Xcode 26.6),
  standard et gratuite elle aussi, attribuée en 5 min et avec 132 Go libres. Les tests Kotlin exigent arm64 et attendent.
- Premier essai réel (0a7bdb92) : arrêt après 6 min sur un `#include` manquant de la recherche, corrigé. xcodebuild continue
  maintenant après une erreur, pour les voir toutes en une fois.
- **Première app compilée le 22/12** (d2e5781d, run 51144810355) : iPhone, Release arm64, sans signature, 55 min, 142 Mo.
  Elle n'a jamais démarré sur un iPhone. `release_content.py` y refuse trois fichiers : World, WorldCoasts et packed_polygons.
- Simulateur x86_64 (34 min) : seul échec, `blake3_neon.c`, réservé à arm64, exclu par `VOLT_EXCLUDED_SOURCES`.
- Cache de compilation mesuré le 22/12 sur le simulateur : 35 min sans cache, 5 min avec ; tâche entière 50 puis 29 min.
- Une poussée remplace la compilation du simulateur, mais laisse finir celle de l'iPhone.
- Économie des Mac, tous gratuits mais peu nombreux. Une PR brouillon ne lance que les contrôles et les tests Kotlin natifs, sous
  Linux. L'étiquette `ios-build` ajoute le simulateur, `ios-device` l'app iPhone et les tests Kotlin sur Mac. Une PR prête à
  relire lance tout. Une poussée de documentation seule ne compile rien.
- Cache de compilation de Xcode 26 gardé d'une exécution à l'autre (une copie par jour, 4 Go au plus) : gain à mesurer.
- Une PR en conflit avec sa base ne lance aucune compilation, sans le dire : fusionner la base d'abord.
- Machines `xcode-27` de GitHub : standard, donc **gratuites et sans quota** sur un dépôt public (3 cœurs, 7 Go, 14 Go de
  disque annoncés). Les étiquettes `-large` et `-xlarge` sont payantes : ne jamais les utiliser.
- Trois tâches : app simulateur + démarrage + captures, app iPhone en Release, code Kotlin partagé.
- Aucun secret, permission `contents: read`, événement `pull_request` (jamais `pull_request_target`) : le code d'une
  proposition extérieure ne peut rien lire.
- Un cache raccourcirait ces durées, mais celui du dépôt (10 Go) est partagé avec Android.

### Signature et TestFlight (plus tard, après le compte Apple)

- Workflow séparé, lancé à la main, sur la branche de livraison seulement, dans un « environment » GitHub avec
  approbation de Guillaume. Il est le seul à voir les secrets : clé App Store Connect (`.p8`), son identifiant, l'émetteur.
- Signature gérée par Apple avec cette clé (`-allowProvisioningUpdates`), donc pas de certificat dans le dépôt.
- Numéro de version commun avec Android (`tools/unix/version.sh`), symboles de plantage (`dSYM`) gardés avec chaque version.
- Identité posée : nom VoltNav, identifiant `fr.hexoria.volt` (comme Android), icône et logo VoltNav. L'équipe Apple, le domaine
  `omaps.app`, iCloud, les notifications et CarPlay d'Organic Maps sont retirés des droits : chacun revient quand le compte
  Apple de VoltNav l'a obtenu. Sans iCloud, les favoris restent sur l'iPhone.

## 4. TestFlight

| | Internes | Externes |
|---|---|---|
| Nombre | 100 | 10 000 |
| Qui | membres du compte App Store Connect | toute personne avec un e-mail ou un lien public |
| Validation Apple | non | oui pour la première version d'un groupe, souvent allégée ensuite |
| Durée d'une version | 90 jours | 90 jours |

Pour les proches : testeurs externes avec un lien, sans leur ouvrir le compte Apple de l'entreprise. Guillaume en interne.

## 5. OBD2 sur iPhone

- La page du fabricant du Vgate iCar Pro BLE 4.0 cite deux noms Bluetooth : `IOS-VLINK` et `ANDROID-VLINK`. Le boîtier de Guillaume est lu
  aujourd'hui par `Android-Vlink` (Bluetooth classique), inaccessible à une app iPhone. `IOS-VLINK` est la piste BLE.
- **À vérifier sur le boîtier de Guillaume** : que `IOS-Vlink` apparaît bien, et ses services. `BleSerialProfiles` connaît
  déjà les dispositions 18F0, FFF0 et FFE0.
- Reste à écrire en Swift : la liaison CoreBluetooth derrière `ObdTransport`, la reconnexion et l'arrière-plan. Le décodage,
  la liste blanche en lecture seule et les profils sont déjà partagés. Sans boîtier, le mode manuel reste complet.

## 6. CarPlay

- Présent dans Organic Maps : carte, tableau de bord, recherche, aperçu, guidage, vitesse, alertes. À ajouter : batterie,
  arrivée estimée, arrêts de recharge, bornes, choix entre itinéraires.
- `mapTemplateDidCancelNavigation` manquait dans le code d'Organic Maps : le guidage continuait quand la voiture lançait le
  sien, ce qu'Apple interdit. Ajouté le 22/12, pas encore essayé.
- Revue du 25/12, avec les mots et les règles d'Android Auto : rien ne reste muet (calcul en cours, échec avec
  « Réessayer », destination choisie sans position), la vitesse disparaît avec la position (30 s, comme Android Auto), une
  carte manquante ne bloque plus l'écran, « Arrêter » demande confirmation, la radio remonte dès la fin d'une consigne.
  Tests dans `CarPlayServiceTests`, joués dans le simulateur avec un faux écran de voiture : CarPlay lui-même n'a jamais
  été vu. Les textes propres à CarPlay sont dans `ios_design.py`.

### Autorisation d'Apple (vérifié le 22/12/2026)

Sources : [guide CarPlay](https://developer.apple.com/download/files/CarPlay-Developer-Guide.pdf) (octobre 2026),
[préparer son app](https://developer.apple.com/documentation/carplay/requesting-carplay-entitlements),
[inscription](https://developer.apple.com/help/account/membership/program-enrollment/).

- Demande gratuite sur <https://developer.apple.com/contact/carplay/>, connecté au compte Apple : présenter la société, choisir
  la catégorie, accepter l'avenant CarPlay. Apple juge selon ses propres critères, sans les publier ni annoncer de délai.
- L'autorisation est liée au compte : celle d'Organic Maps ne se transfère pas. L'app iPhone n'en dépend pas.
- Catégorie **navigation** (`com.apple.developer.carplay-maps`). Elle ne se cumule pas avec « recharge » ni « carburant » : bornes
  et stations vont dans les listes et sur la carte de navigation. L'app doit être d'abord une app de navigation.
- Sans l'autorisation, CarPlay ne montre pas l'app, même dans CarPlay Simulator, qui exige un Mac et un vrai iPhone branché.
  Le simulateur d'iPhone de nos machines hébergées ne suffit donc pas : sans Mac, l'essai se fait par TestFlight, en voiture.
- La signature automatique ne convient pas : il faut un profil fait à la main avec l'autorisation (à prévoir au §3).

| Règle d'Apple pour la navigation | VoltNav |
|---|---|
| Guidage étape par étape | présent |
| La vue de base ne contient que la carte : ni panneau, ni alerte, ni voie dessinée dessus | la vitesse est dessinée dessus pendant le guidage, comme dans Organic Maps : à trancher avant la demande |
| Bouton pour déplacer la carte | présent |
| Arrêt immédiat du guidage si la voiture lance le sien | ajouté, à essayer |
| Voix mêlée à la radio, session audio seulement pendant une annonce | conforme dans le code, à écouter en voiture |
| Jamais demander de prendre l'iPhone ; tout possible sans lui | messages de CarPlay corrigés le 25/12 ; reste le premier démarrage |
| Pas de réglage sans rapport avec la conduite | garage, compte et OBD2 restent sur l'iPhone |
| Cinq écrans empilés au plus | quatre aujourd'hui ; à revoir avec les bornes |

Risque principal : le silence. Des développeurs disent sur le forum d'Apple n'avoir aucune réponse après
[deux semaines](https://developer.apple.com/forums/thread/860940) ou [plusieurs mois](https://developer.apple.com/forums/thread/835329).
Ces témoignages ne donnent pas de délai moyen. Donc : demander dès l'inscription, avec des captures de l'app, sans attendre
que l'écran CarPlay soit fini, et ne rien faire dépendre de la réponse.

## 7. Première Alpha iPhone : ordre

1. Compilation et démarrage dans le simulateur.
2. Identité VoltNav : nom, identifiant et icône faits ; textes, liens et éditeur OpenStreetMap retirés (§7 bis) ; restent les couleurs.
3. Cartes et packs VoltNav (catalogue signé, identifiant testeur) à la place des serveurs d'Organic Maps.
4. Véhicule et énergie selon la motorisation : batterie, ou carburant (litres, coût, autonomie). Jamais de batterie ni de recharge
   pour un thermique, sur l'iPhone comme dans CarPlay. Niveau saisi à la main, arrivée estimée sur l'itinéraire.
5. Bornes et arrêts de recharge, ou stations-service.
6. Télémétrie facultative et inscription (contrat du fil testeurs, PR 77).
7. TestFlight.

## 7 bis. Indépendance d'Organic Maps : inventaire iPhone (22/12/2026)

Liste des fichiers copiés dans l'app, lue dans le projet Xcode. Rien n'a encore été vérifié sur une app compilée ; le
contrôle avant livraison (`tools/volt/release_content.py`, commun avec Android) le fera.

| Élément | Origine et licence | État |
|---|---|---|
| `World.mwm`, `WorldCoasts.mwm`, `packed_polygons.bin`, `countries.json` | produits par VoltNav, France seule (`data/volt-france/`, comme la version Google Play), ODbL | remplacés ; les quatre vont ensemble, `countries.json` décrit la taille des autres |
| `twm_grid.json` | grille de relief qui désigne les fichiers d'Organic Maps | retirée de l'app, comme sur Android ; sans elle le moteur coupe le relief |
| `drules_*.bin` | calculés depuis les styles du dépôt, mais visés par la clause « autres .bin » | à régénérer par nous |
| Code2000 (partagiciel) et Khmer OS (LGPL) | retirées sur Android et iPhone | remplacées par des polices Noto (OFL) : khmer, tamoul, télougou, kannada, gujarati, gurmukhi, odia, éthiopien, mongol, thâna. Perdus : écritures rares (yi, cherokee, syllabaire canadien étendu, runes, syriaque) et chiffres cerclés ; latin, cyrillique, grec, arabe, hébreu et chinois/japonais/coréen inchangés |
| `fonts/organic_maps_emoji.ttf` | dessins du dépôt, Apache 2.0 (`.reuse/dep5`, verdict du fil Cartes) | conservée, Organic Maps cité |
| autres polices | Noto, Jomolhari, Padauk : OFL ; Droid Sans Fallback, Roboto : Apache 2.0 ; DejaVu : libre | conservées, mentions à garder |
| `Alert 5.m4a` | origine et licence inconnues | remplacé par un son créé pour VoltNav |
| logos de réseaux sociaux et de connexion (`Images.xcassets`) | marques de tiers | 17 images retirées ; restent GitHub, Facebook et Google dans une alerte OpenStreetMap jamais affichée, à retirer avec l'éditeur |
| `icudt78l.dat` | ICU, licence Unicode | conservé |

Réseau : l'app n'a qu'un serveur de cartes, `VOLT_MAPS_BASE_URL` (`xcode/common.xcconfig`,
https://volt.hexoria.fr/, comme Android). Tant que ce service est fermé, l'app reçoit une erreur 401 et ne télécharge rien.
Un fichier obtenu par redirection vers un autre fournisseur est refusé. L'identifiant du
testeur n'est joint qu'aux adresses de ce serveur, y compris pour les téléchargements en arrière-plan d'iOS. HTTPS est
obligatoire. Décision du 22/12 : le téléchargement des cartes sera ouvert sans compte ni invitation, par le même service
que pour Android (fil Application), après validation des licences. Le relief n'est demandé qu'à
ce serveur, qui n'en a pas encore : la couche des courbes de niveau est masquée, comme sur Android, jusqu'aux fichiers
produits par VoltNav, communs aux deux systèmes. Les altitudes du calcul d'énergie sont dans les cartes, non concernées.

Contact : contact@hexoria.fr est l'adresse officielle dans l'app (`AppConstants.contactEmail`), et celle à déclarer dans
la fiche App Store (assistance, confidentialité, demandes RGPD et suppression des données).

Liens : comptes sociaux, dons, actualités, courriel et éditeur OpenStreetMap d'Organic Maps ne sont plus proposés. Le nom
est remplacé à la lecture des traductions (`L()`). La page des licences garde les mentions d'Organic Maps et
d'OpenStreetMap.

## 7 bis A. Identité visuelle (23/12/2026)

Guillaume a choisi de garder la base native et de l'habiller aux couleurs de VoltNav, en respectant les usages d'iOS et
en restant cohérent avec Android.

- Source unique : `volt_colors.xml` (jour et nuit) et les icônes `ic_volt_*` d'Android. `tools/volt/ios_design.py` les
  écrit dans l'app iPhone ; `--check` échoue dans `volt-ios.yaml` si l'iPhone a pris du retard.
- Barre du bas (demande de Guillaume, 23/12) : celle d'Android, un champ « Où allez-vous ? » et un bouton de menu, dans une
  carte. Les quatre icônes d'Organic Maps ont disparu ; « Mes lieux » et « À propos » sont dans le menu. La ligne du
  véhicule est arrivée avec le garage (26/12) ; pas encore les raccourcis Domicile et Travail.
- Même organisation qu'Android sur tous les écrans déjà présents (demande de Guillaume, 23/12) :
  - fiche d'un lieu : un grand bouton Itinéraire à droite, deux ou trois actions avec leur nom, le reste derrière « Plus » ;
  - préparation d'un trajet : Rechercher et Plus à côté de Démarrer ;
  - guidage : bandeau de manœuvre en haut, vitesse dessous, panneau du bas avec l'arrivée, puis six commandes et Arrêter.
    Arrêter demande toujours une confirmation. « Arrêter et garder la destination » n'est proposé que sans étape ;
  - réglages : mêmes rubriques, même ordre et mêmes noms (`prefs_main.xml`). Une rubrique dont les fonctions n'existent pas
    sur iPhone n'apparaît pas : recharge, coûts.
  - À propos : version, code source, licences, crédits d'Organic Maps, d'OpenStreetMap et des lieux, pages légales. Les
    promesses d'Organic Maps et sa foire aux questions sont retirées. L'app porte la date et le numéro des versions Android.
- Pas encore sur iPhone, donc absent de ces écrans : recharge, trafic, profil. Le report du 23/12 est levé
  par Guillaume le 26/12 : l'iPhone et CarPlay reprennent toutes les fonctions d'Android, étape par étape (§7 quater).
- Les textes propres à VoltNav (`VoltNav.strings`, lus par `VoltString()`) viennent aussi d'Android, en français et en
  anglais ; les autres langues affichent l'anglais.
- Restent propres à iOS : panneaux coulissants, barres de navigation, interrupteurs, polices, tailles et gestes.
- Contraste calculé des textes et icônes principaux : au moins 4,6 pour 1, en clair et en sombre.
- Vérifié seulement dans le simulateur, avec les captures de `tools/volt/ios_screens.sh`.

## 7 quater. Reprise des fonctions d'Android (26/12/2026)

État le 26/12 (ade3012a3) : les étapes 1 à 5 et la recherche détaillée sont compilées, l'app démarre et tient 60 s dans le
simulateur, 438 tests sur 439 y passent, dont les 51 de CarPlay, et chaque écran a été photographié en clair et en sombre.
L'échec venait du faux serveur d'un test (`VoltPacksTests`). Rien n'a été essayé sur un vrai iPhone, sur un écran CarPlay ni avec le vrai serveur des testeurs. Les
mentions « à compiler et à voir » ci-dessous datent de l'écriture de chaque étape.

Étape 1, garage, batterie et énergie à l'arrivée.

- `android/libs/ev-kmp-poc/phone` est la seule porte entre Swift et `libs/ev` : elle ne montre que quelques classes
  (`VoltPhone`, `PhoneVehicle`, `PhoneTrip`…) et garde le garage, les niveaux et l'apprentissage dans les fichiers d'Android.
  `tools/volt/ios_core.sh` en fait `VoltEvCore.xcframework`, à lancer sur un Mac avant Xcode.
- Kotlin 2.4.20 pour ce module, et non 2.5.0 : la 2.5.0 n'a plus de compilateur pour les Mac Intel, les seuls gratuits que
  nous obtenons. Android garde sa version.
- `Core/Volt/VoltVehicles.swift` donne à ce code la position, l'itinéraire et la météo, et ses résultats aux écrans. Tout se
  passe sur le fil principal. MET Norway reçoit des points d'une grille d'environ 10 km, sans identifiant ; réglage dans
  Données et confidentialité, comme sur Android.
- Écrans dans `UI/Volt` : SwiftUI pour le garage, la recherche d'un modèle, la fiche et les niveaux ; UIKit pour les lignes
  ajoutées à la barre d'accueil, à la préparation et au guidage. Un écran SwiftUI passe par `VoltHostController` : la
  navigation de l'app refuse les autres contrôleurs.
- CarPlay : un bouton à côté de l'aperçu donne la batterie à l'arrivée et ouvre dix niveaux à choisir ; une alerte prévient
  une fois pendant le guidage si la destination sort de portée. Le véhicule se choisit sur l'iPhone.

Étape 2, bornes et arrêts de recharge : écrite, à compiler et à voir dans le simulateur, avec les mêmes réserves.

- `PhoneCharging.kt` refait sur iPhone le cycle de préparation d'Android, avec le même planificateur et la même
  vérification tronçon par tronçon. `VoltRouteMap.swift` lui donne les points, les accès routiers et le calcul du trajet.
- L'app contient les fichiers d'Android `irve_stations.pack`, `charge_tariffs.tsv.gz` et `charge_points.tsv.gz`, sans copie.
- Sous l'énergie du trajet : où en est la recherche, le niveau demandé, puis « Détails » vers le trajet recharge par
  recharge, où une borne se remplace ou se retire. « Démarrer » attend la fin de la préparation. La durée affichée compte
  les recharges.
- La disponibilité des bornes (QualiCharge, environ 7 Mo) n'est demandée que sur appui, sans identifiant, et toujours datée.
- La fiche d'un lieu montre la borne sur place ou la plus proche. L'occupation y est dite inconnue.
- CarPlay : le bouton de l'aperçu ouvre la liste des recharges, et le départ attend la même préparation.
- Suivi d'une recharge et questions sur le niveau : voir la fin de cette partie.
- Stations-service (`PhoneRefuel.kt`, `VoltRefuel.swift`) : pour une voiture à réservoir seulement, les arrêts conseillés,
  les autres stations par trois classements et les préférences, comme sur Android. Les prix officiels et les enseignes
  viennent du serveur de VoltNav, une fois par heure au plus, contrôlés par leur empreinte ; chaque prix garde sa date. Rien
  n'est ajouté au trajet sans l'accord du conducteur. Pas encore dans CarPlay, ni conseil pendant le guidage.

Étape 3, première partie, Domicile, Travail et « le plus proche » : écrite, à compiler et à voir dans le simulateur, avec
les mêmes réserves.

- `PhonePlaces.kt` garde Domicile et Travail dans les fichiers de l'app, `PhoneNearest.kt` choisit les bornes ou les
  stations atteignables autour de la voiture, avec les règles d'Android.
- Sur l'accueil, une rangée sous le véhicule : Domicile, Travail, puis la borne ou la station la plus proche selon le
  véhicule. Une adresse s'enregistre aussi depuis la fiche d'un lieu (« Enregistrer comme »).
- CarPlay : la même rangée au-dessus des trajets récents. Une adresse pas encore choisie n'y apparaît pas.
- Différences avec Android : la recharge habituelle à Domicile ou au Travail n'est pas demandée, la rangée montre le
  nom du lieu et non sa distance, et sans prix connus la recherche de stations d'Organic Maps s'ouvre.

Étape 3, deuxième partie, comparaison des itinéraires : règles communes testées sous Linux, écrans à compiler et à voir
dans le simulateur, avec les mêmes réserves.

- `PhoneRoutes.kt` planifie les recharges de chaque itinéraire proposé par le moteur et compare la durée totale, recharges
  comprises. `Core/Volt/MWMRoutingManager+Volt` lit les itinéraires du moteur et en change, sans autre règle.
- À la préparation, une ligne sous l'énergie ouvre la liste des itinéraires : durée, distance, autoroute, péage, recharges,
  coût estimé, batterie à l'arrivée et écart avec celui affiché. Un choix qui ne tient pas la réserve demande confirmation.
- Un itinéraire nettement meilleur une fois les recharges comptées est pris sans appui, et l'app le dit.
- CarPlay : un bouton de l'aperçu ouvre la même liste.
- Différences avec Android : pas de profil économique, péages signalés mais sans prix, et coût d'une voiture à réservoir
  sans le prix habituel saisi par le conducteur.

Étape 3, troisième partie, reprise d'un trajet interrompu : règles communes testées sous Linux, écrans à compiler et à voir
dans le simulateur, avec les mêmes réserves.

- `PhoneResume.kt` garde le trajet guidé dans `volt_trip_snapshot.json`, au format d'Android, au départ puis chaque minute.
  Mêmes règles qu'Android (`TripKeeper`) : un trajet arrivé, arrêté ou vieux d'un jour ne revient pas ; un arrêt près d'une
  borne prévue est une pause.
- Au démarrage, une feuille propose « Reprendre » ou « Nouveau trajet », ce dernier après confirmation. Reprendre ramène
  l'itinéraire en préparation, avec la voiture du trajet et les bornes choisies, vérifiées depuis la position actuelle. Le
  guidage ne démarre jamais seul.
- CarPlay : sans question, le trajet revient dans l'aperçu.
- Un itinéraire préparé revient aussi après une fermeture de l'app, comme sur Android.
- Pas encore repris : « Arrêter et conserver l'itinéraire ».

Étape 4, trafic, zones de danger et alertes : règles communes testées sous Linux, écrans à compiler et à voir dans le
simulateur, avec les mêmes réserves.

- `PhoneTraffic.kt`, `VoltTraffic.swift` : le fichier national du serveur de VoltNav, contrôlé par son empreinte, au départ
  puis toutes les cinq minutes pendant le guidage. Ni position ni destination envoyées. Événements dessinés par le moteur,
  annoncés sous l'énergie du guidage avec leur source et leur heure ; ceux périmés ou de l'autre sens ne le sont pas.
- Les fermetures certaines sont écrites pour le moteur, qui les contourne ; l'itinéraire dit pourquoi il change.
- `PhoneAssist.kt`, `VoltDriving.swift` : zones de danger en France, jamais l'emplacement d'un radar, et avertissement de
  vitesse. Le mode radar d'Organic Maps, qui montre et annonce l'emplacement exact, interdit en France, est coupé au
  démarrage et n'a plus de réglage. Il était encore actif sur iPhone et forcé dans CarPlay jusqu'au 26/12.
- `PhoneAlerts.kt` : alertes de batterie, de recharge et d'arrivée, éteintes au départ comme sur Android, en notifications.
  iOS demande l'autorisation quand le conducteur les active.
- La voix de ces annonces est celle du guidage. Elle attend la fin d'une consigne et se tait près d'une manœuvre.
- Réglages > Navigation et voix > Notifications > Alertes de conduite : le même écran que sur Android.
- CarPlay : un message passager à la fois sur la carte (arrivée hors de portée, alerte, entrée dans une zone, événement), et
  la liste des événements dans les réglages, à la place du bouton des radars.
- Différences avec Android : un événement prévu après l'arrivée n'est pas annoncé, pas de repli sur le flux direct des DIR,
  « Éviter ce secteur » toujours absent.

Étape 5, premier démarrage, profil, testeurs et cartes : règles communes testées sous Linux, écrans à compiler et à voir dans
le simulateur, avec les mêmes réserves. Jamais essayé avec le vrai serveur des testeurs.

- Premier démarrage : présentation, véhicule, cartes, avec les règles et la reprise d'Android (`FirstRun.kt`). iOS ne demande
  la position qu'au moment de chercher les cartes ; refusée, la liste des régions prend la place. Un lien ou CarPlay ouvre
  directement la carte.
- `PhoneTesters.kt`, `VoltTesters.swift` : profil facultatif, invitation, code de récupération montré une fois et jamais
  gardé, changement de téléphone, missions, suspension et contestation, export, départ, suppression du profil dans l'app.
  La clé de l'accès est dans le trousseau, hors des sauvegardes ; une demande n'indique ni la version d'iOS ni l'iPhone.
- `PhoneTesterReports.kt`, `ReportView.swift` : signalement masqué en roulant, chaque valeur montrée avant l'envoi, lieu
  éteint au départ, accord jamais coché d'avance, capture choisie par le testeur et redessinée sans ses métadonnées.
  « Marquer » dans les commandes du guidage, pour les testeurs seulement.
- `PhoneMaps.kt`, `NearbyMapsView.swift` : cartes à 25, 50 ou 100 km, taille annoncée, rien sans appui sur le bouton.
- « Supprimer mes données » dans Données et confidentialité, avec la page web et le courriel.
- Défaut corrigé : le trafic et les prix des carburants, réservés aux testeurs sur le serveur, étaient demandés sans leur
  accès ; les cartes le reçoivent aussi. L'accès n'est envoyé qu'au serveur de VoltNav.
- Différences avec Android : l'iPhone n'envoie aucune mesure de trajet, donc pas d'écran de partage, et le dit ; pas de
  canal de mise à jour privé. On ne marque pas un moment depuis CarPlay ; Android ne le permet pas non plus en voiture.
- `PhoneTripNotes.kt`, `TripNoteView.swift` : « Comment s’est passé votre trajet ? » après un trajet guidé, avec les règles et
  le fichier d'Android, moments marqués, nouveaux calculs et recharges faites compris. Gardé sur l'iPhone ; un testeur choisit
  de l'envoyer. « Retours de trajet », dans les réglages, relit, partage ou efface tout. Règles testées sous Linux.

Recherche détaillée (packs d'adresses et de lieux) : règles testées sous Linux avec un faux serveur, écrans vus
dans le simulateur. Jamais essayé avec le vrai serveur ni sur un vrai iPhone.

- `PhonePacks.kt` : le catalogue signé, le plan et l'installation d'Android (`DataPackPlan`, `DataPackTransaction`). Les packs
  viennent avec chaque carte demandée, en Wi-Fi seulement ; en données mobiles si l'utilisateur l'accepte avec leur taille,
  ou s'il appuie sur « Reprendre ». Une coupure reprend où elle s'est arrêtée ; un pack supprimé ne revient pas tout seul.
- « Importer un fichier de pack » : les refus d'Android (`PackImport`), plus ancien, même date, abîmé, couche sans son pack ou
  d'une autre génération, version trop récente. Règles testées sous Linux.
- `VoltPacks.swift` : réseau, clés publiques d'Android (`assets/volt/data-keys`), accès du testeur envoyé au seul serveur de
  VoltNav. Une app mise de côté s'arrête après quelques dizaines de secondes et reprend à son retour.
- « Cartes autour de vous » annonce la taille avec la recherche, l'état de chaque région et l'avancement ; Réglages >
  Cartes > « Recherche hors ligne » liste les packs, les coupe ou les supprime.
- L'index national des communes est dans l'app, comme dans l'APK.
- Différences avec Android : pas de recherche en ligne (aucun service ouvert sur Android non plus), et une nouvelle version
  des cartes ne vient pas du catalogue (seules les versions de test d'Android le font).

Zones à éviter (après la fusion de la PR 88) : règles communes testées sous Linux, écrans à compiler et à voir dans le
simulateur.

- `PhoneAvoids.kt` écrit le même fichier qu'Android (`volt_avoid_areas.json`, [AVOID_AREAS.md](AVOID_AREAS.md)), lu par le
  moteur à chaque calcul. `Core/Volt/VoltAvoids.swift` le donne aux écrans.
- Réglages, « Itinéraire » : la liste des zones, à désactiver, assouplir, supprimer puis remettre, et l'ajout autour du
  centre de la carte. Fiche d'un lieu : « Éviter ce secteur », 1 km, absent pendant le guidage.
- Options du trajet en voiture et CarPlay : petites routes, Paris et grandes villes, comptés dans la pastille.
- Un changement recalcule l'itinéraire en préparation au retour sur la carte, jamais celui qui est suivi, sauf depuis les
  options de CarPlay, comme pour les péages. Une zone interdite traversée faute d'autre route est dite une fois par
  destination, sur l'iPhone seulement.

Suivi d'une recharge et questions sur le niveau : règles communes testées sous Linux, écrans à compiler et à voir dans le
simulateur. Jamais essayé à une vraie borne.

- `PhoneCharge.kt` tient la recharge avec les règles d'Android (`libs/ev`) : niveau estimé avec sa marge, jamais présenté
  comme mesuré, départ repéré par la position, recharge retrouvée après une fermeture de l'app. `VoltCharge.swift` la
  donne aux écrans.
- L'écran s'ouvre par le bouton du guidage à la borne prévue, par la rangée du véhicule à l'accueil pendant une recharge,
  par « Mes véhicules » et à la reprise d'un trajet interrompu en charge.
- Au départ, le niveau est confirmé et le reste du trajet recalculé. Les arrêts ne changent qu'avec l'accord du
  conducteur ; ce choix n'est pas proposé pendant un guidage dans CarPlay.
- Après un arrêt, une seule question sur le niveau, dans la voiture quand CarPlay guide, sinon sur l'iPhone.
- CarPlay propose aussi de démarrer la recharge prévue, avec la puissance et l'objectif du plan.
- Différence avec Android : le coût d'une recharge n'est pas enregistré.

Recharge proposée en roulant : mêmes réserves, et jamais essayée sur la route.

- `PhoneEnRoute.kt` surveille l'arrivée avec `ChargeWatch` et cherche une borne avec `EnRouteChargePlanner`, comme Android :
  rien tant que l'arrivée tient, une seule phrase dite, et « Continuer » respecté tant que rien n'empire.
- La question s'affiche dans le panneau du guidage et, dans CarPlay, en alerte. « Ajouter l'arrêt » garde le guidage en
  cours jusqu'à ce que l'itinéraire passant par la borne soit prêt (`AddVoltStopWhileFollowing`, déjà commun).
- Recharge à destination et retour (`PhoneStay.kt` sur `DestinationCharge`, `StayView.swift`) : « Pouvez-vous recharger sur
  place ? » n'est demandé que si la réponse change les recharges du trajet ; Domicile et Travail le disent une fois pour
  toutes, avec leur puissance. Les réponses restent sur l'iPhone. En roulant, un retour qui n'est plus couvert est dit une
  fois, et après une recharge le nouveau calcul en tient compte.
- Voiture à réservoir : la même question pour le plein (`PhoneEnRouteFuel.kt`, `RefuelWatch` et `RefuelAdvisor` communs),
  à l'approche de la réserve ou de la dernière station utile. Après une station prévue, « Avez-vous fait le plein ? » : rien
  n'est proposé avant la réponse. Sans fichier de prix, seul un vrai risque est dit, sans station inventée.

Voiture seulement (27/12, comme Android) : à compiler et à voir dans le simulateur.

- Retirés : à pied, à vélo, en transports et à vol d'oiseau, l'enregistrement d'une trace (menu et guidage), les calques
  métro, plein air, randonnée et vélo. Un lien ou une trace enregistrée à pied ouvre un trajet en voiture. CarPlay ne
  proposait que la voiture.
- `Core/Volt/VoltCarOnly.swift` éteint au démarrage un mode ou un calque resté actif et enregistre une trace en cours,
  sans rien effacer. Les traces et les lieux enregistrés restent, le moteur et les données de carte ne changent pas.
- Le bouton des calques n'apparaît que si un fond satellite est réglé. Le texte de la demande de position ne parle plus
  d'enregistrer un trajet.
- Si une fusion d'Organic Maps ramène ces entrées, les retirer de nouveau.

## 7 ter. Premier démarrage et profil : ce qu'iOS impose (22/12/2026)

Le parcours, ses étapes et sa reprise sont une logique commune avec Android (`libs/ev`, fil Application) ; l'iPhone n'écrit
que les écrans (écrits le 26/12, §7 quater, étape 5). Règles lues le 22/12 dans les
[App Review Guidelines](https://developer.apple.com/app-store/review/guidelines/) (5.1.1, 5.1.2, 4.8) et la page
[suppression de compte](https://developer.apple.com/support/offering-account-deletion-in-your-app/) :

- naviguer sans compte ni donnée personnelle ; aucune fonction soumise à la télémétrie ou à la localisation ;
- **supprimer le compte depuis l'app**, facile à trouver. Un e-mail à envoyer ne suffit pas ; une page web convient si l'app
  ouvre directement celle où la suppression se termine. Un compte créé automatiquement doit aussi pouvoir l'être. Annoncer
  le délai et confirmer la fin ; une simple désactivation est refusée ;
- consentement avant toute donnée d'usage, même anonyme, et retrait facile ; lien vers la politique dans l'app ;
- une connexion par Google ou Facebook obligerait à proposer un service équivalent respectueux de la vie privée. Notre
  propre système de compte n'y oblige pas : ne pas en ajouter ;
- refus de la localisation : proposer le choix manuel de la région.

Choix proposés : le secret du profil dans le trousseau (Keychain), qui survit en pratique à une désinstallation ;
`installation_id` hors du trousseau, pour rester propre à chaque installation ; ni identifiant publicitaire ni pistage.
La fiche App Store devra déclarer ces données comme liées à l'utilisateur dès que des trajets sont rattachés à un pseudo.
`PrivacyInfo.xcprivacy` déclare ce que les testeurs envoient (pseudo, e-mail, signalement, lieu et capture s'ils les
joignent), sans pistage : à reprendre dans la fiche.

## 8. Ce que Guillaume devra faire

| Quand | Action | Coût |
|---|---|---|
| Après une app qui démarre dans le simulateur | Inscrire la SASU Hexoria au programme Apple Developer | 99 USD par an |
| Ensuite | Créer la clé App Store Connect et la déposer dans GitHub | 0 € |
| Le jour de l'inscription | Demander l'autorisation CarPlay, avec les captures (§6) | 0 € |

Apple demande pour une société : compte Apple avec double authentification, dénomination légale, numéro D-U-N-S (gratuit
dans la plupart des pays), site public et adresse e-mail au domaine de la société, pouvoir d'engager la société.

Sources (22/12/2026) : [machines GitHub](https://docs.github.com/en/actions/reference/runners/github-hosted-runners),
[inscription Apple](https://developer.apple.com/support/enrollment/),
[TestFlight](https://developer.apple.com/help/app-store-connect/test-a-beta-version/overview-of-testflight/),
[CarPlay](https://developer.apple.com/carplay/), [Vgate iCar Pro](https://www.vgatemall.com/products-detail/i-9/).
