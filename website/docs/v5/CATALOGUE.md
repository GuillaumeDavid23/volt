# Catalogue des véhicules du site

Page `/compatibilite` (titre « Catalogue des véhicules ») et pages modèle `/vehicules/<modèle>`.

## D'où viennent les données

Une seule source : `android/app/src/main/assets/volt/vehicle_catalog.json`, le catalogue embarqué dans l'application.
`tools/vehicles/build-vehicles.mjs` le lit et écrit deux fichiers commités :

| Fichier | Contenu | Usage |
| --- | --- | --- |
| `src/content/data/vehicles.json` | une ligne par modèle (marque, modèle, motorisation) et les compteurs | rendu de la liste, tests |
| `src/content/data/vehicles-versions.json` | toutes les versions, par marque puis par modèle | servi à la demande : `/vehicules/marques/<marque>.json` ; pages modèle |

Trois choses ne sont pas dans le JSON de l'application et sont recopiées dans le script, avec le nom du fichier Kotlin :
les profils VoltNav (`VehicleProfile.ALL`, années de `VehicleChooser.PROFILES`), l'origine de leurs paramètres
(`EnergyParamsCatalog`) et les profils OBD2 avec leurs véhicules (`ObdProfiles.ALL`, `ObdFitment`). À chaque exécution,
le script relit les deux fichiers Kotlin et s'arrête si un identifiant de profil existe d'un côté et pas de l'autre.
Il ne compare que les identifiants : chiffres, années et véhicules couverts restent à recopier à la main.

```
npm run vehicles         # régénère les deux fichiers
npm run vehicles:check   # régénère en mémoire, échoue si un fichier commité diffère (à brancher en CI)
node tools/vehicles/build-vehicles.mjs [--check] [autre/vehicle_catalog.json]
```

Règles du script : un champ absent de la source reste absent (jamais zéro, jamais une valeur par défaut) ; les fiches qui
ne diffèrent que par l'année deviennent une version avec ses années ; deux orthographes d'un même modèle sont réunies
(« LEAF » et « Leaf ») ; la table `SAME_MODEL` réunit les modèles qui ont changé de nom d'une source à l'autre ; une
voiture couverte par un profil OBD2 mais absente du catalogue reçoit une ligne « Hors catalogue ».

## Simulateur

La table `SIMULATOR` du script associe un profil VoltNav à un véhicule de `src/data/demo/demo.json`. Le script échoue
si la cible n'existe pas, `tests/vehicles.test.ts` le vérifie aussi, et les pages n'affichent le bouton « Simuler avec
cette voiture » que pour un identifiant présent dans le fichier de démonstration lu au build. Lien produit :
`/?vehicule=<id>#simulateur`.

## Page

- Le HTML contient une ligne légère par modèle (nom, motorisation, années, deux chiffres). Sans JavaScript, toute la
  liste reste lisible ; la recherche et les filtres sont masqués.
- Avec JavaScript (`src/scripts/vehicles-app.ts`), 40 lignes sont affichées, puis 40 de plus à la demande. Une ligne
  s'ouvre en fiche ; ses versions viennent du fichier de la marque, chargé une fois (`fetch` sur le même domaine).
- Filtres reflétés dans l'URL : `q`, `marque` (ex. `peugeot`), `energie` (`electrique`, `hybride-rechargeable`,
  `hybride`, `essence`, `diesel`, `e85`, `gpl`), `annee`, `batterie` (`moins-40`, `40-60`, `60-80`, `plus-80`), `obd=1`.
- Recherche (`src/scripts/vehicles-core.ts`, mêmes règles que `VehicleCatalog.search` de l'application) : casse, accents
  et ponctuation ignorés, « e208 » lit « e-208 » ; un mot peut être une année de vente. Si rien ne correspond, une année
  est acceptée à 3 ans près (`VehicleChooser.NEAR_YEARS`), puis une faute de frappe par mot (deux à partir de 8
  lettres), jamais sur un mot court ni sur un nombre. Le compteur dit laquelle des deux tolérances a servi.
- Fonctions listées dans une fiche : celles de `src/content/data/powertrains.json` qui renvoient à une fiche de
  `features.json` ; à défaut, les titres de `features.json`.

## Pages modèle

`src/pages/vehicules/[slug].astro` ne génère que la liste `MODEL_PAGES` de `src/components/v5/vehicles/context.ts`.
Un modèle sans au moins deux versions et une batterie ou une consommation connue n'a pas de page. Les notes de chaque
page sont des faits de `docs/volt/VEHICLE_CATALOG.md` ou des données elles-mêmes.

## Tests

`tests/vehicles.test.ts` (dans `npm run test:unit`) : normalisation, fautes de frappe, années, filtres, URL, cohérence
des deux fichiers générés, absence de zéro, véhicules du simulateur.
