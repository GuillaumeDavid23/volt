# VoltNav Places : aires d'autoroute et doublons de stations

État au 21/12/2026. **Aucune règle de fusion n'est activée.** Ce document fixe le modèle, les règles candidates et
le protocole de mesure ; la règle ne sera codée puis activée qu'après mesure sur le corpus inédit (§ 4) et
comparaison avec la référence q3g (q3f avant le 21/12).

## 1. Constat (80/62, BENCHMARKS.md « Pins faux transmis par le fil Maps »)

19 aires dans le fichier carburants, 16 avec plusieurs lieux carburant à moins de 400 m (59 lieux). On y trouve
trois situations que la distance seule ne sépare pas : les deux stations réelles d'une aire à deux sens (une par
chaussée), une ancienne enseigne restée dans une source (Avia, Dyneff, Total à Havrincourt) et de purs doublons de
la même station (Leubringhen : 5 lieux pour une station). Widehem montre l'inverse : un seul lieu pour une aire à
deux côtés, le côté Ouest n'existant que dans IRVE.

## 2. Modèle

| Objet | Ce que c'est | Identifiant / source | Couche |
|---|---|---|---|
| Aire | ensemble nommé sur une autoroute (« Aire de la Baie de Somme »), un ou deux côtés | `highway=services`/`rest_area` OSM ; nom dans les sources du cœur quand il existe | aire OSM → couche ODbL |
| Côté (sens de circulation) | partie de l'aire desservie par **une** chaussée ; on n'y passe pas de l'autre sens sans sortir | graphe routier (fil Maps) : chaussée de la bretelle d'entrée, sens unique, restrictions | ODbL (dérivé d'OSM) |
| Établissement physique | un bâtiment ou comptoir où l'on va (boutique de la station, restaurant, hôtel) | SIRET de l'établissement, id Overture | cœur |
| Station-service | les pompes d'une marque, d'un côté | id du fichier prix-carburants (un par station déclarée) | cœur (Licence Ouverte) |
| Opérateur de recharge | celui qui exploite les bornes (Ionity, Fastned, TotalEnergies, Electra…) | `nom_operateur` IRVE | cœur (lien `charger_link`) |
| Station IRVE | un groupe de points de charge à une adresse | `id_station_itinerance` | flux bornes de l'application |
| Points de charge / connecteurs | prises, puissances | `id_pdc_itinerance`, `prise_type_*`, `puissance_nominale` | flux bornes |
| Accès routier | chemin praticable en voiture depuis la chaussée jusqu'au lieu | fil Maps (`volt::ComputeAccess`, graphe routier) | ODbL |

Principes :

- Une station-service, une station IRVE et un restaurant de la même aire sont **trois lieux distincts**, reliés
  à la même aire et au même côté ; ils ne fusionnent jamais entre eux.
- Deux lieux de deux côtés différents ne fusionnent **jamais**, même de même enseigne et à 150 m.
- **Jamais de fusion sur la distance seule**, ni sur distance + enseigne.

## 3. Règles candidates (non codées)

Par ordre de preuve, une seule suffit à fusionner deux lieux carburant, et seulement s'ils sont du **même côté**
selon le graphe routier :

1. même id du fichier carburants ;
2. même SIRET d'établissement ouvert ;
3. même enseigne **et** l'un des deux n'a aucune source officielle (fichier carburants, SIRENE ouvert) **et** même
   côté **et** même accès routier (même bretelle d'arrivée).

Sans côté connu (le graphe ne permet pas de conclure), aucune fusion : les deux lieux restent, avec une mention
« côté à vérifier ». Une enseigne absente du fichier carburants et de SIRENE ouvert près d'une station d'une autre
enseigne devient **incertaine** (ancienne enseigne), elle n'est pas fusionnée. Une station du fichier carburants sans
lieu du côté opposé n'est pas inventée : seul le fichier carburants ou IRVE peut créer le second côté.

Ces règles remplacent la proposition du 21/12 matin (ancrage sur l'enseigne la plus proche à moins de 400 m), qui
reposait sur la distance et l'enseigne.

## 4. Corpus inédit et mesure

`bench/make_motorway_corpus.py` : ancres = stations du fichier carburants marquées autoroute, regroupées en aires
(< 1,5 km) ; pour chaque aire, tous les lieux carburant, recharge, aire, restauration et boutique à moins de 500 m
(cœur et couche ODbL) et toutes les stations IRVE. Construit **hors 80/62** (où le constat a été fait) sur le lot
national du 21/12 (stations dans 9 départements : 02, 59, 60, 77, 78, 91, 93, 94, 95) : 35 aires, 56 stations,
674 lignes.
Les colonnes de vérification sont vides ; elles se remplissent ainsi :

| Colonne | Qui | Comment |
|---|---|---|
| `side_verified`, `access_verified` | fil Maps | chaussée et bretelle par le graphe routier, sens unique et restrictions (`access`, voies de service) |
| `physical_group` | Places | même établissement physique : identifiants des sources, orthophotographie IGN (Licence Ouverte) |
| `status_verified` | Places | ouvert / ancienne enseigne / fermé, par SIRENE et le fichier carburants |

Le corpus est figé une fois les étiquettes posées ; la règle est réglée sur 80/62 seulement. Mesures séparées sur le
corpus inédit, comparées à q3f :

- **doublons supprimés à raison** (paires d'un même `physical_group` réunies) ;
- **fusions incorrectes** (paires de groupes ou de côtés différents réunies) : objectif 0 ;
- **erreurs d'accès** (lieu rattaché à une chaussée d'où l'on ne peut pas l'atteindre, ou accès par une voie
  interdite) ;
- lieux devenus incertains à tort ou à raison.

Activation par défaut seulement si les fusions incorrectes sont nulles et le banc de recherche ne recule pas.
