# Alpha 6.1 : plan (23/12/2026)

Branche de préparation : `claude/project-thread-hh8m24`, partie de `claude/project-thread-gm7j0x` (`4c8e3505`) et de la PR 108.
Elle ne retourne vers l'intégration qu'une fois l'Alpha 6 acceptée par Guillaume. L'Alpha 6 reste ainsi reconstructible.

## 1. Ce que la 6.1 promet

> Ouvrir l'app, comprendre en trois écrans, partir en deux gestes, conduire avec une carte belle et calme, croire le chiffre
> affiché.

Pas de nouvelle grande fonction. Chaque lot retire au moins autant qu'il ajoute.

## 2. Lots

| Lot | Contenu | Fil | Attend | État |
|---|---|---|---|---|
| 0 | Alpha 6 acceptée : recherche, cadrage, reprise vus sur le S26 | Application | essai de Guillaume | en cours ailleurs |
| 1 | Premier démarrage en trois écrans ; véhicule lisible ; couleur d'alerte juste | ce fil | relecture Testeurs | **codé, tests d'ordinateur** |
| 2 | Système de design : couleurs, textes, boutons, feuilles, accueil, garage, réglages | ce fil | lot 0 | maquettes |
| 3 | Préparation, comparaison et guidage allégés ; paysage | ce fil + Carte | lot 0, car mêmes fichiers que la PR 106 | maquettes |
| 4 | Recherche et fiches : un seul champ, une seule liste, liste stable | Places + ce fil | lot 0 | maquette |
| 5 | Testeurs, confidentialité, textes courts | Testeurs + ce fil | service local pour les textes, les erreurs et la suppression ; service ouvert pour la validation | à écrire |
| 6 | Android Auto : session DHU, puis corrections | Android Auto | lot 0 | à faire |
| 7 | Carte premium : départ, tracé, réglage de la caméra ; bâtiments et horizon reportés | Carte | mesure de fluidité de l'Alpha 6 | cahier dans [design](ALPHA61_DESIGN.md) §7 |
| 8 | Fiabilité : tests C++ en intégration continue, base de lint, code sans usage | Application + ce fil | accord CI | à faire |
| 9 | Essais, corrections, proposition de version | tous | lots 1 à 8 | [essais](ALPHA61_TEST_PLAN.md) |

**Ordre, revu après la contre-expertise du 23/12.** D'abord ce qui se voit à chaque trajet :

1. liste de recherche stable (lot 4) ;
2. trajet entier visible du premier coup et panneau compact (lot 3) ;
3. une seule transition de départ, puis un tracé lisible de jour et de nuit, contrastes vérifiés avec le trafic (lot 7) ;
4. couleurs, textes et composants sur ces mêmes écrans (lot 2) ;
5. Android Auto (lot 6), puis essais (lot 9).

En parallèle, sans attendre l'ouverture du service : textes, erreurs et suppression du lot 5, essayés sur un service local.
Le lot 8 avance dès qu'un fil est libre. **Reportés** tant que la stabilité sur S26 n'est pas mesurée : horizon (brume),
relief des bâtiments, personnalisation du véhicule. On ne retire jamais le lot 6 ni le lot 9.

## 3. Lot 1 en détail

```
Icône de l'app → écran de lancement → 1. Bienvenue → 2. Véhicule → 3. Cartes → carte
                                        └ invitation → inscription → retour au 2
```

- **Bienvenue** : une phrase, « Continuer sans compte », « J'ai une invitation de testeur ». Rien n'est envoyé.
- **Véhicule** : choisir ou plus tard. **Cartes** : la position n'est demandée qu'au bouton « Trouver mes cartes ». Refusée,
  la liste des régions prend le relais.
- Trois appuis suffisent pour voir la carte. Fermer l'app garde l'étape. Une étape déjà remplie n'apparaît pas.
- « Assistant terminé » ne veut pas dire « cartes prêtes » : la carte s'ouvre pendant le téléchargement, et un lot incomplet
  reste à un appui sur l'accueil (« Vos cartes, À terminer »). Une carte d'une autre région ne compte pas quand la position
  est connue, ni quand elle est inconnue : l’écran le dit et « Continuer » suffit. Des cartes prêtes dont la recherche détaillée
  est bloquée gardent le raccourci (« Recherche à compléter »).
- Même suite après l'inscription, qu'elle vienne d'un lien ou de l'accueil : véhicule, cartes, carte.
- Jamais pendant un trajet ou une reprise. Un lien d'invitation ou un lieu partagé ouvre directement son écran.
- Les règles sont dans `libs/ev` (`FirstRun`), donc réutilisables sur iPhone.
- Remplace les fenêtres `VoltVehicleWelcome` et `VoltTesterWelcome`.

## 4. Simplifications proposées

| Proposition | Pourquoi | Accord |
|---|---|---|
| Voiture par défaut ; marche, transports, vélo et règle dans « Options » | VoltNav se conduit ; ces modes prennent la première ligne | Guillaume |
| Masquer le complément de recherche en ligne | aucun service derrière | non |
| Regrouper les interrupteurs expérimentaux dans « Essais » | évite un réglage risqué en passant | non |
| Retirer ou brancher le code sans usage ([audit](ALPHA61_AUDIT.md) §6) | il fait croire à des fonctions livrées | non, un retrait par commit |
| Une seule recherche d'arrêt pendant le guidage à la place de la barre de lieux permanente | dégage la carte | non |
| Pas de nouvelle 3D lourde | chaleur et lecture | non |

## 5. Critères d'acceptation

| Sujet | Critère |
|---|---|
| Premier démarrage | carte visible en moins de 60 s et 3 appuis, hors téléchargement, par une personne qui ne connaît pas l'app ; temps jusqu'à « prêt hors ligne » mesuré à part |
| Inscription | terminée par Guillaume sur son S26, puis par un proche non technique sans aide |
| Recherche | sur S26, premier résultat p95 ≤ 700 ms ; liste stable p95 ≤ 1 500 ms ; aucune ligne qui bouge sous le doigt |
| Pertinence | corpus gelés sans baisse ; un nouveau corpus, jamais vu pendant le réglage |
| Départ | itinéraire affiché puis guidage en 2 appuis depuis un résultat |
| Panneaux | repliés, 20 % de la hauteur au plus à 100 % de taille de texte, 30 % à 200 % |
| Carte | sur S26, 30 min de suivi au palier normal : 95 % des images dans le budget de 60 images/s (16,7 ms), 99 % sous 33 ms, aucun saut visible ; part d'images hors budget et temps en palier dégradé notés |
| Énergie | arrivée à ± 3 points sur au moins 5 trajets de l'e-208, moyenne des écarts ≤ 2 ; toute estimation porte son origine |
| Reprise | app tuée en route : trajet repris en 1 appui |
| Android Auto | tous les parcours vus au DHU, puis en voiture ; aucune fenêtre bloquante |
| Accessibilité | rien de coupé à 200 % ; cibles ≥ 48 dp ; contraste ≥ 4,5:1 |
| Stabilité | 0 plantage et 0 blocage sur la campagne ; mise à niveau depuis l'Alpha 6 sans perte |

Les seuils de recherche et de carte sont des objectifs : seules des mesures d'ordinateur existent aujourd'hui. Ils seront
revus après la première mesure sur S26, et tout changement sera écrit ici.

## 6. Ce qui demande l'accord de Guillaume

1. Ouvrir le service testeurs, une fois la seconde APK prête : sans cela l'inscription ne peut pas être validée.
2. Créer la clé de signature définitive avant toute remise à un proche.
3. Remplacer « Votre GPS électrique ». Proposition : « Le GPS qui connaît votre voiture ». Codée dans un commit isolé, à confirmer.
4. Ranger marche, transports, vélo et règle dans « Options ». Codé dans un commit isolé, à confirmer.
5. Ajouter les tests C++ à l'intégration continue (dépôt public : exécuteurs standard gratuits ; le coût est l'attente, d'où un lancement seulement quand `libs/` change).
6. Fermer les PR 59 et 71, entièrement contenues ailleurs.
7. Toute fusion vers `main`, publication ou invitation.

Aucun de ces points ne bloque les lots 2 à 4 et 7.
