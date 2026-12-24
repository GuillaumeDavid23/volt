# Protocole d'essai réel de l'Alpha 3

Un seul APK pour tous les essais : téléphone, Android Auto et OBD2. L'APK, son SHA-256 et le changelog sont donnés
avec la livraison ([`CHANGELOG_ALPHA3.md`](CHANGELOG_ALPHA3.md)). Véhicule de référence : Peugeot e-208 2020 ;
téléphone : Samsung Galaxy S26 Ultra ; adaptateur : Vgate iCar Pro BLE. L'OBD2 en détail :
[`OBD2_ALPHA3_PROTOCOL.md`](OBD2_ALPHA3_PROTOCOL.md) ; installation pour Android Auto : [`ANDROID_AUTO.md`](ANDROID_AUTO.md).

Sécurité : toutes les manipulations du téléphone se font à l'arrêt ou par un passager. En cas de doute, l'affichage de
la voiture fait foi. VoltNav n'écrit jamais dans la voiture (lecture OBD2 seulement).

## 0. Ce qui est déjà validé, et ce que seul l'essai peut valider

| Validé sur émulateur (x86_64, trajets simulés) | À valider en voiture |
|---|---|
| départ rural → Royan à 20, 50, 96 et 100 % : plan faisable, « Démarrer » seulement au résultat final | Consommation réelle contre l'estimation (écart par portion) |
| 20 % au départ : « Recharger d'abord à … » vers une borne proche, plan faisable ensuite | Accessibilité réelle des bornes choisies (sens, aire, sortie) |
| Changement de niveau, de destination, retrait d'une recharge : nouveau plan et vérification | Temps de recharge réel contre la courbe du profil |
| Reprise après arrêt forcé : « Reprendre » relance le guidage ; trajet terminé : aucune proposition | Lecture OBD2 de la e-208 (niveaux, endormissement) |
| Téléchargement des cartes manquantes en une fenêtre, sans plantage | Android Auto dans la voiture |
| Péages : prix inconnu annoncé hors APRR/AREA | Péages chiffrés sur un trajet APRR/AREA, noms des gares |
| Calcul par les bornes : 1 à 3 min sur émulateur (téléphone plus rapide) | Durées de calcul sur le S26 |

## 1. Installation (5 min, au domicile)

1. Installer l'APK (par-dessus l'Alpha 2 : versionCode plus élevé, les réglages et le garage sont gardés).
2. Vérifier le SHA-256 du fichier si l'APK passe par un autre support que le dossier du projet.
3. Ouvrir VoltNav : la carte s'affiche, aucune fenêtre d'erreur. Réglages > À propos : version 2026.12.17-….
4. Mes véhicules : la e-208 est le véhicule actif (sinon l'ajouter depuis le catalogue en tapant « e-208 2020 »).

## 2. Préparation d'un trajet sans OBD2 (10 min, à l'arrêt)

Réglages > Adaptateur OBD2 : « Utiliser l'OBD2 » éteint.

1. Chercher une destination à plus de 300 km (Royan par exemple), lancer l'itinéraire en voiture.
2. Attendu : « Niveau de batterie au départ ? » ; saisir le niveau du tableau de bord avec le curseur.
3. Attendu pendant le calcul : un seul message d'attente, pas d'itinéraire intermédiaire, « Démarrer » gris.
4. Attendu au résultat : les arrêts de recharge numérotés 1, 2, 3… sans trou, l'heure d'arrivée recharges comprises,
   la chronologie (arrivée et départ en % à chaque borne), le coût de l'énergie et des recharges, le péage (chiffré
   sur APRR/AREA, sinon « prix inconnu (hors APRR/AREA) »), « Démarrer » actif.
5. Changer le niveau (par exemple 96 → 30 %) : nouveau plan, plus de reste de l'ancien.
6. « Retirer » sous un arrêt : nouveau plan et nouvelle vérification ; jamais un tronçon impossible affiché.
7. Garage › Prix › Recharge : choisir « Rapide » puis « Économique » ; le plan peut changer, et la phrase
   d'explication sous la chronologie dit pourquoi.
8. Noter le temps entre la demande d'itinéraire et « Démarrer » actif.

## 3. Trajet réel avec recharge, sans OBD2 (le jour du trajet)

1. Démarrer le guidage. Relever toutes les 30 min environ : niveau réel (tableau de bord) et niveau affiché par VoltNav.
2. À l'arrivée sur une borne prévue : VoltNav propose de suivre la recharge ; l'accepter, choisir la puissance réelle.
3. En repartant : « Je repars », confirmer le niveau réel. Attendu : la fenêtre « Suite du trajet » dit si les arrêts
   suivants restent utiles ; le guidage reprend.
4. Si une borne est inaccessible ou en panne : la retirer, noter le nouveau plan proposé.
5. Forcer un arrêt de l'app une fois (glisser dans les applications récentes) pendant le guidage, puis la relancer :
   « Reprendre votre trajet vers … ? » → « Reprendre » : le guidage reprend seul une fois le trajet recalculé.
6. À l'arrivée : le guidage se termine ; une relance de l'app ne propose plus de reprise.

## 4. Avec OBD2 (Vgate iCar Pro BLE)

Suivre [`OBD2_ALPHA3_PROTOCOL.md`](OBD2_ALPHA3_PROTOCOL.md), parties B à D, puis refaire la partie 2 ci-dessus :
1. Attendu : le niveau au départ vient de l'adaptateur s'il est frais et validé dans le laboratoire (« lu par
   l'adaptateur OBD2 »), sinon VoltNav le demande. Jamais « mesuré » pour une estimation.
2. Contact coupé : l'adaptateur s'endort en moins de deux minutes.

## 5. Android Auto

Installation selon [`ANDROID_AUTO.md`](ANDROID_AUTO.md) (King Installer, sources inconnues dans Android Auto).
1. Brancher le S26 : VoltNav apparaît dans le lanceur d'Android Auto.
2. Lancer un trajet préparé sur le téléphone : le guidage s'affiche sur l'écran de la voiture, avec les annonces.
3. Bornes depuis l'écran de la voiture (catégorie à la place du carburant) : la liste s'affiche.
4. Noter tout écart d'affichage (heure d'arrivée, niveau, arrêts de recharge).

## 6. Voix et réglages véhicule (non-régression)

1. Réglages > Voix : la voix choisie annonce les manœuvres pendant le guidage.
2. Mes véhicules : modifier une valeur (capacité, consommation), la provenance passe à « corrigé » ; changer de
   véhicule actif à la préparation recalcule l'itinéraire.

## 7. À renvoyer

- Pour chaque trajet : départ, destination, niveau au départ, heure de départ, captures du résultat de préparation.
- Les relevés niveau réel / niveau VoltNav, les bornes utilisées (accessibles ou non), la durée réelle de chaque
  recharge.
- Réglages > Retours de trajet : partager les retours ; laboratoire OBD2 : exporter le journal et les relevés.
- Tout plantage : l'heure exacte. Toute anomalie va au registre des retours (FB-xxx).
