# « La plus proche » : borne ou station-service en un appui (Alpha 6)

Accès rapide sur la barre d'accueil : « Borne la plus proche » pour un véhicule à batterie, « Station la plus
proche » pour un véhicule à carburant, les deux pour un hybride rechargeable, la borne si aucun véhicule n'est
choisi. Un appui ouvre trois choix ; un appui sur un choix lance le trajet. « Voir tout » ouvre la recherche
habituelle de la catégorie.

## Ordre des trois choix (`ev.nearest.NearestStops`)

- À l'arrêt, ou sous 15 km/h, ou sans cap GPS : les plus proches à vol d'oiseau.
- En roulant : d'abord ceux qui sont devant (à moins de 90° du cap GPS), du plus proche au plus loin ; un lieu
  derrière n'est proposé que s'il en manque devant, et la ligne le dit (« derrière vous »). Un lieu à moins de
  150 m compte comme devant : la voiture y est.
- Deux entrées à moins de 30 m sont un seul lieu.
- Les distances sont à vol d'oiseau et affichées comme telles, jamais comme une distance par la route.

## Bornes

Catalogue IRVE embarqué dans l'APK (hors ligne). Le choix des bornes compatibles (connecteur du véhicule,
atteignable si le niveau est connu, doublons d'un même parking) vient du fil énergie (`ev.nearest.ChargerChoice`).
La ligne donne la puissance que la voiture peut prendre (plafond du véhicule compris) et, si le niveau est connu,
le pourcentage estimé à l'arrivée, présenté comme une estimation. Aucune disponibilité n'est affichée ; chaque ligne
porte « Accès à confirmer ». Le catalogue est lu hors du fil principal. Si aucune borne n'est atteignable
d'après l'estimation, les plus proches sont montrées avec « niveau peut-être insuffisant », sans pourcentage. Sans
véhicule décrit, toutes les prises sont proposées avec « prise à vérifier ».

Une position de plus de 2 minutes n'est pas utilisée (la recherche habituelle à la place) ; son cap, au-delà de
10 secondes.

## Stations-service

Fichier des prix officiels (`packs/fuel/fuel-prices-FR.json`, téléchargé au plus une fois par heure pour un
véhicule à carburant, gardé en cache). Seules les stations qui vendent un carburant accepté par le véhicule et qui
n'en sont pas en rupture sont proposées, dans un rayon de 25 km ; le prix affiché est celui du carburant du
véhicule (sinon d'un autre carburant accepté), avec son âge. Sans fichier en cache, sans position ou sans
véhicule à carburant : la recherche « Stations-service » de la carte.

## Nom et puissance affichés

Une référence d'opérateur (« Opérateur/<uuid> ») n'est jamais montrée : le nom lisible, sinon l'opérateur et la
commune, sinon la commune, sinon « Borne de recharge ». La puissance affichée est celle de la borne (« jusqu'à
150 kW »), seulement si elle est connue et plausible (au plus 400 kW), suivie de ce que prend le véhicule quand c'est
moins (« 99 kW pour votre véhicule »).

## Stations sans prix, niveau bas

Sans prix téléchargés (ou sans prix à moins de 25 km), les trois stations viennent de la recherche par catégorie des
cartes installées : vrais lieux de la carte, avec « prix non disponible ». La recherche n'en garde rien pour l'écran de
recherche. Le bandeau « carte manquante » ne s'affiche pas pour un nom de catégorie suivi d'une espace (« Gas »
était pris pour la commune d'Eure-et-Loir).

« Niveau peut-être insuffisant » n'est écrit que pour une borne où l'estimation laisse moins de 5 %, sauf à moins de
1 km quand il reste de la charge. Une référence « Opérateur/CODE » devient « Opérateur — commune ».
