# Domaine unique : volt.hexoria.fr

Décision de Guillaume (18/12/2026, 21 h 31 puis confirmation à 21 h 44, heure de Paris) : **volt.hexoria.fr est le domaine unique de VoltNav** pour tous les chantiers. La télémétrie existante reste en place **sans interruption ni modification de son fonctionnement**.

## Plan des chemins

| Chemin | Rôle | État au 18/12 | Servi par |
|---|---|---|---|
| `/telemetrie`, `/telemetrie/*` | Télémétrie privée des versions de test | **En ligne, inchangée** | `voltnav-telemetry:8090` (bloc Caddy existant, recopié à l'identique) |
| `/` et les pages du site | Site officiel | Prêt (PR 71), non déployé | `voltnav-site:8080` |
| `/confidentialite` | Politique de confidentialité, URL à saisir dans la Play Console et à lier depuis l'app | Brouillon | site |
| `/cgu`, `/mentions-legales` | Pages légales | Brouillons (mentions légales en attente du Kbis) | site |
| `/l/` | Page d'ouverture des liens d'app (coordonnées dans le fragment `#`, jamais envoyées au serveur) | Principe validé le 18/12, page faite sur la branche (non déployée), voir `LIENS_LIEUX.md` | site (page statique) |
| `/.well-known/assetlinks.json` | Vérification Android App Links | Gabarit fait (liste d'empreintes VIDE : aucune app vérifiée tant qu'elle n'est pas remplie), empreinte de la clé Play à ajouter | site (fichier statique, `application/json`, sans redirection) |
| `/cartes/`, `/packs/` | Réservés : cartes VoltNav et packs de lieux, si l'infrastructure de cartes est hébergée ici | Rien | futur bloc Caddy **avant** le bloc du site |

Adresse de contact officielle : `contact@hexoria.fr` (existante ; décision de Guillaume du 22/12, aussi pour les demandes RGPD et de suppression).

Règle d'ordre dans Caddy : les blocs `handle` précis (`/telemetrie`, puis plus tard `/cartes/`, `/packs/`) passent avant le `handle` final du site. Le site ne sert jamais `/telemetrie` (son nginx répond 404 en défense) ; `/cartes/` et `/packs/` y répondent 404 tant qu'aucun service n'existe.

## Vérification de cohérence (18/12, soir)

Recherche dans toutes les branches du dépôt (`git grep` sur chaque branche distante) des domaines `*.hexoria.fr` et `voltnav.*` :

- **Aucun autre sous-domaine** que `volt.hexoria.fr` n'apparaît, ni dans le code Android, ni dans les configurations, ni dans la documentation. L'ancienne proposition `voltnav.hexoria.fr` a été retirée des pages du site.
- Chemins utilisés : `/telemetrie` (application debug, documentation de la télémétrie, Caddy), `/`, `/confidentialite`, `/sitemap-index.xml` (site), `/l/` et `/.well-known/assetlinks.json` (étude des liens d'app, PR 72).
- Application Android : `VOLT_TELEMETRY_DEFAULT_URL = https://volt.hexoria.fr/telemetrie` dans la seule variante `debug`, vide ailleurs. Aucune variante publique ne contient le domaine aujourd'hui.

Écarts relevés, hors du périmètre du site (transmis aux chantiers concernés) :

1. **Application, variantes publiques** : aucun lien vers la politique de confidentialité (`https://volt.hexoria.fr/confidentialite`), alors que Google Play l'exige dans l'app. `SUPPORT_MAIL` est vide ; le message d'erreur de stockage cite encore `support@organicmaps.app` (`android/app/src/main/res/values/strings.xml`). Chantier confidentialité et liens d'app.
2. **Documentation de la télémétrie** (`docs/volt/TEST_TELEMETRY.md`, branches Alpha) : « le reste du domaine est gardé pour les cartes et les packs ». À mettre à jour : la racine sert désormais le site, `/cartes/` et `/packs/` restent réservés.
