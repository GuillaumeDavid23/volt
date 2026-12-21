# Corpus d'accès 7 : protocole proposé (NON préenregistré)

Statut : proposition à valider par Guillaume. Ce n'est pas encore un préenregistrement. Le fichier PREREG.txt sera
écrit et commité après accord, avant le gel des données candidates et avant tout tirage.

## But

Juger une seule fois la table access q3h et la règle de choix réglées sur C1-C6, contre le pin Places seul. La mesure
doit être appariée, avec intervalles de confiance et test de McNemar.

## Indépendance géographique

- Exclus : les départements de développement, c'est-à-dire les 19 de C6 (02, 14, 22, 27, 28, 29, 35, 50, 53, 59, 60,
  61, 62, 76, 77, 78, 80, 91, 95), plus toute commune à moins de 5 km d'un site C1-C6.
- Problème : dans les 23 cartes du cloud, il ne reste que 56, 75, 92, 94 (et 93 après la zone 18). C'est trop urbain
  pour être représentatif.
- Proposition : tirer dans les départements hors développement des cartes France 261220 validées, en équilibrant par
  région et par densité (urbain, périurbain, rural).
- Le banc tourne dans le cloud. On n'y copie que les mwm nécessaires, sans régénération.
- Places doit fournir les packs q3h de ces départements, gelés par SHA-256 avant le tirage.

## Taille et strates (400 sites)

- 200 témoins : tirage aléatoire parmi tous les lieux q3h des départements de test, pondéré par département.
- 200 sites complexes, tirés en strates :

| Strate | Sites |
|---|---|
| Bornes en parking privé (IRVE) | 40 |
| Centres commerciaux | 35 |
| Grandes surfaces | 30 |
| Aires d'autoroute (2 sens, 1 site par sens) | 30 |
| Double chaussée et terre-plein | 30 |
| Stations-service urbaines | 20 |
| Source unique | 15 |

Précision attendue : ±6 points sur 200 sites à 75 %, et ±4,2 points sur 400.

## Relevé

- Orthophoto IGN au bureau, à la grille de 13 m, avec la même consigne que C6. Pour chaque site : tous les accès
  client avec leur sens, la livraison et un statut (pin faux, non identifiable, sans accueil).
- Double annotation des 200 sites complexes : deux relevés indépendants, faits par des sessions séparées sans accès
  à l'autre relevé. Puis arbitrage écrit des désaccords, et kappa de Cohen publié.
- Confiance haute, moyenne ou basse pour chaque site. Les résultats sont publiés par niveau de confiance.
- Si Guillaume le peut, un sous-ensemble terrain de 20 à 30 sites sur ses trajets habituels. Ces sites seront
  exclus de l'indépendance géographique s'ils sont en 80/62, et rapportés à part.
- Le relevé est commité avant toute mesure.

## Gel

Seront gelés par SHA-256 avant le tirage :
- packs Places q3h et table access ;
- règle de choix (code et paramètres) ;
- cartes ;
- outils `decompose.py` et `campaign2.py`.

## Mesures appariées

Mêmes 4 départs, centrés sur le premier accès client relevé, pour toutes les variantes :
- A : pin q3g ;
- A' : pin q3h ;
- B : accès q3h avec la règle de choix figée ;
- C et D : accès relevés et oracle, pour le diagnostic seulement.

Critères :
- strict 30 m (référence) ;
- v2 ;
- fonctionnel (decompose.py).

Résultats publiés :
- deux métriques : valides et global ;
- séparément pour les accès de parking et les entrées sur rue ;
- par strate et par niveau de confiance ;
- pertes et gains par paire ;
- intervalles de Wilson ;
- McNemar exact ;
- temps de calcul et mémoire du banc.

## Règle de décision (proposée)

Une activation n'est proposée à Guillaume que si toutes ces conditions sont remplies :
- B bat A en strict sur les valides, avec McNemar p < 0,05 ;
- B ne perd pas plus de 2 sites sur les témoins ;
- aucune strate ne perd plus d'un site.

Les 90 % ne seront cités que comme résultat de ce corpus, avec son intervalle, jamais comme un chiffre national. Le
corpus 7 sert une seule fois pour une décision.
