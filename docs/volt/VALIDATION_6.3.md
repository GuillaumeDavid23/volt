# Validation de la 6.3

Mise à jour : 01/01/2027. Branche d'intégration `claude/voltnav-63-intelligence`, posée sur la 6.2 figée (`36d887f2c`). Travail sur `claude/voltnav-63-planificateur`, qui contient cette même 6.2.

Niveaux : **ordinateur** (tests automatiques), **image** (écran dessiné sur ordinateur, sans téléphone), **émulateur**, **téléphone**, **voiture**. Rien n'a dépassé « émulateur » ; rien n'a été vu sur un téléphone, dans Android Auto ou en voiture.

## État par fonction

| Fonction | État réel | Commit | Tests | Résultat | Limites et reste à faire |
|---|---|---|---|---|---|
| Comparaison durée, coût, arrêts | Codée | `ada350465` | `TripAdvisorTest`, `SmartCampaignTest` | 440 configurations, aucune règle enfreinte | Réglages à confirmer par l'usage |
| Styles et limites | Codés | `ada350465`, `3d54d99c6` | `TripAdvisorTest`, `VoltSmartPlannerTest` | Réussis | |
| Route sans péage jusqu'à 700 km | Codée (C++) | `7b2c25cfc`, suite du 30/12 | Tests du choix de route, banc de 5 longs trajets | Les 5 trajets gagnent un itinéraire | Jusqu'à 61 s de calcul en plus sur Paris-Marseille, sur ordinateur, après l'affichage du premier itinéraire ; temps et mémoire sur téléphone inconnus |
| Stratégies de recharge | Codées | `ada350465`, `3d54d99c6` | `SmartCampaignTest`, `VoltSmartPlannerTest` | Réussis, 1,6 s au pire sur ordinateur | Temps sur téléphone |
| Vitesse 110 et 120 km/h | Codée | `ada350465` | `SmartCampaignTest` | Réussis | Aucune mesure réelle |
| Écran de préparation | Codé | `3d54d99c6` | `VoltSmartScenes` : jour, nuit, petit écran, grandes lettres, paysage | Images relues ; `flows/smart.yaml` réussi sur émulateur (cartes, autre itinéraire choisi, détails, préférences) | Geste et fluidité sur téléphone |
| Lettres A, B, C sur la carte | Codées (C++ et application) | suite du 30/12 | `VoltSmartPlannerTest` | Vues sur émulateur, A et B | Téléphone |
| « Arriver avant » | Codé | `3d54d99c6` | `ArriveByTest` | Réussis | Téléphone |
| Comparer plusieurs heures de départ | Codé, électrique et carburant | `93dc702e1`, suite du 30/12 | `SmartCampaignTest`, `VoltSmartDeparturesTest` | Réussis | Seules la météo et les heures des bornes comptent |
| Android Auto | Codé | `3d54d99c6` | `VoltSmartPlannerTest` | Réussis sur ordinateur | Émulateur Automotive, DHU et voiture non essayés |
| Recommandations en roulant | « Recharge inutile » | `f6dda66a3` | `LiveAdviceTest`, `VoltEnergyCoherenceTest` | Réussis | |
| Autre itinéraire en roulant | Codé (C++ et application) | suite du 30/12 | `LiveRoutesTest`, `VoltLiveRoutesTest`, `TestFollowTripVariant` | « Changer » et « Garder » réussis sur émulateur avec le vrai moteur (`c6f41675f`), voiture à l'arrêt, ralentissement inventé | Vrai ralentissement, voiture qui roule, téléphone ; éteint tant que les ralentissements mesurés le sont |
| Version à côté de la 6.2 | Compilée | `f6dda66a3` | Compilation, manifeste relu | Réussis | Installation sur téléphone |

## Version d'essai

`VoltNav-6.3-essai-7.apk`, arm64, identifiant `fr.hexoria.volt.v63`, nom « VoltNav 6.3 ». Elle a ses propres réglages et ses propres cartes, et ne se met jamais à jour seule. Signée avec la clé d'essai : elle ne va pas sur Google Play. Jamais installée sur un téléphone à ce jour.

## Suites complètes

Sur le code réuni avec la 6.2 figée :

- `:libs:ev` : 2142 tests, aucun échec. `:libs:car` : 181 tests, aucun échec.
- `:app` : 1098 tests, aucun échec (30/12, avec la suite demandée ce jour-là).
- Contrôles de style et d'analyse de `:app` et `:libs:ev` : réussis.
- Contrôle Lint complet : échoue sur une vingtaine d'erreurs déjà présentes dans la 6.2 ; la seule due à la 6.3 est corrigée, Lint pas relancé.
- GitHub : [PR 413](https://github.com/GuillaumeDavid23/volt/pull/413), brouillon vers `claude/voltnav-63-intelligence`.

## Émulateur

Premier passage, `473ffe1ee`, [exécution 52640082252](https://github.com/GuillaumeDavid23/volt/actions/runs/52640082252), comparé à la 6.2 figée sur les mêmes machines.

- Réussis : démarrage, mise à niveau, calcul des itinéraires (pas plus lent que la 6.2), parcours du planificateur.
- Trois trajets entiers en échec, réussis en 6.2 : sans prix connu, la feuille montrait un seul itinéraire et annonçait un gain par rapport à une route non proposée. Corrigé par la carte « Sans péage », testé sur ordinateur, à rejouer.
- Trajet électrique : 15 pauses de plus d'une seconde, la plus longue de 6,0 s, contre 6 et 1,6 s en 6.2, juste après la fin de la préparation. Cause non trouvée. Les études passent en tâche de fond du système et `VoltFreezeLog` (versions d'essai seulement) écrit dans le journal ce que fait l'écran pendant une pause : à lire au prochain passage.
- En échec aussi en 6.2 : texte de la fiche d'une borne (`screens 1`) et temps de recharge (`screens 2`).
- `scenarios` : trajet électrique, jour et nuit et redémarrage comme en 6.2 ; les étapes « hybride rechargeable » et « coût en essence » sont en échec sur le parcours lui-même (bouton hors de l'écran, feuille repliée par le défilement), adaptées.
- `route.yaml` attendait la distance de l'autre itinéraire : la 6.3 conseille ici la route sans péage. Parcours adapté.
- `interruptions` : tout passe sauf une ligne de la recherche en ligne, déjà en échec en 6.2.
- `trip/start.yaml` choisit maintenant un autre itinéraire dans les cartes. `scenarios/toll.yaml` cherche encore l'ancienne liste : à reprendre.

Deuxième passage, `d37ad1955`, [exécution 52649291634](https://github.com/GuillaumeDavid23/volt/actions/runs/52649291634).

- Trois trajets entiers (électrique, essence, sans véhicule) réussis jusqu'à l'arrivée : autre itinéraire choisi, coupure du réseau, application tuée puis reprise, sortie manquée, aucune fermeture.
- Pauses de plus d'une seconde : électrique 13, la plus longue 2,1 s ; essence 6, 1,2 s ; sans véhicule 8, 1,7 s. La 6.2 en électrique : 6, 1,6 s.
- Cause des pauses lue dans le journal : à chaque avancée de la recherche des autres itinéraires, toute la feuille était redessinée, deux fois. Ce défaut existe aussi en 6.2. Corrigé après ce passage dans `5755e5b80`, testé sur ordinateur, confirmé au troisième passage.
- `scenarios` : trajet électrique et redémarrage du téléphone réussis, coût en essence réussi. En échec comme en 6.2 : carburant restant après 20 km, fin du trajet en essence, une carte blanche au passage à la nuit.
- Hybride rechargeable : les litres et la batterie sont justes, mais le parcours cherchait la question du carburant restant sans ouvrir « Détails », où la 6.3 la range. Parcours adapté, à rejouer.
- `screens 2` : attente trop courte du parcours de recharge, allongée. `screens 1` et `interruptions` : seuls les échecs déjà vus en 6.2 restent.

Troisième passage, `5755e5b80` (le code de la version d'essai 3), [exécution 52655773948](https://github.com/GuillaumeDavid23/volt/actions/runs/52655773948).

- Trois trajets entiers réussis de nouveau. Tests de l'application, interruptions, mise à niveau, itinéraires et parcours de recharge (`screens 2`) réussis.
- Correction des pauses confirmée : le journal du trajet électrique ne montre plus aucune pause venant du dessin de la feuille.
- Il reste 11 pauses de plus d'une seconde en électrique, la plus longue de 2,1 s (3 en essence, 8 sans véhicule). Le journal montre surtout les lancements de l'application, la recherche et le dessin de l'écran par le système. La 6.2 en avait 6 en électrique, au plus 1,6 s : l'écart n'est pas entièrement expliqué.
- « Carburant restant après 20 km » : l'essai avançait plus vite que la vitesse annoncée au téléphone, et l'application compte d'après cette vitesse. Essai refait à vitesse réelle, à rejouer, comme l'hybride rechargeable.
- Restent en échec comme en 6.2 : la fiche d'une borne dans la recherche (`screens 1`), une capture de carte blanche sur 12 au passage du jour à la nuit.

Quatrième passage, `4a6427499` (le code de l'AAB 30523205 et de la version d'essai 4), [exécution 52719947713](https://github.com/GuillaumeDavid23/volt/actions/runs/52719947713).

- Trois trajets entiers réussis. Pauses de plus d'une seconde : électrique 12, la plus longue 1,9 s ; essence 8, 2,5 s.
- `scenarios` : hybride et hybride rechargeable réussis en entier, comme le trajet électrique, le passage à la nuit et le redémarrage du téléphone. En essence, tout est réussi jusqu'à la dernière étape, le carburant après 20 km à vitesse réelle : l'essai a été arrêté par sa limite de 60 minutes, portée à 80.
- En échec comme en 6.2 : la fiche d'une borne dans la recherche, la ligne de la recherche en ligne.

Cinquième passage, `3cff6b44e` (le code de la version d'essai 5), [exécution 52727129681](https://github.com/GuillaumeDavid23/volt/actions/runs/52727129681).

- Trajets entiers en essence et sans véhicule réussis ; pauses de plus d'une seconde : 10, la plus longue 1,4 s, et 12, 2,5 s. Interruptions, itinéraires, recharge, mise à niveau et parcours du planificateur réussis.
- La carte montre la lettre et la durée totale de l'itinéraire B. Quand un troisième itinéraire est loin au sud, la bulle de A était cachée par celle de B : corrigé ensuite.
- Le changement d'itinéraire en roulant n'est pas joué par ces essais : il demande des ralentissements mesurés.

Sixième passage, `55f25239e` (le code de la version d'essai 6), [exécution 52739537778](https://github.com/GuillaumeDavid23/volt/actions/runs/52739537778).

- Trois trajets entiers réussis, interruptions, itinéraires, recharge et mise à niveau aussi. Les bulles de A et de B se lisent toutes les deux.
- Essence à vitesse réelle : 20 litres au départ, 19 après 12 km, comme attendu (capture). L'essai est pourtant rouge : il cherchait ce chiffre à un seul des deux endroits possibles. Parcours corrigé, pas rejoué.
- En échec comme en 6.2 : la fiche d'une borne dans la recherche.

Septième passage, `901cf9b43`, [exécution 52865494478](https://github.com/GuillaumeDavid23/volt/actions/runs/52865494478), puis huitième, `c6f41675f`, [exécution 52876854326](https://github.com/GuillaumeDavid23/volt/actions/runs/52876854326).

- Huitième passage : trois trajets entiers réussis. Pauses de plus d'une seconde, comptées pour VoltNav seule : électrique 2, la plus longue 1,1 s ; essence 5, 2,0 s ; sans véhicule 4, 1,3 s.
- « Autre itinéraire » joué pour la première fois avec le vrai moteur : « Garder » laisse la route et la question ne revient pas ; « Changer » donne l'autre route en 3 s et le guidage continue.
- Carburant restant après 12 km à vitesse réelle, hybrides, redémarrage du téléphone, itinéraires, recharge, mise à niveau : réussis.
- Au septième, le trajet électrique était rouge : la voiture simulée sautait 600 m par-dessus une borne jamais atteinte. Essai corrigé, réussi au huitième.
- Restent rouges, sans faute trouvée dans l'application : une carte blanche sur 24 captures au passage de la nuit au jour (comme en 6.2) ; la fiche de borne dans la recherche (l'essai attendait un titre qui n'existe plus) ; la recherche en ligne (l'essai s'arrêtait avant la fin de la liste). Ces deux essais sont corrigés, pas rejoués.

## Relecture de la nuit du 30 au 31/12

Tout le code ajouté par la 6.3 a été relu. Défauts trouvés et corrigés, testés sur ordinateur :

- Trajet électrique : changer le prix de l'électricité dans « Détails » ne refaisait pas le calcul (en 6.2 aussi). `VoltTripRepairTest`.
- Recherche : les noms de la liste étaient comparés de façon très lente, d'où une pause de l'écran. `SearchDedupFoldTest`.
- « X € de plus » était dit comme certain alors que le prix de l'énergie était estimé : « environ » est ajouté. `TripAdvisorAnyRoutesTest`, qui vérifie aussi les phrases et les écarts annoncés sur 30 000 jeux d'itinéraires tirés au hasard.
- Voiture à carburant : le coût ne suivait pas la météo de l'heure de départ choisie. `VoltSmartPlannerTest`.
- Les études de vitesse et de recharge n'étaient plus demandées si les données du trajet manquaient au premier essai.
- Le compteur de pauses des essais comptait aussi celles des applications d'Android : au sixième passage, 8 des 12 pauses étaient celles de VoltNav.

Nouvel essai sur émulateur, `scenarios/reroute.sh` : un ralentissement inventé est posé sur la route suivie, « Garder » puis « Changer » sont joués avec le vrai moteur en guidage.

## Optimisations du calcul (PR 416), 31/12

Moteur `36f03560d`, application `06024796b`, correction de style `32efecf63`, comparés à `ab6ed9c33`. **Mêmes résultats partout, gain de temps non visible.** Les mesures sont dans [BENCHMARK_PLANIFICATEUR.md](BENCHMARK_PLANIFICATEUR.md#optimisations-de-la-pr-416).

- Ordinateur : `:libs:ev` 2146 tests, aucun échec ; tests de l'application et 37 suites C++ réussis ; styles et analyse réussis après `32efecf63` (la PR dépassait la limite de complexité de `detekt`, ce qui arrêtait ses tests).
- Émulateur, `06024796b`, [exécution 52925960895](https://github.com/GuillaumeDavid23/volt/actions/runs/52925960895) : trois trajets entiers, écrans, itinéraires, interruptions, mise à niveau, hybrides, essence à vitesse réelle, « Garder » puis « Changer » de route réussis. Pauses de plus d'une seconde : électrique 4, la plus longue 2,5 s ; essence 1, 1,0 s ; sans véhicule 9, 2,5 s. La fiche de borne et la recherche en ligne, corrigées après le huitième passage, sont réussies.
- Seul rouge : une carte blanche sur 12 captures au passage de la nuit au jour, comme en 6.2.
- Tapotements rapides B, A, B puis A et l'inverse, avec recharge, avant et après l'optimisation ([exécution 52934813321](https://github.com/GuillaumeDavid23/volt/actions/runs/52934813321)) : la feuille montre toujours l'itinéraire touché en dernier, aucun résultat d'une autre variante. Sans météo, Abbeville-Boulogne et Paris-Lille : cartes, prix, réserves et arrêts identiques une fois stabilisés, détails et vitesses 110/120 compris. Avec une météo inventée, Abbeville-Boulogne identique, à 1 centime près dans une phrase (la prévision suit l'heure). Planificateur éteint : identiques.
- Pas comparé : Paris-Lille avec météo, la version d'avant n'avait pas fini de chercher ses autres itinéraires quand l'essai a lu l'écran. L'essai est donc rouge ; ses autres écarts viennent de cette recherche plus ou moins avancée à la première lecture, dans une version comme dans l'autre, et de la météo.
- Vu dans les deux versions, sans rapport avec la PR : le prix d'une carte peut changer d'environ 1 € quand on choisit son itinéraire, et un péage « inconnu » devient connu après le choix de l'autre itinéraire.
- Rien sur téléphone, dans Android Auto ou en voiture.

## Prix des cartes avec recharge, 31/12

Les deux écarts vus pendant la validation de la PR 416 venaient du péage, pas de l'énergie.

- Paris-Lille, péage « inconnu » : la voiture sort de l'A1 à Roye pour recharger et reprend l'autoroute à la même gare. Le calcul n'y voyait qu'un passage et ne trouvait aucun prix. Il compte maintenant Chamant-Roye puis Roye-Fresnes, 17,30 €, contre 18,90 € sans sortir. Le défaut existe aussi en 6.2.
- Abbeville-Boulogne, 1 € d'écart : par la borne, la voiture entre à Abbeville-Est (10,30 €) et non à Abbeville-Nord (9,30 €). Le premier prix est une estimation sans le détour. Il peut encore changer au premier choix de la carte, une fois la route construite par la borne ; ensuite la carte garde ce vrai prix quand le conducteur regarde un autre itinéraire.
- Vérifié sur ordinateur : `TollTariffFileTest` (deux trajets avec sortie et retour, tracés OSRM), `TollPricerTest`, `VoltTollsTest`. Pas rejoué sur émulateur. Absent de l'AAB 30524318 et de l'essai 7.

## Rendez-vous de l'agenda et AAB 30524922, 31/12

- Commit 78a0b2c3a, exécution 52966621456 : tests, bundle sans refus, écrans, itinéraires, interruptions, mise à niveau et trois trajets entiers réussis. Trajet électrique : 4 pauses de plus d'une seconde, la plus longue de 1,6 s.
- Scénarios : conduite, hybride, redémarrage, autre itinéraire et chauffe réussis. Passage nuit et jour en échec : 1 capture blanche sur 12 dans chaque sens, comme en 6.2.
- Agenda inventé, premier passage en échec : l'essai donnait toutes les autorisations au lancement et fermait mal la recherche. Rejoué seul sur la même application (exécution 52979244050).
- Rejeu : question d'Android, rendez-vous affichés, adresse complète ouverte en un appui et heure de départ pour arriver avant le rendez-vous vus sur les captures. Raccourci sur la carte puis recherche pour un lieu sans adresse : réussi. L'essai de l'adresse reste rouge sur sa dernière ligne : il attendait « Leaving », l'écran dit « Departure … to arrive before … ». Corrigé, pas rejoué.
- Jamais essayé sur téléphone, Android Auto ou voiture, ni avec un vrai agenda.

## Aires d'autoroute et préférences de recharge (PR 421 et 420), 31/12

- Ordinateur, les deux ensemble : 3079 tests Kotlin et Java, 210 tests Python, styles réussis ; 696 tests rejoués après la correction ci-dessous.
- Émulateur, `44b100b17`, exécution 53002963979 : trois trajets entiers réussis. Amiens-Le Havre dure moins de 2 h : rien n'est dit sans véhicule ni en thermique. En électrique, avec une recharge, une aire est dite.
- Lille-Paris, 130 km roulés plus vite que la réalité (exécution 53010476996) : quatre aires dites en thermique, trois en électrique, chacune une seule fois, à 10 km. La recharge n'est citée que pour la voiture électrique, le carburant que pour la thermique. Une aire de repos simple n'est montrée qu'à l'écran.
- Défaut trouvé et corrigé : changer le type de recharge depuis la préparation du trajet ne recalculait pas les arrêts. Rejoué (exécution 53012847375) : « Normale » demandée, la recharge passe d'une borne de 100 kW (15 min) à une borne de 22 kW (1 h 05).
- Reprise après coupure : premier passage en échec, l'essai appuyait sur « Démarrer » encore gris. Rejouée seule, réussie. Agenda, conduite, hybride, redémarrage, autre itinéraire et thermique réussis. Passage nuit et jour : une capture blanche sur 12 dans chaque sens, comme en 6.2.
- L'essai de l'écran des préférences a réussi ses contrôles, puis a échoué en quittant l'écran, une feuille restant ouverte. Corrigé dans l'essai, pas rejoué.
- Pas essayé sur émulateur : le choix des enseignes et celui des prises. Rien sur téléphone, Android Auto ou en voiture.
- Absent de l'AAB 30524922. Présent dans l'APK d'essai 9 (30525232).

## Lot du 01/01/2027

- Réunis : PR 422 (réglages simplifiés), 415 (« Position perdue » à temps), 332 (notification au premier téléchargement d'une carte), 423 (carte de la voiture sombre la nuit, vue dans la voiture simulée, exécution 53144010590 de cette PR).
- Trois défauts vus sur les captures de la fiche Google Play, corrigés : numéro de route deux fois dans l'instruction (`Volt_RoadNumberIsShownOnce`), un grand parc proposé cinq fois (`VoltPlaces_ALargeParkIsOneRow`), « 1 régions » (`VoltNearbyMapsTest`).
- Émulateur, `8037c2950`, [exécution 53151123445](https://github.com/GuillaumeDavid23/volt/actions/runs/53151123445) : trois trajets entiers, écrans, itinéraires, interruptions, mise à niveau, agenda, conduite, hybrides, redémarrage, essence, autre itinéraire et type de recharge réussis. Trajet électrique : 5 pauses de plus d'une seconde, la plus longue de 1,3 s.
- Seul échec, connu depuis la 6.2 : une carte blanche sur 12 captures au retour du jour.
- Les scénarios sont partagés entre deux machines, 44 et 56 minutes : ils tiennent dans la limite de GitHub.
- Ordinateur seulement pour les trois corrections, le choix des enseignes et celui des prises.
- Remis : essai 10 (30526445, `17e07e05a`, même application) et AAB 30526461, non signé, non publié. Ils remplacent l'essai 9 et l'AAB 30524922.

## Protocole d'essai sur téléphone

1. Installer « VoltNav 6.3 ». L'application 6.2 doit rester en place, avec ses réglages.
2. Télécharger la carte de deux départements, choisir un véhicule.
3. Préparer Paris-Rouen : deux ou trois cartes, la durée et le prix lisibles, « Démarrer » accessible sans défiler.
4. Glisser d'une carte à l'autre : la carte affichée, l'itinéraire et l'arrivée changent ensemble.
5. Passer d'Intelligent à Rapide puis Économique : la recommandation change, un choix fait à la main reste.
6. Ouvrir « Détails » : les coûts s'additionnent.
7. « Arriver avant » : l'heure de départ proposée tient compte des recharges.
8. Éteindre le planificateur : l'écran de la 6.2 revient.
9. Sur Android Auto : trois itinéraires au plus, le même choix que le téléphone.
