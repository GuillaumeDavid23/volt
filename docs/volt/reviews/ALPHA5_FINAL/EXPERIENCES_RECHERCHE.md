# Expériences recherche (21/12, branche séparée `claude/search-exp-alpha5`)

Demande de Guillaume (21/12 10h17) : banc sans charge concurrente, temporisations
200/400/800 ms, annulation anticipée, index de préfixes des enseignes, sélection
géographique progressive des cartes, stabilité entre frappes. Rien n'est intégré
à la candidate `gm7j0x`.

Conditions : conteneur cloud 4 cœurs, rien d'autre en cours ; 12 départements
(cartes 261110), Places q3g ; 120 requêtes du corpus de diagnostic (une sur 3 de
`diag_80_62.tsv`) ; `volt_search_bench --keystroke_ms` simule la frappe réelle
avec les règles de l'app (temporisation 200 ms, 400 ms après un mot d'une lettre,
rien sous 2 caractères, vie minimale 800 ms de `SearchThrottle`). Temps en ms
après la dernière frappe, p95. Ce sont des mesures de banc, pas du téléphone.

## 1. Frappe réelle, réglages actuels

| Frappe | 1re liste | 1er pertinent | stable | CPU |
|---|---|---|---|---|
| 80 ms/caractère | 313 | 330 | 2 247 | |
| 150 ms | 335 | 335 | 2 149 | 93 s |
| 300 ms | 768 | 774 | 2 194 | 569 s |
| collage | 295 | 295 | 2 180 | |
| 3 effacements (150 ms) | 666 | 457 | 2 815 | |

À 300 ms/caractère la vie minimale de 800 ms domine : la recherche du préfixe
précédent occupe le moteur quand la frappe suivante arrive.

## 2. Temporisations et annulation

> **Remplacé le 22/12** par EXPERIENCES_RECHERCHE_51.md. Ces chiffres mesurent la
> 1re liste du moteur, pas l'écran. Rejoué comme l'écran l'affiche, l'annulation à
> chaque frappe vide la liste pendant la frappe (FB-024). La conclusion ci-dessous
> ne tient plus. (300 ms/caractère sauf mention)

| Variante | 1re liste | pertinent | stable | CPU |
|---|---|---|---|---|
| actuel (vie 800) | 768 | 774 | 2 194 | 569 s |
| vie 400 | 374 | 383 | 2 240 | 608 s |
| vie 0 | 298 | | 2 344 | 630 s |
| annulation à chaque frappe + vie 0 | 285 | 282 | 2 037 | 340 s |
| 150 ms, temporisation 120 seule | 824 (pire) | | | 360 s |
| 150 ms, temporisation 120 + annulation + vie 0 | 202 | 207 | 1 934 | 224 s |

L'annulation anticipée est le seul gain net (1re liste ÷ 2,7 et CPU −40 % à
300 ms). Mais elle revient sur le correctif FB-024 (sur l'émulateur, annuler à
chaque frappe ne montrait rien pendant 4 à 6 s) : le banc ne voit pas ce que
l'écran affiche entre deux frappes (≈ 2 060 listes intermédiaires). Une
temporisation de 120 ms ne sert qu'avec l'annulation et coûte 2,4× le CPU.

## 3. Index de préfixes des enseignes

Les requêtes d'enseigne ont en général le bon résultat vers 250 ms dans le
premier lot (packs Places fusionnés avant les cartes). Le p95 « pertinent »
enseigne (667 ms) vient de quelques requêtes avec commune. Un index dédié
apporterait peu pour l'Alpha.

## 4. Sélection géographique progressive (cartes à plus de 40 km ignorées si
## 10 candidats déjà trouvés)

Pertinence identique sur les 5 corpus 12 dép. : dev 277/328/351, diag
291/328/340, osm 255/298/305, poi 70/75/80, manuel 17/22/25 (top 1/top 5/trouvés).
Frappe 150 ms : 1re liste 335 → 306, stable 2 149 → 2 079, CPU 93 → 83 s. Gain
faible.

## 5. Stabilité entre frappes (frappe préfixe par préfixe, 2 283 frappes)

- 1re liste p50 25, p95 233 ms ; liste complète p50 298, p95 1 933 ms.
- La tête change d'une frappe à l'autre dans 685 cas sur 1 934.
- 107 requêtes sur 120 ont un moment le bon résultat en tête ; 70 le perdent
  ensuite au moins une fois (303 frappes sur 1 184). 264 de ces pertes sont en
  milieu de mot (préfixe partiel, attendu), 39 à une frontière de mot (mot
  entier, souvent la commune ajoutée après le nom). 17 finissent hors tête.
- Les requêtes les plus lentes à se stabiliser contiennent « Saint » ou
  « parc, jardin ».

## Recommandation

Ne rien intégrer à l'Alpha 5. Après l'APK : essayer l'annulation anticipée avec
vie minimale 0 sur l'émulateur (vérifier qu'aucune liste vide ne reste affichée
pendant la frappe, FB-024), puis seulement l'intégrer si c'est vrai. Les
39 pertes de tête à mot entier sont la piste de pertinence suivante (garder le
résultat en tête quand le mot ajouté est sa commune).
