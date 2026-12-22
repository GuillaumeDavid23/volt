# Protocole d'essai Alpha 5 : Samsung S26 Ultra et Peugeot e-208

À faire **après** la campagne émulateur, avec l'APK Alpha 5 arm64 unique (nom, versionCode, SHA-256 et commit dans
[VERSIONS.md](VERSIONS.md) une fois construite). Les blocs Bluetooth OBD2 (B1-B8) et télémétrie de
[`TERRAIN_ALPHA452.md`](../../TERRAIN_ALPHA452.md) restent valables et ne sont pas répétés.

- **Retour arrière** : Alpha 4.5.3 `VoltNav-ALPHA453-f13b164d-arm64.apk`. Son versionCode est plus petit :
  `adb install -r -d` depuis un ordinateur (données conservées).
- **Une seule chose à régler avant** : Garage → e-208 → Modifier → Chauffage de l'habitacle = **Sans pompe à chaleur**.
- Pour chaque ligne : OK / KO / non testé, une capture en cas de doute, l'heure.

## 1. Installation et démarrage (10 min, maison)

| # | Action | Attendu |
|---|---|---|
| 1.1 | Installer par-dessus la 4.5.3 | Véhicule, boîtier, Domicile/Travail, favoris conservés |
| 1.2 | Ouvrir l'application | Pas de plantage ; accueil réduit (recherche, menu, véhicule, Domicile/Travail s'ils existent) |
| 1.3 | Menu (Plus) | 2 colonnes, Réglages en travers, rien de coupé |
| 1.4 | Réglages | 6 entrées ; Confidentialité et diagnostic → Télémétrie : texte court, serveur sous Avancé |
| 1.5 | Réglages → Cartes et affichage | Une date par type de données (cartes, adresses, lieux, bornes) |
| 1.6 | Batterie à l'accueil | Le niveau dit l'heure de sa lecture ; plus d'« Ancien » sur une lecture récente |

## 2. Recherche (20 min, à l'arrêt, réseau coupé pour la moitié des essais)

| # | Saisie | Attendu |
|---|---|---|
| 2.1 | Taper « Li » puis « Lidl » lettre à lettre | Liste dès la 1re lettre (historique, catégories) ; pas de gel du clavier ; résultats Lidl proches |
| 2.2 | « Lidl Hesdin », « Leclerc Doullens », « Intermarché Auxi » | Le magasin de la commune en tête |
| 2.3 | Fautes : « Intermache Doullens », « Carefour Abbeville », « boulangrie Hesdin » | Le bon magasin en tête |
| 2.4 | Courts : « BK », « McDo », « CHU Amiens », « A1 », « WC » | Burger King ; McDonald's ; CHU ; péage A1 ; toilettes |
| 2.5 | Communes : « Eu », « Ham », « Rue », « Abbeville » | La commune en tête |
| 2.6 | Adresse : un numéro + rue d'un village ou d'Abbeville | L'adresse exacte en tête |
| 2.7 | Commune lointaine sans sa carte : « Angers » ou « Caen » | Bandeau « … est sur la carte « … », pas encore téléchargée » + bouton Télécharger (ne pas télécharger en 4G) |
| 2.8 | Ouvrir un résultat, revenir | La liste revient à la même position |
| 2.9 | Appui long sur un résultat | Ajouter comme étape / même enseigne |
| 2.10 | Chronométrer « Amiens » : temps jusqu'à la liste | À noter (cible < 200 ms ressentis) |

## 3. Préparation et planificateur (20 min, à l'arrêt)

| # | Trajet | À noter |
|---|---|---|
| 3.1 | départ rural → Amiens, niveau réel | Trajet direct, arrivée |
| 3.2 | Amiens → Royan à 80 % | Arrêts, arrivée, durée ; aucune arrivée > 20 % après une recharge |
| 3.3 | Amiens → Annecy à 80 % | Arrêts et arrivée (le banc donne 4-6 arrêts selon la saison, arrivée ~15 %) ; plus d'arrivée à 35 % après recharge |
| 3.4 | Amiens → Beauvais sans autoroute à 20 % | Plus de « trajet impossible » (ancien `ROUTE_FAILED`) |
| 3.5 | Temps de calcul de 3.2 et 3.3 | Au chronomètre ; la chronologie de calcul est dans la télémétrie |

## 4. Trajets en voiture (chaque trajet compte)

Boîtier OBD2 du départ à l'arrivée, ≥ 20 km, navigation jusqu'au bout. Idéalement **un trajet ≥ 30 km batterie
tiède et un batterie froide** (matin) : c'est ce qui tranchera la conversion kWh → % ([ENERGIE.md](ENERGIE.md) §3).

| # | Action | À noter |
|---|---|---|
| 4.1 | Avant le départ | Niveau tableau de bord et VoltNav, température extérieure, chauffage réglé |
| 4.2 | Lancer la navigation | Arrivée annoncée |
| 4.3 | Android Auto branché | Même heure d'arrivée et même temps de recharge que le téléphone |
| 4.4 | En roulant | Aucun plantage ; noter tout saut d'arrivée > 2 points |
| 4.5 | Bouton Arrêter (téléphone) puis Continuer | Le guidage continue |
| 4.6 | Bouton Arrêter (Android Auto) puis Continuer | Le guidage continue (pas de « garder la destination » sur AA : connu) |
| 4.7 | Couper le contact 5 min en route, repartir | Boîtier reconnecté seul, trajet repris |
| 4.8 | Arrivée | Niveau tableau de bord et VoltNav |
| 4.9 | Arrêter et garder la destination (téléphone) | Plus de guidage, destination et étapes toujours là |

## 5. Le soir

- Télémétrie : la session du jour est sur le tableau ; signaler tout plantage (le rapport arrive avec son accusé).
- Une ligne par trajet : départ, arrivée prévue, arrivée réelle, température, chauffage, autoroute ou non.
