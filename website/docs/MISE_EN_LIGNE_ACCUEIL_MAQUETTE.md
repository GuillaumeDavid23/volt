# Accueil d'après la maquette : vérification finale et mise en ligne (20/12/2026)

Organisation validée par Guillaume le 20/12 à 19 h 45 (heure de Paris) : l'accueil reprend sa maquette, et le contenu détaillé de la V4 est déplacé sur `/fonctionnalites`.
Rien n'est en production tant qu'il n'a pas donné son accord écrit.

## 1. Ce qui change par rapport à la V4 en ligne (2e59d06b)

| Sujet | Avant (V4) | Maintenant |
|---|---|---|
| Accueil | Carte de Royan, téléphone, parcours, démonstrateur complet, énergie, etc. | Maquette : une question, la réponse du moteur pour un vrai trajet, l'application en 3 écrans, 3 questions |
| `/fonctionnalites` | États des fonctions + modèle d'énergie | Sections de la V4 (parcours, simulateur complet `#simulateur`, énergie, recharges, hors connexion, voiture, Android Auto, confidentialité, projet), puis les états des fonctions |
| Anciennes ancres `/#parcours`, `/#energie`, `/#recharges`, `/#hors-connexion`, `/#voiture`, `/#android-auto`, `/#confidentialite`, `/#projet` (et leurs `-titre`) | Sur l'accueil | Redirigées par l'accueil vers `/fonctionnalites#…`, car un fragment n'est jamais envoyé au serveur. `/#demonstration`, `/#faq` et `/#alpha` restent sur l'accueil. |
| Réglages de simulation | — | « Modifier le trajet », « Voir le détail du calcul » et « Ouvrir le simulateur complet » mènent à `/fonctionnalites?trajet=…&vehicule=…&batterie=…&itineraire=…&saison=…#simulateur`. Le simulateur complet reprend ce trajet quand le moteur l'a calculé. |
| Image de partage | « L'électrique, en toute simplicité. » | « À combien j'arrive ? » (`tools/og/render.mjs`) |
| Photo d'hiver de l'accueil | — | Chargée après la page (ou au premier clic sur Hiver), pas avec le premier écran |

Configuration serveur (`deploy/`, nginx, Caddy, compose) : **aucune modification** depuis 2e59d06b.

## 2. Vérifications

- Tests navigateur : 9 pages × 10 tailles (320 à 3440 px) sur Chromium, Firefox et WebKit, sans débordement horizontal, sans erreur de console, sans requête tierce. Ils couvrent aussi l'accueil (saisons, réglages, combinaison non calculée), les anciennes ancres, la reprise des réglages dans le simulateur complet et `/l/`.
- Liens internes : `npm run test:links`.
- Performance : Lighthouse en mobile (4G lente simulée, processeur ×4) et une mesure en 3G lente (400 kbit/s, 400 ms de latence).
- SEO : titre, description, canonique, Open Graph, Twitter, JSON-LD, un seul h1 par page, sitemap de 8 pages, robots.txt (`/telemetrie/` exclu).
- Production en lecture seule : `deploy/check-endpoints.sh https://volt.hexoria.fr`, qui couvre la télémétrie, `/updates/` et `/l/`.

## 3. Mise en ligne (après l'accord de Guillaume)

Procédure identique à celle de la V4 : elle ne touche que le conteneur `voltnav-site`.

```sh
ssh vps 'sh /opt/voltnav/site/remote-update.sh current'        # doit répondre 2e59d06b (V4)
git archive <commit> website | ssh vps 'sh /opt/voltnav/site/remote-update.sh install <commit>'
ssh vps 'CADDY_NETWORK=<réseau> sh /opt/voltnav/site/remote-update.sh up <commit>'
website/deploy/check-endpoints.sh https://volt.hexoria.fr       # 14 contrôles
```

## 4. Restauration immédiate de la V4

L'image `voltnav-site:2e59d06b` est déjà construite sur le VPS, puisque c'est elle qui tourne aujourd'hui. Le retour en arrière ne reconstruit rien et prend quelques secondes :

```sh
ssh vps 'CADDY_NETWORK=<réseau> sh /opt/voltnav/site/remote-update.sh rollback 2e59d06b'
website/deploy/check-endpoints.sh https://volt.hexoria.fr
```

Avant la V4, la version en ligne était `efc032f40cd4`. Elle peut se restaurer de la même façon.
