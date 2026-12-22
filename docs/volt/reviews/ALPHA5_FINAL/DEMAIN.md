# Après la génération des cartes : ordre de marche pour l'APK Alpha 5

Tout ce qui suit se fait sur le PC de Guillaume (session Remote Control), **après** la fin de la génération France
(`validate.done` présent, aucune génération en cours), une étape lourde à la fois, jamais l'émulateur en même temps
qu'une compilation. Scripts dans `tools/volt/alpha5/`, outils Maps dans `tools/volt/maps_pipeline/pc/`.

| # | Étape | Commande | Durée estimée | Sortie | Condition de passage |
|---|---|---|---|---|---|
| 0 | Fil Maps : zone 18 (Seine-Saint-Denis + Saint-Nazaire) | `git -C /mnt/wsl/voltmaps/src/volt pull --ff-only` (≥ 936ecd15), `rm /mnt/wsl/voltmaps/night/{image,validate,generate}.done`, `night.sh start` (mêmes variables) | nuit | cartes 261220 complètes | — |
| 1 | Fil Maps : validation France | `tools/volt/maps_pipeline/pc/validate_france.sh 261220 [référence]` | ~1-2 h | `night/checks-261220/SUMMARY.txt` | Tous les cas permanents OK (Quick Abbeville, Lidl Hesdin 4 directions), 23 trajets réels |
| 2 | Clé Ed25519 « données » | `data_key.sh` du fil Maps (DPAPI, jamais dans Git, journaux ni VPS) | 10 min | clé publique dans `android/app/src/main/assets/volt/data-keys/` | Guillaume présent ; sauvegarde NAS chiffrée |
| 3 | Rejeu du planificateur avant/après | `tools/volt/alpha5/rejeu_planificateur.sh <travail>` (4.5.3 contre tête) | ~2 × 65 min au 1er passage | `alpha5-rejeu/comparaison.txt` | Les 5 anciens `ROUTE_FAILED` aboutissent ou sont expliqués ; aucune arrivée > 20 % après recharge sans cause ; passes de plan et durées comparées |
| 4 | Build complet arm64 + x86_64 | `tools/volt/alpha5/build_apk.sh <sortie> x86_64` puis `… arm64` | ~40 min chacun | APK + .so non dépouillée + SHA256SUMS | Tests, ktlint, detekt verts ; `release_guard verify-apk` OK |
| 5 | Données de l'émulateur | Packs BAN 80/62 (`/mnt/project-files/alpha5/packs/`), Places **q3g** alpha (`/mnt/project-files/places/2026-12-21-q3g/alpha/`, registre gardé ; q3f gelée = retour arrière), cartes 261220 du test | 10 min | — | SHA-256 vérifiés |
| 6 | Campagne émulateur unique (x86_64) | Protocole [ECRANS.md](ECRANS.md) §3 + parcours Maestro existants | ~3 h | captures avant/après, logcat, rapport | 0 plantage, 0 ANR ; écarts notés |
| 7 | Corrections de la campagne | Une vague, puis rebuild de l'étape 4 seulement | — | — | Pas de nouvelle campagne complète : seuls les écrans corrigés sont repassés |
| 8 | APK de référence | `build_apk.sh <sortie>` (arm64) | ~40 min | `VoltNav-ALPHA5-<commit>-arm64.apk` | Rapport, PROJECT_STATUS, [VERSIONS.md](VERSIONS.md) à jour |
| 9 | Hébergement des cartes et packs sur le VPS | `voltmaps_vps.py` (fil Maps) | — | `/maps/`, `/packs/` | **Accord explicite de Guillaume** au moment du déploiement, télémétrie intacte |

## Validation de l'accès réel aux bornes (D1, contre-expertise du 21/12)

État : développé et testé automatiquement (`StationAccessTest`, moteur `ComputeAccess` vérifié dans le cloud par
`check_access.py` du fil Maps : aires de Vignacourt et du Cœur des Hauts-de-France, bon côté < 300 s, côté opposé
> 600 s). **Jamais exécuté dans une APK** : le chemin JNI → routeur dédié → retour au planificateur n'a tourné nulle
part. Cette validation se fait pendant l'étape 6 (même campagne émulateur, pas de campagne à part), sur cartes 261220.

1. Référence moteur (avant l'APK, PC, quelques minutes) :
   `tools/volt/maps_pipeline/regression/check_access.py --bench <volt_routing_bench> --data <cartes 261220> --resources data/`.
   Doit sortir 0 (4/4). Sinon : arrêter là, le problème est dans les cartes ou le moteur, pas dans l'app.
2. Dans l'émulateur, préparer ces trajets (e-208, 80 % au départ, hiver puis été) avec
   `adb logcat -s VoltNav:I` ouvert :
   les deux trajets de `access_cases.tsv` (A1 vers le nord, départ 49,70 ; 2,80 ; A16 vers Abbeville, départ
   49,894 ; 2,296), puis Amiens gare → Paris, Amiens → Annecy, Amiens → Royan. Sur les deux premiers, baisser la
   batterie de départ (20-25 %) pour que l'aire testée soit un arrêt envisagé.
3. Relever pour chacun la ligne `access: N asked, {OK=…, TOO_FAR=…, UNREACHABLE=…, TIMEOUT=…}, X ms`.

| Critère | Passe si | Sinon |
|---|---|---|
| Le chemin tourne | une ligne `access:` par préparation de trajet comportant une route rapide ; aucun plantage ni ANR | blocage APK : chercher dans le logcat natif (`RequestVoltAccess`) |
| Surcoût | X ≤ 4 000 ms (budget 3 s + 1 s de marge) sur chaque trajet ; noter la médiane | au-delà : réduire `MAX_QUERIES` (24) après mesure, pas avant |
| Réponses utiles | `OK` majoritaire ; `TIMEOUT` = 0 sur les deux trajets A1/A16 | `TIMEOUT` fréquents : le routeur dédié démarre trop tard (cartes non chargées) |
| Bon côté choisi | sur les trajets A1/A16, aucun arrêt sur l'aire **Ouest** (autre chaussée) quand l'aire Est (même sens) convient | comparer avec l'APK 4.5.3 (règle des 150 m seule) sur le même trajet |
| Pas de régression | `compare_rejeu.py` (étape 3) sans `REGRESSION` ; mêmes arrêts ou meilleurs sur Annecy/Royan | exception écrite dans `rejeu_exceptions.tsv` avec sa raison, ou correction |

Ce qui reste hors de cette validation : le remplacement de borne, les cartes d'itinéraires et la replanification en
route gardent l'estimation (PLANNER_AUDIT §13 bis) ; la voiture (aucune affirmation avant un essai réel).

## Données sur le S26 sans VPS

Les packs ne sont pas dans l'APK (sauf l'index national). Sur le S26 :

1. Copier par USB dans `Téléchargements` les 5 fichiers (SHA-256 vérifiés avant) :
   `addresses-FR-80-62.sqlite.gz` (`/mnt/project-files/alpha5/packs/`, 9,8 Mo) et, depuis
   `/mnt/project-files/places/2026-12-21-q3g/alpha/` (référence validée par Guillaume le 21/12 ; `SHA256SUMS.txt` du dossier fait foi), `places-FR-80.sqlite.gz`, `places-FR-62.sqlite.gz`,
   `places-osm-FR-80.sqlite.gz`, `places-osm-FR-62.sqlite.gz` (35,5 Mo à eux quatre).
2. VoltNav → Recherche hors ligne → Importer → sélectionner les 5 fichiers d'un coup (sélection multiple,
   `8645255f`). Un message par fichier. Décompressés : ≈ 135 Mo dans le stockage privé de l'app.
3. Vérifier la liste des packs (régions FR-80, FR-62, FR-80-62) puis chercher « Carrefour Roye », « 12 rue … »
   d'une adresse connue, « gare Abbeville ».

Le registre Places (`registry*.sqlite`) n'est **pas** à copier sur le téléphone : il sert seulement à la génération.

## Ce qui reste conditionné

- Recherche sur la France entière : le banc `volt_search_bench` n'est pas construit sur le PC. Soit le construire
  dans WSL (`cmake --build <build> --target volt_search_bench`, ~30 min), soit copier quelques cartes 261220 dans
  le cloud. Mesure du S26 pendant l'essai ([PROTOCOLE_S26_E208.md](PROTOCOLE_S26_E208.md) §2).
- Les packs BAN et Places ne sont **pas** dans l'APK (seul l'index national l'est, 4,5 Mo) : sur le S26, ils
  s'installent par « Recherche hors ligne » → Importer, ou par le catalogue une fois hébergé.
- Le patch de routage du fil Maps (`routage-increment-10de5f2a.patch`) est **déjà dans la branche** (fd3809bd,
  4.5.3) : rien à intégrer. `ComputeAccess` aussi (a3878e9f).
