# Passe « recherche naturelle » (2e Alpha 6)

Demande : une recherche qui répond comme on l'attend. Un mot de catégorie donne les vrais lieux de
cette catégorie autour de soi. Une enseigne donne ses magasins du plus proche au plus loin. Une commune
tapée garde la priorité, même mal orthographiée. Les exemples ci-dessous prennent d'autres villes que
celles des essais réels.

## Défauts, du plus gênant au moins gênant

1. Un mot de catégorie donne des lieux qui n'en sont pas. « hôpital » affichait des cabinets
   médicaux, des centres de PMI et des maisons de retraite. Deux causes :
   - `data/categories.txt` rangeait `amenity-doctors` dans le groupe `@category_hospital` ;
   - les packs Places classent en `services.hospital` des CMP, EHPAD, mutuelles et cabinets. Dans un
     département mesuré, seuls 106 lieux sur 365 portent un mot d'hôpital dans leur nom.
2. Une fiche hors de sa commune passe en tête. Exemple : un « Centre Hospitalier de X » d'une source
   non confirmée, placé à la mairie d'un autre village.
3. Les résultats partent du centre de la carte quand la carte a été déplacée, et non de la position.
4. Des lieux nommés seulement « Parking » passent avant les parkings nommés (« parking <ville> »).
   Ce défaut n'est pas corrigé, voir « Hors de cette passe ».
5. Après un deuxième mot (« clinique ver »), les cinq premières lignes sont des rues qui ne
   complètent que le dernier mot (« Rue de Verdun »).
6. « Lieu introuvable ? » s'affiche pendant la frappe, pour un texte plus court que celui tapé.
7. Le bandeau « carte manquante » s'affiche pour une commune dont le nom contient le mot tapé
   (« hôpital » → L'Hôpital, en Moselle).
8. « borne » donne des bouches d'incendie avant les bornes de recharge.

## Corrections

- `categories.txt` : `amenity-doctors` sort du groupe hôpital. En français, « borne d'incendie »
  devient « poteau d'incendie » et « Parking à vélo » devient « Stationnement vélo ».
- Packs (`places.cpp`, `SearchUncached`) :
  - `NameSupportsCategory` : un lieu classé hôpital ou pharmacie dont le nom ne contient aucun mot
    de la catégorie (hôpital, clinique, CH, CHU, maternité… ; pharmacie…) voit son score multiplié
    par 0,35. Il reste premier quand on tape son propre nom (`NameAsked`).
  - Position douteuse : le nom finit par « de <commune> », cette commune n'est pas celle de la
    fiche, aucun centre de cette commune n'est à moins de 5 km, et SIRENE ne confirme pas la fiche.
    Le score est alors multiplié par 0,2.
  - Commune seule : quand chaque mot tapé ne correspond qu'à la commune contenue dans le nom
    (« hôpital » → « Mairie de L'Hôpital-Camfrout »), le score est multiplié par 0,35.
- `processor.cpp` : le pivot est la position dès qu'elle est connue. La vue de la carte ne compte
  plus que pour la recherche dans la zone affichée. Une commune tapée reste prioritaire, puisque la
  lecture de la commune passe avant le pivot.
- `ranker.cpp` : après d'autres mots, seule une commune est proposée en complément, plus les rues.
- App : « Lieu introuvable ? » s'affiche seulement si la recherche finie porte sur le texte affiché.
  Le bandeau de carte manquante exige tous les mots du nom de la commune.

## Compléments du 23/12 au soir

- Un lieu nommé de la commune tapée peut s'ajouter tout en bas de la liste, jusqu'à 30 lieux
  (`kMaxPlacesInNamedTown`). Une commune de 30 parkings n'en montrait que 10. Le haut de la liste ne change
  pas, et les lieux nommés seulement « Parking » n'y sont pas ajoutés.
- Les mots de catégorie français sont reconnus quelle que soit la langue du clavier. Avec un clavier
  anglais, « hopital » donnait un arrêt de bus nommé ainsi, et « borne » une ville des Pays-Bas.
- Essai écarté : mettre les parkings nommés de la commune avant ses « Parking » sans nom. Le corpus
  de développement passait de 285 à 282 en tête.
- Mesures après ces deux compléments :
  - bout en bout : identique ;
  - développement : 285/328 en tête et dans les 5 premiers, 354 trouvées au lieu de 353 ;
  - holdout gelé : pas remesuré.

## Mesures (bureau, cartes Somme + Pas-de-Calais, packs q3g)

Les mesures sont faites avec `volt_search_bench`, qui a deux nouvelles options :
- `--details` donne la provenance (carte, pack ou suggestion), le type et la distance ;
- `--suggests` demande les suggestions, comme le fait la barre de l'app.

| Corpus | Avant | Après |
|---|---|---|
| Bout en bout, 151 recherches (`e2e_search.tsv`) | 113 en tête, 124 dans les 5 premiers | identique, ligne à ligne |
| Développement, 360 recherches (`dev_80_62.tsv`) | 285 en tête, 328 dans les 5 premiers | identique ; 2 lignes remontent d'un rang |
| Holdout gelé, 534 recherches (totaux seulement) | 391 en tête, 431 dans les 5 premiers, 510 trouvées | 389, 432, 511 |
| Scénarios de la passe, 177 recherches, 5 positions | — | les têtes de liste qui changent sont vérifiées à la main |

Sur le holdout, une seule baisse se répète d'une mesure à l'autre : une recherche avec faute passe
du 1er au 5e rang. Elle reste en retirant chacune des règles de cette passe, une par une. L'autre
écart en tête vient du bruit du banc : deux mesures de la version d'avant donnent 142 puis 141 sur
les 168 recherches avec faute.

Une première version déclassait aussi les lieux au nom générique (« Parking », « Aire de jeux »).
Elle a fait baisser le corpus de développement de 285 à 271 en tête. Pour « aire de jeux » ou
« se garer », c'est l'aire la plus proche qui compte, nommée ou non. Cette règle a donc été retirée.

Ce banc mesure le moteur. Il ne vaut pas validation sur téléphone.

## Hors de cette passe

Ces points ne sont pas corrigés ici :
- Données à corriger dans q3h :
  - noms anglais d'Overture préférés au nom SIRENE (« Hospital Center … ») ;
  - noms dans une autre écriture (gare en chinois) ;
  - catégories erronées : commerces non alimentaires classés supermarché, un lavage auto classé
    agence immobilière.
- Parkings nommés seulement « Parking » avant les parkings nommés : la règle essayée faisait
  régresser le corpus.
- Doublons entre une commune Places et la ville de la carte.
- Monuments absents d'un pack (cathédrale).
- Adresse complète avec commune tapée, quand une commune voisine a la même rue.
