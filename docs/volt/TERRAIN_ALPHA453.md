# Essai terrain : Alpha 4.5.3 (précision énergétique)

Protocole court pour le S26 Ultra et la e-208. Les blocs OBD2, Android Auto et télémétrie de [`TERRAIN_ALPHA452.md`](TERRAIN_ALPHA452.md) restent valables et ne sont pas répétés ici : ce document porte sur ce que la 4.5.3 change.

- **APK** : `VoltNav-ALPHA453-<commit>-arm64.apk`, dossier projet `alpha45/integration/apk/` (versionCode, SHA-256 et commit dans `PROJECT_STATUS.md`).
- **Retour arrière** : `VoltNav-ALPHA452-4510f5c6-arm64.apk`. Son versionCode est plus petit : depuis un ordinateur, `adb install -r -d <apk>` (application de débogage, données conservées) ; sans ordinateur, il faudrait désinstaller (données perdues).
- **Ce qui est acquis** : développé et couvert par les tests JVM ; rejoué sur les trajets du 17 et du 19/12 (rapport [`reviews/PRECISION_ENERGIE_453.md`](reviews/PRECISION_ENERGIE_453.md)). **Rien n'est validé en voiture.**

## Une question avant l'essai

Chauffage : la e-208 de Guillaume **n'a pas de pompe à chaleur** (réponse du 20/12). Dans **Garage > Modifier**, régler « Chauffage de l'habitacle » sur **Sans pompe à chaleur** avant le premier trajet mesuré. Sans réponse (« Je ne sais pas »), la 4.5.3 prend la moyenne des deux cas ; l'écart est d'environ 0,5 à 1 point par trajet en hiver.

## A. Installation (5 min)

| # | Action | Attendu |
|---|---|---|
| A1 | Installer **par-dessus** la 4.5.2 | Mise à jour acceptée ; véhicule, boîtier, favoris conservés |
| A2 | Garage → la e-208 → Modifier | Nouvelle section « Consommation apprise sur vos trajets » : « Pas encore assez de trajets mesurés » (normal : le moteur a changé, l'apprentissage repart de zéro) |
| A3 | Télémétrie de test active (comme en 4.5.2) | — |

## B. Un trajet mesuré (à répéter : chaque trajet compte)

Conditions idéales : boîtier OBD2 connecté du départ à l'arrivée, au moins 20 km, navigation lancée jusqu'au bout.

| # | Action | À noter |
|---|---|---|
| B1 | Avant de partir : niveau du tableau de bord et niveau VoltNav | les deux niveaux |
| B2 | Lancer la navigation | arrivée annoncée (%) |
| B3 | Pendant le trajet : regarder l'arrivée de temps en temps | elle ne doit pas alterner entre deux chiffres ; noter tout saut de plus de 2 points |
| B4 | Conditions | chauffage (température réglée, désembuage ?), passagers, bagages, pluie, autoroute ou non |
| B5 | À l'arrivée : niveau du tableau de bord et niveau VoltNav | les deux niveaux |
| B6 | Arrêter la navigation (ou laisser la voiture garée 5 min : le trajet se clôt seul) | — |

Après 2 trajets d'au moins 20 km et 8 points chacun, Garage → Modifier affiche le nombre de tronçons, les km, l'écart au modèle et la confiance. **Réinitialiser l'apprentissage** n'est à utiliser qu'après un changement réel (pneus, batterie, façon de conduire) ou un trajet manifestement faux.

## C. Ce qui fera progresser la précision

- Des trajets **variés** : ville, route, voie rapide, autoroute ; froid et doux ; avec et sans pluie.
- Le boîtier connecté : la 4.5.3 lit tension et courant toutes les 2 s (20 s avant), ce qui permettra de recouper la capacité utile sur plusieurs trajets.
- Une dizaine de trajets mesurés avant de juger les objectifs (médiane sous 2 points, 90 % sous 4 points).

## D. Si quelque chose ne va pas

Capture d'écran (bouton latéral + volume bas), heure, et un mot dans la conversation. Ne jamais désappairer le boîtier.
