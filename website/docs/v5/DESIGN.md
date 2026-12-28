# Direction de la V5

Identité conservée : bleu nuit, cyan pour l'action, vert menthe pour l'énergie, ambre pour l'incertain, Roboto Flex,
logo actuel. Les jetons sont dans `src/styles/global.css`, couche `tokens`.

## L'idée

Le trajet calculé ou rejoué par le vrai VoltNav devient l'interface de la page. L'accueil montre l'application au
travail : un guidage enregistré, des résultats du moteur, des captures de l’application, chacune avec la version dont elle vient (`screenshots.json`). Les captures du guidage viennent de la version candidate `49168f1c`, pas de l’Alpha 6.1 distribuée : le site le dit sous chaque image. Aucune image n'illustre
une fonction qui n'existe pas.

## Règles

- Un titre porte sa section seul. Pas de petit libellé au-dessus, pas de tiret décoratif, pas de capitales espacées.
- Pas de dégradé, pas de violet, pas d'emoji, pas de verre dépoli, pas d'ombre sur un élément au repos (le cadre du
  téléphone est l'exception).
- Pas de rangée de cartes identiques. Deux sections voisines n'ont pas la même composition.
- Titres sur deux lignes au plus, de 320 à 3440 px. Texte courant à 16 px ou plus.
- Les filets fins restent dans les fragments d'interface (`.ui`, `data-ui`), les tableaux et les formulaires.
- Une image dit ce qu'elle est : version, support, date (`.cap5`, texte tiré de `screenshots.json`).
- L'état d'une fonction s'écrit en mots (`.state5`) : disponible en test, expérimental, en développement.
- Animation : `transform` et `opacity`, 300 ms au plus pour une réponse à un geste. `prefers-reduced-motion` coupe les
  déplacements et arrête le rejeu automatique. Le rejeu a un bouton pause.

## Le kit

Fin de `global.css`, bloc « V5 kit » : `.sec` (section), `.h-sec` et `.h-sub` (titre et chapeau), `.light` (fond blanc),
`.ui` (fragment d'interface, thème `day` possible), `.seg5` (choix segmenté), `.range5` (curseur, variable `--p`),
`.phone5` (cadre de téléphone), `.cap5` (légende), `.state5` (état), `.link5` (lien fléché), `.reveal` avec `--i`
(entrée échelonnée).

## Composants de l'accueil

`src/components/v5/` : `Hero`, `Simulator`, `Routes`, `Navigation`, `AndroidAuto`, `Energy`, `Charging`, `Powertrains`,
`Offline`, `Privacy`. `src/pages/index.astro` les ordonne et porte les métadonnées.

Méthode suivie : skill `taste-skill` (direction tirée « The product performs », graine 1354848899, palette et
typographie de la marque conservées).
