# Protocole d'essais unique de l'Alpha 2

Un seul APK pour tous les essais : téléphone, Android Auto et OBD2. Il remplace `ROAD_TEST_17DEC.md` pour l'Alpha 2, et reprend ses parties toujours valables. Les procédures détaillées restent dans `OBD2_FIRST_TEST.md` (OBD2) et `ANDROID_AUTO.md` (installation pour Android Auto).

Téléphone : Samsung Galaxy S26 Ultra. Voiture : Peugeot e-208 (2020), Android Auto filaire. Boîtier : Vgate iCar Pro BLE 4.0.

Règles :
- Cocher seulement ce qui a été vu. Noter l'heure de chaque anomalie et faire une capture **à l'arrêt**.
- Aucune manipulation du téléphone en roulant : tout se règle à l'arrêt ou par un passager.
- Une valeur simulée (SIM), saisie (✎) ou périmée (?) n'est jamais une mesure. Si l'app en présente une comme mesurée, c'est un défaut à noter.
- Les fonctions expérimentales sont **éteintes par défaut**. Chaque essai commence avec les réglages d'usine, puis on les allume une par une (§6). En cas de problème, on les éteint et on revient au comportement de l'Alpha 1.
- Retour arrière : l'APK de l'Alpha 1 (`ad48bc9f`, tag `alpha-1`) reste installable par-dessus. Les réglages et cartes sont conservés.

## 0. Identifier l'APK et préparer les fichiers (à la maison, 10 min)

- [ ] Fichier `VoltNav-<versionCode>-google-debug-<commit>.apk`. Vérifier son SHA-256 avec la valeur donnée dans `reviews/GLOBAL_ALPHA_2_REVIEW.md` §1.
- [ ] Installer par-dessus l'Alpha 1.
- [ ] Réglages › À propos de VoltNav : la ligne « Version … · <commit> » correspond au nom du fichier. On la cite dans chaque retour.
- [ ] Copier sur le téléphone les packs Places `places-FR-80.sqlite.gz` (Somme) et `places-FR-62.sqlite.gz` (Pas-de-Calais) dans Téléchargements. Vérifier leurs empreintes avec `SHA256SUMS.txt`.
- [ ] Wi-Fi actif pour le §5 (modèle de voix VoltNav Natural, environ 120 Mo).

## 1. Démarrage, accueil et réglages (à l'arrêt, 15 min)

- [ ] Démarrage à froid puis à chaud : splash VoltNav, pas de plantage, pas de splash bloqué.
- [ ] Premier démarrage : puce « Suggéré » pour télécharger les cartes autour de vous. Elle n'apparaît qu'une fois.
- [ ] Accueil : plus de barre inférieure. Barre « Où allez-vous ? » en bas, bouton « Plus ».
- [ ] Glisser la barre vers le haut : volet à mi-hauteur puis plein écran. Il montre Domicile, Travail, Bornes autour, Récents et Mes lieux.
- [ ] Domicile : « Définir » › « Utiliser ma position ». Puis ouvrir un lieu, « Enregistrer comme » › Travail. Les deux tuiles lancent un itinéraire.
- [ ] Mes lieux : en-tête Domicile, Travail et Historique ; une couleur par liste ; l'œil à droite masque ou montre une liste.
- [ ] Plus : grille d'entrées, dont « Cartes autour de vous ». À propos n'est que dans les Réglages.
- [ ] Les quatre états sont distincts : exploration (carte et barre), recherche (volet de résultats), préparation (choix d'itinéraire), navigation (guidage).
- [ ] Réglages : chaque catégorie s'ouvre. Pivoter le téléphone dans un sous-écran : on y reste, pas de plantage en paysage.
- [ ] Mode sombre puis clair : écrans lisibles.
- [ ] Textes en français partout (noter tout texte anglais ou coupé).

## 2. Cartes hors ligne (à l'arrêt, Wi-Fi, 10 min)

- [ ] Réglages › Cartes hors ligne › « Cartes autour de vous » : rayon 25 km par défaut, choix 50 et 100 km, liste des régions avec la taille totale.
- [ ] Confirmer : les régions se téléchargent. Sans réseau, ou avec moins de 500 Mo libres, le téléchargement est refusé avec un message clair.
- [ ] Au-delà de 10 régions ou 1 Go : une deuxième confirmation explicite est demandée.
- [ ] Le téléchargement automatique reste éteint : aucune carte ne se télécharge seule.
- [ ] Itinéraire vers une région absente : le dialogue indique les cartes manquantes et leur taille.

## 3. Recherche et Places (à l'arrêt, 15 min)

- [ ] Rechercher « St Riquier », puis « Ste », « Saint-Valery », un village mal orthographié (une lettre fausse) : la bonne commune sort en tête.
- [ ] Après validation au clavier, les résultats restent visibles (FB-009).
- [ ] Rechercher « borne » : fiche avec encart IRVE ; la disponibilité est affichée comme **inconnue**.
- [ ] Places : Réglages › Cartes hors ligne › « Commerces hors ligne » › « Importer un fichier de pack », une fois par fichier. Les deux packs apparaissent dans la liste (environ 15 100 lieux pour la Somme, 36 700 pour le Pas-de-Calais). Supprimer puis réimporter un pack.
- [ ] Près de Crécy-en-Ponthieu, rechercher « my kebab house » (absent d'OpenStreetMap, FB-010) : il apparaît dans la même liste, avec sa provenance, et « à vérifier » si SIRENE ne le confirme pas.
- [ ] Rechercher « macdo » : les McDonald's proches sortent.
- [ ] Sans pack importé, la recherche reste celle de l'Alpha 1.
- [ ] Noter trois recherches qui ont échoué (texte tapé, résultat attendu).

## 4. Itinéraires (à l'arrêt puis trajets courts)

Par défaut, l'Alpha 2 calcule comme l'Alpha 1.
- [ ] Préparation : itinéraires alternatifs proposés, avec durée, distance et estimation de batterie à l'arrivée (libellée « estimation »).
- [ ] Réglages › Navigation › « Moteur d'itinéraires expérimental » : l'allumer, choisir le profil Intelligent, puis Confort, puis Économique. Pour un même trajet, noter durée et distance de chaque profil.
- [ ] Moteur allumé, ajouter une étape : l'itinéraire choisi est conservé ; si l'écart est important, une boîte propose « Garder » ou « Retirer l'étape » (FB-019).
- [ ] Réglages › Navigation › Zones à éviter : créer une zone (cercle, rayon, durée) sur un trajet connu, en « à éviter » puis « interdite ». L'itinéraire la contourne ; la supprimer rétablit le trajet. Même écran depuis le menu Plus › « Zones à éviter ».
- [ ] Fiche d'un lieu (hors navigation) › « Éviter ce secteur » : zone de 1 km ajoutée. Moteur expérimental éteint : un message le signale.
- [ ] Réglages › Navigation › Gabarit du véhicule : saisir une hauteur. Après calcul, l'avertissement dit « pas de données » : c'est attendu, aucune restriction n'est encore dans les cartes.
- [ ] Éteindre le moteur expérimental : retour au calcul de l'Alpha 1.

## 5. Voix (à l'arrêt puis trajet court)

- [ ] Trajet 1 avec la voix système (défaut) : annonces audibles ; le bouton Voix de la notification coupe et rétablit.
- [ ] Réglages › Voix et annonces › Voix de navigation › VoltNav Natural : télécharger le modèle (Wi-Fi). Taille affichée, progression, vérification, puis « installé ». Supprimer puis réinstaller une fois.
- [ ] Laboratoire Natural : une phrase de test se lit, avec des chiffres (« 12 km », « 80 % »).
- [ ] Trajet 2, voix naturelle allumée : annonces audibles, pas de double annonce, la musique baisse puis remonte. Noter le délai entre l'affichage d'une consigne et la voix.
- [ ] Voix naturelle éteinte ou modèle supprimé : retour seul à la voix système.

## 6. Aide à la conduite et trafic (passager ou à l'arrêt)

Réglages › Notifications › Alertes de conduite.
- [ ] Aide à la conduite : en France, aucune annonce de radar à son emplacement exact. Un bandeau « Zone de danger · encore … » s'affiche pendant la traversée d'une zone, avec une annonce vocale si elle est allumée.
- [ ] Aucune icône de radar sur la carte, ni en mode véhicule.
- [ ] Dépassement de la limite : le panneau de vitesse passe au rouge ; l'annonce vocale seulement si l'option est allumée.
- [ ] Infos trafic (expérimental) : « Afficher les infos trafic » est éteint par défaut. Allumé, sur un trajet sur route nationale : bandeau « … dans … km · Bison Futé <heure> » si un événement est signalé. Sans événement, rien n'est affiché. L'itinéraire n'est jamais modifié par le trafic.
- [ ] Notifications de navigation et alertes de l'Alpha 1 : reprendre le §4 bis de `ROAD_TEST_17DEC.md`.

## 7. OBD2 à l'arrêt (20 à 30 min, voiture garée sur P)

Procédure pas à pas et relevés : `OBD2_FIRST_TEST.md`. Résumé :
- [ ] Simulateur d'abord (valeurs marquées SIM), puis le **désactiver**.
- [ ] Voiture en READY, Vgate branché, sans appairage Android : connexion depuis le laboratoire en 5 à 20 s.
- [ ] Profil « Peugeot e-208 50 kWh (2019-2023) » : SoC lu et SoC du tableau de bord. Approuver seulement si l'écart est d'au plus 1 point.
- [ ] Hors READY, puis READY, puis Bluetooth coupé 10 s : états et reconnexion comme dans `OBD2_FIRST_TEST.md`.
- [ ] Exporter le journal et le CSV. Aucune alerte au tableau de bord pendant l'essai.

## 8. Android Auto (voiture)

- [ ] VoltNav dans le lanceur, icône VoltNav ; catégorie « Bornes de recharge ».
- [ ] Recherche d'une destination et guidage depuis l'écran de la voiture.
- [ ] Texte VE près de l'heure d'arrivée : le noter avec la valeur du tableau de bord.
- [ ] Zone de danger traversée en guidage : alerte d'environ 8 s à l'entrée de la zone sur l'écran de la voiture.
- [ ] Carte stable à l'arrêt ; câble débranché puis rebranché : la navigation reprend.

## 9. Tout ensemble (trajet de 10 à 20 km)

OBD2 connecté et approuvé, Android Auto branché, voix naturelle allumée, moteur d'itinéraires expérimental allumé, infos trafic allumées, guidage lancé.
- [ ] Départ : % OBD2 sur le téléphone, % dans Android Auto, % du tableau de bord.
- [ ] La liaison OBD2 tient ; téléphone en poche, écran éteint : au premier arrêt, l'âge de la dernière valeur se compte en secondes.
- [ ] Aucune double annonce (consigne, zone de danger, trafic, alerte batterie).
- [ ] Arrivée : % estimé au départ, % réel.

## Relevés à renvoyer

| Élément | Valeur |
|---|---|
| Ligne « Version · commit » de À propos (attendu : bc0ad2c6), SHA-256 vérifié | |
| Plantages (heure, écran) | |
| Accueil, volet, Mes lieux : OK / KO (§1) | |
| Cartes autour de vous : rayon, taille, confirmations (§2) | |
| Recherche : St Riquier, 3 échecs notés, Places importé et trouvé (§3) | |
| Itinéraires : durée et distance par profil (§4) | |
| Voix : modèle installé, délai, double annonce oui / non (§5) | |
| Zones de danger, trafic : vus / pas vus (§6) | |
| OBD2 : tableau de `OBD2_FIRST_TEST.md` | joint |
| Android Auto : texte VE, alerte de zone (§8) | |
| Trajet combiné : % départ (OBD2 / AA / tableau de bord), % estimé / réel à l'arrivée | |
| Journal OBD2 et CSV | joints |

Après l'essai, `ROADMAP.md` et les rapports de chaque PR sont mis à jour avec ce qui a été vu, et seulement cela.
