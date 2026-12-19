# Contre-expertise visuelle de l'Alpha 4.5 — dossier de revue

Préparé le 18/12/2026 pour une revue indépendante (ChatGPT). Ce dossier montre **le résultat actuel**, sans nouvelle refonte. Aucune image n'a été fabriquée pour combler un écran manquant : les écrans absents sont listés comme tels.

## Origine des images (à ne pas confondre)

| Dossier | Nature | Commit | Ce que ça prouve | Ce que ça ne prouve pas |
|---|---|---|---|---|
| `robolectric/` | **Capture Robolectric** : les vrais layouts, styles, thèmes et chaînes Android de l'app, dessinés en JVM (GraphicsMode NATIVE) avec des **données d'exemple** | `7f0a2b4f` (contenu identique à la tête `76e98df2` pour l'interface) | mise en page, textes, couleurs jour/nuit, largeurs 320 à 800 dp, polices 100 à 200 % | la carte (fond uni à la place), ombres et élévations, animations, rendu Vulkan/OpenGL, comportement réel |
| `rendu-natif-bureau/` | **Rendu natif** du moteur cartographique C++ (application bureau Qt, OpenGL logiciel) avec les styles et symboles embarqués, cartes Somme 261110 | `1a628482` (carto), `201ab146` (épingle) | couleurs des routes, symboles, marqueurs | l'interface Android, le rendu Vulkan d'un téléphone |
| `maquettes/` | **Maquettes** A3 hybride validées (HTML), cible visuelle | — | l'intention | rien sur l'app réelle |
| `appareil-s26/` | **Captures réelles** du Samsung S26 de Guillaume | `89449aa6` (AVANT la finition) | l'état d'avant, sur appareil | l'état actuel |
| `planches/` | Planches comparatives générées à partir de `robolectric/` (variantes côte à côte, légendées) | idem robolectric | lecture rapide | — |

Les PNG sont en 256 couleurs (compression) ; les originaux sans perte sont dans les fichiers du projet (`alpha45/review-final/originaux/`).

Nommage Robolectric : `<série>__<écran>-<variante>.png`. Variantes : largeur en dp (320/360 = petit écran, 390/412 = téléphone courant, 480/600/800 = grand écran ou paysage), `f13`/`f130` = police 130 %, `f20`/`f200` = police 200 %, `night`/`nuit`/`dark` = nuit, `notnight`/`jour`/`light` = jour, `land`/`paysage`, `fr` = français (sinon anglais pour les séries anciennes).

## Écrans

### Splash screen et démarrage

Robolectric : 10 captures dans [`robolectric/01-splash-demarrage/`](robolectric/01-splash-demarrage/).

| Écran (série) | Variantes | Planche |
|---|---|---|
|  / 02-splash-android12 | 3 : FR, jour, nuit |  |
|  / 03-splash-legacy | 7 : FR, FR · police 130 %, jour, nuit, paysage, police 130 %, tablette |  |

### Accueil et carte

Robolectric : 266 captures dans [`robolectric/02-accueil-carte/`](robolectric/02-accueil-carte/).

| Écran (série) | Variantes | Planche |
|---|---|---|
| A45Fin2Dialogs / picker | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/02-accueil-carte__A45Fin2Dialogs__picker.png) |
| A45FinCarto / c | 13 : 320 dp · jour, 320 dp · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 360 dp · jour, 360 dp · nuit, 390 dp · jour, 390 dp · nuit … | [planche](planches/02-accueil-carte__A45FinCarto__c.png) |
| A45FinHome / dashboard | 30 : 320 dp · portrait · police 100 % · jour, 320 dp · portrait · police 100 % · nuit, 320 dp · portrait · police 130 % · jour, 320 dp · portrait · police 130 % · nuit, 320 dp · portrait · police 200 % · jour, 320 dp · portrait · police 200 % · nuit, 360 dp · portrait · police 100 % · jour, 360 dp · portrait · police 100 % · nuit … | [planche1](planches/02-accueil-carte__A45FinHome__dashboard-1.png) [planche2](planches/02-accueil-carte__A45FinHome__dashboard-2.png) |
| A45FinHome / home-bar | 60 : 320 dp · paysage · police 100 % · jour, 320 dp · paysage · police 100 % · nuit, 320 dp · paysage · police 130 % · jour, 320 dp · paysage · police 130 % · nuit, 320 dp · paysage · police 200 % · jour, 320 dp · paysage · police 200 % · nuit, 320 dp · portrait · police 100 % · jour, 320 dp · portrait · police 100 % · nuit … | [planche1](planches/02-accueil-carte__A45FinHome__home-bar-1.png) [planche2](planches/02-accueil-carte__A45FinHome__home-bar-2.png) [planche3](planches/02-accueil-carte__A45FinHome__home-bar-3.png) |
| A45FinHome / home-sheet | 60 : 320 dp · paysage · police 100 % · jour, 320 dp · paysage · police 100 % · nuit, 320 dp · paysage · police 130 % · jour, 320 dp · paysage · police 130 % · nuit, 320 dp · paysage · police 200 % · jour, 320 dp · paysage · police 200 % · nuit, 320 dp · portrait · police 100 % · jour, 320 dp · portrait · police 100 % · nuit … | [planche1](planches/02-accueil-carte__A45FinHome__home-sheet-1.png) [planche2](planches/02-accueil-carte__A45FinHome__home-sheet-2.png) [planche3](planches/02-accueil-carte__A45FinHome__home-sheet-3.png) |
| A45FinHome / picker | 30 : 320 dp · portrait · police 100 % · jour, 320 dp · portrait · police 100 % · nuit, 320 dp · portrait · police 130 % · jour, 320 dp · portrait · police 130 % · nuit, 320 dp · portrait · police 200 % · jour, 320 dp · portrait · police 200 % · nuit, 360 dp · portrait · police 100 % · jour, 360 dp · portrait · police 100 % · nuit … | [planche1](planches/02-accueil-carte__A45FinHome__picker-1.png) [planche2](planches/02-accueil-carte__A45FinHome__picker-2.png) |
| A45FinHome / state-old-yesterday-home-bar | 2 : 412 dp · jour, 412 dp · nuit | [planche](planches/02-accueil-carte__A45FinHome__state-old-yesterday-home-bar.png) |
| A45FinHome / state-old-yesterday-picker | 2 : 412 dp · jour, 412 dp · nuit | [planche](planches/02-accueil-carte__A45FinHome__state-old-yesterday-picker.png) |
| A45FinHome / state-typed15min-home-bar | 2 : 412 dp · jour, 412 dp · nuit | [planche](planches/02-accueil-carte__A45FinHome__state-typed15min-home-bar.png) |
| A45FinHome / state-typed15min-picker | 2 : 412 dp · jour, 412 dp · nuit | [planche](planches/02-accueil-carte__A45FinHome__state-typed15min-picker.png) |
| A45FinHome / state-unknown-home-bar | 2 : 412 dp · jour, 412 dp · nuit | [planche](planches/02-accueil-carte__A45FinHome__state-unknown-home-bar.png) |
| A45FinHome / state-unknown-picker | 2 : 412 dp · jour, 412 dp · nuit | [planche](planches/02-accueil-carte__A45FinHome__state-unknown-picker.png) |
| A45P2Sweep / s01-accueil | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/02-accueil-carte__A45P2Sweep__s01-accueil.png) |
| A45P2Sweep / s02-accueil-deplie | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/02-accueil-carte__A45P2Sweep__s02-accueil-deplie.png) |
| A45P2Sweep / s23-niveau | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/02-accueil-carte__A45P2Sweep__s23-niveau.png) |
| A45P2Ui / m1-controles-carte | 2 : jour, nuit | [planche](planches/02-accueil-carte__A45P2Ui__m1-controles-carte.png) |
|  / 30-home-bar | 7 : FR, FR · police 130 %, jour, nuit, paysage, police 130 %, tablette |  |
|  / 31-home-sheet | 7 : FR, FR · police 130 %, jour, nuit, paysage, police 130 %, tablette |  |
|  / 32-plus-grid | 7 : FR, FR · police 130 %, jour, nuit, paysage, police 130 %, tablette |  |
|  / 34-home-bar-first-launch | 3 : FR, jour, nuit |  |
|  / 41-a3-battery-picker | 3 : FR, jour, nuit |  |

Maquettes : [home-jour.png](maquettes/home-jour.png), [home-nuit.png](maquettes/home-nuit.png)

Rendu natif bureau : [carto-1a628482__01-exploration-jour-ville.png](rendu-natif-bureau/carto-1a628482__01-exploration-jour-ville.png), [carto-1a628482__02-exploration-jour-periurbain.png](rendu-natif-bureau/carto-1a628482__02-exploration-jour-periurbain.png), [carto-1a628482__03-exploration-jour-region.png](rendu-natif-bureau/carto-1a628482__03-exploration-jour-region.png), [carto-1a628482__04-exploration-nuit-ville.png](rendu-natif-bureau/carto-1a628482__04-exploration-nuit-ville.png), [carto-1a628482__05-exploration-nuit-periurbain-region.png](rendu-natif-bureau/carto-1a628482__05-exploration-nuit-periurbain-region.png), [marqueur-201ab146__comparaison-jour-batiment.png](rendu-natif-bureau/marqueur-201ab146__comparaison-jour-batiment.png), [marqueur-201ab146__comparaison-jour-poi-cathedrale.png](rendu-natif-bureau/marqueur-201ab146__comparaison-jour-poi-cathedrale.png), [marqueur-201ab146__comparaison-jour-ville.png](rendu-natif-bureau/marqueur-201ab146__comparaison-jour-ville.png), [marqueur-201ab146__comparaison-nuit-batiment.png](rendu-natif-bureau/marqueur-201ab146__comparaison-nuit-batiment.png), [marqueur-201ab146__comparaison-nuit-poi-cathedrale.png](rendu-natif-bureau/marqueur-201ab146__comparaison-nuit-poi-cathedrale.png), [marqueur-201ab146__comparaison-nuit-ville.png](rendu-natif-bureau/marqueur-201ab146__comparaison-nuit-ville.png)

Appareil réel S26 (avant finition, 89449aa6) : [89449aa6__accueil-attribution.jpg](appareil-s26/89449aa6__accueil-attribution.jpg), [89449aa6__accueil-replie.jpg](appareil-s26/89449aa6__accueil-replie.jpg), [89449aa6__saisie-niveau.jpg](appareil-s26/89449aa6__saisie-niveau.jpg)

### Recherche et résultats

Robolectric : 22 captures dans [`robolectric/03-recherche/`](robolectric/03-recherche/).

| Écran (série) | Variantes | Planche |
|---|---|---|
| A45P2Sweep / s03-recherche | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/03-recherche__A45P2Sweep__s03-recherche.png) |
|  / 20-search | 7 : FR, FR · police 130 %, jour, nuit, paysage, police 130 %, tablette |  |
|  / 25-empty-state | 7 : FR, FR · police 130 %, jour, nuit, paysage, police 130 %, tablette |  |

Maquettes : [search-jour.png](maquettes/search-jour.png), [search-nuit.png](maquettes/search-nuit.png), [results-jour.png](maquettes/results-jour.png), [results-nuit.png](maquettes/results-nuit.png)

### Fiche d'un lieu

Robolectric : 347 captures dans [`robolectric/04-fiche-lieu/`](robolectric/04-fiche-lieu/).

| Écran (série) | Variantes | Planche |
|---|---|---|
| A45Fin2Place / f1-fiche-depliee | 12 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit … | [planche](planches/04-fiche-lieu__A45Fin2Place__f1-fiche-depliee.png) |
| A45Fin2Place / f2-fiche-repos | 12 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit … | [planche](planches/04-fiche-lieu__A45Fin2Place__f2-fiche-repos.png) |
| A45P2Ui / p-borne-depliee | 17 : 320 dp · paysage · police 130 % · jour, 320 dp · paysage · police 160 % · jour, 320 dp · paysage · police 200 % · jour, 320 dp · police 130 % · jour, 320 dp · police 160 % · jour, 320 dp · police 200 % · jour, 360 dp · paysage · police 200 % · jour, 360 dp · police 200 % · jour … | [planche](planches/04-fiche-lieu__A45P2Ui__p-borne-depliee.png) |
| A45P2Ui / p-borne-repos | 17 : 320 dp · paysage · police 130 % · jour, 320 dp · paysage · police 160 % · jour, 320 dp · paysage · police 200 % · jour, 320 dp · police 130 % · jour, 320 dp · police 160 % · jour, 320 dp · police 200 % · jour, 360 dp · paysage · police 200 % · jour, 360 dp · police 200 % · jour … | [planche](planches/04-fiche-lieu__A45P2Ui__p-borne-repos.png) |
| A45P2Ui / p-commerce-depliee | 17 : 320 dp · paysage · police 130 % · jour, 320 dp · paysage · police 160 % · jour, 320 dp · paysage · police 200 % · jour, 320 dp · police 130 % · jour, 320 dp · police 160 % · jour, 320 dp · police 200 % · jour, 360 dp · paysage · police 200 % · jour, 360 dp · police 200 % · jour … | [planche](planches/04-fiche-lieu__A45P2Ui__p-commerce-depliee.png) |
| A45P2Ui / p-commerce-repos | 17 : 320 dp · paysage · police 130 % · jour, 320 dp · paysage · police 160 % · jour, 320 dp · paysage · police 200 % · jour, 320 dp · police 130 % · jour, 320 dp · police 160 % · jour, 320 dp · police 200 % · jour, 360 dp · paysage · police 200 % · jour, 360 dp · police 200 % · jour … | [planche](planches/04-fiche-lieu__A45P2Ui__p-commerce-repos.png) |
| A45P2Ui / p-lieu-depliee | 17 : 320 dp · paysage · police 130 % · jour, 320 dp · paysage · police 160 % · jour, 320 dp · paysage · police 200 % · jour, 320 dp · police 130 % · jour, 320 dp · police 160 % · jour, 320 dp · police 200 % · jour, 360 dp · paysage · police 200 % · jour, 360 dp · police 200 % · jour … | [planche](planches/04-fiche-lieu__A45P2Ui__p-lieu-depliee.png) |
| A45P2Ui / p-lieu-repos | 17 : 320 dp · paysage · police 130 % · jour, 320 dp · paysage · police 160 % · jour, 320 dp · paysage · police 200 % · jour, 320 dp · police 130 % · jour, 320 dp · police 160 % · jour, 320 dp · police 200 % · jour, 360 dp · paysage · police 200 % · jour, 360 dp · police 200 % · jour … | [planche](planches/04-fiche-lieu__A45P2Ui__p-lieu-repos.png) |
| A45Place / p1-lieu | 34 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 130 % · jour, 320 dp · police 130 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 360 dp · police 100 % · jour, 360 dp · police 100 % · nuit … | [planche1](planches/04-fiche-lieu__A45Place__p1-lieu-1.png) [planche2](planches/04-fiche-lieu__A45Place__p1-lieu-2.png) |
| A45Place / p2-commerce | 34 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 130 % · jour, 320 dp · police 130 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 360 dp · police 100 % · jour, 360 dp · police 100 % · nuit … | [planche1](planches/04-fiche-lieu__A45Place__p2-commerce-1.png) [planche2](planches/04-fiche-lieu__A45Place__p2-commerce-2.png) |
| A45Place / p3-borne | 34 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 130 % · jour, 320 dp · police 130 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 360 dp · police 100 % · jour, 360 dp · police 100 % · nuit … | [planche1](planches/04-fiche-lieu__A45Place__p3-borne-1.png) [planche2](planches/04-fiche-lieu__A45Place__p3-borne-2.png) |
| A45Place / p4-enregistre | 34 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 130 % · jour, 320 dp · police 130 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 360 dp · police 100 % · jour, 360 dp · police 100 % · nuit … | [planche1](planches/04-fiche-lieu__A45Place__p4-enregistre-1.png) [planche2](planches/04-fiche-lieu__A45Place__p4-enregistre-2.png) |
| A45Place / p5-trajet | 34 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 130 % · jour, 320 dp · police 130 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 360 dp · police 100 % · jour, 360 dp · police 100 % · nuit … | [planche1](planches/04-fiche-lieu__A45Place__p5-trajet-1.png) [planche2](planches/04-fiche-lieu__A45Place__p5-trajet-2.png) |
| A45Place / p6-deplie | 34 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 130 % · jour, 320 dp · police 130 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 360 dp · police 100 % · jour, 360 dp · police 100 % · nuit … | [planche1](planches/04-fiche-lieu__A45Place__p6-deplie-1.png) [planche2](planches/04-fiche-lieu__A45Place__p6-deplie-2.png) |
|  / 21-place-charger | 7 : FR, FR · police 130 %, jour, nuit, paysage, police 130 %, tablette |  |
|  / 26-favorites | 7 : FR, FR · police 130 %, jour, nuit, paysage, police 130 %, tablette |  |
|  / 33-my-places | 3 : FR, jour, nuit |  |

Maquettes : [station-jour.png](maquettes/station-jour.png), [station-nuit.png](maquettes/station-nuit.png)

Rendu natif bureau : [carto-1a628482__12-marqueur-destination.png](rendu-natif-bureau/carto-1a628482__12-marqueur-destination.png), [marqueur-201ab146__comparaison-jour-batiment.png](rendu-natif-bureau/marqueur-201ab146__comparaison-jour-batiment.png), [marqueur-201ab146__comparaison-jour-poi-cathedrale.png](rendu-natif-bureau/marqueur-201ab146__comparaison-jour-poi-cathedrale.png), [marqueur-201ab146__comparaison-jour-ville.png](rendu-natif-bureau/marqueur-201ab146__comparaison-jour-ville.png), [marqueur-201ab146__comparaison-nuit-batiment.png](rendu-natif-bureau/marqueur-201ab146__comparaison-nuit-batiment.png), [marqueur-201ab146__comparaison-nuit-poi-cathedrale.png](rendu-natif-bureau/marqueur-201ab146__comparaison-nuit-poi-cathedrale.png), [marqueur-201ab146__comparaison-nuit-ville.png](rendu-natif-bureau/marqueur-201ab146__comparaison-nuit-ville.png)

Appareil réel S26 (avant finition, 89449aa6) : [89449aa6__barre-actions-fiche-lieu.png](appareil-s26/89449aa6__barre-actions-fiche-lieu.png), [89449aa6__fiche-lieu-deplie.jpg](appareil-s26/89449aa6__fiche-lieu-deplie.jpg), [89449aa6__fiche-lieu-replie-2.jpg](appareil-s26/89449aa6__fiche-lieu-replie-2.jpg), [89449aa6__fiche-lieu-replie.jpg](appareil-s26/89449aa6__fiche-lieu-replie.jpg), [89449aa6__barre-actions-fiche-lieu.png](appareil-s26/89449aa6__barre-actions-fiche-lieu.png)

### Préparation d'un trajet

Robolectric : 92 captures dans [`robolectric/05-preparation/`](robolectric/05-preparation/).

| Écran (série) | Variantes | Planche |
|---|---|---|
| A45Fin2Place / f3-preparation | 12 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit … | [planche](planches/05-preparation__A45Fin2Place__f3-preparation.png) |
| A45P2Sweep / s04-prep-directe | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/05-preparation__A45P2Sweep__s04-prep-directe.png) |
| A45P2Ui / p-trajet-depliee | 17 : 320 dp · paysage · police 130 % · jour, 320 dp · paysage · police 160 % · jour, 320 dp · paysage · police 200 % · jour, 320 dp · police 130 % · jour, 320 dp · police 160 % · jour, 320 dp · police 200 % · jour, 360 dp · paysage · police 200 % · jour, 360 dp · police 200 % · jour … | [planche](planches/05-preparation__A45P2Ui__p-trajet-depliee.png) |
| A45P2Ui / p-trajet-repos | 17 : 320 dp · paysage · police 130 % · jour, 320 dp · paysage · police 160 % · jour, 320 dp · paysage · police 200 % · jour, 320 dp · police 130 % · jour, 320 dp · police 160 % · jour, 320 dp · police 200 % · jour, 360 dp · paysage · police 200 % · jour, 360 dp · police 200 % · jour … | [planche](planches/05-preparation__A45P2Ui__p-trajet-repos.png) |
| Prep / 70-prep-amiens | 7 : 360 dp · jour, 360 dp · nuit, 360 dp · police 130 %, 412 dp · jour, 412 dp · nuit, paysage · jour, tablette · jour | [planche](planches/05-preparation__Prep__70-prep-amiens.png) |
| Prep / 70b-prep-amiens-open | 7 : 360 dp · jour, 360 dp · nuit, 360 dp · police 130 %, 412 dp · jour, 412 dp · nuit, paysage · jour, tablette · jour | [planche](planches/05-preparation__Prep__70b-prep-amiens-open.png) |
| Prep / 71-prep-royan | 7 : 360 dp · jour, 360 dp · nuit, 360 dp · police 130 %, 412 dp · jour, 412 dp · nuit, paysage · jour, tablette · jour | [planche](planches/05-preparation__Prep__71-prep-royan.png) |
| Prep / 73-prep-searching | 7 : 360 dp · jour, 360 dp · nuit, 360 dp · police 130 %, 412 dp · jour, 412 dp · nuit, paysage · jour, tablette · jour | [planche](planches/05-preparation__Prep__73-prep-searching.png) |
|  / 22-route-plan | 7 : FR, FR · police 130 %, jour, nuit, paysage, police 130 %, tablette |  |
|  / 42-a3-route-cost | 3 : FR, jour, nuit |  |

Maquettes : [prep_direct-jour.png](maquettes/prep_direct-jour.png), [prep_direct-nuit.png](maquettes/prep_direct-nuit.png), [prep_multi-jour.png](maquettes/prep_multi-jour.png), [prep_multi-nuit.png](maquettes/prep_multi-nuit.png)

Rendu natif bureau : [carto-1a628482__06-preparation-jour.png](rendu-natif-bureau/carto-1a628482__06-preparation-jour.png), [carto-1a628482__07-preparation-nuit.png](rendu-natif-bureau/carto-1a628482__07-preparation-nuit.png), [marqueur-201ab146__jour-itineraire-drapeau-arrivee.png](rendu-natif-bureau/marqueur-201ab146__jour-itineraire-drapeau-arrivee.png)

### Comparaison des itinéraires

Robolectric : 15 captures dans [`robolectric/06-comparaison/`](robolectric/06-comparaison/).

| Écran (série) | Variantes | Planche |
|---|---|---|
| A45P2Sweep / s08-comparaison | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/06-comparaison__A45P2Sweep__s08-comparaison.png) |
| Prep / 72-prep-compare | 7 : 360 dp · jour, 360 dp · nuit, 360 dp · police 130 %, 412 dp · jour, 412 dp · nuit, paysage · jour, tablette · jour | [planche](planches/06-comparaison__Prep__72-prep-compare.png) |

Maquettes : [compare-jour.png](maquettes/compare-jour.png), [compare-nuit.png](maquettes/compare-nuit.png)

### Détail des recharges

Robolectric : 47 captures dans [`robolectric/07-detail-recharges/`](robolectric/07-detail-recharges/).

| Écran (série) | Variantes | Planche |
|---|---|---|
| A45P2Sweep / s05-prep-chronologie | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/07-detail-recharges__A45P2Sweep__s05-prep-chronologie.png) |
| A45P2Sweep / s06-prep-recharges | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/07-detail-recharges__A45P2Sweep__s06-prep-recharges.png) |
| A45P2Sweep / s07-prep-recharges-ouvert | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/07-detail-recharges__A45P2Sweep__s07-prep-recharges-ouvert.png) |
| A45P2Sweep / s25-choix-borne | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/07-detail-recharges__A45P2Sweep__s25-choix-borne.png) |
| A45P2Sweep / s26-tarifs | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/07-detail-recharges__A45P2Sweep__s26-tarifs.png) |
| Prep / 71b-prep-royan-open | 7 : 360 dp · jour, 360 dp · nuit, 360 dp · police 130 %, 412 dp · jour, 412 dp · nuit, paysage · jour, tablette · jour | [planche](planches/07-detail-recharges__Prep__71b-prep-royan-open.png) |

Maquettes : [timeline-jour.png](maquettes/timeline-jour.png), [timeline-nuit.png](maquettes/timeline-nuit.png), [timeline_fin-jour.png](maquettes/timeline_fin-jour.png), [timeline_fin-nuit.png](maquettes/timeline_fin-nuit.png)

### Guidage GPS

Robolectric : 51 captures dans [`robolectric/08-guidage/`](robolectric/08-guidage/).

| Écran (série) | Variantes | Planche |
|---|---|---|
| A45P2Sweep / s10-guidage | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/08-guidage__A45P2Sweep__s10-guidage.png) |
| A45P2Sweep / s11-guidage-deplie | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/08-guidage__A45P2Sweep__s11-guidage-deplie.png) |
| A45P2Ui / n-guidage | 10 : 320 dp · jour, 320 dp · nuit, 412 dp · jour, 412 dp · nuit, 480 dp · jour, 480 dp · nuit, paysage · jour, paysage · nuit … | [planche](planches/08-guidage__A45P2Ui__n-guidage.png) |
| Nav / 60-nav-royan | 6 : 360 dp · jour, 360 dp · nuit, 360 dp · police 130 %, 412 dp · jour, 412 dp · nuit, paysage · jour | [planche](planches/08-guidage__Nav__60-nav-royan.png) |
| Nav / 61-nav-short | 6 : 360 dp · jour, 360 dp · nuit, 360 dp · police 130 %, 412 dp · jour, 412 dp · nuit, paysage · jour | [planche](planches/08-guidage__Nav__61-nav-short.png) |
|  / 23-nav-panel | 7 : FR, FR · police 130 %, jour, nuit, paysage, police 130 %, tablette |  |
|  / 60-nav-royan | 3 : FR, jour, nuit |  |
|  / 61-nav-short | 3 : FR, jour, nuit |  |

Maquettes : [nav_urban-jour.png](maquettes/nav_urban-jour.png), [nav_urban-nuit.png](maquettes/nav_urban-nuit.png), [nav_highway-jour.png](maquettes/nav_highway-jour.png), [nav_highway-nuit.png](maquettes/nav_highway-nuit.png), [aa-jour.png](maquettes/aa-jour.png), [aa-nuit.png](maquettes/aa-nuit.png)

Rendu natif bureau : [carto-1a628482__08-navigation-vehicle.png](rendu-natif-bureau/carto-1a628482__08-navigation-vehicle.png)

### Recharge en cours

Robolectric : 14 captures dans [`robolectric/09-recharge-en-cours/`](robolectric/09-recharge-en-cours/).

| Écran (série) | Variantes | Planche |
|---|---|---|
| A45P2Sweep / s09-recharge | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/09-recharge-en-cours__A45P2Sweep__s09-recharge.png) |
|  / 43-a3-charge | 3 : FR, jour, nuit |  |
|  / 46-a3-replan-after-charge | 3 : FR, jour, nuit |  |

Maquettes : [charging-jour.png](maquettes/charging-jour.png), [charging-nuit.png](maquettes/charging-nuit.png)

**Manque / limite :** Données d'exemple ; aucune recharge réelle.

### Arrivée à destination

Robolectric : 3 captures dans [`robolectric/10-arrivee/`](robolectric/10-arrivee/).

| Écran (série) | Variantes | Planche |
|---|---|---|
|  / 44-a3-trip-feedback | 3 : FR, jour, nuit |  |

**Manque / limite :** Pas d'écran d'arrivée dédié capturé : seule la demande de retour de fin de trajet (`44-a3-trip-feedback`) est rendue. La fin de guidage elle-même (carte + arrivée) demande le moteur cartographique : campagne émulateur.

### Garage et véhicules

Robolectric : 93 captures dans [`robolectric/11-garage-vehicules/`](robolectric/11-garage-vehicules/).

| Écran (série) | Variantes | Planche |
|---|---|---|
| A45FinHome / garage | 30 : 320 dp · portrait · police 100 % · jour, 320 dp · portrait · police 100 % · nuit, 320 dp · portrait · police 130 % · jour, 320 dp · portrait · police 130 % · nuit, 320 dp · portrait · police 200 % · jour, 320 dp · portrait · police 200 % · nuit, 360 dp · portrait · police 100 % · jour, 360 dp · portrait · police 100 % · nuit … | [planche1](planches/11-garage-vehicules__A45FinHome__garage-1.png) [planche2](planches/11-garage-vehicules__A45FinHome__garage-2.png) |
| A45FinHome / state-old-yesterday-garage | 2 : 412 dp · jour, 412 dp · nuit | [planche](planches/11-garage-vehicules__A45FinHome__state-old-yesterday-garage.png) |
| A45FinHome / state-typed15min-garage | 2 : 412 dp · jour, 412 dp · nuit | [planche](planches/11-garage-vehicules__A45FinHome__state-typed15min-garage.png) |
| A45FinHome / state-unknown-garage | 2 : 412 dp · jour, 412 dp · nuit | [planche](planches/11-garage-vehicules__A45FinHome__state-unknown-garage.png) |
| A45Garage / g1-garage-a45 | 3 : FR · police 130 %, jour, nuit · FR | [planche](planches/11-garage-vehicules__A45Garage__g1-garage-a45.png) |
| A45Garage / g4-vehicle-a45 | 3 : FR · police 130 %, jour, nuit · FR | [planche](planches/11-garage-vehicules__A45Garage__g4-vehicle-a45.png) |
| A45P2Sweep / s12-garage | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/11-garage-vehicules__A45P2Sweep__s12-garage.png) |
| A45P2Sweep / s13-vehicule | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/11-garage-vehicules__A45P2Sweep__s13-vehicule.png) |
| A45P2Sweep / s14-tableau | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/11-garage-vehicules__A45P2Sweep__s14-tableau.png) |
| A45P2Sweep / s15-apparence | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/11-garage-vehicules__A45P2Sweep__s15-apparence.png) |
|  / 14-vehicle | 7 : FR, FR · police 130 %, jour, nuit, paysage, police 130 %, tablette |  |
|  / 40-a3-vehicle-welcome | 3 : FR, jour, nuit |  |
|  / 50-a4-dashboard-checked | 3 : FR, jour, nuit |  |
|  / 51-a4-dashboard-learning | 3 : FR, jour, nuit |  |
|  / 52-a4-setup | 3 : FR, jour, nuit |  |

Maquettes : [garage-jour.png](maquettes/garage-jour.png), [garage-nuit.png](maquettes/garage-nuit.png)

### OBD2

Robolectric : 22 captures dans [`robolectric/12-obd2/`](robolectric/12-obd2/).

| Écran (série) | Variantes | Planche |
|---|---|---|
| A45Garage / g5-obd-a45 | 3 : FR · police 130 %, jour, nuit · FR | [planche](planches/12-obd2__A45Garage__g5-obd-a45.png) |
| A45P2Sweep / s19-obd | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/12-obd2__A45P2Sweep__s19-obd.png) |
| A45P2Sweep / s20-obd-config | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/12-obd2__A45P2Sweep__s20-obd-config.png) |
|  / 15-obd | 3 : FR, jour, nuit |  |

**Manque / limite :** Écrans de réglage OBD2 seulement ; la connexion réelle au Vgate et les écrans en cours de lecture ne sont pas rendus (pas d'adaptateur).

### Réglages et sous-menus

Robolectric : 91 captures dans [`robolectric/13-reglages/`](robolectric/13-reglages/).

| Écran (série) | Variantes | Planche |
|---|---|---|
| A45Garage / g2-settings-a45 | 3 : FR · police 130 %, jour, nuit · FR | [planche](planches/13-reglages__A45Garage__g2-settings-a45.png) |
| A45Garage / g3-about-a45 | 3 : FR · police 130 %, jour, nuit · FR | [planche](planches/13-reglages__A45Garage__g3-about-a45.png) |
| A45Garage / g6-maps-a45 | 3 : FR · police 130 %, jour, nuit · FR | [planche](planches/13-reglages__A45Garage__g6-maps-a45.png) |
| A45P2Sweep / s16-reglages | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/13-reglages__A45P2Sweep__s16-reglages.png) |
| A45P2Sweep / s17-reglages-nav | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/13-reglages__A45P2Sweep__s17-reglages-nav.png) |
| A45P2Sweep / s18-cartes | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/13-reglages__A45P2Sweep__s18-cartes.png) |
| A45P2Sweep / s21-apropos | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/13-reglages__A45P2Sweep__s21-apropos.png) |
|  / 01-settings | 7 : FR, FR · police 130 %, jour, nuit, paysage, police 130 %, tablette |  |
|  / 06-about | 7 : FR, FR · police 130 %, jour, nuit, paysage, police 130 %, tablette |  |
|  / 10-settings-navigation | 7 : FR, FR · police 130 %, jour, nuit, paysage, police 130 %, tablette |  |
|  / 11-settings-display | 3 : FR, jour, nuit |  |
|  / 12-settings-privacy | 3 : FR, jour, nuit |  |
|  / 13-settings-connectivity | 3 : FR, jour, nuit |  |
|  / 16-charging | 7 : FR, FR · police 130 %, jour, nuit, paysage, police 130 %, tablette |  |
|  / 17-about | 3 : FR, jour, nuit |  |
|  / 24-offline-maps | 7 : FR, FR · police 130 %, jour, nuit, paysage, police 130 %, tablette |  |
|  / 45-a3-trip-feedback-settings | 3 : FR, jour, nuit |  |

Maquettes : [settings-jour.png](maquettes/settings-jour.png), [settings-nuit.png](maquettes/settings-nuit.png), [maps-jour.png](maquettes/maps-jour.png), [maps-nuit.png](maquettes/maps-nuit.png)

### Notifications

**Manque / limite :** Aucune capture : les notifications sont dessinées par Android (système), Robolectric ne les rend pas. À faire dans la campagne émulateur (notification de navigation, recharge, alertes).

### Dialogues et messages d'erreur

Robolectric : 95 captures dans [`robolectric/15-dialogues-erreurs/`](robolectric/15-dialogues-erreurs/).

| Écran (série) | Variantes | Planche |
|---|---|---|
| A45Fin2Dialogs / menu-plus | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/15-dialogues-erreurs__A45Fin2Dialogs__menu-plus.png) |
| A45Fin2Dialogs / menu-rows | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/15-dialogues-erreurs__A45Fin2Dialogs__menu-rows.png) |
| A45Fin2Dialogs / navback | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/15-dialogues-erreurs__A45Fin2Dialogs__navback.png) |
| A45Fin2Dialogs / replace | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/15-dialogues-erreurs__A45Fin2Dialogs__replace.png) |
| A45Fin2Dialogs / resume | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/15-dialogues-erreurs__A45Fin2Dialogs__resume.png) |
| A45Fin2Dialogs / snackbar | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/15-dialogues-erreurs__A45Fin2Dialogs__snackbar.png) |
| A45P2Sweep / s22-menu-plus | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/15-dialogues-erreurs__A45P2Sweep__s22-menu-plus.png) |
| A45P2Sweep / s24-remplacement | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/15-dialogues-erreurs__A45P2Sweep__s24-remplacement.png) |
| A45P2Sweep / s27-retour-nav | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/15-dialogues-erreurs__A45P2Sweep__s27-retour-nav.png) |
| A45P2Sweep / s28-reprise | 8 : 320 dp · police 100 % · jour, 320 dp · police 100 % · nuit, 320 dp · police 200 % · jour, 320 dp · police 200 % · nuit, 412 dp · police 100 % · jour, 412 dp · police 100 % · nuit, 412 dp · police 200 % · jour, 412 dp · police 200 % · nuit | [planche](planches/15-dialogues-erreurs__A45P2Sweep__s28-reprise.png) |
| Nav / 62-nav-back | 6 : 360 dp · jour, 360 dp · nuit, 360 dp · police 130 %, 412 dp · jour, 412 dp · nuit, paysage · jour | [planche](planches/15-dialogues-erreurs__Nav__62-nav-back.png) |
|  / 04-main-menu | 3 : FR, jour, nuit |  |
|  / 05-dialog | 3 : FR, jour, nuit |  |
|  / 62-nav-back | 3 : FR, jour, nuit |  |

## Limitations connues

1. **Aucune de ces images n'est une validation sur appareil.** Rendu Vulkan/OpenGL, fluidité, animations, Android Auto, transitions réelles : à vérifier lors de la campagne émulateur groupée (retour du PC de Guillaume), puis sur le S26.
2. **Robolectric ne dessine pas la carte** : fond uni à la place, pas d'ombres ni d'élévations, polices système de la JVM. Les données (trajets Amiens, Royan, Hesdin, bornes, niveaux) sont des **exemples** de test, jamais une capture de trajet.
3. **Mots coupés détectés automatiquement** (série P2Sweep, détecteur d'ellipses) : [`mots-coupes-notnight.txt`](mots-coupes-notnight.txt), [`mots-coupes-night.txt`](mots-coupes-night.txt). Surtout à 320 dp avec police 200 % : guidage (km, min, vitesse), À propos, Véhicule, Tableau de bord, en-têtes de comparaison, première recharge. Défauts connus, non corrigés ici (pas de nouvelle refonte avant la revue).
4. Vu sur la planche du guidage (320 dp, police 200 %) : l'attribution « © OpenStreetMap » en haut se superpose au bandeau ; la vitesse « 0 » est rognée à 320 dp police 100 %. Défauts réels du layout, laissés visibles.
5. Notifications et écran d'arrivée non capturés (voir rubriques). Écrans de connexion OBD2 en cours de lecture non rendus.
6. Captures S26 = état **avant** la finition (89449aa6) ; aucune capture S26 de la version actuelle.
7. Rendus natifs bureau = moteur Qt avec OpenGL logiciel : couleurs et symboles fiables, pas le rendu exact d'un téléphone.
8. Séries anciennes (`Base__`, Alpha 3/4) re-rendues au commit actuel : même code, données d'exemple anciennes, langue anglaise quand le nom n'a pas `fr`.

## À compléter

La campagne émulateur groupée (`campagne-pc/CAMPAGNE_GROUPEE_RECONNEXION.md` dans les fichiers du projet) ajoutera ici un dossier `emulateur/` (captures réelles d'émulateur, Vulkan puis OpenGL, jour/nuit, petits et grands écrans, police 200 %), avec son commit.

Ce dossier pèse environ 90 Mo : il sert à la revue de la PR et peut être retiré de la branche avant une fusion dans `main`.


## Finition 4.5.1 (19/12, f1b90fe8)

Captures avant (be8d2328) / après (f1b90fe8) des écrans modifiés : [a451/LISEZMOI.md](a451/LISEZMOI.md), planches dans [a451/planches/](a451/planches/). Origine Robolectric uniquement ; la campagne émulateur groupée complétera `emulateur/`.
