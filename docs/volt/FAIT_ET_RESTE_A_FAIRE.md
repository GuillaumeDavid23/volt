# VoltNav 6.3 : fait et reste à faire

Mise à jour : 01/01/2027. Une page à lire d'un coup d'œil ; le détail et les preuves sont dans les documents cités.

**Rien de la 6.3 n'a encore été vu sur un téléphone, dans Android Auto ou en voiture.** « Émulateur » veut dire vu dans l'application sur un téléphone simulé ; « ordinateur », vérifié par des tests automatiques seulement.

## Fait

### Préparer un trajet

- [x] Jusqu'à trois itinéraires comparés : durée, coût, arrêts, arrivée (émulateur)
- [x] Rapide, Intelligent, Économique, Confort, et les limites du conducteur (ordinateur ; réglages vus sur émulateur)
- [x] Trajet sans péage cherché aussi sur les longues distances (ordinateur)
- [x] Partir maintenant, partir à une heure, arriver avant une heure, comparer plusieurs départs (ordinateur)
- [x] Stratégies de recharge, et simulation à 110 et 120 km/h (ordinateur ; cartes vues sur émulateur)
- [x] Électrique, essence, diesel, hybrides (émulateur)
- [x] Type de prise, type de recharge, fast-foods et magasins préférés (ordinateur ; type de recharge vu sur émulateur)
- [x] Péage juste quand la voiture sort recharger et revient par la même gare (ordinateur)
- [x] Recharger à destination ou prévoir le retour : question adaptée à une adresse ou à une ville (ordinateur)
- [x] Aller à un rendez-vous de l'agenda du téléphone (émulateur, agenda inventé)

### En route

- [x] Aires d'autoroute annoncées sur un long trajet, avec ce qu'on y trouve (émulateur)
- [x] « Changer » ou « Garder » quand un autre itinéraire devient meilleur (émulateur, ralentissement inventé)
- [x] « Position perdue » dit à temps (ordinateur)
- [x] Numéro de route écrit et dit une seule fois (ordinateur)
- [x] Carte de la voiture sombre la nuit (voiture simulée)

### Le reste de l'application

- [x] Réglages simplifiés, sept entrées (images)
- [x] Autorisation de la notification demandée au premier téléchargement d'une carte (ordinateur)
- [x] Un grand parc proposé une seule fois dans la recherche (ordinateur)
- [x] « 1 région » au singulier dans « Cartes autour de vous » (ordinateur)
- [x] Politique de confidentialité en ligne, agenda compris

## Reste à faire

### Par Guillaume

- [ ] Essayer la 6.3 sur son téléphone, puis avec Android Auto et en voiture ([protocole](VALIDATION_6.3.md#protocole-dessai-sur-téléphone))
- [ ] Dire ce qui va ou non : réglages du planificateur, cartes d'itinéraires, aires annoncées
- [ ] Google Play : vidéos, fiche, déclarations et accès de l'examinateur ([EXAMEN_GOOGLE.md](EXAMEN_GOOGLE.md))
- [ ] Décider quand la 6.3 remplace la 6.2 en test interne

### Dans le code, avant une version stable

- [ ] Refaire tous les essais sur émulateur avec le code du 01/01, dont le choix des enseignes et des prises
- [ ] Refaire le bundle Google Play : le dernier (30524922) n'a ni les aires, ni les préférences de recharge, ni les corrections du 01/01
- [ ] Choix de l'itinéraire dans Android Auto : le voir dans la voiture simulée, puis sur le simulateur de Google (DHU)
- [ ] Carte blanche un court instant, une capture sur douze, au passage entre le jour et la nuit (présent aussi en 6.2)
- [ ] Quelques pauses de l'écran de plus d'une seconde : cause en partie seulement trouvée
- [ ] Raccourcir les essais « scénarios », trop longs pour GitHub

### Plus tard, ou avec un accord

- [ ] Ralentissements mesurés : éteints par défaut, donc pas d'autre itinéraire proposé en roulant
- [ ] Recherche en ligne : codée, fermée sur le serveur
- [ ] Prix de plusieurs sociétés d'autoroute : accord écrit nécessaire avant un test ouvert
- [ ] Coût du retour, usure et stationnement : pas comptés
- [ ] Valeur de l'énergie restante : calculée, pas affichée
- [ ] iPhone : l'application existe en développement, jamais essayée sur un vrai appareil ([IOS.md](IOS.md))

Suite : [CAHIER_DES_CHARGES_6.3.md](CAHIER_DES_CHARGES_6.3.md) (chaque demande) et [VALIDATION_6.3.md](VALIDATION_6.3.md) (chaque essai).
