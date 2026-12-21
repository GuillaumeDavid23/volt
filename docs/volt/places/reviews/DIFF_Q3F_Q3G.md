# Rapport différentiel Places : q3f (référence) → q3g (candidate)

21/12/2026. **q3f reste la référence gelée** (9051abce, SHA-256 de ses packs et registres vérifiés identiques après
chaque génération de q3g). q3g est une candidate, rien n'est publié ni activé par défaut.

## Ce qui change entre les deux

Mêmes sources (Overture, SIRENE, carburants, annuaire, IRVE, OSM et La Poste du 20/12, `--source-date 2026-12-16`)
pour isoler l'effet du code. q3g part d'une **copie** des registres de q3f, jour de génération 21/12, `--previous`
= packs de q3f. Code : d049b173 (pin du fichier carburants = adresse), 592c8bea (lecture par paquets), 26326627 +
b9e53f5f (alias issus d'OSM dans la couche ODbL, lieux OSM seuls numérotés à part), 2a925446 (ids gardés « absents »
seulement s'ils étaient publiés, 6 pins du corpus 5 de Maps).

## Mesures

| Point | q3f | q3g |
|---|---|---|
| Lieux cœur FR-80 / FR-62 | 17 989 / 41 235 | identiques, **mêmes ids**, 0 nouveau, 0 disparu |
| Lieux couche ODbL FR-80 / FR-62 | 6 101 / 15 428 | identiques, mêmes ids |
| Fiches modifiées (nom, catégorie, position, statut) | — | 1 (TotalEnergies Nesle déplacé de 50 m sur les pistes, relevé orthophoto) |
| Précision du pin | `lieu` 7 442 + 17 486 | 142 pins venus du seul fichier carburants passent `lieu` → `adresse` (coordonnées déclarées, non vérifiées) ; `douteuse` +7 (corpus 5) |
| Alias dans le cœur FR-80 / FR-62 | 1 554 / 1 554 (toutes zones, dont 1 284 issus d'OSM) | 72 / 198 (sa zone, aucun issu d'OSM) |
| Alias dans la couche ODbL | 0 | 563 / 721 (tous les alias issus d'OSM ; un favori ancien se résout toujours, ID_STABILITY.md) |
| Provenance (lignes `source` par source) | — | identique |
| Taille gzip cœur + ODbL | 7,02 + 3,74 / 15,83 + 8,83 Mo | 7,01 + 3,75 / 15,82 + 8,84 Mo |
| Génération 80/62 (cloud 4 cœurs) | 361 s | 369 s, pic 2,7 Go |
| Pertinence (dev 360, OSM 312, manuel 25 ; holdout 534 et indépendant 650 en agrégats) | 83,9 / 76,6 / 80,0 % en tête ; 82,0 / 69,5 % | **identique** dans chaque famille (en tête, top 5, trouvés) |
| Faute dans la commune, juge strict | 178/186 claires ; 7 ambiguës sur la vraie commune | identique, plus l'offre explicite « Vouliez-vous dire … ? » sur les 7 (11e3ad6c) |
| Faux positifs de recherche | 0 offre de correction sur 186 + 359 ; 1/534 holdout, 0/650 indépendant | identique |
| Doublons (`dedup_check`, même nom < 250 m, lieux à plusieurs SIRET) | — | identique |
| Latence moteur Python, dev, 2 passages alternés machine au repos | p50 19-26 ms, p95 176-206 ms | p50 22-24 ms, p95 180-202 ms (dans le bruit) |

## Défaut trouvé par le diff et corrigé avant la candidate

Première génération de q3g : **22 lieux réapparaissaient** comme « gardés 45 jours » (entrepôts, bureaux, directions
régionales, Auchan E-commerce…). Ils avaient été produits par des essais du 20/12 faits sur le registre de référence
avant q3f puis écartés par des règles. Corrigé de façon générique (2a925446) : seuls les ids de la génération
publiée précédente peuvent être gardés, et un lieu dont une source est encore observée n'est jamais « absent ».
Après correction : 0. Leçon pour la chaîne PC : un essai ne doit jamais avancer le registre de la version publiée.

## Non mesuré ici

Accès et arrivées : à mesurer par le fil Maps sur sa campagne (les 6 pins du corpus 5 sont exclus de toute mesure
future). Doublons des aires d'autoroute : règle non codée (MOTORWAY_AREAS.md), corpus inédit en cours d'étiquetage.

## Recommandation

q3g peut remplacer q3f **comme données de l'APK candidate** si Guillaume le décide : mêmes ids, même pertinence,
séparation ODbL corrigée (alias), précision des pins plus honnête, 7 pins corrigés. Sinon q3f reste valable ;
l'écart ODbL de q3f (alias dans le cœur) ne concerne que des ids VoltNav, aucun nom ni position OSM.
