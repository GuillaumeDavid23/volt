# Trafic : licences des sources, flux par flux

Vérifié le 16/12/2026 à 10 h 30 (heure de Paris) depuis l'API de transport.data.gouv.fr (`/api/datasets`, 820 jeux de données) et le texte de la [Licence Ouverte 2.0](https://github.com/etalab/licence-ouverte/blob/master/LO.md). Résumé non juridique, à faire relire avant la version payante.

## 0. Faut-il demander un accès ? Non, pour les trois flux ouverts

Vérifié le 16/12/2026 entre 10 h 37 et 11 h 01 (heure de Paris), depuis un serveur sans aucun identifiant : les trois flux se téléchargent en HTTPS, sans compte, sans clé et sans acceptation préalable. La Licence Ouverte 2.0 s'applique du seul fait de la réutilisation : il n'y a rien à signer ni à déclarer. Ils suffisent pour l'alpha et pour les premiers essais physiques, avec les limites ci-dessous (surtout : rien sur les autoroutes concédées). Le courriel du dossier d'accès reste en brouillon pour plus tard.

## 0 bis. Fiche par flux

### Événements routiers DIR (`Evenementiel-DIR/grt/RRN/content.xml`)

| Point | Constat |
|---|---|
| Attribution à afficher | « Bison Futé / Directions interdépartementales des routes (DIR) », avec la date et l'heure de mise à jour du flux (`publicationTime`). Licence Ouverte 2.0 |
| Couverture | Réseau routier national **non concédé** (routes nationales et autoroutes non concédées gérées par les 11 DIR), toute la France métropolitaine, y compris le Nord : 283 situations le 16/12 à 10 h 37, publiées par 60 centres (les plus actifs : CIGT Lille, District de Foix, CIGT Rouen), sur 93 routes (289 références N, 113 A). **Aucune autoroute concédée** (Sanef, APRR, Vinci…), aucune route départementale ou communale |
| Contenu | Travaux, fermetures, restrictions de voies, accidents, obstacles, météo, bouchons. Certitude, sens et période de validité quand ils sont renseignés |
| Actualisation | Le fichier **n'est pas régénéré à cadence fixe** : publié à 10 h 24, il était inchangé à 11 h 01 (relevé toutes les minutes), alors que des situations y avaient été modifiées jusqu'à 10 h 23. ETag et `Last-Modified` fournis, donc une requête conditionnelle toutes les 2 à 5 min suffit et ne coûte rien |
| Volume | 2,7 Mo brut, 116 Ko compressé |
| Limites | Sans période structurée (80 événements sur 422 n'ont qu'un libellé du type « Uniquement de jour ») ; sens parfois incohérent (12 cas sur 198) ; bouchons rares et non mesurés. **Conséquence** : avec notre seuil de fraîcheur de 30 min, un fichier non régénéré pendant 37 min rend ses fermetures « périmées », donc jamais `CONFIRMED`. C'est le comportement prudent voulu, mais il faut mesurer la cadence sur plusieurs jours avant de régler le seuil |

### Vitesses et débits DIR (`QTV-DIR/qtvDir.xml` + `QTV-DIR/refDir.csv`)

| Point | Constat |
|---|---|
| Attribution à afficher | « Bison Futé / DIR », heure de mesure. Licence Ouverte 2.0 |
| Couverture | 1 269 stations publiées, dont 1 268 décrites dans `refDir.csv`. **Coordonnées présentes** pour DIR Atlantique (148/181), Centre-Est (116/201), Centre-Ouest (55/80), Massif Central (16/18), Méditerranée (192/192), Sud-Ouest (122/126). **Aucune coordonnée** pour DIR Est (72), Nord (163), Nord-Ouest (106) et Ouest (130) : leurs vitesses ne peuvent pas être placées sur la carte. Rien dans la Somme ni le Pas-de-Calais |
| Contenu | Vitesse moyenne et débit par station, sur une période de 6 min |
| Actualisation | **Toutes les 6 min**, régulièrement (relevé : 10 h 35, 10 h 41, 10 h 47, 10 h 53, 10 h 59). Mesures datées du début de période, publiées environ 6 min plus tard |
| Volume | 27 à 30 Ko compressé ; référentiel 100 Ko, change rarement (une fois par jour suffit) |
| Limites | Stations ponctuelles, surtout autour des grandes agglomérations ; sans sens connu pour une partie d'entre elles (ignorées par le moteur) ; `refDir.csv` a des lignes à 19 champs pour 20 en-têtes (corrigé à la lecture) |

### DiaLog, réglementation de circulation (`dialog.beta.gouv.fr/api/regulations/datex`)

| Point | Constat |
|---|---|
| Attribution à afficher | « DiaLog (DGITM), arrêtés des collectivités », date de mise à jour. Licence Ouverte 2.0. DiaLog rappelle que « seul l'arrêté fait foi » : à afficher comme information, pas comme certitude |
| Couverture | 260 collectivités qui ont choisi de saisir leurs arrêtés : **couverture très partielle et inégale**. Pas de garantie qu'une rue fermée y figure |
| Contenu | 6 847 arrêtés le 16/12, dont 494 temporaires en cours ou à venir et 135 fermetures à tous les véhicules. Le reste : poids lourds, vitesses limites, stationnement. Géométries en GeoJSON |
| Actualisation | Publication interne datée de 8 h 52, identique à 11 h 01 : génération quelques fois par jour au plus. Pas d'ETag, `Cache-Control: no-cache` |
| Volume | **87 Mo** brut, 9,7 Mo compressé : trop lourd pour un téléphone. À filtrer par le relais |
| Limites | DATEX II **3** (notre lecteur ne lit que la 2) ; schéma annoncé « soumis à évolutions » ; fermetures **planifiées**, pas d'incidents en temps réel |

## 1. Ce que transport.data.gouv.fr propose vraiment pour le trafic routier

Sur 820 jeux de données, trois seulement concernent le trafic routier en temps réel ou les restrictions de circulation. Le reste de la catégorie « road-data » concerne les parkings et les zones à faibles émissions.

| Jeu de données | Producteur | Licence | Format | Taille mesurée | Utilisé dans la PR #11 |
|---|---|---|---|---|---|
| [Évènements routiers, réseau non concédé](https://transport.data.gouv.fr/datasets/evenements-routiers-sur-le-reseau-routier-national-non-concede) | Bison Futé / DIR (via le PAN) | Licence Ouverte 2.0 | DATEX II 2.0 | 116 Ko compressé | Oui (`BisonFuteDirProvider`) |
| [Circulation en temps réel, réseau non concédé](https://transport.data.gouv.fr/datasets/etat-de-circulation-en-temps-reel-sur-le-reseau-national-routier-non-concede) (vitesses et débits + référentiel des stations) | Bison Futé / DIR (via le PAN) | Licence Ouverte 2.0 | DATEX II 2.0 + CSV | 27 Ko compressé | Oui |
| [Base nationale de la réglementation de circulation (DiaLog)](https://transport.data.gouv.fr/datasets/base-de-donnees-nationale-de-la-reglementation-de-circulation) | DGITM (DiaLog), arrêtés saisis par 260 collectivités | Licence Ouverte 2.0 | DATEX II **3** (`TrafficRegulationPublication`), géométries GeoJSON | **87 Mo** brut, 9,7 Mo compressé, pas d'ETag | Non |

DiaLog, mesuré le 16/12 : 6 847 arrêtés, dont 494 temporaires encore en vigueur ou à venir, et parmi eux 135 interdictions d'accès à tous les véhicules (fermetures de rue pour travaux ou événements). Le reste concerne surtout les poids lourds, les vitesses limites et le stationnement. DiaLog précise que « seul l'arrêté fait foi ». C'est une bonne source de fermetures **planifiées** sur les routes locales, que Bison Futé ne couvre pas. En revanche, 87 Mo sans ETag ne peuvent pas être téléchargés par un téléphone : il faut que le relais les filtre (voir [pr11-relais-vps.md](pr11-relais-vps.md)).

Autres jeux repérés mais écartés pour le trafic : comptages de Lyon (ODbL, comptages et non trafic en temps réel) et de Rouen (Licence Ouverte 2.0, comptages historiques).

## 2. Ce que permet la Licence Ouverte 2.0 (les trois sources ci-dessus)

| Question | Réponse | Texte |
|---|---|---|
| Usage commercial | Autorisé | « à des fins commerciales ou non, dans le monde entier et pour une durée illimitée » |
| Redistribution | Autorisée : reproduire, copier, publier, transmettre, diffuser, redistribuer | Article « Réutilisation » |
| Transformation | Autorisée : adapter, modifier, extraire, transformer, notamment pour créer des informations dérivées | Idem |
| Attribution | Obligatoire : la source (au minimum le nom du concédant) et la **date de dernière mise à jour** | « mentionner la paternité de l'Information » |
| Interdit | Laisser croire à une caution officielle | « ne doit ni conférer un caractère officiel… ni suggérer une quelconque reconnaissance » |
| Compatibilité | Compatible avec CC-BY, ODC-BY, OGL, et avec toute licence qui exige au minimum la paternité | Article « Compatibilité » |
| Effet sur le code | Aucun : la licence porte sur les données, pas sur le logiciel | — |

Conséquences pour VoltNav :
- **Apache 2.0 conservée** : les données ne sont pas embarquées dans l'APK, elles sont téléchargées. Rien n'impose de changer la licence du code.
- **Version payante possible** avec ces trois sources. Aucune obligation de gratuité, contrairement à la licence Bison Futé Action c (voir [pr11-acces-bison-fute.md](pr11-acces-bison-fute.md)).
- **Relais possible** : le relais peut transformer (filtrer, compacter, apparier) et redistribuer, à condition de garder dans chaque fichier le nom de la source et la date de mise à jour d'origine. `TrafficSource` et `FeedTimes` les portent déjà.
- **Affichage** : écran « Sources des données » et mention courte sur la carte quand une information trafic est affichée, par exemple « Trafic : Bison Futé, mis à jour à 10 h 24 » ou « Restrictions : DiaLog, 15/12/2026 ». Jamais de logo officiel ni de formule du type « données officielles validées ».

## 3. Sources hors Licence Ouverte (pour mémoire)

| Source | Licence | Point bloquant |
|---|---|---|
| Bison Futé Action b, QTV-SCA, Action c | Licences Bison Futé dédiées, signées pour 3 ans | Demande d'identifiants ; Action c impose une information gratuite pour l'usager ; obligations de déclaration (voir le dossier d'accès) |
| Jeux ODbL (ex. comptages de Lyon) | ODbL | Partage à l'identique de la base dérivée : ne jamais les mélanger dans le paquet du relais avec les autres sources. Hors périmètre pour l'instant |
| Sociétés d'autoroutes (Sanef, APRR, Vinci) | Aucun flux ouvert trouvé sur le PAN | Leurs données passent par Bison Futé Action b/c ou par des contrats privés |
| Fournisseurs commerciaux (TomTom, HERE, INRIX, Mediamobile) | Contrats payants | Exclus tant que Guillaume n'a rien décidé (aucune dépense) |
| Points d'accès nationaux européens (Pays-Bas NDW, Belgique, Allemagne Mobilithek, Espagne DGT…) | Variable selon le pays | **Non vérifié.** À étudier pays par pays avant tout ajout, comme ci-dessus |

## 3 bis. Licences Action B et C (17/12/2026)

Proposées par Bison Futé, pas encore signées : voir [traffic-licences-action-bc.md](traffic-licences-action-bc.md). En attendant les réponses du fournisseur, VoltNav applique leurs règles, plus strictes, à toutes les sources : producteur et heure affichés, sécurité d'abord, aucun historique.

## 4. Ce qui reste à vérifier

1. Que la Licence Ouverte 2.0 affichée par le PAN est bien celle du producteur pour les flux `tipi.bison-fute.gouv.fr/bison-fute-ouvert` utilisés directement (la page Bison Futé « données RRN » le dit aussi, relu le 16/12).
2. La cadence réelle des événements DIR et de DiaLog sur plusieurs jours (relevé de 25 min seulement le 16/12), avant de régler les seuils de fraîcheur.
3. Une relecture juridique avant la version payante, notamment sur Action c si elle est un jour demandée.
