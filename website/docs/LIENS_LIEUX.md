# Liens de lieux `/l/` et `assetlinks.json`

État : fait sur la branche du site, **rien de déployé**. Aucun partage VoltNav sortant n'utilise encore
ces liens : l'application partage un lien openstreetmap.org jusqu'à validation (fil confidentialité, PR 72).

## Contrat (identique à l'application, `geo::ParseVoltNavLink`, libs/ge0)

`https://volt.hexoria.fr/l/#<lat>,<lon>[,<zoom>[,<nom encodé>]]`, ou `/l/index.html#…`.

- lat ∈ [−90, 90], lon ∈ [−180, 180], nombres décimaux simples, sinon lien refusé.
- zoom absent, vide, invalide ou < 1 → 16 ; plafonné à 20.
- nom = tout le reste du fragment (virgules comprises), décodé, coupé à 200 octets UTF-8 sur une frontière de caractère.

Code : `src/lib/place-link.ts` (pur, testé par `tests/place-link.test.ts`, mêmes cas que `GeoURL_VoltNavLink`).

## Ce que fait la page (`src/pages/l/index.astro`)

- Lit `location.hash` seulement. Un fragment qui n'est pas un lieu (lien d'évitement `#contenu`) ne remplace pas un lieu déjà affiché. Le fragment n'est jamais envoyé au serveur par le navigateur.
- Écrit le nom avec `textContent` (jamais interprété comme HTML) et les coordonnées arrondies à 6 décimales.
- Construit trois liens localement : « Ouvrir dans VoltNav » (Android seulement : `intent:lat,lon?q=lat,lon(nom)#Intent;scheme=geo;package=fr.hexoria.volt;end`,
  car un lien vers la même adresse ne fait qu'un saut de fragment et Chrome reste dans la page ; NON essayé sur téléphone, à vérifier pendant la campagne PC),
  `geo:lat,lon?q=lat,lon(nom)` et `https://www.openstreetmap.org/?mlat=…&mlon=…#map=…`.
  Ces deux derniers ne sont suivis que si la personne clique (`rel="noopener noreferrer"`, `referrerpolicy="no-referrer"`).
- Aucune requête : pas de `fetch`, d'image, de balise ou de stockage. En-têtes nginx propres à `/l/` :
  `connect-src 'none'`, `form-action 'none'`, `base-uri 'none'`, `Referrer-Policy: no-referrer`, `X-Robots-Tag: noindex`.
  La page est aussi `noindex` et hors du plan du site.
- Les journaux d'accès du conteneur sont coupés (`access_log off`) ; de toute façon ils ne verraient que `GET /l/`.

Vérifié (e2e Chromium, Firefox, WebKit, et contre le vrai nginx du Dockerfile) : toutes les requêtes de la page
restent sur le site et aucune ne contient les coordonnées ni le nom ; un nom contenant `<img onerror>` reste du texte ;
un lien invalide affiche une explication ; `/l` et `/l.html` → 301 `/l/` ; `/l/index.html` → 200.

## `public/.well-known/assetlinks.json`

Gabarit pour `fr.hexoria.volt` avec une liste d'empreintes **vide** : tant qu'elle l'est, Android ne vérifie
aucune application et les liens s'ouvrent dans le navigateur (la page ci-dessus). À remplir avant mise en ligne
avec l'empreinte SHA-256 de la clé de signature d'application Google Play (console Play → Intégrité de l'application),
et celle de la clé de la version de test si elle doit ouvrir les liens. Servi en `application/json`, 200, sans redirection.

Les APK de test (`fr.hexoria.volt.debug`, `.beta`, `.profileable`) ont d'autres identifiants d'application : à ajouter comme entrées séparées seulement si
Guillaume le décide.
