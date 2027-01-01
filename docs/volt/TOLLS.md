# Péages : tarifs, calcul, mise à jour

L'application chiffre les péages français hors connexion, sans service payant. Un tarif absent reste « prix inconnu » : il n'est jamais compté 0 €, et le total du trajet n'est alors pas affiché.

## Fichier `toll_tariffs.json` (format 2)

Dans l'APK : `android/app/src/main/assets/volt/`. Lu par `TollTariffFile`, qui refuse tout autre format.

| Champ | Contenu |
|---|---|
| `generated` | date de fabrication ; la plus récente l'emporte entre l'APK et le serveur |
| `stations` | nom, autoroute, genre : 0 bretelle, 1 barrière, 2 bretelle facultative (placée trop près de l'axe pour qu'on sache toujours si on la prend) |
| `gates` | latitude et longitude × 100 000, gare, tolérance en mètres, à la suite |
| `tables` | une par source : nom, licence, adresse, date d'effet ; `closed` = gare, gare, 5 classes ; `open` = gare, 5 classes ; en centimes, −1 = absent |
| `timed` | prix qui remplace celui de la grille certains jours, à certaines heures ou dates (A14, viaduc de Millau) |
| `varies` | gares où le prix dépend de l'heure sans que la grille dise de combien (A1 le dimanche) : l'application le signale |

## Calcul (`TollPricer`)

1. Gares passées : points de péage à moins de leur tolérance de la route, dans l'ordre du trajet.
2. Système ouvert : la barrière a son prix. Système fermé : le prix va d'une gare à une autre ; une barrière peut finir un tronçon et commencer le suivant.
3. On garde la lecture qui laisse le moins de gares sans explication, puis celle qui compte le moins de péages : un prix publié de A à C l'emporte sur A–B plus B–C. Rien n'est donc compté deux fois.
4. Deux lectures aussi bonnes mais de prix différents : prix inconnu. Une partie seulement des gares a un prix : montant partiel, présenté comme tel.
5. Sortir à une bretelle pour recharger et revenir par la même (plus de 300 m de route entre les deux) compte pour deux passages : un tronçon finit, un autre commence. Si cette lecture n'a pas de prix complet, celle à un seul passage est gardée.
6. L'heure et la date retenues sont celles du passage à la gare.

Classe du véhicule : celle que le conducteur choisit dans « Prix », sinon celle que donnent sa hauteur et son poids. Presque toutes les voitures du catalogue sont sans hauteur : une voiture ordinaire est alors comptée en classe 1, et le détail affiche « classe 1 supposée ». Les fourgons et camping-cars sans hauteur connue restent sans classe : l'application demande de la choisir, le prix reste inconnu.

Un tronçon que la grille publie à 0 € existe (Tournay–Capvern, par exemple) : c'est alors un prix connu.

## Sources

| Réseau | Document | Conditions |
|---|---|---|
| Sanef, SAPN | grilles 2026 publiées sur autoroutes.sanef.com | pas de licence de réutilisation publiée ; source et date citées, PDF non recopié |
| ASF, Escota, Cofiroute | guides des tarifs 2026 publiés sur vinci-autoroutes.com | idem |
| APRR, AREA | [data.gouv.fr](https://www.data.gouv.fr/datasets/tarifs-autoroutes-aprr) | Licence Ouverte 2.0 ; extraction faite par un particulier |
| ATMB (A40), A88, A63, ALBEA (A150), Millau, Puymorens | Journal officiel, [JORFTEXT000053417592](https://www.legifrance.gouv.fr/jorf/id/JORFTEXT000053417592) | Licence Ouverte 2.0 |
| Ponts de Normandie et de Tancarville | Journal officiel, [JORFTEXT000053916305](https://www.legifrance.gouv.fr/jorf/id/JORFTEXT000053916305), au 01/05/2026 | Licence Ouverte 2.0 |
| Position des gares | gares de péage et portiques à flux libre (data.gouv.fr), cabines d'OpenStreetMap | Licence Ouverte ou ODC-By ; ODbL |

A28 Alençon–Rouen (ALIS) : ses gares figurent dans la grille Cofiroute.

**Sans tarif, donc « prix inconnu »** : A79, A355, A69, tunnels du Mont-Blanc, du Fréjus et Prado-Carénage, duplex A86, quelques bretelles.

## Contrôles

- Une même liaison figure souvent chez plusieurs sociétés : 9 180 prix communs (chaque sens compté), aucun désaccord.
- Dans chaque grille : classe 5 ≤ 1 ≤ 2 ≤ 3 ≤ 4, et le même prix dans les deux sens.
- 143 trajets entre villes : 140 entièrement chiffrés, les autres passent par une gare sans tarif ou mal lue. Ces trajets viennent d'un autre calculateur (OSRM), pas du moteur de VoltNav.
- 9 trajets à péage calculés par le moteur de VoltNav entre villes de la Somme, du Pas-de-Calais et de Normandie : tous chiffrés, dont Abbeville–Le Havre à 9,50 € dans les deux sens. Le reste du pays n'a pas été vérifié avec ce moteur.
- `TollTariffFileTest` rejoue 13 de ces trajets avec le code de l'application, et deux trajets qui sortent recharger et reviennent par la même gare. Référence : A29 de Saint-Saëns (A28) au Havre (A131), 9,50 € en classe 1 dans les deux sens.

Ces contrôles comparent les prix aux grilles, pas à un ticket de péage : aucun trajet réel n'a encore été vérifié.

## Mettre à jour (chaque 1er février)

1. Dans un dossier hors du dépôt, mettre dans `dl/` : `sanef.pdf`, `sapn.pdf`, `asf-guide.pdf`, `escota.pdf`, `cofiroute.pdf`, `aprr.csv`, `area.csv`, le décret en XML, `gares2025.csv`, `flux.csv`, et `booths.tsv` (Overpass : `node["barrier"="toll_booth"]` en France, colonnes id, lat, lon, name, operator, ref).
2. `TOLL_WORK=<dossier> tools/volt/tolls/run.sh android/app/src/main/assets/volt/toll_tariffs.json android/libs/ev/src/test/resources/toll/routes.txt`
3. Lire `t/prices.log` (désaccords, gares sans prix) et `t/routes.log` (trajets). Les pages des guides, l'ordre des tableaux du décret, les dates d'effet et les tarifs de `timed` sont écrits dans les scripts : les relire à chaque nouvelle édition.
4. Changer les prix attendus dans `TollTariffFileTest`, depuis les nouvelles grilles.

Le serveur peut aussi livrer ce fichier sans nouvelle version de l'application : voir la PR des mises à jour à distance.
