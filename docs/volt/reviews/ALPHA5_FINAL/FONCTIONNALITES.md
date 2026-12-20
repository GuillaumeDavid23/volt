# Fonctionnalités de l'Alpha 5

Base : Alpha 4.5.3 (`f13b164d`). Tout ce qui suit est **intégré** dans `claude/project-thread-gm7j0x` (tête au moment
de la rédaction : voir [VERSIONS.md](VERSIONS.md)). Aucune APK Alpha 5 n'a encore été construite : rien n'est validé
sur téléphone ni en voiture. Colonnes : D = développé, T = testé auto, VV = validé visuellement (R = capture
Robolectric, E = émulateur), Tél = S26, Voit = voiture.

## Stabilité (P0 du cahier)

| Fonction | Commit | D | T | VV | Tél | Voit |
|---|---|---|---|---|---|---|
| Garde-fou caméra : un écran d'animation non fini (NaN) est refusé au lieu de faire abandonner le moteur (plantage natif du 20/12 en roulant) | 882af5cf | oui | drape_frontend_tests (bureau) | non | non | non |
| Télémétrie `app_exit` : rapport de plantage nommé, état de la trace | e35d24b4 | oui | oui | — | non | non |
| Accusé du serveur pour chaque rapport de plantage | 05d40e14 | oui | oui | non | non | non |
| Chronologie de chaque calcul d'itinéraire (route, plan, variantes) | 4c36e1cf | oui | oui | — | non | non |
| Variantes d'une demande remplacée abandonnées | a23370d1 | oui | oui | — | non | non |

Le déclencheur exact du plantage natif n'est pas prouvé : le garde-fou évite l'abandon, il ne prouve pas la cause.

## Recherche unifiée

| Fonction | Commit | D | T | VV | Tél | Voit |
|---|---|---|---|---|---|---|
| Adresses BAN Somme + Pas-de-Calais dans la recherche native (966 328 adresses) | 81dbd44c, 2dc24a9f, a14d29cf, 7261e538, 93cd59b2 | oui | oui + banc cartes réelles | non | non | — |
| Lieux Places schéma 2 (cœur + couche OSM séparée, horaires) | 5389efa6, 1ab6f82d, 322e0c59 | oui | oui + banc | non | non | — |
| Commune saisie prioritaire, catégorie du lieu affichée | b9ee5cfe | oui | oui + banc | non | non | — |
| Position de la liste gardée au retour d'une fiche ; appui long = étape ou même enseigne | 9bb66a62 | oui | oui | non | non | — |
| Recherche instantanée : liste avant la fenêtre, 1 lettre = historique et catégories sans moteur, affinage local | f6f28586 | oui | oui + simulateur de frappe | non | non | — |
| Index national des communes dans l'APK, mis à jour à part, choisit les cartes à parcourir | b421bf37, afccf496 | oui | oui + banc 3/12/26 | non | non | — |
| Commune sans sa carte trouvée, téléchargement proposé | afccf496 | oui | compilé, test du moteur | non | non | — |
| Requêtes courtes classées sans reconstruire les automates de fautes | 220da194 | oui | oui, résultats identiques | — | non | — |
| Commune tapée en entier en tête (Eu, Ham, Rue), BK / McDo | 3ff869f2 | oui | oui + banc | non | non | — |
| Complément en ligne, éteint par défaut, sans service hébergé | 8c067461, eab8fd1e | oui | oui | non | non | — |

## Données hors ligne

| Fonction | Commit | D | T | VV | Tél | Voit |
|---|---|---|---|---|---|---|
| Contrat commun cartes / adresses / lieux / bornes | 74a116e0 | doc | — | — | — | — |
| Manifeste des packs, plan de mise à jour, installation reprise | ec14432f | oui | oui | — | non | — |
| Catalogue et manifestes par pays, vérification Ed25519 | 3a2b3822, 704413e4 | oui | oui | — | non | — |
| Gestionnaire de téléchargements commun (carte « Mises à jour des données », debug seulement) | d00b4add | oui | oui | non | non | — |
| Outil de catalogue et catalogue local pour l'émulateur | 7283b882 | oui | oui | — | — | — |

## Interface

| Fonction | Commit | D | T | VV | Tél | Voit |
|---|---|---|---|---|---|---|
| Menu rapide en 2 colonnes dès 400 dp (une seule en dessous), Réglages en travers | 22134a1b, f87557b0 | oui | oui | R (voir ECRANS.md) | non | — |
| Réglages en 6 entrées | b9025b10 | oui | oui | R | non | — |
| Écran télémétrie court, détails sous Avancé | 797bbdf1 | oui | oui | non | non | — |
| Date de chaque type de données hors ligne | cc8c3608 | oui | oui | non | non | — |
| Barre d'accueil réduite (Domicile/Travail seulement s'ils existent) | fcaeaf3b | oui | oui | R | non | — |
| Niveau batterie daté de sa lecture | 60624f87 | oui | oui | non | non | non |
| Arrêter le guidage : Continuer / Arrêter et garder la destination / Terminer | 7f238cd4 | oui | oui | non | non | non |
| Android Auto : Arrêter demande confirmation (Continuer / Terminer) | 1f10c620 | oui | oui | non | — | non |

## Planificateur de recharges

| Fonction | Commit | D | T | Banc moteur réel | Tél | Voit |
|---|---|---|---|---|---|---|
| D4 : borne injoignable écartée, nouveau plan (3 passes au plus) | 6997a51d | oui | oui | Abbeville seulement | non | non |
| D7 : nouveau plan sur l'itinéraire construit avant de relever les marges | 49ee7ed8 | oui | oui | Annecy (60 combinaisons) | non | non |
| D1 : borne de l'autre côté d'une voie rapide soupçonnée | a631033c | oui | oui | Annecy | non | non |
| D1 par accès réels (routeur dédié, 300 m, 24 bornes, 3 s) | a3878e9f, a6d520ca, 70b75a04 | oui | oui (C++ hors NDK) | non | non | non |
| D3 : seule la marge en défaut est relevée, plafond 30 % | fc12b449 | oui | oui | non | non | non |
| D5 : au-delà de 5 km, la petite recharge finale est gardée | ca4239b1 | oui | oui | non | non | non |

Les 5 anciens `ROUTE_FAILED` et l'avant/après sur les autres destinations attendent le PC : script
`tools/volt/alpha5/rejeu_planificateur.sh` ([DEMAIN.md](DEMAIN.md)).

## Énergie

| Fonction | Commit | D | T | Données réelles | Voit |
|---|---|---|---|---|---|
| Télémétrie des trajets : niveaux, garé avant l'arrivée, lien avec un plantage | 7b328b73 | oui | oui | conçu sur les trajets du 20/12 | non |
| Décomposition de l'écart d'énergie par cause | 455200bb | outil + doc | oui | trajets du 20/12 | — |
| Réexamen Hesdin et Abbeville | ce dossier | analyse | — | oui | — |

Le moteur lui-même (`energy-2.1`) est celui de la 4.5.3 : aucun changement de calcul dans l'Alpha 5
([ENERGIE.md](ENERGIE.md)).
