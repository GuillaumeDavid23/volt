# VoltNav Alpha 3 : changements

APK : `VoltNav-ALPHA3-d74475fd-arm64.apk`, version 2026.12.17-71, versionCode 26121771, commit `d74475fd`
(fusion de la PR 43 dans integration/alpha-3), run CI 50083860801, SHA-256
`eb2366b5f0a761824345e11af6b81e221ffe37b79993356ef1f1342c06019fb7`.

Par rapport à l'Alpha 2 stabilisée (`621da780`, versionCode 26121703). Périmètre gelé le 17/12/2026 ; ce qui reste est
dans la [ROADMAP](ROADMAP.md) (« Reporté après l'Alpha 3 »). Procédure d'essai : [`ALPHA3_TEST_PROTOCOL.md`](ALPHA3_TEST_PROTOCOL.md).
Légende : **E** validé sur émulateur, **A** tests automatiques seulement, **V** à valider en voiture.

## Préparer

- Garage multi-véhicules « Mes véhicules », catalogue ouvert de 1 318 véhicules (OpenEV Data, ADEME), chaque valeur
  corrigeable avec sa provenance ; véhicule affiché et changeable à la préparation du trajet. **A**
- Niveau de batterie au départ demandé avant le calcul (curseur), jamais supposé ; 100 % seulement si choisi. **E**
- Un seul cycle de préparation : un message d'attente, pas d'itinéraire intermédiaire, « Démarrer » seulement au
  résultat final ; tout changement (niveau, destination, véhicule, retrait d'une recharge) refait le plan et sa
  vérification. **E**
- Planificateur de recharges : arrêts qui chargent vraiment, marge à chaque borne, vérification portion par portion
  sur l'itinéraire réel, borne écartée si son détour routier réel dépasse de loin l'estimation. **E**
- Choix multicritère des bornes : prix publiés (QualiCharge, Licence Ouverte), réseaux préférés ou évités,
  abonnements, prix et détour maximum, stratégie Rapide / Équilibrée / Économique ; explication en une phrase. **A**
- État des bornes QualiCharge sur demande (environ 7 Mo), utilisé seulement s'il est récent. **A**
- Batterie trop basse pour toute borne de l'itinéraire : « Recharger d'abord à … », borne rapide proche. **E**
- Fiche de trajet en trois niveaux, chronologie des recharges, temps total recharges comprises. **E**
- Cartes manquantes : une seule fenêtre avec taille et progression réelle, sans plantage. **E**
- Comparaison avec l'autre itinéraire en une phrase (temps, coût, péage). **A**

## Rouler et recharger

- Estimation continue du niveau sans OBD2, apprentissage prudent de la consommation par véhicule. **A, V**
- OBD2 générique : profil par véhicule du garage, lu seulement pour son véhicule, matrice de compatibilité honnête
  (e-208 et Kona : sources publiques, simulées). **A, V**
- Suivi d'une recharge à l'arrivée sur une borne prévue, niveau confirmé avant de repartir, suite du trajet
  replanifiée. **A, V**
- Reprise de trajet après arrêt de l'app : « Reprendre » relance le guidage ; rien après un trajet terminé. **E**
- Arrivée : le guidage ne se termine que sur une arrivée confirmée ; « Terminer » proposé sur une arrivée probable. **A, V**

## Payer

- Coût du trajet : énergie, recharges (prix publiés ou estimés, jamais gratuits), carburant pour un thermique. **A**
- Péages chiffrés sur les grilles APRR et AREA ; ailleurs « prix inconnu (hors APRR/AREA) ». **E (annonce), V (prix)**

## Après le trajet

- « Comment s'est passé votre trajet ? », gardé sur le téléphone (Réglages > Retours de trajet). **A**

## Inchangé depuis l'Alpha 2

Android Auto, voix de navigation, laboratoire OBD2, recherche, cartes hors ligne : aucun fichier retiré ni modifié
hors ajouts (vérifié sur le diff avec `integration/alpha-2`). À revérifier en voiture pour Android Auto.

## Limites connues

- Calculs par les bornes lents sur émulateur (1 à 3 min pour 700 km) : à mesurer sur le S26.
- Partant sans les cartes du trajet, le premier itinéraire peut être un peu plus long (743 km au lieu de 721 km vers Royan).
- Profil d'itinéraire Intelligent toujours expérimental (comparaison avec le standard à faire sur route).
- Aucune donnée de recharge ou d'OBD2 n'est encore validée sur la voiture.
