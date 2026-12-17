# Avancement de VoltNav

Généré par `docs/volt/status/status.py` depuis `PROJECT_STATUS.json` le 17/12/2026 16:14 (heure de Paris). Ne pas modifier à la main. Formules : `docs/volt/status/README.md`.

## Alpha 3 : étape 4/7, en cours : Vérifications finales sur le commit fusionné (CI complète + démarrage sur émulateur)

1. Rejeux émulateur de l'Alpha 3 terminés sans régression bloquante : **Validé** (6353e7ce : retrait d'une recharge, Royan 20 % (Recharger d'abord à …), Abbeville 20 % conformes ; avant : 96/50/100 %, reprise, trajet terminé, changement de destination)
2. Aucun bug bloquant ouvert : **Validé** (Dernier bloquant (retrait d'une recharge → plan impossible) corrigé en 4fbf9474 et rejoué conforme)
3. Procédure d'essai réel e-208 (avec et sans OBD2, S26 Ultra, Android Auto) : **Validé** (docs/volt/ALPHA3_TEST_PROTOCOL.md (branche Alpha 3, 90d0bb7d))
4. Non-régression vérifiée : Android Auto, OBD2, voix, réglages véhicules : **Non confirmé (une étape suivante est validée)** (Voix, OBD2, Garage, Android Auto : après les rejeux bloquants)
5. Travaux validés fusionnés (PR 43 → integration/alpha-3, « Ready to merge » vert) : **Validé** (PR 43 fusionnée dans integration/alpha-3 (d74475fd))
6. Vérifications finales sur le commit fusionné (CI complète + démarrage sur émulateur) : **En cours de traitement** (CI du commit fusionné : running (run 50083860801))
7. APK unique versionnée avec SHA-256 et changelog : **En attente d'une étape précédente**

Validation des chantiers de la version : Développement 26/27 · Intégration dans l'app 23/26 · Validation automatisée 20/25 · Validation sur émulateur 8/25 · Validation physique 0/21

Tests sur `6353e7ce` : 3 réussis, 0 échoués, 0 en cours ; 0 à rejouer, 5 jamais passés ; essais physiques restants 7/7 ; historique : 3 tests déjà réussis au moins une fois.

## Problèmes

- Retrait d'une recharge : plan impossible : Validé
- Licences Bison Futé Action B/C non signées : Reporté

## Ton intervention

### Indispensable maintenant (1)

- Installer l'APK finale de l'Alpha 3 et faire l'essai routier (après : APK unique versionnée avec SHA-256 et changelog)

### Possible en parallèle (3)

- Essayer Android Auto (DHU sur le PC ou en voiture)
- Essai OBD2 avec le Vgate iCar Pro sur la e-208
- Vérifier la recherche (FB-024) et la recherche vocale (FB-027) sur le S26

### Peut attendre une prochaine version (1)

- Décider des licences Bison Futé Action B/C

## Agents

- Livrer l'Alpha 3 pour les essais réels : Prochaine étape déclarée : non-régression (voix, OBD2 simulé, Garage, Android Auto) (actualisé le 17/12/2026 15:43)
- Préparer l'Alpha 4 : OBD2 et autonomie : Cadrage OBD2 et autonomie (validation automatique de l'énergie en 3 niveaux) (actualisé le 17/12/2026 15:40)
- Rendre le tableau de suivi lisible : Refonte du tableau de suivi (sans toucher à l'Alpha 3) (actualisé le 17/12/2026 15:56)

## Chantiers

| Chantier | Version | Développement | Intégration dans l'app | Validation automatisée | Validation sur émulateur | Validation physique | Actualisé |
|---|---|---|---|---|---|---|---|
| Alpha 2 stabilisée | Alpha 2 | 8/8 | 8/8 | 6/7 | 4/7 | 1/7 | 17/12/2026 16:14 |
| Alpha 3 : fiabilisation et planificateur | Alpha 3 | 9/9 | 9/9 | 9/9 | 2/9 | 0/9 | 17/12/2026 16:14 |
| Choix multicritère des bornes | Alpha 3 | 5/5 | 2/4 | 2/4 | 0/4 | 0/4 | 17/12/2026 16:14 |
| Reprise de trajet | Alpha 3 | 3/3 | 3/3 | 3/3 | 3/3 | 0/3 | 17/12/2026 16:14 |
| Tests Android et qualité | Alpha 3 | 4/5 | 4/5 | 3/4 | 3/4 | — | 17/12/2026 16:14 |
| Trafic (PR 50) | Alpha 4 | 3/3 | 2/2 | 2/2 | 0/2 | 0/2 | 17/12/2026 16:14 |
| OBD2 | Alpha 4 | 4/4 | 4/4 | 4/4 | — | 0/4 | 17/12/2026 16:14 |
| Android Auto | Alpha 3 | 3/3 | 3/3 | 1/3 | 0/3 | 0/3 | 17/12/2026 16:14 |
| Péages | Alpha 3 | 2/2 | 2/2 | 2/2 | 0/2 | 0/2 | 17/12/2026 16:14 |

Reporté : Comparer le profil Intelligent au standard sur 5 à 10 trajets avant d'en faire le défaut; Premier couloir calculé sans les cartes du trajet (743 km au lieu de 721 km vers Royan); Durée des calculs par les bornes : mesurer sur le S26 puis réduire; « Recharger d'abord à … » : distance par la route plutôt que ×1,35; Grilles des autres sociétés de péage ; noms des gares OSM sur 20 trajets; Gares en double dans le journal VoltTolls (cosmétique); Comparaison d'itinéraires et fiche de recharge sur Android Auto; Suggestion du véhicule par l'adaptateur ; confiance OBD2 d'après les relevés; Bison Futé et Predictive Traffic (PR 50); Smart Journey, pauses intelligentes; VoltNav Vehicle Intelligence; Trafic (PR 50) › Influence sur l'itinéraire; Android Auto › Coût et comparaison sur AA; Android Auto › Arrivée probable sur AA; Péages › Sanef et autres sociétés; Trafic (PR 50); OBD2
