# Alpha 6 : état des lieux et plan (22/12/2026 soir)

Cahier de Guillaume du 22/12 (programme testeurs, énergie, Android Auto, carte, iPhone). Ce document répond à la
section 2 (audit, référence Alpha 5, dépendances) ; le suivi au jour le jour est dans [`PROJECT_STATUS.md`](PROJECT_STATUS.md).
Rien n'y est présenté comme validé sur matériel réel sans essai de Guillaume.

## 1. Alpha 5 de référence (figée)

| | |
|---|---|
| Commit | `b458f0dd` sur `claude/project-thread-gm7j0x`, tag annoté `alpha-5-ref` (poussé le 22/12 avec l'accord de Guillaume) |
| APK S26 | `VoltNav-ALPHA5-b458f0dd-arm64-voltmaps.apk`, versionCode 30512151, SHA-256 `24d0738e87ceb750457c984a13f05e384396c899ad3165fe815998d483f93d35` |
| APK émulateur | x86_64, même versionCode, SHA-256 `8e25cdb476634b78cc41f75d47c012dd64a94ee3bea3a6c70ce8b32e56bac576` |
| Signature | clé debug publique héritée (empreinte certificat `96d62881…59f4`), identique depuis `2f03315d` : installation par-dessus possible |
| Variante | debug `fr.hexoria.volt.debug`, `-Pvolt.mapsBaseUrl=https://volt.hexoria.fr/` (cartes et packs VoltNav privés, identifiant testeur) |
| Cartes | France VoltNav 261220 sur le VPS (89 régions) ; le reste du monde redirigé vers le CDN Organic Maps 261110 |
| Places | q3g (q3f gelée = retour arrière) |
| Archive | `~/voltnav-nuit/alpha5-reference/` (APK, `.so` non strippés, SHA256SUMS, LISEZMOI) et `Documents\VoltNav\alpha5-reference\` sur le PC, empreintes revérifiées le 22/12 |
| Verdict 22/12 midi | GO installation diagnostic S26 ; GO sous conditions pour un essai personnel France + Belgique ; NO GO pour les proches tant que la distribution testeurs n'existe pas |

Tout correctif Alpha 5 ultérieur part de ce tag et se retrouve aussi dans l'Alpha 6. L'Alpha 6 continue sur la même
branche après le tag : la référence reste reconstructible à l'identique.

## 2. Audit (lu le 22/12, pas repris des anciens documents)

**Dépôt.** `main` = `89c4d363` (inchangée depuis l'Alpha 2). `upstream/master` entièrement contenu. 54 branches
distantes. La candidate a 703 commits d'avance sur `main` et empile 4 PR brouillon : 69 (`gm7j0x`) → 59 (`0rzviz`,
Alpha 4) → `integration/alpha-3` → `main`. Aucune fusion dans `main` sans accord de Guillaume.

| PR | Branche | Cible | État au 22/12 soir |
|---|---|---|---|
| 69 | `claude/project-thread-gm7j0x` | 59 | Candidate Alpha 5 (`b458f0dd`), puis Alpha 6 |
| 77 | `claude/project-thread-6xsel4` | 69 | Testeurs privés 5.1, prototype non déployé, base `f399f2ac` (4 commits de la candidate à reprendre) |
| 76 | `claude/project-thread-o5i3ww` | 69 | Places : pipeline et packs ; q3g déjà lue par l'app |
| 75 | `claude/project-thread-iq9uzf` | 69 | Site V4 (en ligne) |
| 71 | `claude/project-thread-q35t5s` | main | Site, première version |
| 70 | `claude/project-thread-ewlifn` | alpha-3 | Cartes et routage ; correctifs repris par lots dans la candidate (dernier : `40ede7ec`, `ea9b7ea7`) |
| 68 | `claude/project-thread-9kuf8b` | 59 | Image télémétrie, déployée |
| 59 | `claude/project-thread-0rzviz` | alpha-3 | Alpha 4, base de la 69 |
| 50 | `claude/project-thread-ex02pm` | alpha-3 | Trafic Bison Futé : licences signées et accès reçus le 22/12, branchement après l'Alpha 5 |

**Cartes.** 89 mwm France 261220 générés et validés au PC (17 zones + zone 18), publiés le 22/12 sur le VPS
(`countries.json` `b4e9299a…`), appliqués dans l'app uniquement via le catalogue signé (`d67b1a62`). Absentes : Guyane,
Nouvelle-Calédonie, Terres australes. `validate_france` : 107/108 trajets et un trajet de régression hors bornes (à
clore par Maps). Frontières : Belgique 12/12 identique à tout-OM ; Luxembourg, Allemagne, Suisse, Italie, Espagne non
mesurés. Retour arrière vers 261110 = publier une version plus récente (261223) ; jamais fait pour de vrai.

**Fonctionne (émulateur, cartes réelles, APK b458f0dd ou parents directs)** : téléchargement des cartes VoltNav avec
identifiant, reprise, fichier abîmé, suppression, redirection CDN sans fuite d'identifiant ; recherche (la ligne touchée
ouvre son lieu) ; import de packs (même date refusée, abîmé refusé) ; accès réel des bornes (Lille 24/24, Paris 13/13,
A16 3/3, A1 15/21, Royan avec « Accès à confirmer ») ; plantages Annecy et Royan corrigés.
**Sur téléphone/voiture** : trajets du 22/12 Boufflers → Abbeville et Abbeville → Le Ponchel (S26, e-208, OBD2, AA) ;
routage naturel apprécié par Guillaume ; énergie : arrivée réelle 40,8 % pour 40,9 % prévus, mais estimation montée à
44,1 % en route (voir §4).

**Régressions / défauts ouverts** : estimation d'arrivée qui varie en route (P0 énergie) ; sauts du véhicule et
saccades de caméra (P0 carte) ; recherche vocale Android Auto (P0 AA) ; première vérification d'accès 3,0-3,5 s ;
« 1 regions » ; fiche d'un lieu pack seul sans adresse ; message d'import « Not a VoltNav pack » imprécis ; mot de
passe faux et stockage plein non testés ; 44 s entre itinéraire et demande d'accès sur Lille (cause inconnue).

**Dette** : APK de test signées avec la clé debug publique (aucune distribution Play possible ainsi) ; identifiant
testeur unique partagé ; identifiants stockés en préférences simples (Keystore à faire) ; scénarios Maestro 9/11 à libellés périmés ; PROJECT_STATUS.md resté à la 4.5.3 jusqu'au 22/12 soir.

## 3. Organisation permanente (neuf fils, validée le 22/12) et dépendances

Chaque fil est responsable de son domaine, y compris après l'Alpha 6, et parle directement aux autres fils quand
leurs travaux se croisent. Ce tableau est le suivi unique des dépendances ; le fil « Assembler et livrer l'app
Android » le tient à jour et assemble **une seule version Android consolidée par campagne de validation**.

| Fil | Domaine | Priorité Alpha 6 | Dépend de | Fournit à |
|---|---|---|---|---|
| Assembler et livrer l'app Android | intégration, APK, PC, VPS, file émulateur, suivi | P0 | tous | une APK par campagne |
| Préparer les testeurs et Google Play | cahier §3-4 : distribution, inscription, télémétrie multi-utilisateur | P0 | Alpha 5 de référence ; **Guillaume** : clé d'envoi Play, console, invitations | testeurs, retours |
| Optimiser consommation, autonomie et énergie | §5-8 + toutes motorisations (§3 bis) | P0 (5), P1 (6-8) | télémétrie des essais (transmise le 22/12) | moteur énergie commun `libs/ev` |
| Améliorer Android Auto et la voix | §9 | P0 | essai voiture de Guillaume | `libs/car` (PR 79 en file) |
| Rendre la carte fluide et moderne | §10-11 | P0 (saccades), P1 (refonte) | — | `drape`, caméra, maquettes avant intégration |
| Créer l'app iPhone et CarPlay | §12-13 | P0 (1re compilation) | GitHub Actions (activé par Guillaume) ; **Guillaume** : compte Apple, Mac distant (dépense) | décision d'architecture, Alpha iPhone |
| Produire les cartes et les itinéraires | cartes, routage | continu | — | correctifs moteur, frontières, retour 261223 |
| Améliorer la recherche de lieux et d'adresses | Places, recherche | continu | — | q3h (Alpha 6), transaction d'installation des packs, banc de bout en bout |
| Gérer le site web officiel | site | procédure de suppression des données sans l'app | Testeurs | page de demande |

Principes (Guillaume, 22/12) : un seul moteur énergétique Android/iOS à terme (`libs/ev`) ; une seule infrastructure
cartes et recherche, mêmes packs de données sur Android et iPhone (SQLite, aucun format propre à Apple) ; logique
métier commune téléphone / Android Auto / CarPlay ; une seule infrastructure de télémétrie et de testeurs ; pas de
nouveau chantier sans nécessité démontrée.

En cours entre fils (22/12 soir) :

| Travail | Qui | Vers | État |
|---|---|---|---|
| Recherche dictée AA (un seul micro, celui d'AA), écran Véhicule et batterie, rien de batterie pour un thermique | Android Auto | Application | f29221f3 (PR 79, remplace 7d1b4ad6 ; contient gm7j0x et énergie 282c6573, C++ compris, à recompiler), JVM vert ; micro VoltNav = essai de l'Aide en debug seulement, `RECORD_AUDIO` absent des APK publiques ; protocole DHU 10 étapes (9 : couper et reconnecter en guidage ; 10 : diesel) (`ANDROID_AUTO.md` § Alpha 6), étape 7 sur APK release |
| Recharge proposée, charge à destination, confirmation du niveau ; consommation, litres, coût, stations (thermique) | Énergie | Android Auto (affichage seul) | à faire |
| Couche OSM d'un autre lot refusée quand `meta.build` manque (q3g) | Application | — | fait (version + date de source) |
| Installation atomique cœur + couche (espace, journal, `.prev`, reprise au démarrage) | Recherche (libs/ev) puis Application (branchement) | Application | fait : `DataPackTransaction` 575687fb (8 tests), branché e29dae17 (téléchargements groupés par cœur, reprise avant le premier chargement natif, échange sous le verrou de `VoltPlacesStore`) ; import manuel encore fichier par fichier ; non essayé à l'émulateur |
| Intégrité des cartes 261220 (`check_release.py`, ewlifn 94e53b4d) sur le vrai dossier publié | Cartes → Application (PC) | Cartes | lancé sur le PC le 22/12 soir |
| Même règle de régions voisines pour cartes et packs (proposition 50 km en Wi-Fi) | Cartes + Recherche | Testeurs (décision produit) | proposé |
| Prix des carburants | Recherche → Énergie | Application | remplacé par l'infrastructure automatisée (§3 ter) |
| Règle cœur/couche aussi en C++ (`PlacesIndex::LoadDirectory`) | Recherche | iPhone | fait 3398cc96 (+ test corrigé 2e commit : `VoltPlaces_TownNamedAsTypedGoesFirst` abandonnait en Debug, test seulement) |
| Type du résultat choisi pour les compteurs de qualité (`SearchQualityMeter.chosen`) | Testeurs | Application | sur la branche testeurs (PR 77), branché quand la liste unique expose la source de la ligne |
| Profil économique selon la motorisation | Cartes ↔ Énergie | — | interface en cours |
| Suppression des données personnelles et de télémétrie : écran Confidentialité de l'app + procédure sur volt.hexoria.fr sans l'app ; durées réelles et réponses du formulaire Sécurité des données Play | Testeurs (pilote) + Site + Application (relevé serveur) | Guillaume (commande root lecture seule pour journaux Caddy/Docker, sauvegardes IONOS) | serveur : rétention 30 j en service, purge horaire, `DELETE /v1/me/data` existant ; journaux d'accès, journaux Docker et sauvegardes non vérifiés |
| Banc de recherche de bout en bout (saisie → affichage) | Recherche (corpus) + Application (`volt_search_bench`, émulateur 2 cœurs) | testeurs | à faire |
| SQLite dans le projet Xcode | iPhone + Recherche | — | à faire |
| App iPhone (PR 78, `claude/project-thread-t1ioev`, base b458f0dd) : workflow de compilation, mêmes packs SQLite qu'Android, identité `fr.hexoria.volt` | iPhone | GitHub Actions (Guillaume) | développé, **jamais compilé sur Mac** ; 885 tests `libs/ev` en natif sous Linux ; touche peu Android (`ObdTransport.kt` extrait, 3 tests `libs/ev`) |
| Règle « pas de couche OSM sans son cœur du même lot » commune | Application | iPhone | décision déjà dans `libs/ev` (`PackLayers.problem` + `identity`, 70558335) ; seule la lecture de `meta` reste côté plateforme |
| Un résultat énergie unique par motorisation, lu par téléphone, AA, iPhone, CarPlay | Énergie | Application, AA, iPhone | à faire |
| Contrat d'inscription et de télémétrie | Testeurs | iPhone | repris tel quel par iOS |

Points de couplage à surveiller :

1. **Testeurs ↔ signature.** Google Play exige une clé d'envoi et Play App Signing ; un changement de clé ou de nom de
   paquet empêche l'installation par-dessus l'APK debug actuelle. Le fil testeurs prépare, Guillaume crée la clé en sa
   présence ; aucune rotation sans son accord.
2. **Batterie ↔ iPhone.** Le moteur d'énergie reste dans `libs/ev` (Kotlin pur) : un correctif n'est fait qu'une fois.
3. **Carte ↔ Android Auto.** Le rendu de la carte AA passe par le même `drape` : toute modification de la caméra se
   rejoue aussi sur AA (émulateur DHU) avant livraison.
4. **Batterie ↔ télémétrie.** Les nouveaux champs de télémétrie s'ajoutent sans modifier ni interrompre les existants.

## 3 bis. Véhicules thermiques et hybrides dans l'Alpha 6 (Guillaume, 22/12 18h47)

Périmètre Alpha 6, pas une évolution future : électrique, essence, diesel, hybride, hybride rechargeable, GPL et E85
quand les données existent. Pilote : « Optimiser consommation, autonomie et énergie ». La distribution de l'Alpha 5
aux premiers testeurs n'attend pas cette extension. Une fonction qui ne peut pas être validée est désactivée
explicitement plutôt que de montrer une estimation trompeuse.

**Existe déjà (lu le 22/12, à réutiliser, pas à refaire)** : `Powertrain` (électrique, thermique, `HYBRID`,
`PLUG_IN_HYBRID`), `FuelType` (noms du flux « Prix des carburants »), `FuelSpec` dans le garage ; coût d'un trajet en
carburant à partir d'une consommation L/100 km renseignée (`TripCostEngine.fuel`, coût inconnu si consommation
inconnue) ; prix du litre dans les tarifs ; stations-service dans les packs Places (flux carburants : prix datés,
services). Il n'existe pas de modèle de consommation thermique physique, ni d'interface adaptée à la motorisation.

| Travail | Fil | Dépend de | Règle |
|---|---|---|---|
| Séparer dans `libs/ev` les données physiques communes (profil de route, dénivelé, vitesses, météo, masse, aéro, roulement, ralentissements) des modèles par motorisation ; modèle thermique (rendement, ralenti, démarrage à froid, clim, température, urbain/route/autoroute) ; hybride (récupération, ville) sans caractéristiques inventées ; apprentissage par véhicule sans mélange | Énergie | — | jamais de conversion kWh → litres ; fonctionne sans OBD2 |
| Garage : motorisation, carburant, consommation réelle, réservoir, niveau, prix du litre ; préremplissage catalogue corrigeable ; avancé facultatif | Énergie (modèle), Testeurs (premier lancement) | modèle | aucune configuration avancée imposée |
| Itinéraires : reclasser d'abord les candidats existants avec le modèle détaillé (temps, distance, consommation, coût, péages, confort) ; étudier `volt_weighting.cpp` ensuite seulement | Énergie + Cartes et itinéraires | modèle ; métriques par candidat exposées par Maps | routage naturel préservé : pas de petites routes pour quelques centimes |
| Stations compatibles avec le carburant, prix, détour, autonomie ; alerte de ravitaillement si le niveau est connu | Recherche (données prix datés) + Énergie (autonomie) | packs Places | prix toujours datés, jamais présentés comme actuels sans date |
| OBD2 : PID standard du service 01 (niveau, débit carburant, débit d'air, température moteur, vitesse) avec source citée dans `OBD2.md` ; détection des PID réellement supportés | Énergie | — | lecture seule, `Elm327.isAllowed` jamais élargi ; mesuré / estimé / saisi toujours distingués |
| Interface adaptée : plus de batterie ni de puissance de recharge pour un thermique ; consommation, litres, coût, autonomie si connue, stations | Énergie (contenu) + Application (téléphone) + Android Auto + iPhone/CarPlay | modèle | même logique métier sur les trois écrans |
| Télémétrie : champs carburant ajoutés sans toucher aux existants | Testeurs + Énergie | — | télémétrie existante intouchée |
| Scénarios essence, diesel, hybride, électrique × urbain, rural, autoroute, vallonné ; non-régression du moteur électrique (rejeu des trajets réels) | Énergie (JVM) + Application (campagne) | modèle | dans la campagne globale Alpha 6 |

## 3 ter. Indépendance d'Organic Maps, relief, confidentialité, prix des carburants (22/12 soir)

**Distribution Google Play bloquée jusqu'à la conformité complète** (Guillaume, 22/12 19h07). Les tests internes
français n'attendent ni l'Europe ni le relief.

| Travail | Fil | État |
|---|---|---|
| Aucun serveur Organic Maps dans les builds VoltNav : listes de serveurs filtrées (y compris `meta.json`), pas de redirection suivie, Release/Playtest refusés sans `volt.mapsBaseUrl`, contrôle `tools/volt/independence/` | Application | fait c9ec27da (tests C++/JVM, rien à l'émulateur) ; capture réseau à la prochaine campagne : zéro requête vers `*.organicmaps.app` / `omaps.app` |
| Catalogue sans les 1 072 régions de repli (arbre = ce que nous hébergeons) | Cartes | fait : version 261223 France seule (89 régions 261220 + nos World), `countries.json` 5550cd36…, préparée sur le PC (validate 0 problème, banc 13/13, `check_release` OK) ; dépôt VPS sans activation et accès sans mot de passe à `/maps/261223/` en attente de l'accord de Guillaume |
| World.mwm / WorldCoasts.mwm à nous, étude `packed_polygons.bin`, inventaire et licences des binaires hérités (polices, icônes, symboles, sons, classificateur) | Cartes (cartes), Application (ressources de l'APK) | fait pour la variante Play (`data/volt-france/`, PR 85) ; licences validées par Cartes (`INDEPENDANCE_CARTO.md` §1 et §4) ; `twm_grid.json` retiré |
| Contrôle automatique avant chaque livraison Android et iOS : fichiers embarqués, licences, dépendances réseau | Testeurs (`play_bundle.py`, AAB) + Application (sources) + iPhone | fait : AAB googlePlaytest 30512389 sans autre refus que la signature ; APK x86_64 vérifiée sur le PC ; **essai émulateur non fait** (signature d'essai en attente) |
| Relief indépendant : IGN pour la France, meilleure source nationale par pays, puis Copernicus/SRTM ; contrôles de précision | Cartes + Carte et rendu 3D | à faire ; en attendant, courbes de niveau et ombrage masqués (affichage seulement, le routage et l'énergie lisent les altitudes des cartes) |
| Partage de liens `omaps.app`, liens de don et d'affiliation hérités | Application | à remplacer par volt.hexoria.fr |
| Chaîne cartographique industrialisée (sources, reprise, publication, versions, dernière génération gardée, VPS possible), puis Belgique + Luxembourg, frontières et énergie entre pays | Cartes ; file PC/VPS par Application | à faire ; France 261220 non régénérée |
| Mise à jour des cartes indépendante de l'app, dernière génération fonctionnelle conservée ; nouveaux pays sans nouvelle version (format commun `docs/volt/MAPS_INFRA.md`) | Application + Cartes | catalogue signé en place en debug (`ApplyVerifiedCountries`) ; à faire : builds Play qui lisent `/play/catalog.json`, paire `countries.json` + `packed_polygons.bin` vérifiée par SHA-256 (patch C++ par Cartes), prune keep ≥ 2 sur le VPS ; pas nécessaire au premier test interne |
| Télémétrie volontaire pour toute installation (Play compris) : standard / testeur volontaire / testeur désactivé ; mise à jour privée coupée pour Play ; quitter le programme, supprimer ses données | Testeurs (pilote) + Application (app) + Site (page) | à faire ; page de suppression en brouillon, non publiée |
| Serveur : effacement définitif de la base, purge des identifiants d'appareil, anciennes copies de la base, durée des sauvegardes, limite des journaux Docker ; restauration sans retour des données supprimées | Application (commande root fournie à Guillaume) + Testeurs | à faire ; aucune donnée d'autres projets touchée, `mana-metric-caddy-1` intouché |
| Adresse de contact unique `contact@hexoria.fr` (existante ; aussi RGPD et suppression), plus aucune autre adresse | Site (site) + Application (app, docs) + iPhone + Testeurs (fiches stores) | app et docs faits ; site par le fil site |
| Prix des carburants : collecte automatique côté serveur (horaire si la source le permet), même données Android/iOS, cache hors ligne, date affichée, prix anciens signalés, filtre par carburant, coût du détour, jamais de prix nul par défaut, extensible à l'Europe | Recherche (outil) + Énergie (détour, coût) + Application (app, mise en service serveur) | à faire ; aucun fichier statique déposé |
| Banc recherche de bout en bout : p50/p95/p99, mémoire, annulation des recherches obsolètes | Recherche + Application | à lancer, dans la campagne commune |
| Service public des cartes (sans compte, limites 429, reprise, suivi agrégé de la bande passante) | Application | préparé et testé en conteneur (`tools/volt/maps_server`, 4a34f231) ; **non ouvert** avant validation des licences |
| Android Vitals : symboles natifs, fichier R8, lien crash → version et commit, ANR, batterie ; étude de l'API Play Developer Reporting ; limites des canaux de test | Testeurs (pilote) + Application (registre des livraisons) | `build_apk.sh` garde pour chaque APK la `.so` non dépouillée, le fichier R8 s'il existe et `<apk>.symbols.json` (commit, Build ID, SHA-256) ; `ndk.debugSymbolLevel full` déjà actif pour l'AAB ; aucun SDK tiers ; télémétrie métier inchangée |
| Fluidité de la carte (60 images/s en suivi), numéros de maison, puis style et 3D (PR 80, tête 60ae6af9) | Carte | en file émulateur + DHU (protocole 6 points, `reviews/CARTE_ALPHA6.md`) ; chaleur à 60 i/s jugée en voiture seulement ; champ « images/s » à ajouter à la télémétrie avec Testeurs ; relief : encodeur .twm par le fil Carte avec les altitudes du fil Cartes |
| Premier démarrage (5 écrans : profil, véhicule, cartes, testeurs, prêt ; reprise après fermeture ; clair/sombre ; Android et iOS) | Application (pilote, écrans) + Testeurs (profil, identifiants `user_id`/`installation_id`/`vehicle_id`/`trip_id`/`session_id`, consentement distinct, suppression authentifiée) + Énergie (catalogue véhicules, étude API immatriculation) + Cartes (régions voisines) + iPhone | maquettes https://claude.ai/artifact/GPa8Eo1Zcr5WUfobuo1Bze ; étapes communes `ev/onboarding/FirstRun.kt` (675bbb9a) ; profil `ev/testers` + `IDENTITY.md` (6xsel4) ; ne retarde pas le premier test interne |
| Bison Futé B et C exploités (relais VPS, fichier national normalisé sans position, carte, itinéraire, AA, iOS ; trafic en parallèle sans changer le guidage, puis routage dynamique après essais) | Application (inventaire, relais, surveillance, lecture `libs/ev`) + Cartes (graphe, calcul parallèle, comparaison en direct) + Carte (couche) + AA + iPhone + Énergie | inventaire réel en cours sur le PC ; aucune archive d'événement (licence), attribution producteur + heure, règles anti-détour de traffic.md ; identifiants seulement sur le PC (DPAPI) et, avec accord, sur le VPS |

## 4. Télémétrie des essais du 22/12 (transmise au chantier batterie)

Exports privés `/mnt/project-files/alpha6/telemetrie-essais-22dec/` (traces GPS : jamais dans le dépôt). Boufflers →
Abbeville : 52,3 → 40,8 % mesurés OBD2, 25,9 km, 36 min, prévu au départ 40,9 %. L'arrivée affichée monte à 44,1 % à
5,8 min (rapport en trajet 0,75 : 0,30 kWh observés contre 0,58 prévus, 23,2 km restants), revient à 41-42 % vers 9 min.
Le rapport en trajet est appliqué tôt, sur peu de kilomètres : cela va dans le sens de l'hypothèse de Guillaume (début
sur routes à 80 km/h extrapolé), à confirmer par le chantier batterie avant tout correctif.

## 5. File commune des essais émulateur (PC de Guillaume)

Les fils ne lancent pas l'émulateur eux-mêmes : ils m'envoient un commit et un protocole court. Je regroupe, compile
une APK x86_64 unique et passe la campagne en une fois.

| Ordre | Contenu | Condition |
|---|---|---|
| 1 | Alpha 5 : mot de passe faux, stockage plein | sur `alpha-5-ref`, avant toute remise aux testeurs |
| 2 | Premier lot Alpha 6 (version consolidée sans fichiers Organic Maps, aussi en googlePlaytest : premier lancement R8, préalable au premier envoi Play) : carte PR 80 lot 1 (860c6c92, 15d1c825, 58bb12b1), AA f29221f3 (PR 79, base de la version consolidée car elle contient gm7j0x + énergie ; protocole `ANDROID_AUTO.md` § Alpha 6, DHU), installation atomique des packs, recherche de bout en bout (2 cœurs), puis énergie et caméra dès qu'ils ont un correctif ; trafic national (bandeau avec producteur et heure, événement non confirmé, prévu, périmé hors réseau ; voiture DHU étape 11 « sens non vérifié »), prix carburants (import, ancienneté hors ligne, prix ancien, rupture), profil testeur (inscription, un niveau, effacement de la télémétrie seule, Supprimer mes données), scénarios essence/diesel/hybride/électrique et rejeu électrique de non-régression quand le modèle thermique est en JVM vert | quand au moins deux chantiers ont un correctif testé en JVM/C++ |
| 3 | Testeurs : inscription et mise à jour | après accord de Guillaume sur la clé et la console |

Règles : pas de compilation et d'émulateur en même temps sur le PC ; une campagne = un compte rendu horodaté dans
`~/voltnav-nuit/campagne-alpha6/` ; une compilation ou un essai émulateur n'est jamais présenté comme un essai réel.

## 6. Ce que Guillaume doit faire (rien d'urgent ce soir)

- Google Play : créer la clé d'envoi en sa présence et ouvrir le test interne (fil testeurs prépare les étapes).
- iPhone : compte Apple Developer et Mac distant = dépense, à décider (fil iPhone chiffrera).
- VPS : commande de dimensionnement en lecture seule (root) demandée par le fil testeurs.
