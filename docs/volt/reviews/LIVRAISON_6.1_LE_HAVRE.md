# Livraison 6.1 : scénario Le Havre

Rapport court. « À remplir » veut dire que la preuve n'est pas encore arrivée : rien n'est supposé. Le Havre sert seulement de scénario d'essai.

## Version

| | |
| --- | --- |
| Commit final | à remplir |
| APK | à remplir (nom, version, SHA-256, variante) |
| AAB | à remplir (nom, version, SHA-256, signature) |
| Cartes | 261226, en service, téléchargeables sans compte |

## PR intégrées pour cette livraison

246, 258 à 267, 269, 270, 272, 274, 275, 277 et 279 ; à remplir pour la suite.

## Scénario Le Havre

| Étape | Téléphone, émulateur | Android Auto, DHU |
| --- | --- | --- |
| Installation neuve, premier lancement sans compte | à remplir | sans objet |
| Téléchargement réel des cartes | à remplir | sans objet |
| Recherche : la ville, une adresse, la gare, un parking | à remplir | à remplir |
| Itinéraires avec et sans péage | à remplir | à remplir |
| Démarrage, première consigne vocale | à remplir | à remplir |
| Échangeurs, ronds-points, numéros de sortie, voies | à remplir | à remplir |
| Sortie manquée et nouveau calcul | à remplir | à remplir |
| Réseau coupé puis rétabli | à remplir | à remplir |
| Application fermée puis rouverte | à remplir | à remplir |
| Arrivée | à remplir | à remplir |
| Trajet retour | à remplir | à remplir |
| Véhicule thermique, puis électrique, sans OBD2 | à remplir | à remplir |
| Mémoire, blocages, plantages | à remplir | à remplir |

## Défauts corrigés cette nuit

- Premier lancement : un seul bouton « Commencer », plus de mots techniques, aucun compte demandé.
- Choix du véhicule : la fenêtre ne se ferme plus quand le téléphone passe du jour à la nuit.

## Limites restantes

- La recherche détaillée (toutes les adresses et tous les commerces) demande un accès ; sans lui, la recherche des cartes reste utilisable hors connexion. À remplir si cela change.
- L'heure d'arrivée est optimiste sur autoroute : 2 h 13 annoncées pour Paris → Lille, contre 2 h 31 et 2 h 41 pour deux autres calculateurs. Le moteur compte 121 km/h sur une autoroute limitée à 130 et aucun temps aux carrefours ni aux péages.
- Aucun ralentissement de circulation n'est connu de l'application : l'heure d'arrivée n'en tient pas compte.
- Dans la voiture, l'image des sorties est fixe et n'apparaît que si les voies sont connues. Elle n'a jamais été vue sur un vrai écran de voiture.
- Péages chiffrés seulement pour une partie des autoroutes, « prix inconnu » ailleurs.

## Essais physiques encore nécessaires

Les neuf étapes de [ESSAI_PHYSIQUE_6.1.md](../ESSAI_PHYSIQUE_6.1.md). Un essai sur DHU n'est pas un essai dans une voiture.

## Verdict pour une personne qui découvre VoltNav

À remplir, après le parcours complet sur une installation neuve.
