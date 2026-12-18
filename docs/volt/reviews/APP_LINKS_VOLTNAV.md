# Étude : liens d'application VoltNav (Android App Links) sur volt.hexoria.fr

- Date : 18/12/2026. Demande de Guillaume (validation de P5 et P6, 20h15) : liens VoltNav qui s'ouvrent dans l'app, ou à défaut sur le site officiel, **sans stocker les destinations côté serveur** si possible. À coordonner avec le chantier du site (PR 71).
- État : principe **validé par Guillaume le 18/12 (21h44)** : liens dans le fragment, sans stockage, domaine unique `volt.hexoria.fr`. Fait côté app (PR 72) : filtre d'intention vérifié sur `https://volt.hexoria.fr/l/`, lecture `geo::ParseVoltNavLink` et génération `ge0::GenerateVoltNavUrl` avec tests. Pas encore fait : page `/l/` et `assetlinks.json` (site), empreinte de la clé Play, bascule du partage. Contexte : P6 a retiré les filtres `omaps.app` et `ge0.me` ; le partage envoie aujourd'hui un lien neutre `https://www.openstreetmap.org/?mlat=…&mlon=…#map=z/lat/lon` (VoltNav propose toujours d'ouvrir les liens openstreetmap.org, sans vérification de domaine).

## 1. Recommandation

Un lien **sans état**, où la destination est entièrement dans le **fragment** de l'URL (après `#`) :

```
https://volt.hexoria.fr/l/#48.85809,2.29469,16,Tour%20Eiffel
https://volt.hexoria.fr/l/#r=49.89434,2.29575;48.85809,2.29469   (trajet, plus tard)
```

- Le navigateur **n'envoie jamais le fragment au serveur** (RFC 3986 §3.5, comportement de tous les navigateurs). Le serveur ne voit que `GET /l/` : aucune destination stockée, ni même journalisée. Les aperçus de liens des messageries (WhatsApp, Signal, etc.) chargent aussi `/l/` sans le fragment.
- Android transmet l'URI complète, fragment compris, à l'app (`Intent.getData()`), donc VoltNav lit la destination localement.
- Aucune base de données, aucun raccourcisseur, rien à supprimer, rien à déclarer en plus dans le formulaire Play ni dans la politique (à part la page statique elle-même).

Rejeté : les liens courts avec stockage (`/l/Ab3x` → base de données). Ils obligent à conserver des destinations, donc des données de localisation, avec durée de conservation, droits RGPD et sécurité du stockage.

## 2. Côté application

1. Filtre d'intention sur `SplashActivity`, avec vérification :
   ```xml
   <intent-filter android:autoVerify="true">
     <action android:name="android.intent.action.VIEW"/>
     <category android:name="android.intent.category.DEFAULT"/>
     <category android:name="android.intent.category.BROWSABLE"/>
     <data android:scheme="https" android:host="volt.hexoria.fr" android:pathPrefix="/l/"/>
   </intent-filter>
   ```
   HTTPS seul (pas de `http`). Le contrôle `checkXxxPublicApkManifest` (P5/P6) devra autoriser ce domaine et continuer à refuser ceux d'Organic Maps.
2. Analyse du lien dans le cœur C++ (`libs/ge0`, à côté de `OpenStreetMapParser`), pour iOS plus tard : latitude et longitude bornées, zoom 1 à 19, nom décodé et tronqué (200 caractères), traité comme texte. Un lien invalide ouvre simplement la carte. Tests unitaires dans `ge0_tests`.
3. Génération dans `share::Build` (`libs/map/share.cpp`) : remplacer le lien OpenStreetMap par le lien VoltNav **seulement une fois le site en ligne et `assetlinks.json` vérifié**. Garder la ligne de coordonnées et le lien `geo:` dans le corps du message (ouverture dans une autre app).
4. Variantes : `fr.hexoria.volt` (public) ; `.beta`, `.debug` et `.profileable` peuvent aussi être déclarées dans `assetlinks.json` pour les essais (les empreintes de certificat sont publiques par nature).

## 3. Côté site (chantier PR 71)

1. `https://volt.hexoria.fr/.well-known/assetlinks.json`, servi en HTTPS, **sans redirection**, `Content-Type: application/json` :
   ```json
   [{
     "relation": ["delegate_permission/common.handle_all_urls"],
     "target": {
       "namespace": "android_app",
       "package_name": "fr.hexoria.volt",
       "sha256_cert_fingerprints": ["<empreinte de la clé de signature d'application Google Play>"]
     }
   }]
   ```
   Avec Play App Signing, l'empreinte à mettre est celle de la clé de signature **de Google** (Play Console > Intégrité de l'application), plus éventuellement celle de la clé d'importation. Elle n'existe qu'après la création de l'app dans la console : c'est une étape de Guillaume.
2. Page de repli statique `/l/index.html` (sans cookie ni tiers, comme le reste du site) : lit `location.hash` **dans le navigateur**, affiche le nom (avec `textContent`, jamais `innerHTML`) et les coordonnées, et propose : « Ouvrir dans VoltNav » (même lien, utile si l'app est installée mais non vérifiée), « Voir sur OpenStreetMap », « Ouvrir dans une autre application » (`geo:`), « Installer VoltNav » (Play, une fois publié). **Pas de carte intégrée** : charger des tuiles enverrait la position à un serveur de tuiles. Si le fragment manque ou est invalide, la page présente simplement VoltNav.
3. Journaux du serveur : rien de nouveau, `/l/` sans paramètre. Pas de redirection côté serveur (elle ne verrait de toute façon pas le fragment).

## 4. Limites et risques

- La vérification Android (Android 12+) se fait à l'installation et à la mise à jour ; si `assetlinks.json` est absent ou faux, le lien s'ouvre dans le navigateur, donc sur la page de repli : dégradation propre.
- Certaines apps (navigateurs intégrés de messageries) ouvrent les liens dans leur propre vue web au lieu de l'app : la page de repli garde le bouton « Ouvrir dans VoltNav ».
- Un lien partagé contient la destination en clair : c'est le but, et c'est le cas de tout lien de carte. À dire dans la politique (« le contenu d'un lien que vous partagez est visible par ses destinataires »).
- Domaine : **tranché par Guillaume le 18/12 à 21h31 : `volt.hexoria.fr`** (site, politique `https://volt.hexoria.fr/confidentialite`, liens d'app ; `/telemetrie/` inchangé). Un seul domaine stable : en changer casserait les liens déjà partagés.
- iOS (plus tard) : même chemin `/l/` déclaré dans `apple-app-site-association` ; le fragment est aussi transmis à l'app.

## 5. Étapes proposées (dans l'ordre)

1. ~~Choix du domaine~~ : `volt.hexoria.fr` (18/12).
2. Page `/l/` et `assetlinks.json` (sans empreinte réelle tant que l'app n'est pas créée dans la Play Console), déployées avec le site après validation.
3. Analyseur C++ + tests, filtre d'intention, contrôle de manifeste adapté.
4. Création de l'app dans la Play Console (test interne) → empreinte de la clé de signature → `assetlinks.json` complet → vérification `adb shell pm get-app-links fr.hexoria.volt`.
5. Bascule du partage vers le lien VoltNav.

Effort estimé : 1/2 journée côté app (analyseur, tests, filtre), 1/2 journée côté site (page, fichier, en-têtes), plus les étapes console.
