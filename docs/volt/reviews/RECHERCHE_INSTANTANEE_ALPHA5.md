# Recherche instantanée — mesures, causes et stratégie (Alpha 5, 20/12)

Statut : **développé + mesuré sur ordinateur** (moteur C++ réel, `volt_search_bench --typing`). Rien n'est mesuré sur téléphone : les chiffres Android viendront de la campagne finale.

## Mesure

`volt_search_bench --typing` lance une recherche complète pour chaque préfixe tapé (≥ 2 caractères) des 60 requêtes `osm60` (889 frappes), un seul fil, cartes 261110, packs Places + BAN. « first » = premiers résultats, « full » = fin de la recherche.

| Cartes installées | first p50 / p95 / p99 | full p50 / p95 / p99 |
|---|---|---|
| 3 départements (80, 62, 59) | 165-180 / 620-670 / 1 200-1 500 ms | 210-220 / 670-710 / 1 400-1 560 ms |
| 12 départements | 300 / 1 400 / 3 000 ms | 414 / 1 840 / 3 390 ms |

Les deux séries de 12/3 départements ont tourné en parallèle (valeurs un peu gonflées) ; l'écart ×1,7-2 entre 3 et 12 départements est net. Les packs Places ajoutent 10 à 45 ms.

## Causes identifiées

1. **Le dernier mot court est un préfixe** : « carrefour m », « E.Le », « saint r ». Par type de frappe (3 départements) :

   | Frappe | n | p50 | p95 | p99 |
   |---|---|---|---|---|
   | 1 mot, ≤ 2 lettres | 61 | 389 | 693 | 941 |
   | 1 mot, ≥ 3 lettres | 250 | 150 | 413 | 667 |
   | plusieurs mots, dernier ≤ 2 lettres | 202 | 336 | **1 300** | **2 191** |
   | plusieurs mots, dernier ≥ 3 lettres | 376 | 142 | 414 | 619 |

   La queue p95/p99 vient presque entièrement des mots de 1-2 lettres en fin de saisie.
2. **Chaque frappe lançait deux recherches à la suite** : le moteur n'a qu'un fil de recherche (`m_numSearchAPIThreads = 1`) et l'app postait d'abord la recherche « fenêtre » (repères sur la carte, cachée sous le volet pendant la saisie), puis la liste. La liste attendait donc la fin de la première : p50 80 ms, p95 280 ms, p99 590-640 ms par frappe (`--viewport_mode`).
3. **Le coût croît avec le nombre de cartes installées** (recherche « partout » sur toutes les cartes) : ×1,7 à ×2 de 3 à 12 départements. Pour la France entière (≈ 96), il faut borner le travail par saisie courte (voir 4 ci-dessous).

## Fait (commit de cette note)

- **La liste d'abord** : la recherche de la liste part avant celle de la carte (JNI `nativeRunInteractiveSearch`). Gain attendu : la durée de la recherche fenêtre sur chaque frappe (p95 ≈ 280 ms).
- **1 caractère** : pas de recherche moteur ; les onglets historique et catégories restent affichés. Les recherches courtes utiles à 2 caractères (BK, WC, A1) et 3 (CHU) passent normalement. Les commandes cachées `?…` ne sont pas concernées.
- **Affinage instantané sur l'appareil** : à chaque frappe, les lignes déjà affichées qui ne répondent plus au texte (chaque mot tapé doit commencer un mot du nom, du type ou de l'adresse, accents ignorés) disparaissent tout de suite, dans le même ordre. Rien n'est ajouté ni réordonné, et la liste n'est jamais vidée : pas de scintillement. Le clic garde la position moteur du résultat. Coût : quelques dizaines de lignes comparées, négligeable sur le fil principal.
- **Pause plus longue après un mot d'une lettre** suivant d'autres mots (« carrefour m ») : 400 ms au lieu de 200 ms. C'est la frappe la plus chère, et la lettre suivante arrive presque toujours avant.
- Inchangé : l'annulation de la recherche périmée (`SearchEngine.cancel()` avant chaque recherche), la garde FB-024 (une recherche vit au moins 800 ms pour afficher quelque chose pendant la saisie), et le filtre qui n'affiche que des résultats correspondant encore au texte.

## Stratégie proposée par longueur (Guillaume, 20/12)

| Saisie | Aujourd'hui | Cible |
|---|---|---|
| 1 caractère | historique et catégories (fait) | + favoris et suggestions locales filtrés sur la lettre |
| 2 caractères | moteur complet | index de préfixes préconstruit (enseignes, communes, sigles BK/WC/A1) + carte locale seulement |
| 3 caractères | moteur complet | + communes, enseignes et lieux proches (packs Places FTS, déjà indexés en préfixes 2 et 3) |
| ≥ 4 caractères | moteur complet + packs | inchangé, avec fautes de frappe et enrichissement progressif |

À étudier ensuite, dans cet ordre :
1. **Recherche « partout » bornée pour les saisies courtes** (≤ 3 caractères) aux cartes autour de la position et de la fenêtre. Une destination nommée en entier (≥ 4 caractères, ou une commune reconnue) cherche toujours partout. C'est la condition pour tenir à l'échelle France.
2. **Index de préfixes 2-3 caractères** construit avec les packs (enseignes, sigles, communes), lu en quelques ms.
3. **Cache des recherches successives** : réutiliser les résultats du préfixe précédent comme base (déjà fait côté affichage), et côté moteur garder les ensembles de candidats d'un mot complet.
4. **Mesure téléphone** dans la campagne finale : temps jusqu'aux premières suggestions (cible < 100 ms, assurée par l'affinage local), temps jusqu'au premier résultat pertinent (cible p95 < 200 ms), fil principal (aucun travail de recherche dessus, à vérifier au profileur).

## Rejouer

```
volt_search_bench --mwm_path=<parent des cartes> --data_path=<data> --packs_dir=<packs> --typing --scenarios=osm60.tsv
# recherche fenêtre seule : --viewport_mode
```
