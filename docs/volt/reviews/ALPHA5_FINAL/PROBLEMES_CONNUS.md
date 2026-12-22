# Problèmes connus et éléments non vérifiés

## Problèmes connus (ouverts)

| # | Domaine | Problème | Gravité | Piste |
|---|---|---|---|---|
| 1 | Stabilité | Déclencheur exact du plantage natif du 20/12 non prouvé (le garde-fou évite l'abandon) | Haute tant que non revu en voiture | Garder `app_exit` et les rapports ; essai AA long ; l'animation fautive est maintenant décrite dans le journal (`fbbd4e98`) |
| 2 | Recherche | Objectifs de temps pas atteints au p95 (12 départements à froid, cloud) : première liste 139 ms (cible 100), premier résultat pertinent 445 ms (cible 300), liste stable 989 ms (cible 700) ; première frappe de la session 2,3 s ; plus de changements de tête d'une frappe à l'autre (305 contre 244 sur 717) | Haute pour l'échelle France | Index de préfixes des enseignes (schéma Places), cartes proches pour la 2e passe, mesure sur le S26 ([CONTRE_EXPERTISE.md](CONTRE_EXPERTISE.md) §1) |
| 3 | Recherche | Lecture « quoi + commune » : corrige Carrefour Roye, gare Angers, Leclerc Caen, Auchan Berck, Eu, Y, mais le corpus final indépendant perd 4 premiers rangs (288 → 284, top 5 322 → 325) | Moyenne | Analyse sur le corpus de diagnostic ; bloc isolé, peut être coupé ([CONTRE_EXPERTISE.md](CONTRE_EXPERTISE.md) §2) |
| 4 | Recherche | « Abeville » (faute seule) : Rue d'Abeville puis Abbeville ; doublons pack/carte d'un même lieu (« Château de Rambures ») ; données Places hors 80/62 absentes (seule la commune est proposée) | Faible | Faute seule sur une commune ; fusion des doublons pack/carte |
| 5 | Recherche | « WC » : toilettes sans nom, la liste ne montre que la commune | Faible | Afficher le type quand le nom manque (à vérifier à l'émulateur) |
| 6 | Android Auto | Pas de « Arrêter et garder la destination » (2 boutons max sur cet écran) | Faible | Autre modèle d'écran |
| 7 | Énergie | Conversion kWh → % plus basse batterie froide (37-40 contre 46 kWh/100 %) non modélisée ; crédit de vent prévu pris entier | Moyenne (hiver) | Protocole ≥ 30 km tiède/froid, puis apprentissage par température ([ENERGIE.md](ENERGIE.md)) |
| 8 | Planificateur | D1-D7 validés seulement sur Abbeville et Annecy (cartes réelles, cloud) ; les 5 anciens `ROUTE_FAILED` non rejoués | Haute pour valider l'Alpha 5 | `rejeu_planificateur.sh` sur le PC |
| 9 | Planificateur | D1 par accès réels jamais mesuré (seule l'APK l'appelle) | Moyenne | Journal « VoltNav access » pendant la campagne émulateur |
| 10 | OBD2 | Cause du désappairage forcé non tranchée (H1-H5) | Moyenne | Essai S26 |
| 11 | Signature | APK signées avec la clé debug publique héritée | Haute avant diffusion | Bascule K1 par version pont (décision de Guillaume) |
| 12 | Cartes | World/WorldCoasts encore Organic Maps ; cartes France 261220 en génération | Haute avant diffusion | Fil Maps |
| 13 | Lieux | Lieux DATAtourisme trouvés à 59 % ; sans AllThePlaces, 294 pins sur 1 077 bougent de plus de 50 m (profil commercial) | Moyenne | Fil Places |
| 14 | Données | Clé « données » pas encore créée, catalogue par défaut absent, rien hébergé sur le VPS | Bloquant pour les mises à jour de données, pas pour l'APK | Après la génération (accord du 20/12) |
| 15 | Tests | `search_integration_tests` : `ProcessorTest_SkipSuggestWithAddress` échoue, déjà avant la contre-expertise (sources de `e9590a88`) | Faible | Hérité d'un changement de recherche antérieur ; à corriger ou documenter |

## Éléments non vérifiés

- Aucun écran de l'Alpha 5 vu sur le S26 ni à l'émulateur. Captures Robolectric seulement pour l'accueil, le menu et
  les réglages ([ECRANS.md](ECRANS.md)).
- Attributions OpenStreetMap (couche ODbL des lieux) et La Poste dans l'app : présentes dans les packs, affichage à
  vérifier à l'émulateur.
- Bandeau « carte pas encore téléchargée » : compilé et testé côté moteur, jamais affiché sur un écran réel.
- Code natif Alpha 5 (index national, accès des bornes, garde-fou caméra, classement) : compilé et testé sur bureau
  Linux, **pas encore compilé par le NDK** (build complet au PC).
- Temps de calcul et mémoire sur le S26 (recherche à l'échelle France, planificateur avec D4/D7, accès des bornes).
- Rien en voiture : planificateur, énergie, arrêt du guidage, Android Auto, reconnexion OBD2.
