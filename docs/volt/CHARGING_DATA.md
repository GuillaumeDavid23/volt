# Données des bornes de recharge

Vérifié le 15/12/2026.

## Comparatif

| Source | Licence | Clé | Hors ligne | Temps réel | France |
|---|---|---|---|---|---|
| IRVE statique (transport.data.gouv.fr) | Licence Ouverte 2.0 | Non | Oui, CSV 131 Mo | Non | ≈ 180 000 points de charge déclarés |
| IRVE dynamique (même site) | Licence Ouverte 2.0 | Non | Instantané CSV 10 Mo | Partiel : 141 000 points, fraîcheur variable | ≈ 78 % des points |
| OpenStreetMap (déjà dans les mwm) | ODbL | Non | Oui | Non | Position et opérateur ; prises et puissance rarement renseignées |
| Open Charge Map | CC BY 4.0 + licence de chaque fournisseur | Oui | Oui (ocm-export) | Non | Surtout un import de l'IRVE |
| Chargemap, Eco-Movement, Gireve | Propriétaire, B2B | Contrat | Selon contrat | Oui | Payant ou fermé |

## Choix

**V1, hors ligne (fait).** `tools/volt/irve_pack.py` lit l'IRVE statique consolidée, regroupe les lignes par `id_station_itinerance` et écrit `android/app/src/main/assets/volt/irve_stations.pack` (TSV compressé en gzip, extension `.pack` car `aapt` décompresse et renomme les assets `.gz` ; une station par ligne, en-tête avec source, licence et date) : position (`consolidated_latitude/longitude`), puissance max (valeurs ≥ 1000 lues comme des watts), prises (C = CCS, T = Type 2, H = CHAdeMO), nombre de points, enseigne ou opérateur, `paiement_cb`, `tarification` tronquée à 80 caractères. La commune vient de `consolidated_commune` ou, depuis que le fichier national ne publie plus cette colonne (constaté le 25/12/2026 : aucune des 44 812 stations du pack n'en avait), de `adresse_station` (`AddressTown.kt`, 39 349 stations) ; sans code postal lisible, elle reste vide. Les stations « Accès réservé » et celles sans puissance ou sans prise connue sont écartées. Les lignes `consolidated_is_lon_lat_correct=false` sont gardées : sur un échantillon, leurs coordonnées sont bonnes (le drapeau porte sur la cohérence avec la commune).

Colonne 12, `horaires` : le texte de l'opérateur, vide si les points d'une même station se contredisent. `ChargerHours` (`libs/ev`) le lit au moment de l'utiliser. Il reconnaît 24/7, les plages par jour en anglais ou en français et les heures après minuit. Un texte illisible ou absent donne « inconnu », jamais « ouvert » ni « fermé ». Le planificateur écarte une borne déclarée fermée à l'heure du passage s'il existe un autre plan ; sinon il la garde et l'écran le dit. Les jours fériés sont ignorés : l'opérateur ne les décrit presque jamais.

Colonne 13 : nombre de points de 50 kW ou plus, parmi ceux de la colonne 6. La fiche écrit « 6, dont 2 de 50 kW ou plus » quand une station rapide a aussi des points lents. C'est un nombre de points, jamais de points libres.

Deux opérateurs ouverts à tous, Electra et IONITY, sont publiés « Accès réservé » par une des sources du fichier national : leurs stations sont gardées si elles déclarent le paiement par carte (`OPEN_TO_ALL`, dans le script et dans `IrveCsv.kt`).

Pack du 27/12/2026 : 45 424 stations retenues. Mesures sur celui du 25/12/2026 : 184 649 points de charge, 44 812 stations ; environ 82 % déclarées 24/7, 18 % avec une autre écriture, 39 sans horaires ; 1,2 Mo.

Bornes réservées : 86 stations du pack du 27/12/2026 portent dans leur nom une réserve que le fichier national ignore (« Réservé exclusivement aux taxis », « Base arrière taxi », « Parking salariés », « Collaborateurs », « Personnel », « (Privé) »), dont 7 de 50 kW ou plus aux aéroports de Paris et de Lyon. `IrvePack.hidden` les écarte à la lecture, donc aussi dans un pack téléchargé ; un nom qui cite aussi les clients est gardé.

Mise à jour (si la première adresse est refusée, `https://proxy.transport.data.gouv.fr/resource/consolidation-transport-irve-statique` donne le même fichier) :

```bash
curl -L -o irve.csv https://transport.data.gouv.fr/resources/84013/download
python3 -I tools/volt/irve_pack.py irve.csv android/app/src/main/assets/volt/irve_stations.pack
```

Depuis l'app : Réglages > Véhicule électrique > « Mettre à jour les bornes ». `IrvePackStore` télécharge le même CSV, `IrvePackUpdater` le convertit en flux avec `IrveCsv` (portage Kotlin du script, mêmes règles et même sortie ; `IrvePackUpdateTest` compare les deux sur `src/test/resources/irve_sample.csv`) et installe le pack dans le stockage de l'app après l'avoir relu en entier. Refus : fichier coupé (fin dans des guillemets, ligne trop courte, taille différente de Content-Length), pack abîmé, date source absente, invalide, future ou plus ancienne que le pack chargé, moins de 80 % des stations du pack chargé. Au démarrage, Volt prend le pack utilisable le plus récent entre celui de l'APK et celui téléchargé ; un pack téléchargé abîmé est ignoré. Détails et mesures : `IRVE_REVIEW_REPORT.md`.

**Luxembourg.** `tools/volt/chargy_pack.py` convertit le fichier KML public de Chargy (« Bornes de chargement publiques pour voitures électriques », data.public.lu, CC0, sans inscription) en `volt/chargers_lu.tsv`, mêmes colonnes que le pack français : 526 stations le 28/12/2026, dont 17 de 50 kW ou plus, avec les aires de Berchem, Capellen, Wasserbillig et Pontpierre. Chargy est le réseau public national ; les autres opérateurs du pays n'y sont pas, et ni les prix, ni les horaires, ni le paiement par carte n'y figurent : ils restent « inconnus ». Le fichier écrit « Type 2 » sur des prises de 160 à 400 kW, qui sont du CCS. Comme la liste n'est pas complète, l'avertissement avant le départ reste pour la partie luxembourgeoise d'un trajet : « VoltNav connaît mal les bornes hors de France ». Un trajet qui manque de bornes connues reste annoncé infaisable (`VoltNearestChargersTest`). L'iPhone ne lit pas encore ce fichier.

Les bornes OSM du fond de carte restent affichées.

**V2, temps réel indicatif.** Le serveur VoltNav réduit le fichier national dynamique à un fichier de 300 ko par station (`tools/volt/chargers_live/README.md`, format et mesures) ; l'app le lit seule pendant qu'un trajet avec recharge est préparé, et `LiveChargers` (`libs/ev`) l'interprète. L'heure d'un point est celle de son dernier changement : l'écran donne donc deux âges séparés, « dernier changement » et « réseau actualisé ». Un réseau silencieux depuis 15 minutes rend l'état trop ancien, et un état « libre » ou « occupé » inchangé depuis 48 h devient inconnu, même si le réseau répond ; « hors service » reste, pour ne pas reproposer une borne en panne depuis longtemps. En route, si la prochaine borne du trajet est signalée hors service, l'app cherche la meilleure borne compatible à moins de 40 km d'elle sur le trajet, qui garde les autres arrêts et les réserves du conducteur, et demande « La remplacer ? » (téléphone et écran de voiture). L'itinéraire ne change qu'après un oui, et l'ancien reste suivi tant que le nouveau n'est pas calculé. Sans borne de remplacement, l'app dit seulement que la prochaine est signalée hors service. Seules les prises utiles à la voiture sont comptées (« 3 prises rapides signalées libres sur 4 »). `inconnu` reste « inconnu », et « libre » reste un signalement, jamais une promesse. Sans le serveur, le bouton télécharge le fichier QualiCharge (7 Mo), joint par `id_pdc_itinerance`. La réponse arrive en 45 s au plus, quoi que fasse le réseau ; deux signalements contradictoires de la même heure rendent la prise inconnue ; hors connexion, les derniers états vieillissent à l'écran et sont redemandés au retour du réseau. Au 29/12/2026 : service installé et ouvert, vérifié par des tests sur ordinateur, rien vu sur un téléphone.

Open Charge Map n'apporte rien de plus en France et impose une clé API : écarté pour la V1.

## URLs

- Statique dédoublonné : `https://transport.data.gouv.fr/resources/84013/download`
- Dynamique : `https://transport.data.gouv.fr/resources/84098/download`
- Schéma statique 2.3.1 : https://schema.data.gouv.fr/schemas/etalab/schema-irve-statique/latest/schema-statique.json

L'ancien jeu data.gouv.fr (`5448d3e0c751df01f85d0572`) disparaît le 31/12/2026 : ne pas l'utiliser.

Le schéma v3 (tarifs structurés) est attendu vers juin 2027. Le parseur doit lire les colonnes par leur nom et ignorer les colonnes inconnues.

## Attribution

Réglages > Véhicule électrique affiche la source, la licence et la date des données (en-tête du pack), en plus des mentions OpenStreetMap et Organic Maps.

## Piste écartée pour l'instant

CoMaps (fork d'Organic Maps, Apache 2.0) stocke les prises OSM dans les mwm (`FMD_CHARGE_SOCKETS`). Le porter imposerait de régénérer les cartes, pour une couverture OSM des prises encore faible. À revoir si Volt génère un jour ses propres mwm.
