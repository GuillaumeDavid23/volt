# Planificateur intelligent (6.3)

Question posée : « Quel est le meilleur trajet pour moi, avec ma voiture, mon budget, mon autonomie et mes préférences ? » Demandes et état : [CAHIER_DES_CHARGES_6.3.md](CAHIER_DES_CHARGES_6.3.md). Mesures : [BENCHMARK_PLANIFICATEUR.md](BENCHMARK_PLANIFICATEUR.md). Preuves : [VALIDATION_6.3.md](VALIDATION_6.3.md).

## Ce qui existait, et ce qui en est repris

| Moteur de la 6.2 | Repris tel quel | Ce que la 6.3 ajoute |
|---|---|---|
| Itinéraires, profils et alternatives (C++, `volt_route_choice`) | oui | Au-delà de 300 km à vol d'oiseau, la route sans péage est cherchée jusqu'à 700 km |
| Planificateur de recharges, contrôle tronçon par tronçon, réserves, fiabilité des bornes | oui | D'autres souhaits donnés au même planificateur |
| Consommation électrique et thermique, météo, relief | oui | Rejouée à 110 et 120 km/h |
| Péages, tarifs de recharge, énergie déjà payée (`EnergyLots`, premier entré premier sorti) | oui | Un seul coût par trajet, chaque euro à une seule place |
| `EconomyChoice`, choix économique de la 6.1 | ses protections | Il ne comptait que l'énergie : un péage évité n'était pas une économie |
| Choix du conducteur (`VoltPreferredRoute`), questions en roulant (`DriverQuestions`) | oui | Refus et silence entre deux questions mémorisés |

Pourquoi le mode économique de la 6.2 ne recommandait jamais rien de moins cher : [reviews/ITINERAIRE_ECONOMIQUE_6CAS.md](reviews/ITINERAIRE_ECONOMIQUE_6CAS.md).

## Où est le code

- `android/libs/ev`, paquet `fr.hexoria.volt.ev.smart` : tout le raisonnement, en Kotlin pur, sans Android (réutilisable sur iPhone).
- `libs/routing/volt_route_choice.*` : budget des recherches d'alternatives.
- `android/app`, paquet `fr.hexoria.volt.app.smart` : lecture des moteurs, écrans, mémoire des préférences. Aucun calcul de coût ni de classement.

| Classe | Rôle |
|---|---|
| `RouteFigures`, `RoadFigures`, `TripMoney` | Chiffres d'un itinéraire : durée, distance, énergie, coût, types de routes. L'identifiant suit l'itinéraire partout |
| `TripStyle`, `TripLimits` | Ce que veut le conducteur, et ce qu'il refuse |
| `TripAdvisor` | Doublons et routes dominées retirés, classement, trois cartes au plus |
| `Headline` | Le gain, sous forme de fait ; `VoltSmartText` en fait une phrase |
| `ElectricStudy`, `FuelStudy` | Un itinéraire étudié avec une voiture |
| `ChargeStrategies` | Autres façons de recharger sur le même itinéraire |
| `SpeedStudy` | Le même itinéraire à 110 ou 120 km/h sur autoroute |
| `DepartureStudy`, `ArriveBy` | Heures de départ, « Arriver avant » |
| `LiveAdvice` | Quand une proposition peut déranger le conducteur |
| `LiveRoutes` | En roulant, compare la route suivie aux autres itinéraires du départ, avec les ralentissements mesurés |

## Classement

Chaque itinéraire est ramené à des secondes : sa durée, son coût multiplié par ce que le conducteur donnerait pour économiser un euro, et ce que son style n'aime pas. Ce total sert au classement et n'est jamais affiché.

| Style | Temps donné pour un euro | Plus long que le plus rapide, au plus | N'aime pas |
|---|---|---|---|
| Rapide | 30 s | 5 min ou 5 %, plafond 15 min | |
| Intelligent (par défaut) | 2 min | 10 min ou 25 %, plafond 45 min | un peu les petites routes et les arrêts |
| Économique | 10 min | 10 min ou 75 %, plafond 90 min | un peu les petites routes |
| Confort | 1 min | 10 min ou 20 %, plafond 45 min | petites routes, virages, arrêts |

Protections, pour tous les styles, par rapport à l'itinéraire que le moteur met en tête : pas plus de demi-tours, pas plus de 25 % de distance en plus, pas plus de 500 m de petites routes en plus, sauf si elles achètent une économie sûre (500 m par euro, 5 km au plus).

« Sans péage » et les limites personnelles (temps, péages, coût total, recharges, petites routes) sont des contraintes. Un prix inconnu ne respecte pas un budget. Si aucun itinéraire ne les respecte toutes, l'écran le dit. Le trajet avec péage n'est alors cité à part que s'il gagne au moins 15 minutes et 15 %.

La carte « Le moins cher » n'existe que si le prix de chaque itinéraire est connu. S'il manque un prix (aucun véhicule choisi, péage inconnu) et que l'itinéraire conseillé a un péage, la carte « Sans péage » prend cette place, tant que cette route ne dure pas plus de 1,8 fois la plus rapide. Un gain n'est jamais annoncé par rapport à un itinéraire que l'écran ne montre pas. À moins de 1 € d'écart, deux prix sont considérés comme égaux et le trajet le plus agréable l'emporte.

## Finance

- **Énergie consommée** : la valeur de l'énergie que le trajet use. C'est ce chiffre, avec les péages, qui compare les itinéraires.
- **À payer en route** : recharges, frais de session, pertes et péages. L'énergie achetée et encore dans la batterie à l'arrivée n'est pas comptée comme perdue.
- **Total** : énergie et péages. Inconnu dès qu'une partie l'est, jamais une somme partielle.
- Un tarif estimé reste annoncé « environ ». Une économie n'est dite que si elle dépasse son propre doute : si le prix de l'énergie est estimé, seule la différence compte, avec la même erreur des deux côtés.
- Thermique : litres du moteur de consommation, prix au litre du conducteur ou prix officiels. Le moment du plein n'est pas connu, donc « à payer en route » n'est pas affiché.

## Recharge

Mêmes bornes, mêmes réserves et même contrôle que le plan affiché. Une façon de recharger n'est proposée que si elle tient sa promesse : moins chère sur l'ensemble du trajet et moins à payer en route ; au moins 3 minutes gagnées ; un arrêt de moins. Une borne en panne ou inconnue garde les règles de la 6.2. Aucune disponibilité future n'est promise.

## Bornes préférées

« Préférer cette borne », sur la fiche d'une borne ou dans les détails d'un arrêt, la garde pour tous les trajets du véhicule (`ChargeChoicePrefs.favouriteStations`, dans le fichier du garage). La liste se corrige dans les préférences de recharge.

- `FavouriteChargers` (libs/ev) fait d'abord le plan sans préférence, puis le refait en passant par la borne préférée. Elle est prise si le trajet ne demande aucun arrêt de plus et dure au plus 10 minutes de plus en tout. Les 10 minutes sont un choix de VoltNav.
- Trois bornes préférées au plus sont essayées par trajet, les plus proches de la route.
- « Remplacer » et « Retirer » l'emportent pour le trajet en cours. Une borne en panne, fermée à l'heure de passage ou située de l'autre côté de l'autoroute n'est pas prise.
- Le temps ajouté est dit. Si la borne préférée est près de la route mais n'est pas prise, c'est dit aussi.
- Les autres façons de recharger « plus rapide », « moins cher » et « sans détour » n'en tiennent pas compte : elles tiennent leur propre promesse.
- Le bouton n'est pas proposé sous 40 kW utiles à la voiture : la préparation d'un trajet n'utilise jamais ces bornes.
- Limite : la borne est reconnue par son identifiant IRVE. Si l'opérateur le change, il faut la choisir de nouveau.

## Aires de repos

Pendant le guidage sur une route parcourue à 90 km/h ou plus, le panneau du bas montre la prochaine aire : « Aire du Test · 12 km ». Réglage « Aires de repos sur la route », allumé au départ.

- Les aires de repos et de services viennent des cartes téléchargées (OpenStreetMap), sans réseau. Une aire absente de la carte n'est pas montrée.
- `RestAreas` (libs/ev) garde celles du côté du conducteur, à 400 m au plus de la route. Une aire de l'autre côté est écartée.
- Montrée à partir de 20 km, jusqu'à 700 m avant l'aire, là où commence en général la sortie. La distance est donc approchée. Ces chiffres sont des choix de VoltNav.
- C'est la première ligne à disparaître quand la place manque.
- Limites : rien n'est dit de ce qui est ouvert sur place. L'aire d'une autre autoroute toute proche peut être montrée. La règle suppose qu'on roule à droite. L'aire n'est ni dite à voix haute, ni montrée sur Android Auto.

## À destination

« Pouvez-vous recharger sur place ? » n'est posée que pour un lieu précis : adresse, rue, commerce, point nommé. Pour une ville, un village, un quartier ou une région (type donné par la recherche), la question devient « Abbeville : faut-il prévoir le retour ? », seulement si la batterie à l'arrivée ne couvre pas le retour avec la réserve. Oui : le plan garde de quoi rentrer, ou de quoi atteindre une borne publique. Non : seule la réserve d'arrivée compte. La réponse vaut pour cette visite (24 heures) et se change dans « Détails ». Une ville trouvée par la recherche en ligne est reconnue à son adresse, qui n'est que le code postal et son propre nom.

## Vitesse

Seules les portions d'autoroute sont ralenties. Le moteur compte déjà 93 % de la limite ; la même part s'applique à la vitesse choisie. Durée, consommation, recharges, coût et arrivée sont tous recalculés. Rien n'est affiché si la vitesse n'apporte rien.

## Heure de départ

« Arriver avant » cherche un départ avec 10 minutes d'avance, refait le trajet pour cette heure (météo, horaires des bornes, rues fermées) et corrige au plus trois fois. Si c'est trop tard, l'heure réelle d'arrivée est dite. Le trafic du moment n'est jamais prolongé vers une autre heure.

« Partir plus tard », dans « Détails », refait le trajet pour 1, 2, 4 et 8 heures plus tard, à la demi-heure. Seules les heures qui changent la durée ou le coût sont montrées ; quand aucune ne change rien, une seule phrase le dit. Le calcul se sert de la météo prévue et des horaires déclarés des bornes, avec le même niveau de batterie. Pour une voiture à carburant, seule la météo joue, sur les litres. Elle suit le réglage « Météo en ligne » et n'est demandée qu'une fois par itinéraire. Sans prévision pour ces heures, la rubrique n'apparaît pas. Il passe en dernier, sur le fil à part, et s'arrête dès que le trajet change. Une borne hors service maintenant reste écartée, par prudence. Le trafic du moment n'est jamais prêté à une autre heure.

## En roulant

`LiveAdvice` ne change jamais le trajet : il autorise ou non une question. Un gain doit durer 90 secondes (30 pour une recharge devenue inutile), valoir 5 minutes ou 3 €, et laisser 10 minutes de silence après la question précédente. Un refus tient jusqu'à la fin du trajet, sauf offre deux fois meilleure après 20 minutes. Une borne en panne ou une recharge nécessaire ne passe jamais par ce filtre.

« Autre itinéraire : 12 min de moins » (`LiveRoutes`) reprend les itinéraires proposés au départ. Aucun nouvel itinéraire n'est cherché. La question n'est posée que si :

- un ralentissement mesuré devant fait perdre au moins 5 minutes, et que l'autre route n'en perd pas autant ;
- l'autre route fait gagner 5 minutes, ou 3 € sûrs sans durer 5 minutes de plus ;
- les deux routes se séparent plus loin, à 90 secondes au moins ;
- aucun arrêt ne reste sur le trajet, et l'autre route n'en demande pas.

« Changer » demande cette route au moteur ; le guidage continue sur l'ancienne pendant le calcul, et la garde si le calcul échoue, ce qui est dit. Quand le trafic de l'autre route n'est pas mesuré, la question le dit. Limites : il faut le réglage expérimental des ralentissements mesurés, éteint par défaut, qui ne couvre que les routes nationales équipées de stations de comptage. Après une fermeture forcée de l'application, les autres itinéraires ne sont plus connus et rien n'est proposé.

## Carte et choix

La bulle de chaque itinéraire sur la carte porte la lettre et la durée totale de sa carte, « A · 2 h 05 ». Les lettres sont liées aux itinéraires pour lesquels elles ont été données : elles disparaissent dès que d'autres sont calculés. Un itinéraire sans carte garde sa seule durée.

## Interrupteur

« Détails », « Mes préférences », « Planification intelligente ». Éteint, la préparation, le choix automatique et les recherches du moteur sont ceux de la 6.2.

## Version installée à côté de la 6.2

`./gradlew assembleGoogleDebug -Parm64 -Pvolt.mapsBaseUrl=https://volt.hexoria.fr/ -Pvolt.beside=6.3` donne « VoltNav 6.3 », identifiant `fr.hexoria.volt.v63`, avec ses propres données et sans mise à jour automatique. Elle ne remplace pas la 6.2.
