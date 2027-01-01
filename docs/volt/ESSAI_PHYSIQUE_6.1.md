# VoltNav 6.1 : essai physique

Neuf étapes, une seule fois : environ 20 minutes sur le téléphone, puis une sortie en voiture avec une recharge. Tout ce qui peut être rejoué par un test ou un émulateur a été retiré de ce parcours. **Ne pas commencer avant d'avoir reçu la version annoncée pour cet essai.**

Ne jamais écrire ici, ni dans une PR, le lieu, le jour ou l'heure d'un trajet. Les résultats se donnent dans la conversation privée.

## Comment noter

Répondre par l'étape et un mot : « T1 oui », « V2 non, la carte reste noire ». Une capture suffit pour un défaut. Rien à écrire quand tout va bien : les temps de calcul, la fluidité et l'énergie sont lus dans le journal de l'application.

**Arrêter l'essai et prévenir** si l'application se ferme seule, si le guidage envoie vers un endroit dangereux ou interdit, ou si des données ont disparu.

En roulant, c'est le passager qui regarde. Seul : ne rien toucher avant l'arrêt.

## Téléphone, à la maison (20 min)

| Étape | Faire | Réussi si | Points |
| --- | --- | --- | --- |
| **T0** Installer, 2 min | Installer par-dessus la version actuelle, sans désinstaller, puis ouvrir | véhicule, lieux, cartes et boîtier OBD2 toujours là ; aucune nouvelle inscription | 25.15, 25.16, 32.7 |
| **T1** Regarder, 5 min | Carte d'une ville en 3D : incliner, tourner, zoomer une minute. Passer en nuit et recommencer. Ouvrir le menu, « Mes véhicules » et « Mes trajets » | mouvement fluide, rien d'illisible, aucun écran qui paraît ancien. Un seul avis : ce qui te plaît, ce qui manque | 15.1, 15.2, 15.7, 15.8, 15.24, 15.25, 16.1 à 16.3, 17.20, 17.23, 20.15, 25.10, 32.27, 32.28 |
| **T2** Chercher, 3 min | Trois recherches : une adresse avec son numéro, un commerce, une commune avec une faute | le bon résultat apparaît vite et la liste ne bouge pas sous le doigt | 12.1, 12.28 |
| **T3** Préparer, 5 min | Un trajet de plus de 400 km avec 60 % de batterie | tout le trajet est visible à l'écran, les arrêts paraissent logiques, l'attente est acceptable | 1.2, 1.14, 19.1, 19.2 |
| **T4** Écouter, 1 min | L'exemple de voix, dans les réglages de la voix | prononciation et phrases naturelles | 22.4, 22.6, 22.7 |

## Voiture à l'arrêt (15 min)

Boîtier Vgate branché et déjà appairé. Ne jamais le dissocier. Contact mis, frein serré.

| Étape | Faire | Réussi si | Points |
| --- | --- | --- | --- |
| **V1** Boîtier | Ouvrir l'écran Véhicule. Couper le contact deux minutes, le remettre | « Connecté » sans rien toucher, deux fois. Le niveau de batterie est celui de la voiture, à 1 point près | 5.9, 6.3 à 6.8, 6.10 à 6.12, 32.21 |
| **V2** Android Auto | Brancher, ouvrir VoltNav, dicter une destination au micro, ouvrir l'itinéraire et ses recharges. Débrancher, rebrancher | la phrase est comprise, la carte est lisible, les arrêts et le niveau d'arrivée sont ceux du téléphone, VoltNav revient après le branchement | 21.1, 21.3 à 21.7, 21.9 à 21.12, 21.15, 21.16, 32.32 |

Si V1 échoue : toucher « Reconnecter le boîtier », puis faire une capture de l'écran Véhicule. Le détail est dans [OBD2_RECONNECT_TEST_S26.md](OBD2_RECONNECT_TEST_S26.md).

## Un trajet et une recharge

Un trajet connu d'au moins 20 km, avec une ville et une voie rapide si possible, qui passe par une borne. Boîtier et Android Auto branchés, radio allumée.

| Étape | Faire | Réussi si | Points |
| --- | --- | --- | --- |
| **V3** Rouler | Suivre le guidage. Pendant cinq minutes, le passager laisse le téléphone sur une autre application | quatre réponses à l'arrivée : la route était-elle naturelle ? la carte suivait-elle sans à-coups ? la voix parlait-elle au bon moment, puis la radio revenait-elle ? le niveau d'arrivée était-il juste ? | 1.1, 1.4 à 1.7, 1.10, 4.2, 4.3, 4.6, 4.8, 4.9, 4.13, 4.17, 6.13, 15.21 à 15.23, 19.6 à 19.8, 22.8, 22.10, 23.3, 32.31 |
| **V4** Recharger | Brancher, laisser VoltNav, débrancher, confirmer le niveau, repartir | le même trajet reprend une seule fois ; la durée annoncée est proche de la vraie | 7.4, 7.5, 7.19, 20.12 |

Une erreur de route pendant V3 est utile : le recalcul est noté tout seul. Ne pas en provoquer une.

## Ce que cet essai ne prouve pas

- Essence, diesel et hybrides : aucun vrai véhicule n'est disponible. Un proche qui en possède un peut faire V3 avec sa voiture, sans boîtier.
- Le plantage vu une fois en roulant avec l'Alpha 5 (O9) : un trajet sans plantage rassure, il ne le prouve pas corrigé.
- Un seul trajet ne suffit pas à dire l'estimation d'énergie fiable. Il s'ajoute aux trajets déjà rejoués à chaque version.

## Résultats

| Étape | Version | Résultat |
| --- | --- | --- |
| T0 à T4 | à venir | pas commencé |
| V1 et V2 | à venir | pas commencé |
| V3 et V4 | à venir | pas commencé |
