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

**V1, hors ligne.** Volt télécharge l'IRVE statique dédoublonnée, regroupe les lignes par `id_station_itinerance` et en tire un fichier compact : position (`consolidated_longitude/latitude`, lignes `consolidated_is_lon_lat_correct=false` écartées), puissance max, prises (`prise_type_combo_ccs`, `prise_type_2`…), nombre de points, opérateur, `paiement_cb`, `tarification` (texte libre). Les bornes OSM du fond de carte restent affichées.

**V2, temps réel indicatif.** À la demande, Volt récupère le CSV dynamique et le joint par `id_pdc_itinerance`. L'écran affiche l'âge de l'information. `inconnu` reste « inconnu », jamais « libre ».

Open Charge Map n'apporte rien de plus en France et impose une clé API : écarté pour la V1.

## URLs

- Statique dédoublonné : `https://transport.data.gouv.fr/resources/84013/download`
- Dynamique : `https://transport.data.gouv.fr/resources/84098/download`
- Schéma statique 2.3.1 : https://schema.data.gouv.fr/schemas/etalab/schema-irve-statique/latest/schema-statique.json

L'ancien jeu data.gouv.fr (`5448d3e0c751df01f85d0572`) disparaît le 31/12/2026 : ne pas l'utiliser.

Le schéma v3 (tarifs structurés) est attendu vers juin 2027. Le parseur doit lire les colonnes par leur nom et ignorer les colonnes inconnues.

## Attribution

Volt doit afficher, en plus des mentions OpenStreetMap et Organic Maps : « Bornes : transport.data.gouv.fr, Licence Ouverte 2.0 ».

## Piste écartée pour l'instant

CoMaps (fork d'Organic Maps, Apache 2.0) stocke les prises OSM dans les mwm (`FMD_CHARGE_SOCKETS`). Le porter imposerait de régénérer les cartes, pour une couverture OSM des prises encore faible. À revoir si Volt génère un jour ses propres mwm.
