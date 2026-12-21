# Bilan de la contre-expertise du 21/12 (fil Application)

Demande : message de Guillaume du 21/12 07h55 Paris (contre-expertise ChatGPT, P0/P1/P2). Branche candidate
`claude/project-thread-gm7j0x` (PR 69, brouillon), tête `d1c26121` au moment de ce bilan. Rien dans `main`, rien
publié, rien sur le VPS, génération des cartes non touchée (lecture seule par la session du PC).

Niveaux : D = développé, T = tests automatiques, B = banc natif sur cartes réelles (cloud), E = émulateur,
S = téléphone, V = voiture.

## 1. Les quatre PR

| PR | Branche, tête | État |
|---|---|---|
| 69 Application (candidate) | gm7j0x `d1c26121` | brouillon ; tout ce bilan |
| 70 Maps | ewlifn `09d436e6` | brouillon ; rapport destinations (OM 38/69 contre VoltNav 49/69, 108/130), rien à intégrer dans l'APK ; génération France en cours |
| 75 Site | iq9uzf `4b4f6d70` | brouillon ; adresse de contact unique en attente de la boîte `contact@volt.hexoria.fr` ; sans effet sur l'APK |
| 76 Places | o5i3ww `978f6a59` | brouillon ; q3g validée par Guillaume (21/12), q3f gelée ; sans effet sur l'APK hors packs importés |

## 2. Commits de ce matin, avant → après

| Commit | Sujet | Avant → après | Niveau |
|---|---|---|---|
| `d1d358df` | Plantage natif : écran centré au-delà d'un pôle (défilement Android Auto, zoom monde) | Banc caméra aléatoire « comme l'app » : erreur fatale dans 200/200 séquences → 0 sur 400 000 commandes, 0 aussi sur 400 000 commandes extrêmes | D T |
| `030315b7` | Faute dans la commune corrigée seulement vers les packs installés ; magasins de la commune nommée d'abord | Juge strict Places : 149 → 157/186 (Python 178) ; corpus dev/osm/manual/poi/diag/final et holdout inchangés | D T B |
| `0c7c52d9` | Rejeu du planificateur : verdict automatique (paramètres identiques, cas manquants, 7 règles, exceptions écrites) | Comparaison lue à l'œil → code de sortie 0/1/2 | D T |
| `08c7621f` | Android Auto : matrice du cycle de vie | 39 tests `libs/car` verts ; cas non couverts listés pour l'émulateur et la voiture | T (doc) |
| `9d797329` | Protocole de validation Android de l'accès réel aux bornes | Critères : ligne `access:` par trajet, ≤ 4 s, 0 `TIMEOUT` sur A1/A16, bon côté de l'aire | doc |
| `276377a0` | Énergie : écart de départ décomposé par cause (chemin, énergie, conversion kWh → %, températures, auxiliaires prévus) | Fait à la main le 20/12 → automatique ; télémétrie de l'app **inchangée** ; aucun recalibrage | D T |
| `5638de4a` | Licences : À propos ne disait pas la couche OSM séparée ; relevé ODbL côté app ([LICENCES_APP.md](LICENCES_APP.md)) | Aucune base dérivée persistante ; 3 points à faire valider | D |
| `bc1edd8b` | État de la signature privée ([SIGNATURE.md](SIGNATURE.md)) | Clés inchangées | doc |
| `f63e5d5f` | Banc de frappe en temps réel (attente 200/400 ms, vie minimale 800 ms, annulation) | Mesures §3 | D |
| `d1c26121` | Places q3g référence, q3f gelée | Bancs C++ identiques ligne à ligne | B |

## 3. Recherche : frappe réelle (12 départements, packs q3f, 120 requêtes du corpus de diagnostic, cloud)

Temps comptés depuis la **dernière frappe**, attente de l'app comprise (200 ms, 400 après un mot d'une lettre).

| Rythme | Recherches lancées / annulées | 1re liste p50 / p95 | Lieu attendu dans les 5 p95 | Liste stable p50 / p95 |
|---|---|---|---|---|
| 80 ms | 120 / 0 | 245 / 300 | 301 | 627 / 2 441 |
| 150 ms | 120 / 0 | 241 / 296 | 296 | 591 / 2 152 |
| 300 ms | 1 483 / 191 | 271 / **758** | 758 | 696 / 2 089 |
| Collage | 120 / 0 | 241 / 294 | 323 | 589 / 2 063 |

Lecture :
- Le moteur répond vite (≈ 40-100 ms après le départ de la recherche) ; l'essentiel de la « 1re liste » est l'attente
  volontaire de 200 ms. L'objectif « 1re suggestion < 100 ms » n'est donc tenu que par la liste locale déjà affichée
  (`narrowTo`), pas par le moteur.
- À 300 ms par caractère, une recherche lancée sur une frappe précédente est gardée 800 ms : la dernière attend
  derrière (p95 758 ms). Piste mesurable après l'APK : annuler plus tôt quand le texte s'allonge.
- Stabilisation p95 > 2 s sur 12 départements : objectif de 700 ms **non atteint**. Mesures faites pendant un autre
  banc (charge CPU partagée), à refaire seules avant de conclure.
- Non fait ce matin : index de préfixes des enseignes, sélection géographique progressive des cartes, stabilité de
  tête (305 bascules), 26/30 départements et France, recherche pendant le guidage (appareil seulement).

## 4. Places q3g (décision de Guillaume du 21/12)

SHA-256 conformes ; schéma 2 lu tel quel. Bancs C++ q3f → q3g identiques ligne à ligne (dev 278/327/351, osm
258/297/305, manual 17/23/25, poi 72/76/80, diag 292/329/340, final 284/325/334, fautes 169/186/188) ; holdout
(agrégats) 389/430/504 → 389/429/504, catégories identiques. Sans couche OSM : chargement et recherche normaux,
dev 278 → 242, holdout 379/419/491. Alias : 1 554/1 554 résolus avec la couche ODbL, 268 sans. L'app ne stocke pas
d'identifiant Places dans les favoris (signets nom + coordonnées), donc rien ne casse au changement de pack ; la
résolution par `sid` (ID_STABILITY) est à faire après l'APK. Import par-dessus q3f : remplacement sans doublon ;
importer les quatre fichiers ensemble (pas de contrôle de version cœur/couche OSM).

## 5. Réserves et régressions connues

- Aucune régression mesurée sur les corpus. Holdout q3g : un cas sorti du top 5 (non examinable, gelé).
- Plantage natif du 20/12 en roulant : **pas reproduit**. Le correctif du pôle supprime une voie d'abandon réelle,
  ce n'est pas la preuve que c'était celle-là.
- Accès réel aux bornes, D1-D7 : jamais exécutés dans une APK.
- Énergie : écart d'hiver surtout dans la conversion kWh → % (non tranché capacité/froid) ; rien recalibré.

## 6. Ce qui attend Guillaume (seulement)

1. Présence pour la clé Ed25519 « données » (après validation des cartes).
2. Accord pour compacter le VHDX après validation (D: 25,1 Go libres, plancher ~20,6 Go).
3. Trois points de licence ([LICENCES_APP.md](LICENCES_APP.md) §4) et la date de la bascule de signature
   ([SIGNATURE.md](SIGNATURE.md)).
4. Création de la boîte `contact@volt.hexoria.fr` (site, sans effet sur l'APK).

## 7. Chemin critique (heures de Paris)

Génération : 11/17 zones à 9h39, fin réestimée **vers 20h** (fourchette 18h-23h), puis validation France (~1-2 h)
→ clé « données » (10 min, Guillaume) → rejeu planificateur avant/après (~2 h) → build x86_64 (~40 min) →
campagne émulateur unique (~3 h, avec accès bornes et Android Auto) → une vague de corrections → build arm64
(~40 min). Au mieux : rejeu et build dans la nuit, campagne le 22/12 au matin, **APK candidate le 22/12 dans
l'après-midi**.

## 8. GO / NO GO

- **GO** pour lancer la chaîne de l'APK dès la validation des cartes : aucune régression mesurée, données q3g
  validées, scripts prêts ([DEMAIN.md](DEMAIN.md)).
- **NO GO** aujourd'hui pour remettre une APK Alpha 5 aux testeurs : cartes 261220 non validées, rejeu des 5
  `ROUTE_FAILED` non fait, accès bornes et cycle Android Auto jamais exécutés dans une APK, campagne émulateur à faire.
