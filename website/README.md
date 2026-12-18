# Site officiel VoltNav

Site statique (Astro 7, TypeScript strict), destiné à https://volt.hexoria.fr. **Brouillon non publié** : rien n'est
déployé, la mise en production attend la validation de Guillaume.

## Commandes

```sh
npm ci
npm run dev            # http://localhost:4321
npm run build          # astro check (types) + build dans dist/
npm run build:fixture  # build avec les données de démonstration SYNTHÉTIQUES (bandeau jaune), pour la mise en page
npm run test:unit      # logique du démonstrateur (node --test, données synthétiques de tests/fixtures)
npm run test:links     # routes 200, 404, redirections, liens internes, aucune ressource tierce
npm run test:e2e       # Chromium, Firefox, WebKit : 9 pages × 8 tailles d'écran, débordements, requêtes tierces, clavier, démonstrateur
```

Les tests e2e utilisent `@playwright/test` (Chromium de `CHROMIUM_PATH`, par défaut `/opt/pw-browsers/chromium` ; Firefox et WebKit
installés par `npx playwright install firefox webkit`). `BROWSER=firefox node tests/run-e2e.mjs` lance un seul moteur.
`SHOTS_DIR=/tmp/shots npm run test:e2e` enregistre une capture par page et par taille.
`BASE_URL=http://<hôte>:8080` fait passer `test:links` et `run-e2e.mjs` sur un serveur en marche (le conteneur Docker)
au lieu de `dist/`.
Télémétrie Astro : `npx astro telemetry disable` (la variable `ASTRO_TELEMETRY_DISABLED=1` est posée dans le Dockerfile).

## Structure

```
src/pages/            routes : / /fonctionnalites /compatibilite /assistance /versions /confidentialite /cgu /mentions-legales, 404, 500
src/pages/demo/       demo.json et basemap-*.json recopiés tels quels pour le démonstrateur (chargés à la demande)
src/components/       en-tête, pied, téléphone du hero, démonstrateur, frise des recharges, barres d'énergie…
src/scripts/demo-app.ts  seul JS applicatif (chargé quand le démonstrateur approche de l'écran)
src/lib/              demo-core.ts (sélection, formats, projection Web Mercator), map-svg.ts, content.ts (lecture des données)
src/content/legal/    textes juridiques en Markdown (brouillons, passages à valider en <mark data-validate>)
src/content/data/     données des pages (voir SCHEMA.md)
src/data/demo/        résultats du moteur VoltNav (voir SCHEMA.md), produits par tools/demo-pipeline
src/i18n/             libellés fr / en ; seul le français est publié
src/styles/global.css jetons (couleurs A3, espacements, typo) et couches CSS
public/fonts/         Roboto Flex (OFL), sous-ensembles latin et latin-ext
tests/                tests unitaires, liens, e2e ; fixtures SYNTHÉTIQUES jamais importées par le site publié
deploy/               nginx.conf, compose.yaml et proposition Caddy (non déployés)
```

## Choix techniques

- **Adresses sans barre finale** (`trailingSlash: 'never'`, `build.format: 'file'`) : `/cgu` est servi par `cgu.html`,
  `/cgu/` redirige en 301 vers `/cgu`. Le serveur doit donc essayer `{chemin}.html` (fait dans `deploy/nginx.conf`
  et `tests/serve-dist.mjs`).
- **Langues** : français à la racine ; l'anglais est préparé (`src/i18n/en.ts`, routage Astro i18n) mais aucune page
  anglaise n'est publiée tant qu'elle n'est pas traduite (`PUBLISHED_LOCALES`).
- **Aucun service tiers** : polices, images, carte du démonstrateur (SVG dessiné à partir de `basemap-*.json`) sont
  servies par le site ; pas de cookie, pas de mesure d'audience, pas de bibliothèque de carte.
- **Données honnêtes** : sans `demo.json`, le hero et le démonstrateur affichent un état neutre ; les pages de données
  sans fichier affichent « contenu en préparation ». Le mode fixture n'est qu'un outil de mise en page.

## Déploiement (proposition)

Image Docker en deux étapes (`node:22-alpine` pour construire, `nginxinc/nginx-unprivileged` pour servir), conteneur
`voltnav-site` en lecture seule, sans port publié, sur le réseau du Caddy commun du VPS (`deploy/compose.yaml`).
`deploy/volt.hexoria.fr.caddy.proposal` garde le bloc `/telemetrie` à l'identique et ne remplace que la réponse finale
« VoltNav ». À compléter avec les relevés du VPS avant toute mise en place.

Procédure complète, tests de non-régression et retour arrière : [`docs/DEPLOIEMENT.md`](docs/DEPLOIEMENT.md).
Construction Docker validée : [`docs/RAPPORT_DOCKER.md`](docs/RAPPORT_DOCKER.md). CI du site : `.github/workflows/website.yaml` ;
déploiement préparé mais non activé : `.github/workflows/website-deploy.yaml` (DEPLOIEMENT.md §8).
Rapports : [`docs/RAPPORT_TESTS.md`](docs/RAPPORT_TESTS.md), [`docs/RAPPORT_SITE.md`](docs/RAPPORT_SITE.md).
