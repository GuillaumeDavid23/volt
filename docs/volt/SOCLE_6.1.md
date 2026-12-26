# Socle 6.1 : état de l'architecture et plan de consolidation

Établi le 25/12/2026 sur la candidate. La 6.1 n'est **pas encore** une base stable : la liste de ce qui manque est au §4. Méthode de travail ensuite : [METHODE.md](METHODE.md).

## 1. Ce que montre le code

Le projet compte 24 modules (`tools/volt/modules.json`). Les liens sont calculés depuis le code, pas estimés.

Ce qui est sain :

- Les calculs (énergie, recharge, trajet, OBD2, alertes) sont en Kotlin pur dans `android/libs/ev`, sans Android, et se testent seuls.
- Le moteur, les serveurs, le site et l'iPhone ne dépendent d'aucun module de l'application.
- Android Auto se sert des autres modules, mais un seul module se sert d'Android Auto.
- L'OBD2 reste en lecture seule derrière une liste unique de commandes.

Ce qui est fragile :

| Constat | Risque | Décision |
|---|---|---|
| 50 paires de modules dépendent l'une de l'autre dans les deux sens | une modification locale oblige à tout revérifier | ne plus en ajouter (contrôle de la CI), en retirer au fil des chantiers |
| `vehicle` et `ui` servent à 16 modules, `trip` à 13 | ce sont les fichiers où une erreur coûte le plus cher | leurs fichiers centraux gagnent des tests avant toute modification |
| `VoltVehicle` (55 fichiers s'en servent) et `VoltGarage` (52) sont des objets globaux modifiables | un état oublié change le résultat ailleurs | garder, passer la valeur lue en paramètre dans le code nouveau |
| `VoltSetup` (919 lignes), `VoltTripPrep` (833) et `VoltTripResume` (688) mêlent écran, règles et moteur | défauts de reprise et de préparation, déjà rencontrés | sortir les règles vers `libs/ev` à chaque correction, sans réécriture |
| Deux lecteurs JSON maison portent le même nom, l'un rangé dans la voix | le paquet de la voix sert à sept domaines sans rapport ; un défaut corrigé dans un seul des deux | fait : un seul lecteur, qui signale un fichier coupé comme les autres défauts |
| Le format des enregistrements de télémétrie est écrit à trois endroits | 37 champs envoyés n'étaient pas décrits | corrigé, et un test refuse désormais tout écart |

Pas de découpage en nouveaux modules Gradle : le gain serait faible et tous les fils seraient bloqués pendant le déplacement.

## 2. Ce qui protégeait déjà, ce qui manquait

| Domaine | Protégé par | Manquait | État |
|---|---|---|---|
| Moteur C++ (itinéraires, recherche, cartes) | 32 suites de tests | aucune ne tournait en CI | ajouté à la CI |
| Serveurs et outils | 22 fichiers de tests Python | aucun ou presque ne tournait en CI | ajouté à la CI |
| Candidate | contrôles de chaque PR | rien ne vérifiait le résultat des fusions | contrôle complet après fusion |
| Testeurs, télémétrie | vrai serveur des testeurs | rien pour la télémétrie | test avec le vrai serveur |
| Énergie | cinq trajets enregistrés, rejoués | trajets essence, diesel et hybrides réels | dépend d'essais réels |
| OBD2 | journaux réels rejoués, pertes de lien simulées | autres voitures que la e-208 | dépend d'essais réels |
| Guidage | recalcul sur émulateur | GPS perdu, réseau perdu, application tuée en route | vérifiés sur émulateur : position perdue puis revenue, réseau coupé, trajet repris (run 51860156279) |
| Version Google Play | contrôle du fichier à la main | jamais construite en CI | tâche ajoutée |
| Mise à jour | données gardées depuis les APK en service | formats de fichiers des anciennes versions | 18 formats écrits par la 6.1 relus à chaque test (`SavedDataTest`) |
| Paquets d'adresses et de lieux | tests du moteur sur des tables recopiées à la main | rien ne reliait le générateur, le moteur et l'application | `pack_contract_test.py` ; un paquet d'adresses 6.1 reste relu par le moteur ; et un exemple de chaque paquet de lieux |
| Cartes déjà téléchargées | mise à jour et retour arrière de la liste des cartes (tests du stockage) | rien ne protégeait le numéro des types, commun à toutes les cartes | `map_types_test.py` ; les cartes VoltNav en service sont à ouvrir pendant la campagne sur PC |
| Écrans | 28 écrans en clair et en sombre, produits sans être comparés | comparaison automatique | après la fin des changements d'écrans |
| Performances | délais du démarrage sur émulateur | taille, plafonds, mesures sur téléphone | plafonds en CI ; téléphone à la campagne |

## 3. Plan commun

Ordre choisi pour ne bloquer aucun fil. Chaque ligne a un seul responsable.

| Étape | Qui | Fini quand |
|---|---|---|
| 1. Contrôles de la candidate : C++, serveurs, trajets, bundle | Régressions | la PR est verte et fusionnée |
| 2. « Ready to merge » obligatoire sur la candidate | Régressions, avec le fil Application | une PR rouge ne peut plus être fusionnée |
| 3. Fin des développements de la 6.1, chacun avec son test | tous les fils | `cahier.py` ne compte plus rien « en développement » |
| 4. Fin des changements d'écrans | fil 6.1 | annonce du fil 6.1 |
| 5. Captures de référence et comparaison | Régressions | une différence visible fait échouer la CI |
| 6. Un seul lecteur JSON (fait) ; liens à double sens retirés là où un fichier est mal rangé | Régressions | tests identiques avant et après |
| 7. Gel de la candidate, campagne complète sur émulateur | Application | rapport par demande du cahier |
| 8. Correction des seules régressions, contre-expertise interne | fils concernés | aucun défaut bloquant ouvert |
| 9. APK et bundle depuis le commit gelé | Application | `play_bundle.py` accepte le fichier signé |
| 10. Essai physique regroupé | Guillaume | téléphone, voiture, Android Auto, OBD2 |
| 11. Référence et étiquette | Régressions, Application | `reference.py check 6.1 --stable` passe |

Entre 7 et 11, seules les corrections de défauts entrent dans la candidate.

## 4. Ce qui manque pour dire « stable »

La liste exacte est donnée par `reference.py check 6.1`. Aujourd'hui, il manque la candidate gelée et toutes les preuves faites dessus. Aucune partie de la 6.1 n'a été vue sur un vrai téléphone, dans une voiture ou dans Android Auto.

Ce qui ne retarde pas la livraison : retirer tous les liens à double sens, atteindre un taux de couverture, tester des voitures que nous n'avons pas. Ces points vont dans les limites connues de la référence.
