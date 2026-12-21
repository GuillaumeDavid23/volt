# Consigne de relevé des accès (corpus 7)

Écrite avant le relevé. La même consigne vaut pour la première annotation (400 sites) et pour la seconde,
indépendante (200 sites complexes).

## Image

Une image par site, `img/<id avec « : » remplacé par « _ »>.jpg`, 900 × 900 px, couvrant 320 m × 320 m autour du pin.
- Fond : orthophoto IGN (Licence Ouverte).
- Étoile jaune : le pin Places, c'est-à-dire la destination actuelle.
- Grille : 24 colonnes A à X (ouest vers est) et 24 lignes 1 à 24 (nord vers sud) ; une case fait environ 13 m.
- Voies OSM :
  - jaune ou orange : routes principales ; blanc : rues ; bleu clair : voies de service et allées ;
  - pointillé : accès privé, interdit ou livraison ;
  - flèche : sens unique.
- Tirets bleus : parkings OSM. Trait rouge : clôture ou mur OSM. Croix rouge : barrière OSM.
- OSM n'est qu'un indice : ce qui fait foi est ce qu'on voit sur l'orthophoto. Le nom en bas de l'image est celui de
  Places.

## Ce qu'on relève

Pour chaque site, on identifie l'établissement nommé : enseigne visible, bâtiment, pistes, bornes, parking. On
relève ensuite TOUS les accès automobiles légitimes. Un accès est noté par la case où la voie d'accès franchit la
limite du site (entrée du parking, de la piste ou de la cour), pas par le bâtiment.

| Type | Sens |
|---|---|
| client:K16 | accès client certain (entrée de parking client, piste de station, cour ouverte au public) |
| client?:K16 | accès client probable mais incertain |
| urbain:L12 | commerce sur rue sans parking propre : la case du trottoir devant la porte |
| livraison:F11 | accès de livraison ou de personnel, quand on le distingue |

Plusieurs accès sont séparés par « ; », clients d'abord. Exemple : `client:K16;client?:O18;livraison:F11`.

Le sens d'un accès (entrée seule ou sortie seule) se note dans les notes, par exemple « O18 sortie seule ».

À la place des accès, l'un de ces statuts :
- `pin_faux` : aucun établissement de ce type à l'endroit du pin ni à proximité immédiate (champ, maison, autre
  activité évidente) ;
- `non_identifie` : impossible de savoir quel bâtiment est l'établissement ;
- `pas_client` : établissement sans accueil du public en voiture (bureau, siège, entrepôt, exploitation).

Bornes de recharge : l'accès est l'entrée du parking où sont les bornes, pas la borne elle-même. Aires d'autoroute :
on relève seulement le côté où se trouve le pin, avec la bretelle d'entrée de l'aire. On note dans les notes si
l'aire est accessible des deux sens.

Confiance du relevé :
- haute : établissement et accès vus sans ambiguïté ;
- moyenne : établissement identifié, accès probable ;
- basse : identification ou accès incertains (arbres, image ancienne, chantier).

## Format

TSV avec l'en-tête `id	entrances	confidence	notes`, une ligne par site, dans l'ordre de corpus7.tsv. Les notes
sont courtes, sans tabulation.

## Indépendance

Chaque annotation se fait sans voir les autres relevés du corpus 7. Elle se fait aussi sans voir les résultats de
routage du corpus 7, ni la table d'accès q3h, ni les fichiers de confiance.
