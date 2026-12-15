# Essais routiers v0.1.0-alpha.1 (checklist courte)

Téléphone : Samsung Galaxy S26 Ultra. Voiture : Peugeot e-208 (2020), Android Auto filaire.
Cocher seulement ce qui a été vu. Noter l'heure de chaque anomalie (capture d'écran si possible, à l'arrêt).
Détail complet : `docs/design/DEVICE_TEST_CHECKLIST.md` (interface) et `docs/volt/NOTIFICATIONS.md` §5 (notification).

## Avant de partir (à l'arrêt, à la maison)

- [ ] Installer l'APK par-dessus la version précédente : les réglages et les cartes sont conservés.
- [ ] Écran d'accueil : icône VoltNav (flèche + éclair), nom « VoltNav Debug ».
- [ ] L'app démarre sans plantage, carte du secteur téléchargée (pas de réseau garanti en route).
- [ ] Android Auto > Paramètres développeur > « Sources inconnues » coché (sinon l'app n'apparaît pas dans la voiture).
- [ ] Choisir la couleur de la voiture (Paramètres > Apparence de navigation).
- [ ] Préparer un itinéraire court connu (10 à 20 km) avec au moins un rond-point et une route sans nom.

## Téléphone seul (passager ou à l'arrêt)

- [ ] Lancer la navigation : marqueur voiture sur la route, il suit le cap dans les virages.
- [ ] Panneau du haut : distance, pictogramme et instruction lisibles en plein jour.
- [ ] Ligne batterie : absente sans données, sinon marquée « estimation » (« SIMULATION » avec le simulateur), jamais présentée comme mesurée.
- [ ] Barre de catégories : « Bornes » affiche des résultats, second appui pour effacer.
- [ ] Notification : manœuvre et distance à jour, boutons Ouvrir / Voix / Arrêter fonctionnent.
- [ ] Puce dans la barre d'état ou Now Bar (Live Update) : présente ou absente, le noter.
- [ ] Guidage vocal Android : annonces audibles, bouton Voix de la notification coupe et rétablit.

## Android Auto (voiture)

- [ ] VoltNav apparaît dans le lanceur Android Auto avec son icône.
- [ ] Carte affichée, marqueur voiture visible de jour (et de nuit si possible).
- [ ] Recherche d'une destination et lancement du guidage depuis l'écran de la voiture.
- [ ] Barre d'actions : pourcentage batterie (ou « SIM ») lisible ; noter la valeur affichée.
- [ ] Instructions de manœuvre et voix sur les haut-parleurs de la voiture.
- [ ] Débrancher puis rebrancher le téléphone en navigation : pas de plantage, la navigation reprend.
- [ ] Prendre la main sur le téléphone puis revenir à Android Auto : pas de plantage.

## Après l'essai

- [ ] Batterie réelle au départ et à l'arrivée (tableau de bord) à côté de l'estimation de VoltNav.
- [ ] Liste des anomalies avec heure et lieu approximatif.
- [ ] Mettre à jour `docs/volt/ROADMAP.md` avec ce qui a réellement été validé.

Sécurité : manipuler le téléphone uniquement à l'arrêt ou par un passager. Aucun réglage pendant la conduite.
