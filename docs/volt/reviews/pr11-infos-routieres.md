# Chantier 5 : informations routières : étude et propositions

Rédigé le 16/12/2026 à partir des retours utilisateurs transmis par Guillaume (accidents, travaux, ralentissements, fermetures, dangers, radars ; système communautaire à étudier sans le développer). **Rien n'est développé.** Ce document sert à décider. Le trafic de la PR #11 reste hors Alpha 1.

Les retours d'origine et leurs auteurs ne sont pas recopiés ici (document public). Ils sont centralisés dans `docs/volt/USER_FEEDBACK.md`.

## 1. Ce qui existe déjà

| Besoin | Existant dans VoltNav | État |
|---|---|---|
| Accidents, travaux, fermetures, dangers | Lecture des flux ouverts Bison Futé DIR et appariement sur la route (PR #11, `ev/traffic`) | Testé en JVM, **non branché**, aucun affichage |
| Ralentissements | Vitesses DIR toutes les 6 min (PR #11) | Testé en JVM, non branché ; **aucune station placée dans le Nord, la Somme ou le Pas-de-Calais** |
| Radars fixes | Hérité d'Organic Maps : radars OpenStreetMap (`highway=speed_camera`) dans les cartes, réglage « Auto / Toujours / Jamais », bip et annonce vocale à l'approche, radar surligné sur la route | **Actif dans l'alpha**, mode « Auto » par défaut, **sans adaptation au droit français** (voir §2) |
| Ralentisseurs | `traffic_calming=bump/hump` dans les cartes | Affiché, aucune alerte |
| Signalements des conducteurs | Aucun | — |

Le flux DIR du 16/12 à 10 h 37 contenait 485 enregistrements : 188 entretiens, 117 restrictions de voies, 32 véhicules gênants (28 en panne), 28 déviations, 25 limitations de vitesse temporaires, 18 chantiers, 16 obstacles, 7 accidents, 7 routes enneigées, 4 affaissements ou chutes de pierres, 3 bouchons, 1 présence d'animaux. Les **accidents et les bouchons y sont rares** : ces flux décrivent surtout des chantiers et des restrictions. Ils ne remplaceront pas, à eux seuls, ce que Waze apporte avec ses millions de conducteurs.

## 2. Radars : le cadre légal, et un écart dans l'alpha actuelle

### 2.1 France

- **Interdit** : tout dispositif qui détecte les radars ou qui **indique leur emplacement précis** (décret n° 2012-3 du 3 janvier 2012, article R413-15 du Code de la route). Sanctions pour le conducteur : amende jusqu'à 1 500 €, retrait de 6 points, suspension possible jusqu'à 3 ans, saisie de l'appareil ([Legipermis](https://www.legipermis.com/infractions/detecteur-de-radar.html), [Leocare](https://leocare.eu/fr/blog/avertisseur-de-radars-que-dit-la-loi/), [Ornikar](https://www.ornikar.com/code/cours/mecanique-vehicule/technologie-assistance/avertisseur-radar)).
- **Autorisé** : les « assistants d'aide à la conduite », qui annoncent une **zone de danger** sans dire où se trouve le radar. Longueurs d'usage (protocole de la profession, pas un seuil légal) : environ 300 à 500 m en agglomération, 2 km hors agglomération, 4 km sur autoroute.
- **Contrôles de police** : depuis le 1er novembre 2021 (loi du 24 décembre 2019, décret n° 2021-468 du 19 avril 2021, articles L130-11 et R130-12), l'autorité administrative peut **interdire temporairement** aux services de navigation de rediffuser certains contrôles : jusqu'à 2 h pour l'alcool et les stupéfiants, jusqu'à 12 h pour d'autres motifs. Un service qui rediffuse des signalements de contrôles doit appliquer ces interdictions ([Conseil d'État, 6 mars 2024, n° 453763](https://www.conseil-etat.fr/fr/arianeweb/CE/decision/2024-03-06/453763), [Automobile Club](https://www.automobile-club.org/actualites/l-auto-et-la-loi/gps-interdiction-de-signaler-un-controle-routier?pdf=1)).

### 2.2 Pays voisins (tableau ADAC « état 5/2025, sans garantie », lu le 16/12/2026)

| Pays | Alerte de radars dans une application de navigation |
|---|---|
| Allemagne | Interdite pendant la conduite, y compris par le passager (75 € et 1 point) |
| Suisse | Interdite, y compris dans les GPS ; Organic Maps retire déjà les radars des cartes suisses |
| Belgique, Luxembourg, Espagne | Avertisseurs interdits ; points d'intérêt « radar » dans un GPS tolérés selon l'ADAC |
| Italie, Autriche | Avertisseurs interdits ; position sur les applications à vérifier |
| Pays-Bas | Indications contradictoires dans la source : à vérifier |

Source : [ADAC, Radarwarner und Blitzer-Apps](https://www.adac.de/verkehr/recht/verkehrsvorschriften-deutschland/radarwarner). C'est un résumé de presse, pas un avis juridique. Il faudra le vérifier pays par pays avant la version payante.

### 2.3 Écart constaté dans le code

Organic Maps classe la France et l'Allemagne comme pays « partiellement interdits » (`libs/routing/speed_camera_prohibition.cpp`). Mais cette information n'est utilisée **nulle part** sur Android : `Route::GetMwmsPartlyProhibitedForSpeedCams()` n'a aucun appelant. Dans l'alpha, le mode « Auto » (par défaut) annonce donc **chaque radar fixe à son emplacement précis**, en France comme en Allemagne. **C'est un risque juridique pour les testeurs.** Ce n'est pas un risque de sécurité routière, et rien ne plante.

## 3. Propositions

### P1. Radars conformes, par pays (petit correctif, peut viser l'alpha si Guillaume le décide)

- Pays de la position actuelle (déjà connu via la carte sous le véhicule) → règle :
  - **France, Belgique, Luxembourg, Espagne** : pas de bip ni d'icône au point exact pendant la navigation. On annonce une « zone de danger » qui commence avant le radar et le dépasse, de longueur fixe selon la route (500 m en ville, 2 km sur route, 4 km sur autoroute), sans dire ce qu'elle contient. Le rappel de la vitesse limite reste affiché.
  - **Allemagne, Suisse, Italie, Autriche, Pays-Bas** : aucune alerte tant que la règle n'est pas vérifiée. Le réglage « Toujours » ne doit pas pouvoir contourner ce choix.
  - Autres pays : comportement Organic Maps actuel.
- Écran des réglages : texte qui explique la règle du pays, sans promettre la légalité.
- Critères d'acceptation : en France, aucune annonce ne contient le mot « radar » ni un point précis ; la zone commence au moins à la moitié de sa longueur avant le radar ; en Allemagne, aucune alerte même en mode « Toujours » ; le changement de pays en cours de route s'applique sans redémarrer. Tests JVM de la règle par pays et par type de route, test de non-régression de la vitesse limite affichée.

### P2. Événements officiels sur l'itinéraire (après validation de l'appariement)

- Sur la route seulement, et devant le véhicule : accidents, chantiers, fermetures, voies fermées, véhicules gênants, obstacles, routes glissantes, animaux. Chaque événement avec **source, heure de mise à jour et âge** (Licence Ouverte 2.0).
- Annonce vocale seulement pour un danger `CERTAIN`, frais, avec appariement HIGH, dans les 2 km sur route (5 km sur autoroute), une seule fois, et seulement si la voix de navigation est active. Sinon, affichage discret.
- Ralentissements : vitesse mesurée quand il y en a. Sinon, rien. **Jamais de vert là où on ne sait pas** (`RouteTrafficSummary.isMostlyUnknown`).
- Android Auto : mêmes alertes via les modèles de navigation (PR #7), sans texte long.
- Critères : aucun événement affiché hors de la route ; aucun événement périmé sans son âge ; « trafic inconnu » sur un trajet Abbeville-Calais (A16 Sanef non couverte) ; tests JVM des filtres (distance, certitude, fraîcheur, déduplication).

### P3. Combler les trous de couverture, par ordre de coût

1. **DiaLog** (fermetures planifiées des communes, Licence Ouverte 2.0, gratuit) : via le relais, quand Guillaume le déploiera.
2. **Bison Futé Action b/c** (autoroutes concédées, bouchons, dangers) : brouillon de demande prêt, à envoyer quand Guillaume le décide.
3. **Points d'accès nationaux des pays voisins** (Belgique, Pays-Bas…) : licence à vérifier pays par pays.
4. Fournisseurs commerciaux : exclus sans décision de dépense.

### P4. Système communautaire : faisabilité (étude seulement)

| Question | Constat |
|---|---|
| Utilité | Un signalement n'a de valeur que si d'autres conducteurs passent au même endroit dans l'heure. Avec quelques dizaines de testeurs, presque aucun signalement ne serait vu. **Masse critique : plusieurs milliers d'utilisateurs actifs par région**, ordre de grandeur à confirmer |
| Droit | Jamais de signalement de contrôle de police ni de radar mobile (§2.1). En diffusant des signalements, Hexoria deviendrait « exploitant » au sens de L130-11, avec l'obligation d'appliquer les interdictions préfectorales. Et en produisant des données de trafic, Hexoria deviendrait producteur au sens du règlement (UE) 2015/962, avec publication sur le point d'accès national |
| Vie privée | Un signalement envoie un point, un type et une heure, rien d'autre : pas de compte obligatoire, pas de trace continue. Consentement explicite. Conservation courte (quelques heures) |
| Fiabilité | Expiration rapide (30 à 60 min), confirmation ou infirmation par les conducteurs suivants, poids plus faible que les sources officielles, aucune fermeture `CONFIRMED` sur la seule base communautaire |
| Abus | Limite de débit par appareil, rejet des signalements incohérents (vitesse du véhicule, distance à la route), modération des zones sensibles |
| Infrastructure | Même relais que le trafic (VPS), avec une API d'écriture en plus : charge, sécurité et responsabilité nouvelles |
| Sécurité au volant | Signalement en un geste, ou à la voix, ou seulement par le passager. Rien à saisir en roulant |

Recommandation : **ne pas développer avant d'avoir des utilisateurs en nombre.** Préparer seulement le modèle (`TrafficProvider` « communauté » avec une priorité plus faible que les sources officielles). Pour les erreurs de carte permanentes (commerce absent, route changée), la bonne voie est déjà dans Organic Maps : l'éditeur OpenStreetMap et les notes OSM.

## 4. Ordre proposé

1. **P1, radars conformes**, en deux temps. (a) Correctif immédiat sans code natif : forcer le mode « Jamais » quand le véhicule est dans un pays listé au §3 P1 (règle Kotlin, pays trouvé par la carte sous la position, mode existant `Framework.setSpeedCamerasMode`). (b) Ensuite, les « zones de danger » françaises, qui demandent de modifier `SpeedCameraManager` en C++ (une compilation native). À décider par Guillaume : (a) dans l'alpha actuelle ou après.
2. P2 : après les premiers essais physiques et la validation de l'appariement sur la carte réelle (NO GO de la revue toujours en vigueur).
3. P3 : DiaLog avec le relais ; Action b/c quand Guillaume enverra la demande.
4. P4 : rien avant une base d'utilisateurs.
