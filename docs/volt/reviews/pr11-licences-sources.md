# Trafic : licences des sources, flux par flux

Vérifié le 16/12/2026 à 10 h 30 (heure de Paris) depuis l'API de transport.data.gouv.fr (`/api/datasets`, 820 jeux de données) et le texte de la [Licence Ouverte 2.0](https://github.com/etalab/licence-ouverte/blob/master/LO.md). Résumé non juridique, à faire relire avant la version payante.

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

## 4. Ce qui reste à vérifier

1. Que la Licence Ouverte 2.0 affichée par le PAN est bien celle du producteur pour les flux `tipi.bison-fute.gouv.fr/bison-fute-ouvert` utilisés directement (la page Bison Futé « données RRN » le dit aussi, relu le 16/12).
2. La cadence de mise à jour réelle de DiaLog (la ressource est datée du 15/12, la publication interne du 16/12 à 8 h 52) et la stabilité de son schéma (son modèle de données est annoncé « soumis à évolutions »).
3. Une relecture juridique avant la version payante, notamment sur Action c si elle est un jour demandée.
