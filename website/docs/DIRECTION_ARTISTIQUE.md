# Direction artistique du site VoltNav : « La ligne d'énergie »

Version 1, 18/12/2026. Cohérente avec l'interface Alpha 4.5 « A3 hybride » validée le 18/12.

## 1. Ce que la recherche a montré (relevé du 18/12/2026, 1440 × 900)

Relevé fait sur Apple, Rivian, Google Maps, Waze, A Better Routeplanner, Chargemap, PUMP, Polestar, Linear, Arc, Raycast (Tesla a refusé l'accès automatisé). Planche privée : `/mnt/project-files/site/recherche/references-sites-1440.jpg` (captures de sites tiers, jamais publiées ni versionnées).

| Observation | Qui | Ce qu'on en retient |
|---|---|---|
| Un seul titre énorme, une phrase, un seul bouton principal | Apple (80 px, -1,2 px), Raycast, Linear | Le hero dit une chose. Pas de sous-titre de trois lignes. |
| Le produit montré en vrai, pas en illustration | Linear (vraie interface), Polestar (photo plein cadre) | Notre preuve, c'est la carte et le moteur : on montre des trajets calculés, pas des pictos. |
| Typographie maison étroite, chiffres très présents | Polestar Unica, PUMP Monument Narrow, Rivian | Nos chiffres (km, %, min) sont le visuel. Roboto Flex permet l'axe de largeur sans police payante. |
| Bandeaux cookies et promos envahissants | Rivian, Polestar, Chargemap, Google | Pas de bandeau : pas de cookie non essentiel, donc rien à demander. |
| Sombre premium sans dégradé violet | Raycast, Linear, Arc | Fond bleu nuit uni, une seule couleur vive (cyan), lumière portée par le tracé lui-même. |
| Cartes « illustration » génériques | Google Maps, Waze | On évite l'image de carte décorative : chaque tracé du site vient d'un calcul du moteur. |

## 2. Concept

Le site est un trajet. Une ligne cyan continue, la même que le rail de la chronologie de l'app, traverse l'accueil de haut en bas. Chaque section est une étape de cette ligne : départ (anneau), étapes de recharge (hexagones), arrivée (carré drapeau). La carte n'est pas un décor : c'est la scène, en grand, et ses tracés sont des sorties du moteur VoltNav.

## 3. Couleurs (reprises des jetons A3 hybride)

| Jeton | Valeur | Usage |
|---|---|---|
| `--night-900` | #070D18 | fond le plus profond, pied de page |
| `--night-800` | #0B1220 | fond principal sombre (bleu nuit VoltNav) |
| `--night-700` | #111B2C | surfaces sombres |
| `--night-600` | #1A2840 | filets, pistes de barres |
| `--cyan` | #22D3FF | tracé de nuit, accent unique, bouton principal sur fond sombre |
| `--nav-blue` | #0A72E8 | tracé de jour, liens sur fond clair (contraste AA sur #F4F7FA : 4,6:1 mesuré au build) |
| `--energy` | #53D8A1 | niveaux de batterie seulement |
| `--amber` | #FBBF24 | incertitude, estimation, avertissement ; jamais décoratif |
| `--paper` | #F4F7FA | fonds clairs (blanc légèrement teinté) |
| `--ink` | #0B1220 | texte sur fond clair |
| `--mist` | #A9B7CA | texte secondaire sur fond sombre |

Règles : pas de dégradé de couleur entre teintes, pas de violet, pas de halo lumineux. Le seul « éclat » autorisé est le tracé cyan lui-même. Alternance de sections sombres (récit, carte) et claires (lecture, détails techniques, pages légales).

## 4. Typographie

Roboto Flex (OFL 1.1), auto-hébergée en WOFF2 (sous-ensembles latin et latin-ext), axe de graisse et de largeur. La même famille que l'app.

- Titres : graisse 650, largeur 100, interlettrage -0,02 em, `text-wrap: balance`.
- Chiffres-héros (km, %, min) : graisse 750, largeur 75 (étroite), chiffres tabulaires.
- Corps : 17-18 px, interligne 1,55, mesure 64 caractères au plus.
- Rubriques : capitales 12-13 px espacées 0,12 em, seulement pour nommer une section.

## 5. Signes

- Anneau = départ, hexagone à éclair = recharge, carré drapeau = arrivée, pile = batterie. Dessinés en SVG dans le site, mêmes proportions que l'app.
- Statut d'une fonction : un mot en toutes lettres (« Disponible en test privé », « Expérimental », « En développement », « Envisagé ») précédé d'un petit signe géométrique, jamais une pastille colorée seule.
- Simulation : toute valeur calculée pour le site porte la mention « Simulation du moteur VoltNav », avec ses hypothèses.

## 6. Mouvement

- Une seule animation signature : le tracé qui se dessine (stroke-dashoffset) quand il entre à l'écran, puis les hexagones qui apparaissent dans l'ordre. 900 à 1 400 ms, courbe ease-out.
- Apparitions de section : fondu + 12 px, 400 ms, une fois.
- `prefers-reduced-motion: reduce` : tout est affiché dans son état final, sans transition.
- Aucun parallaxe, aucun défilement détourné, aucune bibliothèque d'animation.

## 7. Ce qu'on s'interdit

Dégradés violets, glassmorphism, halos, grilles de cartes rectangulaires identiques, badges et pastilles en série, emojis, statistiques inventées, témoignages, logos de « clients », compteur animé, texte creux (« révolutionnaire », « nouvelle génération »), interface qui ressemble à un tableau de bord SaaS.

## 8. Version 4 « premium » (20/12/2026)

Demande du 20/12 : porter le site à un niveau premium, la carte au centre, sans refaire ce qui a été validé (moteur, démonstrateur au départ d'Amiens, règles d'honnêteté). Recherche rafraîchie le 20/12 en complément du relevé du 18/12 (§1) :

| Observation 2026 | Qui | Ce qu'on en retient pour VoltNav |
|---|---|---|
| Le produit est le personnage principal, l'image passe avant le chiffre | Rivian (typographie monumentale, photo « qui est le design »), Polestar | Le hero montre le trajet calculé et le téléphone ; le nom VoltNav en très grand, une seule phrase. |
| Les vraies interfaces remplacent les illustrations abstraites | tendances 2026 relevées sur Linear, Framer, Notion | Uniquement des écrans réels de l'app (captures Robolectric, données d'exemple) et un rendu réel du moteur de carte. |
| Démonstrations interactives plutôt que vidéos | aperçus produits interactifs (Amplitude, Zendesk) | Le parcours en 4 étapes se manipule ; le démonstrateur reste la pièce maîtresse. |
| Micro-animations qui expliquent une fonction | Peec AI, Raycast | Le tracé se dessine et chaque hexagone apparaît quand la ligne l'atteint ; la ligne de batterie suit. Rien d'autre ne bouge. |
| Planificateurs concurrents : chronologie des arrêts, niveaux et coûts | ABRP 7.1, Chargemap (« moins d'arrêts ») | Notre chronologie montre aussi le niveau de sortie conseillé et dit quand un prix est inconnu. |

Sources : blakecrosley.com/fr/guides/design/rivian ; saasframe.io/blog/10-saas-landing-page-trends-for-2026-with-real-examples ; abetterrouteplanner.com (article 7.1, 12/05/2026) ; chargemap.com/mobile/planner. Aucune ressource de ces sites n'est reprise.

Décisions de la V4 :
- **Hero** : « VoltNav » en très grand (Roboto Flex étroite 78 %), « L'électrique, en toute simplicité. » en cyan, une phrase. À droite, une plaque cartographique (fond OpenStreetMap simplifié du démonstrateur) où le trajet Amiens → Royan du moteur se dessine, avec les hexagones de recharge et leurs niveaux, la ligne de batterie et quatre chiffres. Le téléphone Android au premier plan affiche un rendu réel du moteur de carte VoltNav (style nuit A3 hybride). Deux légendes disent ce qui est simulé et ce qui est réel. Pas de photo dans le hero : la carte est l'image.
- **« À combien j'arrive ? »** devient le titre du démonstrateur, qui reste en deuxième écran utile.
- **Flux d'énergie** : diagramme de flux (type Sankey) tiré de `contributionsWh` du moteur, été et hiver à la même échelle, synchronisé avec la saison du démonstrateur. Sur mobile, une liste à barres le remplace.
- **Facteurs** : trois colonnes typographiques (pris en compte, en partie, pas encore) au lieu de seize cartes ; la lecture technique est repliée.
- **Rythme** : alternance nuit / papier / blanc, une rubrique en petites capitales par section, pas de cartes rectangulaires en grille, filets et rails plutôt que cadres.
- **Couleurs** inchangées (jetons A3 hybride) ; ambre réservé à « simulation » et « en partie », vert énergie à « rendu à la batterie » et « mesuré ».
