# Site VoltNav : version 4 « premium » (20/12/2026)

Branche `claude/project-thread-iq9uzf`, partie de la tête de `claude/project-thread-gm7j0x` (site fusionné le 19/12). Seul `website/` change ; aucun fichier Android, aucune configuration de production.

## 1. Ce qui change

| Zone | Avant (V3.2, en ligne) | V4 |
|---|---|---|
| Hero | Photo du viaduc de Millau, « À combien j'arrive ? », encart résultat | « VoltNav · L'électrique, en toute simplicité. », plaque cartographique animée du trajet Amiens → Royan calculé par le moteur, téléphone Android avec un rendu réel de la carte VoltNav, CTA « Découvrir VoltNav » et « Explorer la démonstration » |
| Parcours | absent | 4 étapes (rechercher, choisir son véhicule, comparer, démarrer), onglets accessibles au clavier, 4 écrans réels de l'app |
| Démonstrateur | inchangé | titre « À combien j'arrive ? » ; données et moteur inchangés (4.5.1, 8f9910dc) |
| Énergie | barres Amiens → Beauvais + 16 cartes de facteurs | flux d'énergie été/hiver tiré du moteur (Amiens → Royan), facteurs en 3 colonnes, lecture technique repliée |
| Recharges | section photo « Arriver à Royan » | chronologie complète des 4 arrêts (hiver, 80 %), niveaux, durées, coûts, photo de Royan en arrivée |
| Hors connexion | 1 carte | section dédiée : ce qui marche sans réseau / ce qui en demande (vérifié dans le code) |
| OBD2 | 3 niveaux | « Estimé ou mesuré », lecture seule (services 01/09/22), compatibilité au cas par cas, capture réelle « saisi manuellement » |
| Android Auto | expérimental | « en essai », rien d'annoncé, pas d'iPhone ni CarPlay |
| Confidentialité | 4 cartes | 4 affirmations vérifiées, sans cadres |

Contenus corrigés d'après l'audit du code 4.5.3 (branche gm7j0x, be215f36) :
- `energy-factors.json` : la température extérieure n'est pas lue par l'OBD2 ; choix du type de chauffage (4.5.3) ; statut « trois trajets réels seulement ».
- `features.json` : Android Auto passe de « disponible » à « expérimental » (un seul essai en voiture, terminé par un plantage le 17/12, rien revérifié depuis).
- `versions.json` : Alpha 4.5.2 (référence) et 4.5.3 (en essai).
- Crédit Millau retiré (photo plus utilisée).

## 2. Pages réglementaires : modifications en brouillon, à valider avant publication

Politique de confidentialité :
1. Météo : envoyée « à chaque calcul ou nouveau calcul d'itinéraire, pour les zones absentes du cache ou de plus de 2 heures » (au lieu de « à la préparation d'un trajet »).
2. Sans météo : repli sur la dernière prévision gardée puis la moyenne de saison (la mention de la température lue par l'OBD2 était inexacte).
3. Véhicules : ajout du type de chauffage ; la consommation apprise se remet à zéro depuis la fiche du véhicule.
4. Conservation : journal de diagnostic OBD2 14 jours (50 Mo au plus), relevés OBD2 30 jours.
5. §10 : vérification `assetlinks.json` par Android pour les liens `volt.hexoria.fr/l/`, le lieu reste après le « # ».

CGU : accord OBD2 donné dans l'assistant de connexion (le laboratoire n'existe pas dans la version publique) ; Android Auto « pas encore validé en voiture » ; passagers et bagages non comptés, usure de la batterie prise en compte seulement si sa mesure est validée.

Décision à prendre (non modifiée) : la politique donne `contact (arobase) hexoria.fr`, l'application affiche `contact@volt.hexoria.fr` (`SUPPORT_MAIL`, build.gradle). Il faut une seule adresse, et la boîte `contact@volt.hexoria.fr` doit exister avant toute publication sur Google Play.

## 3. Ce qui est réel, simulé ou d'exemple

| Élément | Nature |
|---|---|
| Carte, arrêts, niveaux, durées, coûts du hero, du flux d'énergie et de la chronologie | Simulation du vrai moteur (demo.json, moteur 4.5.1 8f9910dc), étiquetée « Simulation » |
| Écran du téléphone du hero | Rendu réel du moteur de carte VoltNav (bureau, style nuit A3 hybride, cartes Somme 261110), recadré pour ne montrer ni point de départ ni domicile |
| Écrans du parcours et de l'OBD2 | Captures réelles de l'interface (Robolectric), données d'exemple, marquées comme telles |
| Photos | Wikimedia Commons, licences citées en bas de page |

Aucun domicile, trajet privé ni donnée de testeur. Boufflers n'apparaît que dans les mentions légales (siège d'Hexoria).

## 4. Tests (20/12/2026, cloud)

- `astro check` : 0 erreur, 0 avertissement ; build statique 12 pages.
- Tests unitaires (`demo-core`, `place-link`) : verts. Liens internes : 8 routes, 72 liens, aucune ressource tierce.
- Playwright `tests/run-e2e.mjs` : 9 pages × 9 tailles (360×800, 390×844, 412×915, 768×1024, 1366×768, 1440×900, 1920×1080, 2560×1440, 3440×1440), HTTP, débordement horizontal, requêtes tierces, erreurs console, un seul h1, lien d'évitement, démonstrateur, comparateur, recherche de véhicule, plus trois tests V4 (légende « Simulation » du hero, onglets du parcours au clavier, flux d'énergie et synchronisation de saison avec le démonstrateur). **Chromium 158 : 116/116, Firefox : 116/116, WebKit : 116/116.**
- `prefers-reduced-motion` : animations du tracé, de la ligne de batterie, du téléphone et des onglets coupées (CSS), contrôlé dans le parcours e2e en mode réduit.
- Non-régression production (lecture seule, 20/12 ~12h20 UTC) : `deploy/check-endpoints.sh https://volt.hexoria.fr` **14/14 OK**, dont les deux contrôles ajoutés : `/updates/v1/alpha.json` refusé sans identifiant (401) et `/l/` (200).

## 5. Performances (Lighthouse 13.9, Chromium 158, build local servi par `astro preview`)

| Page | Mobile (Moto G Power, 4G lente, CPU ×4) | Bureau |
|---|---|---|
| Accueil | Perf 96 · A11y 100 · BP 100 · SEO 100 · LCP 1,1 s · CLS 0 · TBT 220 ms | 100 · 100 · 100 · 100 · LCP 0,3 s · CLS 0 |
| Fonctionnalités | 100 · 100 · 100 · 100 · LCP 1,1 s · CLS 0 | 100 partout · LCP 0,3 s |
| Confidentialité | 100 · 100 · 100 · 100 · LCP 0,8 s | 100 partout · LCP 0,2 s |
| Compatibilité | 96 · 100 · 100 · 100 · LCP 1,1 s · CLS 0 | — |
| Assistance, Versions, CGU, Mentions | 100 · 100 · 100 · 100 · LCP 0,8 s · CLS 0 | — |

Poids total du site construit : 6,0 Mo (images AVIF/WebP en plusieurs tailles, polices locales). Aucun cookie, aucun traceur, aucune requête vers un autre domaine. Les 220 ms de TBT de l'accueil viennent du script du démonstrateur (chargé à l'approche de la section).

## 6. Captures

`/mnt/project-files/site/v4/captures/` : accueil en 390, 768, 1440, 1920 et 3440 px (page entière + premier écran), pages Fonctionnalités, Compatibilité, Assistance, Confidentialité en 390 et 1440, Versions, CGU, Mentions en 1440.

## 7. Plan de déploiement (rien n'est fait sans l'accord de Guillaume)

Procédure inchangée (`docs/DEPLOIEMENT.md` §6) : seule l'image du conteneur `voltnav-site` change ; Caddy, `/telemetrie/` et `/updates/` ne sont pas touchés.
1. Relever l'empreinte en service (`remote-update.sh` l'affiche) : c'est la cible du retour arrière.
2. `remote-update.sh install <empreinte V4>` puis `remote-update.sh up <empreinte V4>`.
3. `deploy/check-endpoints.sh` : 14 contrôles, dont télémétrie, mises à jour privées et `/l/`. Un seul échec = retour arrière.
4. Retour arrière (< 1 min, sans reconstruire) : `CADDY_NETWORK=<réseau> sh remote-update.sh rollback <empreinte précédente>`, puis `check-endpoints.sh`.

Le PC de Guillaume étant occupé par la génération des cartes, aucune session Remote Control n'a été demandée.

## 8. Limites connues

- Le démonstrateur reste sur le moteur 4.5.1 : le régénérer avec la 4.5.2/4.5.3 attend leur validation sur route.
- Pas encore de capture de VoltNav dans Android Auto ni de capture du téléphone avec la carte réelle et le volet d'énergie ensemble : les écrans d'app sont des captures Robolectric (carte non dessinée).
- Version anglaise : les textes d'interface passent par `src/i18n` ; les contenus des pages restent en français.
