# Site VoltNav V5 : rapport pour audit

Date : 28/12/2026. Branche `claude/website-v5`, partie de `claude/voltnav-611-candidate` (`7c289969a1`) avec la branche
`claude/project-thread-iq9uzf` fusionnée. Commits du site décrits ici : `9036bcac92`, puis le commit « Recompute the simulator » qui le suit.

**En ligne depuis le 28/12/2026** : `https://volt.hexoria.fr` sert le commit `56e0a341fb`, livré sur demande de
Guillaume. Seul le conteneur du site a changé ; Caddy, la télémétrie, les cartes, les mises à jour et le serveur des
testeurs sont intacts (`deploy/check-endpoints.sh` : 0 échec après la bascule). Les candidatures de testeurs restent
fermées : leur serveur n'est pas livré. Retour arrière : `remote-update.sh rollback be66e5d8`. Aucun e-mail n'a été
envoyé. Le moteur Android n'est pas modifié.

## 1. Ce qu'il faut savoir avant de lire le site

1. **La version distribuée est l'Alpha 6.1**, build Google Play 30519394, commit `6f533a0f`, en test interne sur
   invitation depuis le 27/12/2026. Le site lit ce fait dans `website/src/content/data/release.json`.
2. **Les captures et le guidage rejoué de l'accueil viennent d'une version plus récente**, la candidate `49168f1c`,
   155 commits après `6f533a0f`. La vue en relief des sorties d'autoroute et les flèches de voies aux fourches y
   figurent ; elles ne sont pas dans l'Alpha 6.1. Le site le dit sous le guidage du haut de page, sous les deux
   captures concernées et dans le registre `screenshots.json`.
3. **Aucune capture ne vient d'un téléphone ou d'une voiture.** Tout est pris sur émulateur Android, trajet rejoué.
   L'image de la section Android Auto est un rendu sur ordinateur de l'Alpha 6, légendé comme tel.
4. **Le simulateur montre des résultats d'une version candidate**, pas de l'Alpha 6.1 distribuée : moteur au commit
   `7c289969` (28/12/2026), cartes VoltNav 261226, bornes IRVE du 27/12. La section l'écrit. Les 540 combinaisons
   publiées ont un résultat. Par rapport au jeu précédent (Alpha 4.5.1), l'énergie varie de −1,6 à +18 %, médiane
   +4,3 % (`website/docs/DEMO_PIPELINE.md`).

## 2. Pages

Conservées, même adresse : `/`, `/fonctionnalites`, `/compatibilite`, `/versions`, `/assistance`, `/confidentialite`,
`/suppression-donnees`, `/cgu`, `/mentions-legales`, `/testeurs`, `/testeurs-confidentialite`, `/invitation`, `/l/`,
`/inscription-mises-a-jour`.

Nouvelles : `/devenir-testeur`, `/gps-voiture-electrique`, `/planificateur-recharge`, `/android-auto`,
`/gps-hors-ligne`, `/gps-hybride`, `/compatibilite-obd2`, `/vehicules/peugeot-e-208`, `/vehicules/hyundai-kona`,
`/vehicules/renault-zoe`, `/vehicules/tesla-model-3`. Le build produit 27 pages et 66 fichiers
`/vehicules/marques/<marque>.json` chargés à la demande.

Les anciennes ancres de l'accueil redirigent (`/#parcours` vers `/fonctionnalites#parcours`, `/#voiture` vers
`/compatibilite`, `/#alpha` vers `/devenir-testeur`). Les liens d'application (`/l/`, `/invitation`,
`/.well-known/assetlinks.json`) et `deploy/nginx.conf` ne changent pas.

## 3. Accueil, section par section

| Section | Ce que le visiteur voit | D'où viennent les données |
| --- | --- | --- |
| Haut de page | Titre « Votre route. Votre énergie. », téléphone avec cinq captures, guidage Autheux → Le Havre rejoué en 46 s, lecture, pause et curseur | Trace et consignes enregistrées dans l'application (candidate `49168f1c`, émulateur) : `src/data/replay/le-havre.json` |
| Simulateur « À combien j'arrive ? » | Destination, voiture, batterie, saison, itinéraire ; pourcentage à l'arrivée, carte, arrêts, coût | Résultats précalculés du moteur (candidate `7c289969`) : `src/data/demo/demo.json`. Le site ne calcule rien ici |
| Itinéraires comparés | Deux tracés réels, 2 h 57 et 3 h 31 sans péage | Tracés et durées lus dans l'application pour ce trajet |
| Navigation | Six captures du guidage | Captures de la candidate ; deux marquées « En développement, pas dans l'Alpha 6.1 » |
| Android Auto | État « expérimental », récit de l'essai sur e-208 | `features.json`, `docs/volt/reviews/` |
| Énergie | Répartition de la consommation par cause, selon saison, voiture, vitesse, niveau de départ | `contributionsWh` de `demo.json` (moteur) |
| Recharge | « Cinq minutes de plus à la borne ? » : courbe et gain par tranche de 5 min | **Calcul du site**, à partir des courbes de `VehicleProfile.kt`. L'application n'a pas cette fonction ; la section porte « En développement dans l'application » |
| Motorisations | Électrique, hybride rechargeable, hybride, essence, diesel | `powertrains.json`, comptes du catalogue Android |
| Cartes hors ligne | 23 régions, 89 cartes, 3,8 Go, cases à cocher qui additionnent les tailles | `maps.json`, produit depuis `data/volt-france/countries.json` (version 261226) |
| Confidentialité | Tableau « ce qui reste dans le téléphone, ce qui sort » | Lecture du code de l'Alpha 6.1 et de `confidentialite.md`, pas une mesure du trafic réseau |

Classement demandé par le cahier des charges :

- **Relié au moteur de l'application** : simulateur, détail du calcul sur `/fonctionnalites`, répartition de
  l'énergie. Ce sont des résultats précalculés par le vrai code (`android/libs/ev` et le routeur C++), figés à
  la candidate `7c289969`.
- **Enregistré dans l'application** : guidage rejoué, tracés comparés, captures.
- **Simulé par le site** : la démonstration « cinq minutes de plus » et le total des tailles de cartes. Rien d'autre.
- **Annoncé sans être distribué** : vue en relief des sorties, voies aux fourches, heure de départ, « Mes trajets »,
  repas pendant une recharge, Belgique et Luxembourg. Chacun porte l'état « en développement » ou « prévu ».

## 4. Autres chantiers

- **Catalogue des véhicules** (`/compatibilite`) : 1 186 modèles et 3 405 versions tirés de 3 822 fiches du catalogue
  Android par `tools/vehicles/build-vehicles.mjs`. Recherche tolérante aux fautes, filtres par motorisation, fiche
  par modèle, bouton « Simuler avec cette voiture » pour les trois profils présents dans le simulateur. Aucune photo
  de voiture.
- **Testeurs** (`/devenir-testeur`) : formulaire de candidature et parcours « j'ai une invitation ». Le serveur
  (`tools/volt/testers/`) refuse les candidatures tant que `APPLICATIONS_OPEN=1` n'est pas posé ; la page affiche alors
  un message et un lien `mailto:`. Chaque admission reste une décision de Guillaume dans l'espace de suivi. Champ
  leurre, limites de débit, durées de conservation : `docs/volt/TESTERS.md` §13, `website/docs/v5/TESTEURS.md`.
- **Actualisation** : `release.json` suit `docs/volt/releases/RELEASES.json` par
  `tools/release/update-release.mjs`. `npm run check:data` fait échouer la CI du site si la version annoncée, le
  journal des versions, le catalogue des véhicules, celui des cartes ou le registre des captures divergent
  (`website/docs/v5/ACTUALISATION.md`).
- **Données périmées corrigées** : 30 lignes dans `website/docs/v5/DONNEES_OBSOLETES.md` (versions, fonctions, FAQ,
  assistance).
- **Planificateur web** : étude seule, `website/docs/v5/ETUDE_PLANIFICATEUR_WEB.md`. Le site garde les scénarios
  précalculés (7 trajets depuis Amiens, avec une variante sans péage pour quatre d'entre eux). Un calcul libre demande un serveur de routage dont la mémoire n'est pas mesurée ; rien n'est exposé.
- **Référencement** : titres et descriptions par page, adresses canoniques, `sitemap`, JSON-LD (`SoftwareApplication`,
  `FAQPage`, `BreadcrumbList`), images AVIF et WebP. Aucun traceur, aucune ressource tierce, aucun cookie. La Search
  Console n'est pas configurée : elle demande le compte de Guillaume.

## 5. Mesures

Toutes prises le 28/12/2026 sur le build local, Chromium 151, sur un poste par ailleurs chargé.

| Contrôle | Résultat |
| --- | --- |
| `npm run build` (`astro check` puis `astro build`) | 0 erreur, 27 pages |
| `npm run test:unit` | 65 tests, 0 échec |
| `npm run test:links` | 15 routes, 114 liens internes, aucune ressource tierce |
| `npm run check:data` | OK (captures, version, cartes 261226, 3 822 fiches) |
| Tests du service des testeurs (Python) | 90, 0 échec |
| Tests navigateur `tests/run-e2e.mjs`, Chromium | 258 contrôles, 0 échec |
| Largeurs 320, 360, 390, 412, 430, 768, 1024, 1440, 1920, 2560, 3440 px, 25 pages | Aucun défilement horizontal, un seul `h1` par page, console sans erreur de script |
| Clavier, accueil | 121 arrêts de tabulation, toutes les sections atteintes, focus visible |

Lighthouse 13, build servi en local sans compression (performance, accessibilité, bonnes pratiques, SEO) :

| Page | Mobile | LCP mobile | Bureau | CLS le plus haut |
| --- | --- | --- | --- | --- |
| `/` | 95, 100, 100, 100 | 2,5 s | 100, 100, 100, 100 | 0 |
| `/fonctionnalites` | 98, 100, 100, 100 | 2,0 s | 100, 100, 100, 100 | 0,02 |
| `/compatibilite` | 93, 100, 100, 100 | 2,3 s | 98, 100, 100, 100 | 0,088 |
| `/devenir-testeur` | 100, 100, 96, 100 | 1,1 s | 100, 100, 96, 100 | 0,048 |
| `/gps-voiture-electrique` | 100, 100, 100, 100 | 1,5 s | 100, 100, 100, 100 | 0 |
| `/vehicules/peugeot-e-208` | 100, 100, 100, 100 | 1,1 s | 100, 100, 100, 100 | 0 |

Les seuils du cahier des charges (mobile ≥ 90, bureau ≥ 95, accessibilité ≥ 95, SEO 100, bonnes pratiques ≥ 95)
sont tenus sur ces six pages. Deux réserves : le LCP mobile de l'accueil est à la limite de 2,5 s, et le 96 de
`/devenir-testeur` vient de l'appel au service des testeurs, absent en local. L'INP ne se mesure pas en laboratoire ;
le temps de blocage total vaut 0 ms partout, sauf 190 ms sur `/compatibilite` en mobile.

## 6. Défauts trouvés par les tests et corrigés

- Simulateur : 14,5 % s'affichait « 15 % » à un endroit et « 14 % » à un autre. Un seul formateur
  (`fmtPrudentPct`), arrondi vers le bas, avec son test.
- Guidage rejoué : erreur de script à la première image sur certains chargements ; le curseur revenait à zéro si on
  le déplaçait avant la fin du chargement.
- Lien « Détail du calcul » de l'accueil : il n'emportait pas le trajet choisi vers `/fonctionnalites`.
- Titres sur trois lignes à 320 et 1024 px, débordement de 7 px à 320 px dans le simulateur.

## 7. Limites

- Aucun essai sur un vrai téléphone, sur Firefox ni sur Safari pour cette version. Les tests navigateur tournent sur
  Chromium seul. Pas d'essai au lecteur d'écran.
- Le contraste est jugé par Lighthouse (100), pas par une mesure manuelle de chaque état.
- Les pages légales gardent des titres de plus de deux lignes sur petit écran.
- Le formulaire des testeurs n'a pas été essayé derrière le vrai Caddy et le vrai nginx.
- Les paragraphes ajoutés à `confidentialite.md` et `testeurs-confidentialite.md` n'ont été validés par personne.
- Sources en désaccord, à trancher par Guillaume : trafic allumé ou éteint par défaut (`features.json` contre
  `confidentialite.md`, la section de l'accueil ne se prononce pas) ; taille de Haute-Normandie et Calvados (189 Mo sur
  une capture, 134 Mo au catalogue) ; prix des carburants en service ou non ; boîtier de l'essai OBD2 en Bluetooth
  classique ou LE.
- Simulateur : le moteur passe parfois sous la réserve de 15 % sans ajouter d'arrêt (8 résultats entre 12,4 et 14,3 %) et propose 8 arrêts de moins de 7 minutes. Ces réponses sont publiées telles quelles. Aucun péage n'est chiffré : les barèmes embarqués ne couvrent qu'APRR et AREA. `demo-extra.json` (Autheux → Le Havre) est calculé mais pas encore lu par le site.
- Les mesures Lighthouse et les captures « après » datent d'avant le recalcul du simulateur ; les tests, eux, ont été relancés après.
- `/android-auto` est une page courte (385 mots) : il n'existe pas plus de matière vérifiée.
- La page Kona ne couvre que la Kona électrique ; le catalogue n'a pas de Kona thermique.

## 8. Captures, prévisualisation, mise en ligne

- Avant (V4 en ligne, 28/12) : `website/docs/v5/avant/`. Après (build local) : `website/docs/v5/apres/`. Même
  nommage, 390 et 1440 px, pages entières, réduites à 720 px de large.
- Prévisualisation : aucune adresse, la V5 est passée directement en production. La configuration reste disponible (`website/deploy/preview/` : conteneur à part, mot de
  passe, `noindex`, services réels coupés) et sa procédure est dans `website/docs/v5/MISE_EN_LIGNE.md` §2. Elle
  attend l'accord de Guillaume sur un commit précis. En attendant : `cd website && npm ci && npm run build && npm run preview`.
- Mise en production et retour arrière : `website/docs/v5/MISE_EN_LIGNE.md` §3 à §5.
- Direction visuelle : `website/docs/v5/DESIGN.md`.

## 9. Fichiers

148 fichiers touchés, dont 43 images. Les ensembles :

- `website/src/pages/` : accueil réécrit, 11 pages nouvelles, `compatibilite`, `versions`, `assistance`, `testeurs`,
  `404` revues.
- `website/src/components/v5/` : les dix sections de l'accueil, `Guide.astro`, `vehicles/`.
- `website/src/lib/`, `src/scripts/` : `home-sim.ts`, `charge-curve.ts`, `apply.ts`, `vehicles-core.ts`,
  `vehicles-app.ts`, `demo-core.ts`.
- `website/src/content/data/` : `release.json`, `screenshots.json`, `maps.json`, `powertrains.json`, `vehicles.json`,
  `vehicles-versions.json`, `versions.json`, `features.json`, `faq.json`.
- `website/tools/` : `release/`, `vehicles/`, `maps/`, `replay/`, outils de capture et de contrôle des largeurs.
- `website/tests/` : `check-data.mjs`, `apply`, `vehicles`, `charge-curve`, `run-e2e.mjs` mis à jour.
- `tools/volt/testers/` : candidatures (serveur, stockage, administration, tests).
- `.github/workflows/website.yaml` : étape `check:data` et nouveaux déclencheurs.
- Documentation : `website/docs/v5/`, `docs/volt/TESTERS.md` §13, ce rapport.

`git diff --stat 081f5fad46..HEAD` donne la liste exacte.
