# Site officiel VoltNav : rapport de la première version

18/12/2026. Branche `claude/project-thread-q35t5s`, dossier `website/`. **Brouillon : rien n'est publié ni déployé,
aucune configuration de production n'a été modifiée, aucune dépense.**

## 1. Ce qui est livré

- Un site statique complet et consultable : accueil narratif (hero, quatre gestes, intelligence énergétique, chronologie
  d'un long trajet, démonstrateur, hors connexion, OBD2, Android Auto, confidentialité), `/fonctionnalites`,
  `/compatibilite`, `/assistance`, `/versions`, `/confidentialite`, `/cgu`, `/mentions-legales`, pages 404 et 500,
  sitemap, robots.txt, favicon, Open Graph, JSON-LD (Organization, SoftwareApplication sans note ni prix).
- La direction artistique « La ligne d'énergie » : `docs/DIRECTION_ARTISTIQUE.md`.
- Le démonstrateur, calculé par le **vrai moteur VoltNav** (routeur C++ hors ligne et `libs/ev`, candidate Alpha 4.5
  `89449aa6`, cartes 261110, 44 480 bornes IRVE) : 3 trajets au départ de Boufflers, 3 véhicules, 5 niveaux, 2 saisons,
  2 variantes d'autoroutes, 150 résultats dont 8 que le moteur juge infaisables (affichés comme tels).
  `docs/DEMO_PIPELINE.md` explique comment tout régénérer.
- Les pages réglementaires en brouillon, fondées sur l'audit de confidentialité Google Play du 18/12 :
  `src/content/legal/`. 28 passages surlignés « À valider ». Liste : `docs/LEGAL_A_VALIDER.md` (33 points).
- L'audit fonctionnel (ce qui est essayé en réel, en test, expérimental, en développement, envisagé) :
  `docs/AUDIT_FONCTIONNEL.md`, et les données des pages dans `src/content/data/`.
- Le plan d'hébergement isolé, la procédure, la non-régression et le retour arrière : `docs/DEPLOIEMENT.md`.
- Les tests et les mesures : `docs/RAPPORT_TESTS.md`.

## 2. Choix d'organisation : dossier `website/` dans ce dépôt

Retenu pour la première version : un dossier isolé `website/`, sans aucun lien de build avec l'app Android (aucun
fichier Android modifié, la CI Android ignore ce dossier). Avantages : le démonstrateur se régénère depuis le même
dépôt que le moteur (même commit), une seule PR à relire.

À reconsidérer avant la publication : un **dépôt séparé** (`voltnav-site`) serait plus propre si le dépôt de l'app
reste public, si le site doit avoir son propre cycle de déploiement automatique, ou si sa licence doit différer de
celle de l'app (le dépôt est sous Apache 2.0, alors que les textes et visuels du site sont à Hexoria). Le dossier
est autonome : le déplacer prend quelques minutes. Décision à prendre par Guillaume.

## 3. Ce qui demande ta décision ou ta validation avant publication

1. **Textes juridiques** : relecture (idéalement par un juriste) et les 33 points de `LEGAL_A_VALIDER.md`, en
   particulier une **adresse de contact VoltNav** (aucune n'existe), l'hébergeur exact (IONOS SE ou IONOS Cloud S.L.U.)
   et son téléphone, la durée de conservation des journaux Caddy.
2. **Décisions P1 à P6 de l'audit Play** (éditeur OSM, HTTPS, configuration à distance d'Organic Maps, météo
   désactivable…) : la politique décrit l'état actuel et marque ce qui changera.
3. **Licence des cartes Organic Maps** : déjà bloquante pour Google Play ; le site cite « © OpenStreetMap » et dit que
   VoltNav est fondé sur Organic Maps.
4. **Départ « Boufflers »** dans le démonstrateur : c'est le siège public d'Hexoria (mentions légales) ; les calculs
   partent du centre du village (coordonnées déjà publiques dans les tests du dépôt), jamais d'une adresse. À confirmer
   que tu acceptes ce point de départ sur un site public.
5. **Véhicules du démonstrateur** : seules les deux Peugeot e-208 ont des paramètres physiques publiés dans le moteur ;
   le troisième est le Hyundai Kona 48 kWh, calculé avec les valeurs par défaut de classe (le site le dit).
6. **Royan à 711 km** par autoroute alors que le téléphone affichait 681 km à l'essai Alpha 3 : écart non expliqué,
   à vérifier sur le téléphone avec la même version.
7. **Anomalie du moteur à remonter** : Hesdin, départ 20 % en hiver, les 3 véhicules font un arrêt de 7-8 min à 2 km
   de l'arrivée (réserve de 15 %). C'est le comportement actuel du planificateur ; le site le montre tel quel.
8. **Lien d'accès au test privé** : aucun bouton tant qu'il n'existe pas de parcours d'accès réel.
9. **Dossier ou dépôt séparé** (§2), puis le **déploiement** (`DEPLOIEMENT.md`) une fois les relevés du VPS reçus.

## 4. Défauts connus

- `script-src 'unsafe-inline'` dans la CSP (deux petits scripts en ligne d'Astro) ; à durcir par empreintes.
- Hero : interface **reconstituée** en HTML/SVG à partir d'un calcul du moteur (c'est écrit sous le téléphone) ; les
  vraies captures de l'app ne sont pas utilisées (celles du S26 montrent le domicile et des recherches récentes). De
  vraies captures d'émulateur Alpha 4.5 sans donnée personnelle pourront les remplacer.
- Les fonds de carte sont des tracés simplifiés (grandes routes, villes, côte) : ce n'est pas la carte de l'app.
- Pas encore de version anglaise publiée (structure prête).
- Les relevés en lecture seule du VPS ne sont pas encore arrivés : la proposition Caddy suppose que le domaine ne sert
  rien d'autre que `/telemetrie`.

## 5. Recherche visuelle

Relevé du 18/12 à 1440 × 900 sur Apple, Rivian, Google Maps, Waze, ABRP, Chargemap, PUMP, Polestar, Linear, Arc,
Raycast (Tesla refuse l'accès automatisé). Planche privée (captures de sites tiers, non versionnées) :
`/mnt/project-files/site/recherche/references-sites-1440.jpg`. Synthèse et choix : `DIRECTION_ARTISTIQUE.md` §1.
Aucune ressource de ces sites n'est utilisée.

## Second passage (18/12/2026, soir)

Décisions de Guillaume (18h31 UTC) : site dans `website/` avec une CI/CD indépendante, démonstrateur public au départ d'Amiens (Boufflers réservé aux essais internes), adresse proposée `contact@voltnav.hexoria.fr` (pas encore opérationnelle).

- **Démonstrateur** : 7 trajets au départ de la gare d'Amiens (quotidien : Abbeville, Beauvais ; week-end : Saint-Valery-sur-Somme, Lille, Paris ; vacances : Royan, Annecy), moteur `1a628482`, 420 résultats dont 413 calculés et 7 indisponibles avec la raison du moteur. Le visiteur choisit un type de trajet puis une destination. Détail : `DEMO_PIPELINE.md`, `src/data/demo/SCHEMA.md`.
- **Kona** : valeurs de classe dans le moteur, écarts chiffrés dans `KONA_PARAMETRES.md` ; chaque résultat Kona porte « paramètres génériques ».
- **Anomalies Hesdin et Royan** : `ANOMALIES_HESDIN_ROYAN.md`, transmis au chantier du moteur (Alpha 4.5).
- **Docker et CI/CD** : build complet validé, durcissement et défauts corrigés (`RAPPORT_DOCKER.md`) ; `.github/workflows/website.yaml` (CI) et `website-deploy.yaml` (déploiement manuel, désactivé et protégé), procédure en `DEPLOIEMENT.md` §8.
- **Statuts** : la page Fonctionnalités est rangée en trois états, Disponible (dans la version de test), Expérimental, Prévu ; chaque fonction disponible dit si elle a été essayée sur route ou seulement vérifiée par les tests.
- **Confidentialité** : politique alignée sur les corrections P1 à P6 de l'application (éditeur OSM retiré, HTTPS imposé, météo désactivable, télémétrie absente des versions publiques, liens Organic Maps retirés). Synthèse des 33 points : `SYNTHESE_JURIDIQUE.md`.
- **Revue visuelle et commerciale** : colonnes collantes (énergie, chronologie) pour supprimer les grands vides, chronologie présentée comme le même trajet en hiver, formulation Android Auto, mention de la météo désactivable. Limite principale : aucune vraie capture de l'application sur le site ; protocole de capture anonymisée prêt (`/mnt/project-files/site/captures-app/`), à lancer sur le PC.
- **Tests** : `astro check` 0 erreur, unitaires 12/12, liens OK, e2e 77 contrôles × Chromium, Firefox, WebKit, 0 échec.
