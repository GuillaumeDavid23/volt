# Problèmes connus et éléments non vérifiés

## Problèmes connus (ouverts)

| # | Domaine | Problème | Gravité | Piste |
|---|---|---|---|---|
| 1 | Stabilité | Déclencheur exact du plantage natif du 20/12 non prouvé (le garde-fou évite l'abandon) | Haute tant que non revu en voiture | Garder `app_exit` et les rapports ; essai AA long |
| 2 | Recherche | Temps de réponse loin des cibles dès 12 départements : premier résultat pertinent p95 > 1 s par requête, et ~4 s depuis sa touche en frappe continue (simulateur) ; les suggestions < 100 ms ne viennent que de l'affinage local | Haute pour l'échelle France | Index de préfixes 2-3 lettres (enseignes, communes, sigles), cartes proches pour les saisies courtes, mesure sur le S26 ([BANCS.md](BANCS.md)) |
| 3 | Recherche | « Carrefour Roye » à 90 km : le Carrefour Contact d'Amiens passe devant celui de Roye (son ancien nom « Royal Market » ressemble à « roye ») | Moyenne | Un mot qui est une commune ne doit pas valoir par ressemblance |
| 4 | Recherche | « gare Angers » : Station Hangest en tête ; « Leclerc Caen » : Leclerc Jouet (Ifs) en tête ; « Auchan Berck » : Billy-Berclau en tête (Berck 3e) ; « Abeville » : Rue d'Abeville puis Abbeville | Moyenne | Mêmes règles de commune ; données Places hors 80/62 absentes |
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
