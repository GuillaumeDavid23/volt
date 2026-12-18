# Rapport de tests et de performances du site VoltNav

Mesures du 18/12/2026, sur le build de cette branche (`npm run build`), servi en local par `tests/serve-dist.mjs`
(mêmes règles que `deploy/nginx.conf` : `/x` → `x.html`, `/x/` → 301, page inconnue → 404). Rien n'est mesuré en
production : le site n'est pas déployé.

## 1. Vérifications automatiques

| Contrôle | Commande | Résultat |
|---|---|---|
| Types et modèles Astro (TypeScript `strictest`) | `astro check` (dans `npm run build`) | 0 erreur, 0 avertissement |
| Logique du démonstrateur (sélection, formats, projection, combinaisons absentes) | `npm run test:unit` | 8/8 |
| Liens internes, routes, 404, redirections, aucune ressource tierce | `npm run test:links` | 8 routes, 58 liens, 0 échec |
| Navigateurs : 9 pages × 8 tailles (360×800, 390×844, 412×915, 768×1024, 1366×768, 1920×1080, 2560×1440, 3440×1440) : HTTP 200, aucun débordement horizontal, aucune requête tierce, aucune erreur console, un seul `h1` ; 404 ; lien d'évitement ; démonstrateur au clavier (flèches), `aria-live`, carte `role="img"`, mouvement réduit | `npm run test:e2e` | **Chromium 158** : 75 contrôles, 0 échec · **Firefox 162** : 75, 0 · **WebKit 27.2** : 75, 0 |
| Non-régression de la télémétrie en production (lecture seule) | `deploy/check-endpoints.sh` | 5/5 contrôles télémétrie OK le 18/12 15h25 UTC ; les 2 contrôles propres au site échouent comme prévu (site pas déployé) |

Le démonstrateur a été vérifié sur ses 3 trajets, les 5 niveaux de batterie, les 2 saisons, les 2 variantes
d'autoroutes et les 3 véhicules : les combinaisons que le moteur n'a pas pu planifier sont désactivées
(« 20 % » sur Royan par autoroute, par exemple) avec la raison donnée par le moteur.

## 2. Lighthouse 13.9 (Chromium 158, profil mobile par défaut : Moto G Power émulé, 4G lente simulée, CPU ×4 ; profil bureau `--preset=desktop`)

| Page | Perf. mobile | Perf. bureau | Accessibilité | Bonnes pratiques | SEO | LCP mobile | CLS |
|---|---|---|---|---|---|---|---|
| Accueil | 98 | 100 | 100 | 100 | 100 | 1,95 s | 0 |
| Fonctionnalités | 100 | 100 | 100 | 100 | 100 | 1,20 s | 0 |
| Compatibilité | 100 | 100 | 100 | 100 | 100 | 1,05 s | 0 |
| Assistance | 100 | 100 | 100 | 100 | 100 | 0,90 s | 0 |
| Versions | 100 | 100 | 100 | 100 | 100 | 0,90 s | 0 |
| Confidentialité | 100 | 100 | 100 | 100 | 100 | 0,90 s | 0 |
| CGU | 100 | — | 100 | 100 | 100 | 0,90 s | 0 |
| Mentions légales | 100 | — | 100 | 100 | 100 | 0,90 s | 0 |

Objectifs de Guillaume : Performance ≥ 95, Accessibilité ≥ 95, SEO ≥ 95, LCP < 2,5 s, CLS < 0,1 : **tous atteints**
dans ces conditions. Une seule correction a été nécessaire : le vert « Essayé en conditions réelles » sur fond clair
(4,04:1) a été foncé à #0B7A55 (4,97:1, WCAG AA).

Limite : serveur local, sans la latence réelle du VPS en Espagne ni la compression de Caddy. À remesurer en
production après la mise en ligne.

## 3. Poids

| Élément | Taille |
|---|---|
| Site complet (`dist/`) | 1,5 Mo, dont 584 Ko de données du démonstrateur chargées seulement à l'approche de la section |
| JavaScript total | 16 Ko (démonstrateur 12 Ko, chargé à la demande ; révélation du tracé ; aucun framework) |
| CSS | 29 Ko (accueil) + 15 Ko (commun) |
| Polices | Roboto Flex variable, sous-ensembles latin et latin-ext en WOFF2, auto-hébergés, latin préchargé |

## 4. Accessibilité, au-delà de Lighthouse

- Navigation clavier complète, lien « Aller au contenu », focus visible ; menu mobile en `popover` natif.
- Démonstrateur en vrais boutons radio et `<select>`, résultats annoncés (`aria-live`), carte décrite en texte.
- `prefers-reduced-motion: reduce` : tracé et apparitions affichés dans leur état final, sans transition (vérifié par
  le test e2e en mode mouvement réduit).
- Contrastes WCAG AA vérifiés par Lighthouse sur les 8 pages.

## 5. Non vérifié

- Lecteurs d'écran réels (NVDA, TalkBack, VoiceOver) : seulement l'arbre d'accessibilité.
- Construction de l'image Docker complète (voir `DEPLOIEMENT.md` §7).
- Comportement derrière le Caddy du VPS (compression, HTTP/3, en-têtes) : après mise en ligne.
