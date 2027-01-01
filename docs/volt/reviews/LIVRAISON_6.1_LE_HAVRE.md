# Livraison 6.1 : scénario Le Havre

Rapport court. Chaque « OK » vient d'un émulateur, jamais d'un téléphone ni d'une voiture. Le Havre sert seulement de scénario d'essai.

## Version

| | |
| --- | --- |
| Commit final | 89521fcb (AAB) ; 54382b5e (APK de secours) |
| APK de secours | VoltNav-ALPHA61-54382b5e-arm64-secours-debug.apk, 30519892, SHA-256 d8bdc992…3f95, moteur optimisé |
| AAB | VoltNav-30519988-google-playtest-non-signe.aab, 2026.12.28-6, SHA-256 e231a59a…6943, non signé |
| Cartes | 261226, en service, téléchargeables sans compte |

## PR intégrées pour cette livraison

246, 258 à 267, 269 à 272, 274 à 280, 282 à 284, 287 à 293, 295 à 303, 305 et 310.

## Scénario Le Havre

| Étape | Téléphone, émulateur | Android Auto, DHU |
| --- | --- | --- |
| Installation neuve, premier lancement sans compte | OK, variante allégée R8 de 89521fcb ; mise à jour par-dessus la version précédente : OK, cartes gardées | sans objet |
| Téléchargement réel des cartes | OK, vrai serveur, sans compte, empreintes identiques (6b0437e0) | sans objet |
| Recherche : la ville, une adresse, la gare, un parking | ville et adresse exacte OK ; « gare le havre » montre d'abord des arrêts de tram, la gare arrive ensuite ; parking pas rejoué | pas joué |
| Itinéraires avec et sans péage | OK (439ee6ba) ; 12 s pour le premier avec le moteur optimisé | pas joué |
| Démarrage, première consigne vocale | consigne affichée ; pas écoutée | pas joué |
| Échangeurs, ronds-points, numéros de sortie, voies | sortie prise, vue 3D affichée avant deux sorties ; pas de contrôle de chaque carrefour | pas joué |
| Sortie manquée et nouveau calcul | OK, nouvelle consigne en 2 à 3 s une fois l'écart reconnu ; à mesurer sur téléphone | pas joué |
| Réseau coupé puis rétabli | OK | pas joué |
| Application fermée puis rouverte | OK, reprise du trajet | pas joué |
| Arrivée | OK, à 4 m | pas joué |
| Trajet retour | calculé seulement, pas conduit | pas joué |
| Véhicule thermique, puis électrique, sans OBD2 | OK, trois trajets automatiques entiers (thermique, électrique, sans véhicule), puis thermique et électrique refaits sur la variante allégée R8 de 89521fcb ; l'arrêt de recharge lui-même n'est pas joué | pas joué |
| Mémoire, blocages, plantages | aucun plantage ; 533 Mo au plus ; blocage le plus long 3,2 s sur émulateur | pas joué |

Aucun essai DHU cette nuit : le téléphone n'était pas branché. La voiture simulée utilisée en CI tourne sous Android Automotive, elle ne vaut pas un essai Android Auto.

## Défauts corrigés cette nuit

- Premier lancement : un seul bouton « Commencer », plus de mots techniques, aucun compte demandé.
- Choix du véhicule : la fenêtre ne se ferme plus quand le téléphone passe du jour à la nuit.
- Préparation : questions rapides une à la fois, jamais posées deux fois ; feuille ouverte allégée ; heure de départ gardée avec un trajet enregistré.
- Autre itinéraire choisi : le guidage suit bien celui qui est affiché.
- Estimation du niveau sans OBD2 : elle ne s'arrête plus après environ 50 km d'autoroute.
- Voiture laissée à la borne : le trajet reste en place quand le téléphone s'éloigne à pied.
- Fiche de la borne : nombre de prises rapides, prix indicatif, ville dans le nom.

## Limites restantes

- Reprise après une fermeture : toucher « Démarrer » pendant le calcul a relancé une fois le guidage sans la recharge prévue, avec un avertissement. Correction préparée dans la PR 309, hors de cette version.
- En guidage, les niveaux à la borne et à l'arrivée restent ceux prévus au départ, alors que le niveau actuel est recalculé.
- La fiche de la borne se ferme quand le téléphone passe du jour à la nuit.
- L'heure d'arrivée est optimiste sur autoroute : 2 h 13 annoncées pour Paris → Lille, contre 2 h 31 et 2 h 41 pour deux autres calculateurs. Le moteur compte 121 km/h sur une autoroute limitée à 130 et aucun temps aux carrefours ni aux péages.
- Aucun ralentissement de circulation n'est connu de l'application : l'heure d'arrivée n'en tient pas compte.
- Dans la voiture, l'image des sorties est fixe et n'apparaît que si les voies sont connues. Elle n'a jamais été vue sur un vrai écran de voiture.
- La voix intégrée est éteinte par défaut. Elle n'a été essayée que sur émulateur, jamais sur un téléphone, en voiture ou dans Android Auto.
- Péages chiffrés seulement pour une partie des autoroutes, « prix inconnu » ailleurs.

## Essais physiques encore nécessaires

Les neuf étapes de [ESSAI_PHYSIQUE_6.1.md](../ESSAI_PHYSIQUE_6.1.md). Un essai sur DHU n'est pas un essai dans une voiture.

## Verdict pour une personne qui découvre VoltNav

Utilisable pour un premier essai accompagné : le parcours complet passe sur émulateur, sans plantage. Il faut encore un vrai téléphone, Android Auto et la voiture avant d'y faire confiance seul.
