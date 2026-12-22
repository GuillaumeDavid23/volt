# Recherche Alpha 5.1 : banc corrigé, annulation, stabilité (22/12)

Demandé par Guillaume le 21/12 à 23h26 (contre-expertise de f223db20). Tout est sur la
branche expérimentale `claude/search-exp-alpha5`. L'Alpha 5 candidate (2f03315d) ne
change pas.

Conditions : conteneur cloud à 4 cœurs, sans autre charge ; 12 départements (cartes
261110), Places q3g ; 120 requêtes de diagnostic (`diag_ks.tsv`). Les temps sont
comptés depuis la dernière frappe. Ce sont des mesures de banc, pas des mesures sur
téléphone (voir la campagne émulateur à la fin).

## 0. Ce qui change par rapport à f223db20

Le banc de f223db20 mesurait la première liste **du moteur**, pas ce que l'écran
affiche. Le banc rejoue maintenant l'écran à partir des lots de toutes les recherches,
comme `SearchFragment` les traite :
- n'est affichée que la recherche la plus récente, et seulement si son texte va encore
  avec le champ ;
- à chaque frappe, les lignes qui ne vont plus sont retirées (`narrowTo`) ;
- une liste qui ne va plus du tout avec le texte est vidée.

Ce rejeu **renverse la conclusion de f223db20** : annuler à chaque frappe vide l'écran
pendant presque toute la frappe à 300 ms par caractère. Le défaut FB-024 se reproduit
donc, et le gain annoncé (768 → 285 ms) n'était qu'un gain moteur.

Autres corrections du banc :
- les temps incluent l'attente du moteur (une seule recherche à la fois) ;
- les résultats sont identifiés par leur identifiant de carte, ou par le nom et la
  position pour Places, si bien que deux magasins de même nom restent distincts ;
- les percentiles sont donnés avec leur effectif ;
- les taux de réussite sont calculés sur toutes les requêtes, de 100 à 2 000 ms ;
- l'ancien indicateur « stable » (1re apparition du top 5 final) est conservé pour
  comparaison.

Les nouveaux indicateurs, tous mesurés sur l'écran rejoué :
- `shown_first` : 1re liste affichée ;
- `relevant` : bon lieu dans le top 5 ;
- `durable` : bon lieu dans le top 5 qui y reste jusqu'à la fin ;
- `top1_settled` : dernier changement de la 1re ligne ;
- `top5_settled` : dernier changement des 5 premières lignes ;
- `empty` : temps de liste vide, après la dernière frappe et sur toute la frappe ;
- CPU et mémoire.

## 1. Stratégies de lancement (un passage chacune ; bruit mesuré ± 30-60 ms au p95)

S0 = l'app actuelle : temporisation de 200 ms (400 ms après un mot d'une lettre), vie
minimale de 800 ms, pas d'annulation à la frappe.
S1 = annulation à chaque frappe, sans vie minimale.
S2 = la vie minimale ne protège la recherche en cours que jusqu'à son 1er lot.
S3 = la vie minimale ne s'applique que s'il n'y a aucune liste compatible à l'écran.
S5 = attente maximale : une recherche part au plus tard 400 ms après la 1re frappe en
attente, même si la frappe continue.
S4 = temporisations propres à l'effacement (100 ms) et au collage (0 ms).

| Frappe | Stratégie | 1re liste p95 | durable p95 | top 1 définitif p95 | liste vide sur toute la frappe | CPU |
|---|---|---|---|---|---|---|
| 300 ms | S0 (actuelle) | 0 | 474 | 1 288 | 31 s | 614 s |
| 300 ms | S1 annulation à chaque frappe | 236 | 313 | 818 | **464 s** (FB-024) | 358 s |
| 300 ms | S2 vie jusqu'au 1er lot | 0 | 257 | 1 125 | 36 s | 616 s |
| 300 ms | S3 vie seulement si écran vide | 0 | 246 | 939 | 35 s | 593 s |
| 150 ms | S0 | 297 | 313 | 848 | **386 s** | 96 s |
| 150 ms | S1, S2, S3 | 338-373 | 342-378 | 919-1 148 | 387-388 s | 99-108 s |
| 150 ms | S5 attente max 400 ms | 0 | 360 | 1 289 | 53 s | 363 s |
| 150 ms | S3 + S5 | 0 | 239 | 811 | 53 s | 322 s |
| 80 ms | S0 | 312 | 317 | 854 | 220 s | 89 s |
| 80 ms | S3 + S5 | 174 | 251 | 868 | 57 s | 198 s |
| collage | S0 | 314 | 314 | 893 | 30 s | 93 s |
| collage | S4 collage sans attente | **98** | **98** | 763 | 6 s | 98 s |
| 3 effacements (150 ms) | S0 | 712 | 749 (n 87) | 2 199 | 452 s | 133 s |
| 3 effacements | S1 / S3 | 650 / 685 | 701 / 685 | 2 104 / 2 148 | 450 s | 120 / 124 s |
| 3 effacements | S4 effacement 100 ms | 847 | 914 | 2 129 | 478 s | 162 s |

Constats :
- **À 150 ms par caractère, l'app actuelle n'affiche rien pendant toute la frappe** : la
  temporisation de 200 ms repart à chaque frappe, donc aucune recherche ne part avant
  la pause. Liste vide médiane 3,2 s par requête. Ni l'annulation ni la vie minimale n'y
  changent quoi que ce soit (S0 à S3 identiques, ce qui donne au passage le bruit de
  mesure). Seule l'attente maximale (S5) corrige ce point.
- **À 300 ms**, une liste est déjà affichée à la dernière frappe (rangées réduites
  localement). S3 divise le p95 « durable » par 2 (474 → 246) sans vider l'écran.
  S1 vide l'écran (FB-024).
- **Collage** : supprimer la temporisation quand plusieurs caractères arrivent d'un coup
  fait passer la 1re liste de 314 à 98 ms, sans coût. C'est le gain le plus simple.
- **Effacement** : une temporisation courte après effacement aggrave les choses, car
  chaque effacement lance une recherche que la vie minimale protège. Aucune stratégie ne
  réduit la liste vide après un effacement : `resultsFit` vide la liste dès que le
  texte raccourcit. Piste pour la 5.1 : après un effacement, réafficher la dernière
  liste du texte plus court s'il y en a une.

## 2. Comparatif répété (3 passages alternés, moyenne ± IC 95 %)

| Indicateur (p95 sauf mention) | 150 ms S0 | 150 ms S3+S5 | 300 ms S0 | 300 ms S3 |
|---|---|---|---|---|
| 1re liste affichée | 310 ± 47 | **0** | 0 | 0 |
| pertinent durable | 311 ± 47 | **244 ± 26** | 646 ± 345 | **251 ± 35** |
| top 1 définitif | 857 ± 380 | 925 ± 509 | 1 165 ± 163 | **742 ± 356** |
| top 5 définitif | 2 100 ± 602 | 1 973 ± 624 | 2 221 ± 1 267 | 1 835 ± 767 |
| liste vide, total sur 120 requêtes | 386 ± 1 s | **54 ± 4 s** | 31 ± 1 s | 37 ± 5 s |
| durable atteint à 300 ms (toutes requêtes) | 81,7 ± 8,3 % | 86,1 ± 2,4 % | 78,9 ± 1,3 % | 86,1 ± 1,3 % |
| CPU (s) | 85 ± 29 | 309 ± 71 (×3,6) | 581 ± 76 | 601 ± 117 (≈) |
| 1re ligne finale juste (/120) | 90 | 90 | 90 | 90 |
| idem avec « garder la tête » | 90 | 91,3 | 92,3 | 92,0 |
| top 1 définitif avec « garder la tête » | 776 | 786 | 1 110 | 677 |

IC à 95 % (loi de Student, 3 passages). Les intervalles des p95 restent larges : les
écarts de moins de 100 ms ne sont pas démontrés. Les écarts nets sont la liste vide à
150 ms (386 → 54 s) et le pertinent durable à 300 ms (646 → 251).

## 3. Stabilité du classement : pourquoi la bonne tête se perd

Frappe préfixe par préfixe (`--explain_top`), sur les 120 requêtes. 107 d'entre elles
ont eu un moment le bon lieu en tête, et 70 l'ont perdu ensuite, sur 303 frappes au
total. Classement par cause, la 1re ligne étant comparée au lieu attendu :

| Cause (1re ligne au moment de la perte) | milieu de mot | mot entier | finit hors tête |
|---|---|---|---|
| autre résultat du classement | 83 | 8 | 3 |
| même endroit (≤ 500 m), autre nom | 59 | 8 | 3 |
| doublon de même nom dans le top 5 | 50 | **9** | **5** |
| commune ou lieu-dit en tête | 37 | 4 | 3 |
| fusion cartes/Places (sources différentes) | 24 | 8 | 2 |
| plus proche de la personne | 12 | 2 | 1 |
| total | 264 | 39 | 17 |

Lecture des causes :
- **« Même endroit, autre nom »** : souvent le même lieu sous un autre nom, par exemple
  « Hôtel Mercure Centre Gare » pour « Mercure Saint-Omer », ou « Mairie de
  Fieffes-Montrelet ». Une partie de ces « pertes » est donc un artefact du jugement par
  le nom. Une autre partie est un doublon cartes/Places non fusionné.
- **Doublons de même nom** dans le top 5 : par exemple « Optic 2000 » ou « Intermarché
  Super », présents deux fois (une fiche de carte, une fiche Places). La bonne fiche
  passe 2e. C'est la 1re cause des pertes à mot complet (9 sur 39) et des requêtes qui
  finissent hors tête (5 sur 17).
- **Commune en tête** pendant la frappe de « nom + commune », par exemple « Foyer
  Ovillers-la-Bo » → « Ovillers-la-Boisselle ».
- **Fusion cartes/Places** : la tête passe d'une source à l'autre.
- Les pertes en milieu de mot (264) sont surtout attendues, puisqu'un préfixe partiel
  est ambigu.

### Stabilité conditionnelle (« garder la tête tant qu'elle répond au texte »)

Règle testée en rejeu, sans toucher au moteur : la 1re ligne affichée reste 1re
- tant qu'elle répond encore à tous les mots tapés ;
- et tant que le moteur la garde dans ses 3 premiers ;
- sauf si le nouveau premier est nettement meilleur (son nom répond à tout le texte et
  celui de l'ancien non).

Elle ne fige jamais un résultat que le moteur a fait sortir du top 3.

Résultat : aucun cas où la règle fige une mauvaise tête. Sur 120 requêtes, la 1re ligne
finale est juste dans 90 cas sans la règle, et dans 90 à 93 cas avec. Le top 1
définitif p95 baisse un peu (300 ms : 1 165 → 1 110 ; S3 : 742 → 677), ce qui reste
dans le bruit. Le changement de la 1re ligne entre deux lots n'est donc pas la cause
principale de l'instabilité. Les causes principales sont les doublons de même nom et
le même lieu sous deux noms (§3), qui relèvent de la fusion cartes/Places, pas d'une
règle d'affichage.

L'objectif « −50 % des pertes à mot complet » n'est pas mesuré avec cette règle : elle
ne vit que dans le rejeu temps réel, pas dans la frappe préfixe par préfixe. Le levier
mesurable est la fusion des doublons (9 + 8 des 39 pertes).

## 4. Sécurité du clic et réponses tardives


Chemin d'un toucher : `SearchAdapter` lie chaque ligne à `(SearchResult, ordre moteur)` ;
le clic appelle `SearchFragment.showSingleResultOnMap(result, index)`, qui appelle
`SearchEngine.selectResult(index)`. Le JNI ouvre alors `g_results[index]` : c'est la
**dernière liste reçue par le natif**, pas forcément celle affichée.

Le natif remplace `g_results` à chaque lot de la recherche la plus récente (filtre
`g_queryTimestamp > timestamp`). L'écran, lui, n'accepte un lot que si son horodatage est
celui de la recherche en cours **et** que son texte va encore avec le champ (`resultsFit`).

Cas où la ligne touchée n'est pas la destination ouverte :

1. **Correction de frappe** (cas réel, pas une course) : l'écran montre la liste de
   « carref », réduite à la frappe ; la recherche « carrefour » est en cours ; on corrige en
   « carrefoux ». Les lots de « carrefour » sont refusés par l'écran (ils ne vont plus avec
   le champ), mais ils remplacent quand même `g_results`. Toucher la 2e ligne affichée ouvre
   alors le 2e résultat de « carrefour ».
2. **Lot arrivé pendant le toucher** : `notifyDataSetChanged` relie les lignes à la nouvelle
   liste entre l'appui et le relâcher. Le clic part au relâcher, avec le résultat lié à ce
   moment-là : on ouvre ce qui est sous le doigt au relâcher, pas ce qu'on a vu à l'appui.
3. **Fenêtre de quelques ms** entre la mise à jour de `g_results` (fil natif) et celle de
   l'écran (fil principal).

Réponses tardives et cas A → B → A : rien d'obsolète n'est affiché. Une recherche
annulée ne peut ni remplacer la liste ni terminer la recherche en cours, puisque le natif
ignore les horodatages plus anciens et que l'écran exige l'horodatage exact pour
`onResultsUpdate` et `onResultsEnd`. En A → B → A, la 2e recherche A a son propre
horodatage, donc les lots de la 1re sont ignorés. Le seul défaut est le cas 1 ci-dessus.

Correctif proposé pour la 5.1 (non codé dans la candidate) :
- le natif numérote chaque liste qu'il remplace (génération) et la transmet avec le lot ;
- le clic passe (génération, index) ; si la génération n'est pas celle affichée, le natif
  cherche le résultat par identité (feature id, ou nom et position pour Places) dans la
  liste qu'il tient. S'il ne le trouve pas, on ouvre le résultat affiché par ses
  coordonnées, comme pour une étape (`MapObject`) ;
- le résultat est mémorisé à l'appui (`ACTION_DOWN`), et le clic est ignoré si la ligne
  a été reliée à un autre lieu avant le relâcher ;
- un test JVM du modèle (génération, identité) et un test Robolectric du cas 1.


## 5. Cartes à 40 km et index des enseignes

La sélection à 40 km reste une expérience, non activée. La pertinence identique sur 5
corpus de 12 départements ne prouve pas son innocuité à l'échelle de la France. À
tester quand les cartes 261220 seront dans le cloud : 3, 12 et 30 départements puis la
France ; recherche locale et lointaine ; enseigne + commune distante ; homonymes ;
cartes manquantes ; sans GPS ; pendant le guidage. L'index des enseignes n'est pas
développé : les packs répondent déjà dès le 1er lot.

## Campagne émulateur ciblée recherche (après la campagne Alpha 5, pas avant)

Le banc C++ rejoue le comportement de l'écran ; il ne voit ni le clavier, ni le fil
principal, ni l'affichage réel. Cette campagne mesure ce que la personne voit. Une
seule passe, sur l'APK x86_64 de la candidate, puis la même sur l'APK 5.1 retenue. Les
deux APK sont lancées en alternance, 3 passages chacune.

Instrumentation (APK de mesure seulement, pas dans l'APK remise) : un journal
`VoltSearchTrace` horodate chaque frappe, chaque lancement et chaque annulation, chaque
lot reçu (accepté ou refusé, avec sa raison), chaque changement de la liste affichée
(nombre de lignes, 5 premières identités) et chaque clic (identité touchée et identité
ouverte). L'écran est filmé (`adb shell screenrecord`) pour contrôler le journal.

Saisie : `adb shell input text` caractère par caractère, avec des intervalles réglés.
Le clavier logiciel (composition, correction automatique) se teste à part, à la main.

| # | Cas | Ce qu'on vérifie |
|---|---|---|
| 1 | Frappe régulière à 80, 150 et 300 ms | 1re liste affichée, 1er pertinent, top 5 stable, durée de liste vide |
| 2 | Frappe irrégulière (pauses de 0,5 à 2 s au milieu d'un mot) | pas de liste vide prolongée, pas de résultat obsolète |
| 3 | Collage d'une requête entière | délai jusqu'à la 1re liste |
| 4 | 3 effacements successifs, puis effacement d'un mot | rien d'incompatible affiché, liste revenue |
| 5 | Remplacement complet de la requête (tout sélectionner, retaper) | aucune ligne de l'ancienne requête |
| 6 | Correction de la commune (« carrefour moreiul » → « moreuil ») | le cas 1 du clic : la ligne touchée = le lieu ouvert |
| 7 | Accents et apostrophes (« l'hôtel », « Sainte-Cécile ») | mêmes résultats qu'en ASCII |
| 8 | Composition et correction automatique du clavier Gboard | aucune recherche bloquée, aucune liste vide prolongée |
| 9 | Recherches successives rapides (5 requêtes en 10 s) | aucune liste d'une requête précédente |
| 10 | Recherche vocale (texte injecté d'un coup) | comme le collage |
| 11 | Retour arrière puis réouverture de la recherche | liste et requête restaurées, pas de double recherche |
| 12 | Écran froid (1er lancement) et chaud | écart de la 1re liste |
| 13 | Toucher une ligne pendant qu'une liste arrive (script : toucher 20 ms avant le lot attendu) | ligne touchée = lieu ouvert |
| 14 | Cas A → B → A rapide | rien d'obsolète, fin de recherche correcte |

Critères : aucun retour de FB-024 (aucune liste vide plus de 1 s pendant la frappe à
150 ms quand une liste compatible existait), aucune réponse obsolète affichée, aucun clic
vers un autre lieu. Ensuite, une vérification courte sur le S26 Ultra : cas 1, 6, 8 et 13.


## 6. Critères de Guillaume (§6)

| Critère proposé | Résultat banc | Verdict |
|---|---|---|
| Aucun retour de FB-024 | S1 le reproduit (464 s de liste vide) ; S3 et S3+S5 non (37 s, 54 s) | S3/S5 ✓, S1 ✗ |
| Aucune réponse obsolète affichée | vrai dans le modèle de l'écran ; à confirmer à l'émulateur (cas 2, 9, 14) | à vérifier |
| Aucun clic vers un mauvais lieu | **défaut trouvé dans la candidate** (§4, cas 1) ; correctif proposé, non codé | ✗ aujourd'hui |
| Pas de régression de pertinence finale | 1re ligne finale juste 90/120 partout ; 90-93 avec « garder la tête » | ✓ |
| 1re liste p95 ≈ 300 ms ou moins | 0 ms à 150 et 300 ms avec S3+S5 ; 174 ms à 80 ms ; collage 98 ms | ✓ |
| 1er pertinent p95 ≤ 350 ms | durable 244 (150 ms), 251 (300 ms) | ✓ |
| CPU −25 % à 300 ms | S3 : ≈ 0 % (601 contre 581 s) ; seul S1 donne −42 %, mais il reproduit FB-024 | ✗ (compromis) |
| −50 % des pertes à mot complet | non atteint par une règle d'affichage ; levier = fusion des doublons | ✗ |
| Stabilisation ≤ 1 200 ms (top 5) | top 5 p95 1 835-1 973 ; top 1 p95 742-925 | top 1 ✓, top 5 ✗ |

## 7. Recommandation pour l'Alpha 5.1

Rien dans l'Alpha 5. Pour une Alpha 5.1, je propose, par ordre de rapport gain/risque :

1. **Collage sans temporisation** : 1re liste 314 → 98 ms, sans coût CPU. Quelques
   lignes dans `SearchFragment`, plus un test JVM de `SearchRefine`.
2. **Correctif du clic** (§4) : génération de la liste et identité du lieu touché. C'est
   un défaut réel de la candidate, rare mais grave (mauvais lieu ouvert).
3. **Vie minimale seulement si l'écran est vide (S3) + attente maximale 400 ms (S5)** :
   - la liste vide pendant la frappe à 150 ms passe de 386 à 54 s ;
   - pertinent durable p95 : 311 → 244 ms à 150 ms, 646 → 251 ms à 300 ms ;
   - aucune régression de pertinence ;
   - coût : CPU ×3,6 à 150 ms (×2,2 à 80 ms, ≈ à 300 ms). L'effet batterie est à
     mesurer sur le S26 avant de décider. Une attente maximale de 600 ms est le
     compromis suivant à mesurer si le coût gêne.
4. **Fusion des doublons de même nom** (fiche carte + fiche Places au même endroit) :
   c'est la 1re cause de perte de la bonne tête à mot complet et de fin hors tête. Elle
   touche la fusion C++ (places_merge), donc elle demande un passage sur les bancs de
   pertinence complets.
5. « Garder la tête » : sans risque mesuré mais avec un gain dans le bruit. À garder en
   réserve, pas prioritaire.

L'annulation immédiate (S1) n'est pas recommandée : à l'écran, elle reproduit FB-024.
La baisse de CPU de 25 % n'est pas atteignable sans ce défaut avec ces stratégies.
Prochaine étape : coder 1 à 3 sur la branche expérimentale, puis faire la campagne
émulateur ciblée (§5) après celle de l'Alpha 5.
