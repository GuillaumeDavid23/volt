# Données périmées corrigées (passage à l'Alpha 6.1)

Relevé du 28/12/2026. Le site décrivait la candidate Alpha 4.5. Il décrit maintenant la version que `release.json` annonce : Alpha 6.1, versionCode 30519394, commit `6f533a0f`, test interne Google Play du 27/12/2026.

Règle suivie : une fonction n'est dite « dans l'Alpha 6.1 » que si son code est dans `6f533a0f` (`git merge-base --is-ancestor`). La branche du site est 200 commits plus loin : ce qui a été écrit après est marqué « en développement ».

Chemins des sources : `docs/volt/` sauf mention contraire. « Cahier » désigne `CAHIER_DES_CHARGES_6.1.md` lu au commit `6f533a0f`.

## Corrections

| Fichier | Affiché avant | Affiché maintenant | Source |
| --- | --- | --- | --- |
| `versions.json` | Première entrée : Alpha 4.5.3, « en essai » | Alpha 6.1 (27/12, test interne Google Play sur invitation), Alpha 6 (24/12) et Alpha 5 (22/12) ajoutées en tête | `releases/RELEASES.json` ; `reviews/ALPHA6_ETAT_24DEC.md` ; `ALPHA6_PLAN.md` ; `PROJECT_STATUS.md` |
| `versions.json` | Alpha 4.5.3 « en essai », Alpha 4.5.2 et Alpha 3 « version de référence des essais », Alpha 4 « version d'essai » | « version d'essai privée, remplacée » ; Alpha 3 « ancienne version de référence, remplacée » | `releases/RELEASES.json` ; `reviews/ALPHA5_FINAL/VERSIONS.md` |
| `versions.astro` | « Les versions de test distribuées à ce jour » | Phrase « Version en cours : Alpha 6.1… » lue dans `release.json` ; les anciennes versions sont dites essais privés, jamais distribués par Google Play | `website/src/content/data/release.json` |
| `features.json`, `meta.reference` | « Candidate Alpha 4.5, état du code au 18/12/2026 » | « Alpha 6.1, en test interne Google Play sur invitation depuis le 27/12/2026. Vue sur émulateur… » | `release.json` |
| `features.json`, légende | « test privé » : vérifié par des tests automatiques | Ajout : parfois vu sur émulateur, pas essayé sur téléphone ni en voiture avec cette version | `CONVERGENCE_6.1.md` |
| `cartes-hors-ligne` | Cartes venant « des serveurs d'Organic Maps », statut « essayé » | Cartes fabriquées et servies par VoltNav, version du 26/12, France métropolitaine ; statut « test privé » (vu sur émulateur) | Cahier 14.1 ; `release.json` ; `ALPHA6_RELEASE_GATES.md` §3 |
| `recherche` | Moteur d'Organic Maps complété | Recherche refaite (Alpha 5) ; échec sur téléphone avec l'Alpha 6, corrigé et revu sur émulateur ; 10 s à froid | `ALPHA61_FEATURE_MATRIX.md` ; cahier 12.1 |
| `garage` | 1 318 véhicules | « plus de 3 800 » (3 819 dans `6f533a0f`) | `vehicle_catalog.json` au commit `6f533a0f` |
| `estimation-arrivee` | Moteur « energy-2.0 », scénarios synthétiques seulement | « energy-2.1 » ; un trajet réel avec l'Alpha 5 (40,8 % pour 40,9 % prévus, estimation variable en route) ; cinq trajets rejoués ; pas réessayé avec la 6.1 | `EnergyEngine.kt` ; `ALPHA6_PLAN.md` ; `ALPHA61_FEATURE_MATRIX.md` |
| `comparaison-itineraires` | Comparaison avec « l'autre itinéraire » | Jusqu'à trois itinéraires, route sans péage avec son écart ; vu sur émulateur | Cahier 2.1, 2.3 |
| `reprise-trajet`, `panneau-guidage`, `planificateur-recharge`, `suivi-recharge`, `apprentissage-consommation` | État de l'Alpha 4.5 | État de la 6.1, avec ce qui a été vu (émulateur) et ce qui ne l'a pas été | Cahier §7, §18, §20 ; `ROADMAP.md` |
| `zones-danger` | Aucune mention des cartes | Cartes du 26/12 avec les zones ; alerte pas encore vue à l'écran | `CONVERGENCE_6.1.md` (P1) |
| `trafic` | Éteint par défaut, données prises chez Bison Futé | Relayé par le serveur de VoltNav pour les testeurs invités ; affichage seul ; champ `default` vidé | `ALPHA61_FEATURE_MATRIX.md` ; `reviews/ALPHA6_ETAT_24DEC.md` §5 |
| `voix-natural` | Téléchargeable, éteinte par défaut | Éteinte et en pause dans la 6.1 | Cahier 22.1 |
| `obd2-lecture` | Une session réelle, décodeur actuel jamais branché | Lecture utilisée en voiture jusqu'à l'Alpha 5 (Peugeot e-208, Vgate iCar Pro) ; pas refaite avec la 6.1 ; rien de validé | Cahier 6.3 à 6.6 |
| `android-auto-guidage` | Un essai, écran noir et plantage ; « exige une installation depuis Google Play » | Affiché en voiture avec l'Alpha 5 ; écrans refaits ; 6.1 jamais affichée dans Android Auto | Cahier §21 ; `ESSAI_PHYSIQUE_6.1.md` |
| `telemetrie-test` | « N'existe pas dans la version destinée à Google Play » | Cinq partages facultatifs, tous éteints au départ, retrait et effacement depuis l'application | Cahier 25.11, 25.12 ; `ALPHA6_RELEASE_GATES.md` §3 |
| `commerces-hors-ligne` | Fichiers d'essai importés à la main, « aucun pack distribué » | Téléchargés avec les cartes par les testeurs invités ; deux départements au 24/12 | `reviews/ALPHA6_ETAT_24DEC.md` §3, §5 |
| `ios-carplay` | « Sans développement », statut « envisagé » | iPhone en cours d'écriture, simulateur seulement ; CarPlay à l'étude ; statut « en développement » | `ALPHA61_FEATURE_MATRIX.md` |
| `thermique-stations` | « Prix officiels, mis à jour chaque heure » ; détour « pas encore à l'écran » | Station conseillée et détour vus sur émulateur ; prix : affichage jamais vu sur téléphone, ne pas compter dessus | Cahier 9.13, 9.18, 9.19 ; `ALPHA61_FEATURE_MATRIX.md` |
| `features.json`, fiches ajoutées | Absentes | `themes-carte`, `carte-3d`, `cartes-autour-de-vous`, `eviter-villes`, `recharge-en-route` (test privé) ; `sorties-autoroute`, `heure-depart`, `pause-repas` (en développement, absentes de `6f533a0f`) | `MAP_THEMES.md` ; `reviews/CARTE_ALPHA6.md` ; `reviews/CARTE_61.md` ; cahier 2.11, 25.8 ; `git log` |
| `faq.json` | « Pas encore. VoltNav est en alpha privée », « pas sur Google Play » | « Sur invitation seulement », Alpha 6.1 en test interne Google Play | `release.json` |
| `faq.json` | « Pas d'inscription ouverte », liste d'attente à l'étude | Demande sur la page `/devenir-testeur` | `website/src/pages/devenir-testeur.astro` |
| `faq.json` | « Pour voitures électriques », « 760 versions électriques » | Électrique d'abord ; essence, diesel et hybrides présents, jamais essayés avec un vrai véhicule ; « plus de 3 800 véhicules » | `ALPHA61_FEATURE_MATRIX.md` ; `ESSAI_PHYSIQUE_6.1.md` |
| `faq.json` | iPhone : « aucun développement n'a commencé » | Version iPhone en cours d'écriture, jamais sur un vrai iPhone | `ALPHA61_FEATURE_MATRIX.md` |
| `faq.json` | Android Auto : un seul essai, « exige une installation depuis Google Play » | Expérimental, 6.1 jamais essayée dans Android Auto | Cahier §21 |
| `faq.json` | « Pas de compte », réglage météo « en cours d'intégration » | Aucun partage sans accord, réglage météo présent, cartes prises sur le serveur de VoltNav, partages des testeurs éteints au départ | `ALPHA6_RELEASE_GATES.md` §3 |
| `faq.json` | Péages « sur les autoroutes APRR et AREA » ; estimations « sur trop peu de trajets » | « Une partie des autoroutes » ; prix des carburants à ne pas tenir pour acquis ; quelques trajets d'une seule voiture | `reviews/LIVRAISON_6.1_LE_HAVRE.md` |
| `assistance.astro` | « VoltNav est en alpha privée », « Pas d'inscription ouverte… ce site ne recueille aucune adresse » | Nom de la version lu dans `release.json` ; lien vers `/devenir-testeur` | `release.json` |
| `energy-factors.json`, `meta` | « energy-2.1 (Alpha 4.5.2, candidate 4.5.3) », « trois trajets réels » | « energy-2.1 (Alpha 6.1) », cinq trajets rejoués d'une seule voiture, pas réessayé avec la 6.1 | `EnergyEngine.kt` au commit `6f533a0f` ; `ROADMAP.md` (Alpha 6 : énergie) |

## Pas vérifié

- **Alpha 5, Alpha 6 et Alpha 4.5.x ne sont pas dans `RELEASES.json`.** Leurs dates et leur statut viennent de `ALPHA6_PLAN.md`, `PROJECT_STATUS.md` et `reviews/ALPHA6_ETAT_24DEC.md`. Le journal les dit « version d'essai privée », jamais « distribuée ».
- **Prix des carburants.** La matrice du 23/12 dit la collecte serveur non activée ; le cahier au commit `6f533a0f` la dit en service depuis le 23/12. Le site ne tranche pas : il dit seulement que l'affichage n'a pas été vu sur téléphone.
- **Adaptateur OBD2.** La matrice parle d'un adaptateur « Bluetooth LE », `compat.json` et les protocoles d'un Vgate iCar Pro en Bluetooth classique. Le site ne précise plus le type de liaison dans la fiche.
- **Catalogue.** 3 819 véhicules dans la version distribuée, 3 822 dans le fichier du 27/12 que lit `vehicles.json`. Les textes disent « plus de 3 800 ».
- **Adresses et commerces détaillés.** Deux départements au 24/12 ; la couverture au 27/12 n'est écrite nulle part.
- **Événements routiers.** Réglage allumé ou éteint par défaut dans la 6.1 : pas trouvé. Le champ `default` est vide.
- **Fiches laissées telles quelles**, faute de source récente : `autonomie`, `niveau-depart`, `alertes-conduite`, `coloration-energie`, `moteur-itineraire-experimental`, `notification-guidage`, `rapports-plantage`, `retours-trajet`, `obd2-assistant`, `obd2-controle-energie`, `obd2-ble`, `gabarit-vehicule`, `etat-bornes`, `choix-bornes`, `base-bornes`, `cout-trajet`, `recherche-vocale`.
- **FAQ « Comment signaler un problème ».** Le chemin « Réglages, À propos et assistance » n'a pas été revérifié dans la 6.1.
- **Alpha 4.5.3.** Aucun compte rendu ne dit si elle a roulé en voiture ; sa limite est reformulée au passé.
- **Assistant « rester 5 minutes de plus à la borne ».** Aucune trace dans les docs ni dans le code : pas de fiche.
- **Crit'Air et zones à faibles émissions.** Rien dans les docs : aucune mention sur le site.
- **Hors de mes fichiers** : `src/lib/content.ts` écrit encore « Pas encore sur Google Play » dans le texte de l'état « Disponible » (`TIER_TEXT`), et `compat.json` porte la référence du 18/12.
