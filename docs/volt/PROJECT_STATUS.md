# État du projet VoltNav

> **État à jour au 29/12/2026 : [CAHIER_DES_CHARGES_6.2.md](CAHIER_DES_CHARGES_6.2.md).** Ce document s'arrête au 24/12/2026 (Alpha 6) et reste pour l'historique.

Document tenu à la main par le fil principal (« VoltNav : application, produit et infrastructure »). Mis à jour à chaque livraison. Dernière mise à jour : 24/12/2026 matin, version livrée `e4f7c0c1` : état détaillé, suite de la deuxième contre-expertise, campagne émulateur et défauts connus dans [`reviews/ALPHA6_ETAT_24DEC.md`](reviews/ALPHA6_ETAT_24DEC.md) (à lire en premier). Avant : 23/12/2026 soir, correctif Alpha 6 en cours (tête `71add8a4`) ; avant : 22/12/2026 soir, lancement de l'Alpha 6 (plan et audit : [`ALPHA6_PLAN.md`](ALPHA6_PLAN.md)). Les sections 0 à 7 plus bas datent d'avant le 22/12 et sont gardées comme historique ; la section « Convergence Alpha 6 » fait foi.

L'ancien tableau généré par `docs/volt/status/status.py` (Alpha 3) est désormais écrit dans `docs/volt/status/AVANCEMENT_GENERE.md`.

Niveaux de validation utilisés partout : **D** développé · **T** tests automatiques (JVM / Robolectric) · **S** simulé (données simulées) · **E** testé sur émulateur · **A** testé sur téléphone (S26 Ultra) · **V** validé en voiture · **AA** validé dans Android Auto.


## Convergence Alpha 6 (fait foi, mise à jour à chaque fusion)

Branche d'intégration unique : **`claude/project-thread-gm7j0x`** (PR 69, brouillon, jamais vers `main` sans accord). Tête : voir
`git log -1` de la branche. Plus de nouveau chantier sans accord de Guillaume (22/12) ; les chantiers engagés se terminent.

Niveaux, colonne par colonne : **Codé** · **Intégré** (dans gm7j0x) · **Compilé** (APK/AAB Android ou app iOS) · **Ordi**
(tests automatiques ou banc) · **Émul.** (émulateur, DHU pour Android Auto) · **Tél.** (S26) · **Voiture**. Une fonction
n'est jamais « validée » sur ses seuls tests automatiques.

### Point au 24/12 matin (remplace le point du 23/12 et les colonnes plus bas là où elles diffèrent)
- Version livrée : `e4f7c0c1` (CI verte). Bundle Google Play 30514048 non signé, contrôlé par `play_bundle.py`, et APK privée
  arm64 « VoltNav ». Empreintes, contenu et verdict d'usage : [`reviews/ALPHA6_ETAT_24DEC.md`](reviews/ALPHA6_ETAT_24DEC.md).
- Points de la deuxième contre-expertise : P0-A, P0-B et P0-C, pause, couverture par région, frontières obligatoires et alerte
  NAS sont corrigés dans le code (PR 126, 127 et 128, `53129159`, `338e434f`). La recharge après reprise n'a pas encore été
  vue sur émulateur.
- Émulateur : inscription, cartes et packs en une action, recherche et itinéraire en mode avion, borne la plus proche, et
  suppression, tous vus. Reprise : 6 cas sur 7 conformes ; le départ hors carte est corrigé par la PR 129 (`00ff816c`), à revoir.
- Serveur testeurs et site en ligne sur invitation, avec l'accord de Guillaume. Ni S26, ni voiture, ni Android Auto sur cette
  version.

### Point au 23/12 soir
- Campagne émulateur faite sur `636e5db0` (8/10 parcours, 0 plantage, mise à niveau depuis l'Alpha 5 sans perte), puis seconde
  APK `33efeabb` vérifiée sur émulateur (signalements avec consentement, sortie du programme, profil, garage vide).
- `7f3d5f15` installée et démarrée sur le S26 : **recherche en échec** (liste défilée vers le bas, classement). Correctifs
  intégrés : liste gardée en haut (`2c7ed375`), passe recherche Places 0013-0024 (`2d644b1a`), cadrage du trajet, reprise
  compacte et panneau de préparation compact (PR 106, `71add8a4`). Tests automatiques verts ; émulateur et S26 en cours.
- Android Auto : toujours ni DHU ni voiture sur l'Alpha 6.
- VPS : relais Bison Futé, cartes 261223, télémétrie et testeurs `dab0588d` en service ; rien d'ouvert au public côté
  testeurs. Journaux Docker de `voltnav-site` et `voltnav-updates` encore sans limite (recréation : accord de Guillaume).

| Chantier | Codé | Intégré | Compilé | Ordi | Émul. | Tél. | Voiture | Blocage / reste avant livraison |
|---|---|---|---|---|---|---|---|---|
| Énergie : jauge par voiture, autonomie, arrivée, recharge en route, destination et retour, itinéraire économique, catalogue 3 819 voitures | oui | oui (PR 83, 87, 90) | APK debug à refaire | oui ; rejeu e-208 sur 5 trajets | non | non | non | campagne ; trajets e-208 batterie froide et tiède ; OBD2 de bout en bout |
| Thermiques et hybrides : litres, réservoir, arrêts carburant, coût du détour, supermarchés, enseignes | oui | oui | APK debug à refaire | oui (OBD2 essence/diesel : simulateur seulement) | non | non | non | aucun vrai véhicule thermique essayé ; prix et enseignes servis par le VPS (non déployé) |
| Prix des carburants (collecte, format, cache, âge, enseignes OSM) | oui | oui (Places 0003-0007, 6287a902) | non | oui | non | non | — | collecte serveur horaire + enseignes hebdomadaires : accord de Guillaume |
| Trafic Bison Futé B + C + DIR : relais, fichier national, bandeau, carte, AA, sens | oui | oui | APK debug à refaire | oui (relais : flux ouvert réel 284 événements ; 10 tests) | non | non | non | relais **en service** sur le VPS depuis le 22/12 (accord écrit), contrôlé le 23/12 : sain, 3 sources ok ; droit de rediffusion en version publique à confirmer dans la licence signée ; calcul parallèle sur graphe (Cartes) engagé |
| Carte : fluidité 60 i/s, palettes, 3D, contexte, événements routiers, zoom sans saut | oui | oui (PR 80, 86) | JNI jamais compilé NDK avant la campagne | tests C++ et rendus sur PC | non | non | non | dernier lot (thèmes, caméra, densité) à venir ; 14 points `reviews/CARTE_ALPHA6.md` §9 ; chaleur et batterie au téléphone seulement |
| Android Auto : dictée micro AA, véhicule et batterie, carburant, questions, événements routiers, itinéraire gardé | oui | oui (PR 79, 81, 82) | non | JVM seulement | non (DHU à faire) | non | non | dictée validée seulement en voiture ; CAR_FUEL à retirer de la version Play |
| Testeurs, profil, télémétrie volontaire, corpus privé, 15 ans, suspension | oui | oui (PR 77, 85, 89) | AAB de contrôle seulement | oui (97 tests serveur) | non | non | — | service testeurs et télémétrie `dab0588d` **déployés et fermés** le 23/12 (accord écrit, 24/24 contrôles, route publique fermée) ; sauvegarde Restic dédiée vérifiée (restauration, rétention 12 j) ; ouverture sur invitation : accord de Guillaume |
| Premier démarrage (5 écrans) | étapes communes seulement | `ev/onboarding` | — | oui | — | — | — | écrans Android à écrire après retour de Guillaume sur les maquettes ; ne bloque pas le premier test interne. En attendant, l'écran d'inscription des testeurs s'ouvre une fois tout seul : jusqu'à 71add8a4, seulement dans la variante Google Play, donc jamais dans l'APK privée du S26 ; ensuite dans toutes les versions de test |
| Indépendance d'Organic Maps : serveurs, World/WorldCoasts/frontières à nous, relief retiré, licences | oui | oui (c9ec27da, PR 85, 2e51acff) | APK googlePlaytest x86_64 (PC) : contenu vérifié | `independence_check` OK | non | non | — | capture réseau de l'APK et de l'AAB réels ; liens `omaps.app`, OAuth OSM et Kayak dans `private.h` avant public |
| Cartes France seule 261223 (89 régions 261220 + nos World) | oui | `data/volt-france/` | — | validate 0 problème, banc 13/13, `check_release` OK | rendu non vu | non | — | **publiée** sur le VPS le 23/12, accès sans mot de passe limité à `/maps/261223/` et `/maps/LICENSE.txt` ; `current` reste 261220 ; nouveau `LICENSE.txt` (ewlifn) pas encore en place |
| Infrastructure cartes (pays sans nouvelle version, paire `countries.json` + frontières) | C++ (1ad268d1, corrigé NDK 8b5b3a82) | partiel | — | tests natifs | — | — | — | JNI, VoltDataManager, `/play/catalog.json` : après le premier test interne |
| Belgique, Luxembourg | non commencé | — | — | — | — | — | — | engagé par Cartes, hors première distribution |
| Recherche Places (packs, transaction, règle cœur/couche) | oui | oui (0001-0002) | Alpha 5 seulement | bancs | Alpha 5 seulement | — | — | banc de bout en bout R1-R6 + AVD à mesurer dans la campagne |
| iPhone | module commun + app | PR 78, 84 ; PR 88 ouverte | Release arm64 non signée (avant nos cartes) | 1 110 tests natifs (Linux) | jamais démarrée | non | — | compte Apple (dépense, Guillaume) ; ne bloque pas Android |
| Site et textes juridiques | oui | PR 75 ouverte | e2e 170/170 | — | — | — | — | politique en ligne fausse pour la version Play ; `/testeurs-confidentialite` et `/suppression-donnees` 404 ; mise en ligne avec le service testeurs (accord) ; Kbis/RNE |

### Ordre de fusion restant
1. Dernier lot du fil Carte (thèmes), dès son commit. 2. PR 75 site, après reprise de la tête gm7j0x (le site se déploie à part).
3. PR 88 iPhone en dernier (aucun effet Android). PR 76 (outils Places serveur) et PR 70 (outils cartes) : outils seulement,
rien dans l'APK, après la campagne. PR 50 (licences B/C), 59, 68, 71 : historiques ; 59 et 71 déjà contenus, 50 et 68 à
vérifier avant toute fermeture (aucune fermeture sans récupération).

### Accords écrits de Guillaume en attente
- Faits le 23/12 : dépôt 261223, relais Bison Futé, service testeurs et télémétrie (fermés).
- Restent : remplacement de `LICENSE.txt` des cartes ; recréation de `voltnav-site` et `voltnav-updates` avec limite de journaux ; ouverture du service testeurs et du site.
- Clé jetable sur le PC pour signer l'APK googlePlaytest d'essai (émulateur seulement, puis supprimée).
- Service testeurs + site à jour (même bascule), collecte des carburants, puis clé K2, signature et console Play.

### Campagne commune (après la dernière fusion, une seule APK)
APK debug arm64 + x86_64 et googlePlaytest x86_64 depuis la même tête, puis émulateur → DHU → S26 → voiture : scénarios de
`ALPHA6_PLAN.md` §5, `CARTE_ALPHA6.md` §9, `ANDROID_AUTO.md` « Protocole d'essai », 5 scénarios carburant (énergie),
6 vérifications prix/enseignes (Places), 6 points googlePlaytest et §7 bis (testeurs), capture réseau, banc recherche
R1-R6. Points connus : `VoltTelemetryTest.crashIsWrittenSynchronouslyWithBreadcrumbs` instable (1 échec sur 3, code de
télémétrie non modifié) ; lint : desugaring de `libs/ev`, `UpdateInstaller` (permission), RestrictedApi et autres
erreurs préexistantes ; contrôle natif NDK à ajouter avant fusion quand `libs/` change.

## État au 22/12 soir (Alpha 6)

**Référence Alpha 5 figée** : `b458f0dd`, APK arm64 `VoltNav-ALPHA5-b458f0dd-arm64-voltmaps.apk` (versionCode 30512151, SHA-256 `24d0738e…3d35`), x86_64 `8e25cdb4…c576`, clé debug publique `96d62881…59f4`. Archivée sur le PC ; tag `alpha-5-ref` poussé le 22/12. Scénarios Maestro Alpha 5 publiés (`baf9fe9b`…`754a4a9a`, vérifiés sans secret ni donnée personnelle). Les APK debug ne sont jamais publiées comme versions officielles. Verdict du 22/12 midi : GO diagnostic S26, GO sous conditions essai personnel France + Belgique, NO GO proches.

| Chantier | Existe | Développé (D/T) | Émulateur (E) | Réel (A/V/AA) | Blocage / action de Guillaume |
|---|---|---|---|---|---|
| Alpha 5 stable | `b458f0dd` | oui | C1-C10 sauf mot de passe faux et stockage plein ; Royan, Annecy, Lille sans plantage | trajets réels (S26, e-208, OBD2, AA) | — |
| Testeurs + télémétrie (3-4) | PR 77 prototype | prototype | non | non | clé d'envoi Play, console, invitations ; commande VPS lecture seule |
| Énergie (5) | `energy-2.1` | à faire | — | arrivée 40,8 % pour 40,9 % prévus ; pic affiché 44,1 % à 5,8 min | — |
| Recharge dynamique, destination, retour (6-7) | planificateur D1-D7 | à faire | — | — | — |
| Thermiques et hybrides (Alpha 6, ALPHA6_PLAN §3 bis) | garage (motorisation, carburant), coût L/100 renseigné | modèle à faire | — | — | — |
| Sans OBD2 (8) | saisie manuelle partielle | à faire | — | — | — |
| Android Auto (9) | écrans AA, voix | à faire | — | recherche vocale défaillante (Guillaume) | essai voiture |
| Carte (10-11) | rendu OM, caméra | à faire | — | sauts du véhicule (Guillaume) | — |
| iPhone (12-13) | `libs/ev` portable, étude PR 32 | PR 78 : workflow, packs SQLite, identité ; 885 tests `libs/ev` en natif Linux ; jamais compilé sur Mac | — | — | compte Apple, Mac distant (dépense) |
| Indépendance d'Organic Maps (ALPHA6_PLAN §3 ter) | CDN OM utilisé pour le relief et 1 072 régions | serveurs OM coupés dans les builds VoltNav (c9ec27da) | capture réseau à faire | — | Play bloqué jusqu'à conformité (décision du 22/12) |
| Cartes | 89 mwm 261220 sur le VPS, intégrité contrôlée le 22/12 (`check_release.py` rc=0) | oui | appliquées et téléchargées à l'émulateur | Belgique 12/12 au banc | LU/DE/CH/IT/ES non mesurés ; retour 261223 jamais publié |

Essais émulateur : file commune tenue par le fil principal ([`ALPHA6_PLAN.md`](ALPHA6_PLAN.md) §5). Une compilation ou un simulateur n'est jamais compté comme un essai réel.

## 0. Suivi global des trois chantiers

Chantiers permanents depuis le 20/12 : **Application** (fil principal, branche `claude/project-thread-gm7j0x`, PR 69),
**Maps** (cartes et routage, PR 70), **Places** (POI, branche du fil Places). Contrat commun des données :
[`DATA_CONTRACT.md`](DATA_CONTRACT.md). Une seule APK de référence, assemblée par Application.

| Chantier | Fait | Reste à intégrer | Blocages |
|---|---|---|---|
| Application (Alpha 5) | **D+T** (développé, tests automatiques) : garde-fou caméra NaN + `app_exit` (P0 plantage natif, **non validé en voiture**) ; chronologie de calcul d'itinéraire ; packs d'adresses BAN 80/62 dans la recherche native ; complément de recherche en ligne (éteint, sans service) ; niveau batterie daté de sa mesure ; accusés des rapports de plantage ; menu rapide 2 colonnes ; contrat commun des données ; catalogue v2 + gestionnaire de téléchargements (Range, doublons supprimés, carte de test en debug) ; vérification Ed25519 ; `make_catalog.py` + catalogue local ; déduplication local/en ligne ; réglages en 6 entrées ; écran télémétrie court + Avancé ; dates par type de données ; barre d'accueil réduite ; plan d'hébergement VPS et procédure de clé ; **planificateur D4, D7, D1, D3, D5** (6997a51d → ca4239b1, 1 137 tests `libs/ev`) ; décomposition de l'écart d'énergie du 20/12 (455200bb) ; bouton Arrêter du guidage à 3 choix (7f238cd4) ; **D1 par les accès routiers réels des bornes** (API du fil Maps sur un routeur à part, `StationAccess`, D+T, C++ compilé hors NDK, pas encore dans une APK). **Banc natif sur cartes réelles** (cloud, pas le S26) : recherche, 300 adresses BAN jamais vues, adresse exacte en tête 25 % sans pack → 98,3 % avec (93cd59b2) ; planificateur : Abbeville seulement (60 combinaisons identiques), les autres trajets demandent le PC. **Rien validé en voiture.** | Validation finale du planificateur sur cartes réelles (PC) : 5 anciens `ROUTE_FAILED`, avant/après Annecy, Royan, Paris, Beauvais, Amiens, détours dans les deux sens, surcoût de calcul, recharges inutiles ou marges excessives ; mesure de D1 par accès réels (journal `access`) ; packs Places ; clé publique « données » ; URL de catalogue par défaut (builds de test) ; campagne émulateur unique ; APK Alpha 5 | PC occupé par la génération des cartes jusqu'au 21/12 (rejeux, clé « données », déploiement VPS ensuite) ; quota de trafic IONOS à vérifier par Guillaume |
| Maps | Pilote France, correctifs générateur, routage (demi-tours) intégré dans la 4.5.2 ; zones 1 et 2 validées ; génération France complète en cours sur le PC (fin estimée 21/12 matin) ; publication signée `voltmaps_vps.py` (packs, catalogue, refus d'une génération incomplète, fb1eb054) ; `zones.json` (936ecd15) ; chaîne PC `data_key.sh` (DPAPI) + `publish.sh` ; comparaison au manifeste (`reviews/MAPS_DATA_CATALOG.md`) | Validation des cartes France 261220 ; World/WorldCoasts | PC occupé jusqu'au 21/12 (puis zone 18 : Seine-Saint-Denis + Saint-Nazaire) ; pas de section d'identifiants OSM dans le .mwm pour l'Alpha 5 ; Europe ≈ 25 Go/version et 100-120 h de génération (machine ou plusieurs nuits = décision) |
| Places | Pipeline `voltplaces` (Overture + SIRENE + carburants + liens IRVE + communes IGN ; couche OSM séparée ODbL avec horaires et La Poste) ; packs schéma 2 ; référence Alpha **q3g** (validée le 21/12, code Places 2a925446, `/mnt/project-files/places/2026-12-21-q3g/alpha/`, registre gardé ; q3f 9051abce gelée = retour arrière ; évolutions suivantes dans q3h) ; variantes alpha/commercial (sans AllThePlaces) ; index national des communes (dans l'APK) ; corpus holdout gelé 82,4/91,6/93,1 % (moteur Python), indépendant d'OSM 69,5/76,6/77,4 % | Packs France (4 lots, ~1 h 30 au PC) ; `pin`, `pin_check`, `entrances` livrés mais **non lus par l'app** ; attributions OSM/La Poste à vérifier à l'émulateur | DATAtourisme trouvé à 59 % ; écart app/Python surtout dû au banc (jugé comme Python : C++ 313/360 contre 302) ; faute de commune C++ 157/186 contre Python 178 |

### 0.1 Matrice Alpha 5 à six niveaux (nuit du 20 au 21/12)

D développé · T testé automatiquement (JVM/Robolectric/C++ ou banc sur cartes réelles dans le cloud) · I intégré
dans la branche de l'APK candidate · VV validé visuellement (émulateur ou capture Robolectric, noté R) · Tél validé
sur le S26 Ultra · Voit validé en voiture. Détail par fonction : [`reviews/ALPHA5_FINAL/FONCTIONNALITES.md`](reviews/ALPHA5_FINAL/FONCTIONNALITES.md).

| Chantier / bloc | D | T | I | VV | Tél | Voit |
|---|---|---|---|---|---|---|
| App : stabilité (garde-fou caméra, `app_exit`, accusés de plantage) | oui | oui | oui | non | non | non |
| App : recherche unifiée (BAN, Places, index national, instantanée, Eu/BK/McDo ; contre-expertise 20/12 soir : packs d'abord, 2e passe annulable, « quoi + commune », corpus final indépendant, voir reviews/ALPHA5_FINAL/CONTRE_EXPERTISE.md) | oui | oui + bancs 3/12/26 dép. (12 dép. à froid : pertinent p95 1 467 → 445 ms, objectifs pas atteints ; corpus final 288 → 284 en tête) | oui | R (écran de recherche, plantage corrigé c0d14e08) | non | — |
| App : données hors ligne (catalogue, manifestes, Ed25519, gestionnaire) | oui | oui | oui | non | non | — |
| App : interface (menu, réglages, accueil, arrêt du guidage) | oui | oui | oui | R | non | non |
| App : planificateur D1-D7, accès réels des bornes | oui | oui (JVM) ; C++ compilé, non exécuté | oui | non | non | non |
| App : énergie (décomposition, pas de correction arbitraire) | oui | oui | oui | — | non | non |
| Maps : cartes France 261220 | en génération | validation PC prête (`validate_france.sh`) | non (APK en 261110) | — | non | non |
| Maps : routage (demi-tours, patch 10de5f2a) | oui | oui | **oui** (fd3809bd, 4.5.3) | oui (4.5.3) | 4.5.3 | partiel (4.5.x) |
| Maps : accès aux lieux (`ComputeAccess`) | oui | corpus aléatoires 85 % | oui (a3878e9f) | non | non | non |
| Places : packs q3g 80/62 (q3f gelée) | oui | holdout 82,4 % (Python), 72,5 % (app, q3) | oui (lecture schéma 2) | non | non | non |
| Places : index national | oui | oui | oui (asset de l'APK) | non | non | — |

Aucune APK Alpha 5 n'existe encore : elle se construit au PC après la génération ([`DEMAIN.md`](reviews/ALPHA5_FINAL/DEMAIN.md)).

| Dépendance | De → vers | État |
|---|---|---|
| Contrat des données (catalogue, manifestes, identifiants) | Application → Maps, Places | Publié 74a116e0, Maps d'accord |
| `zones.json` | Maps → Application, Places | Fait (936ecd15), lu par `make_manifest.py` |
| Cartes France 261220 | Maps → Application (APK, bancs) | En génération ; l'APK garde 261110 en attendant |
| Packs lieux FR-80/FR-62 | Places → Application (recherche) | q3g référence (21/12, bancs C++ identiques à q3f), lu par l'app (schéma 2 + couche OSM) ; importé à la main tant que rien n'est hébergé |
| Correctifs moteur éprouvés | Maps → Application | Par message, intégrés par vagues |
| Serveur commun `/maps/` `/packs/` `/irve/` | Maps (publication) + Application (catalogue) | Accord de Guillaume le 20/12 ; outils prêts des deux côtés ; déploiement France après la génération |

Règle : aucun chantier n'attend un autre pour coder. Application lit les packs déposés à la main (`/mnt/project-files/`)
tant que rien n'est hébergé ; Places produit selon le contrat sans toucher au code de l'app ; Maps publie hors ligne.

## 1. Version Android de référence

| | |
|---|---|
| Version candidate | **Alpha 4.5.3** (précision énergétique) : commit `f13b164d` = `4510f5c6` + correctif de routage du fil Maps (profil intelligent : un demi-tour compte 120 s dans la borne de détour ; profil rapide inchangé ; 1 trajet changé sur 124, 0 sur 364 autres) + moteur `energy-2.1` (pertes de transmission à faible charge calées sur le WLTP officiel, rendement 0,89, chauffage e-208 « inconnu »), U × I e-208 toutes les 2 s avec incertitude, prévision en roulant fondée sur le niveau OBD2 fin, apprentissage versionné avec confiance et réinitialisation (Garage > Modifier), bandes sans double comptage, arrivée affichée stable, trajet de télémétrie clos garé près de l'arrivée, Energy lab « (SIMULATED) », baisse d'un niveau en demi-points comptée entre deux changements de niveau et distance restante précise pour l'énergie (la distance d'affichage du routeur est arrondie au km dès 10 km : l'arrivée remontait d'un coup à chaque km, vu à l'émulateur ; corrigé pour le téléphone, les alertes et Android Auto). arrivée comptée depuis le dernier changement du niveau (un niveau saisi gardé plusieurs km faisait monter l'arrivée de 18 à 26 % en 4 min ; un niveau OBD2 lu toutes les 10 s la faisait osciller d'un point), choix « Chauffage de l'habitacle » par véhicule dans Garage > Modifier (20/12 matin : la e-208 de Guillaume n'a pas de pompe à chaleur ; sans réponse, moyenne des deux cas). APK `VoltNav-ALPHA453-f13b164d-arm64.apk`, versionCode 30508868, SHA-256 `4a529c39883252f2ca6ba2f16529a9e7155be837936a0877a737fc9b34ef7f71` (be263ee6, campagne émulateur de la nuit, et versions intermédiaires dans `obsoletes/` ; f13b164d n'ajoute que le choix du chauffage, non repassé à l'émulateur), même certificat que la 4.5.2 (installable par-dessus), natif recompilé de zéro (Build ID `1ee1b41c…`, .so non strippé à côté de l'APK). Tests : 1460 JVM/Robolectric (ev + app + car) verts, ktlint/detekt verts, `release_guard verify-apk` OK. Campagne émulateur : voir §5. Rapport : `docs/volt/reviews/PRECISION_ENERGIE_453.md` ; essai : `docs/volt/TERRAIN_ALPHA453.md` |
| Retour arrière | **Alpha 4.5.2** : commit `4510f5c6` = `843edd66` + 2 correctifs d'énergie issus des trajets réels (altitudes des cartes chargées pour le calcul d'énergie des trajets en voiture, sans changer l'itinéraire choisi ; capacité OBD2 validée seulement si elle recoupe l'énergie mesurée V×I) ; `843edd66` = `36b94db2` + 2 correctifs de la campagne émulateur + client de mises à jour privées ; `36b94db2` = 4.5.1 `8f9910dc` (D2/D6) + reconnexion OBD2 (PR 73) + routage C++ du fil Maps (PR 70 `cca3b048`), branche `claude/project-thread-gm7j0x` (PR 69) |
| APK de référence | `VoltNav-ALPHA452-4510f5c6-arm64.apk`, versionCode 30507978, SHA-256 `3f936e34894db9a48a3c9c200d47688c6f5a113f644dfacd2af843dfad26a249` (fichiers du projet, `alpha45/integration/apk/` ; 843edd66 et 36b94db2 dans `obsoletes/`). Natif recompilé de zéro (changement C++ `routing_manager.cpp`) : `liborganicmaps.so` Build ID `25d8755d…`, version non strippée à côté de l'APK. Tests : 1431 JVM/Robolectric (ev + app + car) verts, 0 échec. `release_guard verify-apk` OK. Analyse énergie : `docs/volt/reviews/TERRAIN_ENERGIE_1.md` |
| Versions précédentes | 4.5.2 sans routage `b3cc9295` (vc 30507697, SHA-256 `5dc1bee5…cf36`) et 4.5.1 `8f9910dc` (vc 30507590) : rangées dans `obsoletes/`. Aucune pré-release GitHub publiée pour elles |
| Branche d'intégration | `claude/project-thread-gm7j0x` : toute correction finalisée y entre ; une seule APK de référence par version |
| main | Inchangée depuis l'Alpha 2. Aucune fusion dans main sans validation de Guillaume |

## 2. Fonctionnalités

### Terminées (D + T, en attente de terrain sauf mention)

| Domaine | Contenu | Niveau |
|---|---|---|
| Interface A3 hybride | Accueil, recherche, fiche lieu, préparation, comparaison, chronologie, guidage, recharge, garage, réglages, dialogues ; finition 4.5.1 + stabilisation | D T ; E partiel (campagnes Alpha 4) ; A sur 89449aa6 seulement |
| Routage C++ (fil Maps) | Demi-tours au bout des terre-pleins (120 s) et dans les brèches (40 s), fin du CHECK de directions_engine, 3 meilleurs candidats longue distance, détour borné du profil intelligent (non par défaut) | D T (routing_tests) ; banc bureau ; E et V à faire (Abbeville nord, trajet > 300 km) |
| Planificateur électrique | Arrêts, réserve souhaitée / stricte, choix Hesdin (deux boutons), D2 (détours revérifiés à chaque plan), D6 (tolérance 0,5 point) | D T ; banc moteur réel (420 combinaisons) |
| Énergie | Modèle energy-2.1 (4.5.3), profils e-208 2020 et Kona 48 kWh sourcés et calés sur le WLTP, météo MET Norway, apprentissage par véhicule avec confiance et réinitialisation, comparaison départ / arrivée (labo, debug) | D T ; rejoué sur 3 trajets réels (optimiste de 1,4 à 2,4 points) ; V à faire |
| OBD2 | Assistant 3 étapes, tableau de bord, décodeur e-208, lecture seule ; reconnexion automatique (4.5.2) | D T ; A partiel (Vgate 17/12) ; reconnexion : essai S26 à faire |
| Confidentialité Play | PR 72 : éditeur OSM retiré, HTTPS, config distante, météo facultative, politique dans Réglages | D T ; capture réseau réelle à faire |
| Télémétrie de test | Serveur VPS https://volt.hexoria.fr/telemetrie/, rapports de plantage | En service, bout en bout validé sur S26 le 18/12 ; contrôlée après la mise en ligne du site (19/12 14h06 UTC) ; premier envoi réel du S26 depuis la bascule à confirmer |
| Android Auto | Écrans existants, ligne d'étape, Domicile/Travail | D T ; AA réel à valider |

### Expérimentales

- Coloration énergétique du tracé : désactivée par défaut, inactive avec trafic.
- Laboratoires OBD2 et énergie : outils de développement (`VOLT_DEV_TOOLS`).

### Prévues

- Essais routiers de la 4.5.2 : protocole unique `docs/volt/TERRAIN_ALPHA452.md`.
- Mises à jour automatiques et signature privée : PR 74 intégrée dans cette branche (e4430c5d) ; client de mise à jour développé dans les APK de test seulement (vérification du manifeste signé, téléchargement repris, installation hors navigation, écran Réglages › Mises à jour) et outils serveur `update_manifest.py` / `sign_manifest.sh` testés de bout en bout avec des clés jetables (`docs/volt/UPDATES.md` §11). Rien essayé sur appareil, rien sur le VPS.
- Site officiel (PR 71) : **en ligne** depuis le 19/12 14h06 UTC (c351feed, conteneur `voltnav-site`), 12 contrôles sur 12 OK.
- Stratégies Rapide / Équilibré / Confort et optimisation par borne : Alpha 5, non commencé.

## 3. Branches et PR actives

| PR | Branche | Cible | Rôle | État |
|---|---|---|---|---|
| 69 | `claude/project-thread-gm7j0x` | `claude/project-thread-0rzviz` | **Intégration Alpha 4.5.x** | Brouillon, tête de référence |
| 73 | `claude/project-thread-vv12bs` | 69 | Reconnexion OBD2 | Intégrée dans la branche 69 pour la 4.5.2 (avance rapide) |
| 74 | `claude/project-thread-lh3xhl` | 69 | Mises à jour automatiques et clé privée (`docs/volt/UPDATES.md`, `UPDATES_KEYS.md`) | Intégrée dans `claude/project-thread-gm7j0x` (e4430c5d) + corrections pont (a59238ce) ; clés K1/M1 créées sur le PC (19/12), éléments publics dans `android/app/update-keys/` ; rotation essayée sur émulateur : OK avec une **version pont** (K0 garde la capacité permission), à reporter dans la PR |
| 71 | `claude/project-thread-q35t5s` | main | Site officiel | Brouillon ; c351feed en ligne sur le VPS |
| 72 | `claude/project-thread-tq7v16` | 69 | Confidentialité | Intégrée dans la 4.5.1 (76e98df2) |
| 70 | `claude/project-thread-ewlifn` | integration/alpha-3 | Cartes et routage | **Fil Maps indépendant** ; lot routage cca3b048 intégré dans la 4.5.2 (36b94db2) |
| 59 | `claude/project-thread-0rzviz` | integration/alpha-3 | Alpha 4 | Brouillon, base de la 69 |
| 68 | `claude/project-thread-9kuf8b` | 59 | Télémétrie (image) | Brouillon, déjà déployé sur le VPS |
| 50 | `claude/project-thread-ex02pm` | integration/alpha-3 | Trafic (licences Bison Futé) | En attente de licences |

## 4. Bugs connus et priorités
- **P0 plantage natif en roulant (f13b164d, guidage + Android Auto)** : relance automatique 3 s après. Tombstone bien reçu et symbolisé : caméra du guidage devenue NaN, abandon Debug dans `ScaleInto` (même chemin que le premier plantage). Garde-fou `882af5cf` + zoom auto sans NaN, déclencheur exact non prouvé, **non validé en voiture** : `reviews/CRASH_NATIF_CAMERA.md`. Deux trajets réels : écart −0,8 et −1,5 à −1,8 pt (optimiste), batterie à 9 °C, 1 % ≈ 0,37-0,40 kWh mesuré en U × I à 2 s : capacité ou effet du froid, non tranché. Défauts de télémétrie (découpage, niveaux manquants) corrigés 7b328b73. Rapport `reviews/TERRAIN_ENERGIE_2.md`.

1. **Signature** : toutes les APK livrées sont encore signées avec la clé debug publique héritée de MAPS.ME. La clé privée K1 existe (empreinte `83a854f4…ac6b5f`) ; bascule après la confirmation par Guillaume de sa sauvegarde des secrets, via une version pont.
2. **Cartes** servies par Organic Maps (licence) : traité par le fil Maps.
3. **Planificateur** (audit `docs/volt/reviews/PLANNER_AUDIT.md` §10-13) : D1, D3, D4, D5, D7 **développés et testés automatiquement**, **non validés sur cartes réelles** hors Abbeville (le banc du cloud ne calcule plus les trajets entre plusieurs cartes) et **non validés en voiture**. Validation finale exigée par Guillaume (20/12) : rejouer les 5 anciens `ROUTE_FAILED`, mesurer avant/après sur Annecy, Royan, Paris, Beauvais et Amiens, détours dans les deux sens, surcoût de calcul des nouvelles tentatives, absence de recharges inutiles et de trajets trop prudents. D1 par accès réels (§13 bis) : développé et testé automatiquement, la règle géométrique reste en repli ; à mesurer sur cartes réelles.
4. **OBD2** : causes du désappairage forcé non tranchées (H1-H5 de `docs/volt/reviews/OBD2_BLUETOOTH_AUDIT.md`) ; recalcul du plan au retour des mesures non fait.
5. **Télémétrie** : après un refus anticipé (401), la requête suivante sur la même connexion peut recevoir 501 (corps non lu). Correctif validé par Guillaume, sans redéploiement.
6. **Arrivée en navigation (4.5.3, émulateur)** : chute unique de 3 points vers 50 s au départ (le simulateur tire peut-être 14 kW à l'arrêt : non prouvé) ; niveau prévu à la borne laissé à « 14 % » quand la borne passe de 2 à 12 km après recalculs ; borne choisie qui varie d'un essai à l'autre sur le même trajet (Lidl ou Maison de la Culture, lien avec l'échec de la météo possible, non prouvé).
7. **Guidage** : en paysage sur un écran de 320 dp de haut à 200 %, la ligne batterie cède au bandeau (choix assumé).

## 5. Tests réalisés et validations terrain restantes

- Cartes (fil Maps, 20/12 5h47 UTC) : zones 1 et 2 (23 cartes, nord) faites et validées ; zone 3 (16 régions) n'a PAS avancé de la nuit (conteneur cloud recyclé vers 1h48 UTC), relancée à 5h46 UTC au même point, ~12 h restantes et seulement si le conteneur reste en vie ; zones 3 à 7 et World doivent passer par le PC après la décision de Guillaume sur le disque (VHDX ext4 sur D:) ; zones 4 à 7 non commencées ; World/WorldCoasts non produits (planète ~80 Go = tâche PC ; l'APK garde ceux d'Organic Maps). Détail : `MAPS_PILOT_FRANCE.md` §11.7 (PR 70).
- Alpha 4.5.3 (20/12, nuit) : 1448 tests verts ; rejeu des trajets réels (trajet mesuré A : −3,8 → −2,4 points ; Hesdin reconstitué : −2,4 → −1,4 ; trajet court partiel : +0,1 → +0,5) ; contrôles WLTP et références publiées verts. Objectifs (médiane < 2 points, 90 % < 4) **non mesurables** sur 3 trajets. Campagne émulateur groupée sur le PC (x86_64, nuit du 20/12, versions successives jusqu'à be263ee6) : 6 parcours sur 6 + Stop + recalcul avec les deux moteurs, 0 plantage / ANR ; La Flèche 91,4 s (avant 87-92 s), pic mémoire 641 Mo ; mises à jour par-dessus chaque version OK. Quatre défauts d'arrivée en navigation trouvés et corrigés pendant la campagne, vérifiés à l'émulateur : remontée de 4 à 6 points à chaque km (distance d'affichage arrondie), sauts Kona (demi-points), alternance d'un point (e-208 lue toutes les 10 s), arrivée qui montait avec un niveau saisi (18 → 26 %, maintenant stable à 18 % sur 260 s). Non concluant : chute unique de 3-4 points vers 50-65 s au départ (simulateur à 14 kW constants, cause non prouvée) ; borne choisie qui varie d'un essai à l'autre. Échecs de test (cause prouvée sur captures) corrigés dans le patch Maestro v5 sur le PC (non commité). Rotation Caddy réelle vérifiée le 20/12 à 03h00 UTC (archive .gz, nouveau journal vide, télémétrie 200, aucun redémarrage) ; suppression des archives après 30 jours pas encore vérifiable.

- Campagne émulateur 4.5.2 sur 4510f5c6 (PC, 19/12 soir, x86_64) : 6 parcours + bouton Stop + recalcul hors itinéraire réussis avec les deux moteurs, aucun échec ; flows Maestro adaptés relus (4 contrôles affaiblis rétablis, moteur VoltNav prouvé par le journal). Altitudes : Amiens centre → La Flèche 87-92 s (avant 87-89 s), pic mémoire 648-657 Mo (avant 641-651), itinéraire identique. Ouverts : écran Energy lab affiche MEASURED_ENERGY en simulation (outil debug, non validé), seuil 300 km à vol d'oiseau (3 recherches ~30 s en dessous) = piste de vitesse, temps/mémoire S26 à mesurer.
- Campagne émulateur 4.5.2 (PC, 19/12, APK 36b94db2 recompilée x86_64) : 6 parcours (garage, trajet, trajet avec recharge, OBD2 simulé, recharge, changement de moteur) + recalcul hors itinéraire réussis, aucun plantage ; 2 défauts corrigés (843edd66) ; non concluant : temps réels (à chronométrer sur S26 : Amiens → La Flèche), cartes Oise/Eure-et-Loir absentes de l'émulateur, borne changée après redémarrage (53 → 58 min, à reproduire). Flows Maestro adaptés à la 4.5 sur le PC (patch non commité).
- Tests automatiques : 1413 (libs/ev, app Robolectric, libs/car) verts sur b3cc9295 (Kotlin identique dans 36b94db2) ; routing_tests complet vert sur 36b94db2 ; ktlint et detekt verts.
- Captures Robolectric : `docs/design/alpha45/review-final/` (1048 + 278 paires avant/après 4.5.1 + stabilisation).
- Émulateur : campagne unique avec carte réelle **à faire** (PC), protocole `campagne-pc/CAMPAGNE_GROUPEE_RECONNEXION.md` ; rotation de clé TEST ; capture réseau PR 72.
- Téléphone S26 et voiture : **essai terrain unique** sur la 4.5.2 avec routage (`docs/volt/TERRAIN_ALPHA452.md`) : Bluetooth OBD2 (reprend les 9 étapes de `OBD2_RECONNECT_TEST_S26.md`), Android Auto, navigation, recharge (Hesdin, réserve), précision énergétique (labo « Prévision au départ et arrivée réelle »), télémétrie. Kona : pas de voiture à l'essai.

## 6. Décisions en attente de Guillaume

- **PC** : disque C: presque plein (5,4 Go libres, disque virtuel WSL de 275 Go non compacté) ; compacter (arrêt de WSL et Docker) ou créer un disque ext4 sur D: pour les cartes (recommandation du fil Maps).
- ~~Pompe à chaleur de la e-208~~ : **non** (Guillaume, 20/12). Choix « Chauffage de l'habitacle » ajouté dans Garage > Modifier ; à régler sur « Sans pompe à chaleur » sur le S26.
- Saisie de la charge (passagers, bagages) dans la 4.6 : facteur absent du modèle.

- ~~D3 / D5~~ : traités dans l'Alpha 5 (D3 : seule la marge en défaut est relevée, plafond 30 % ; D5 : au-delà de 5 km la réserve de destination fait foi, règle Hesdin inchangée en dessous). À confirmer par les rejeux.
- Clé privée : créée sur son PC le 19/12 (secrets protégés DPAPI, sauvegarde AES-256 testée, copie NAS) ; il recopie les 4 secrets dans son gestionnaire à son retour (seule action physique), puis bascule par version pont. Accord de principe pour héberger les mises à jour sur le VPS (`/srv/voltnav-updates`).
- Site : Kbis / RNE et entité IONOS (retirer « brouillon »), DPO, adresse contact@hexoria.fr, empreintes de signature pour `assetlinks.json`.
- Play : formulaire Sécurité des données après la capture réseau ; bascule du partage vers les liens VoltNav après mise en ligne de `/l/`.
- Licences Bison Futé Action B/C (trafic).

## 7. Feuille de route

1. Alpha 4.5.3 : essais S26 / e-208 (`TERRAIN_ALPHA453.md` + blocs OBD2/AA de `TERRAIN_ALPHA452.md`), une dizaine de trajets mesurés avant de juger la précision ; recouper la capacité par U × I à 2 s.
2. Site : relecture des pages légales en ligne, captures 4.5.1, puis démonstrateur régénéré avec D2.
3. Capture réseau et dossier Play interne (proches).
4. Planificateur : validation finale des correctifs D1-D7 sur le PC (rejeux, avant/après, surcoût), dont D1 par accès réels ; intégration des correctifs moteur éprouvés transmis par le fil Maps.
5. Mises à jour automatiques et signature privée.
6. Alpha 5 : stratégies de recharge et optimisation énergétique.
