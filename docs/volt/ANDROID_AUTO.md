# Android Auto et Volt

## Ce que Volt affiche aujourd'hui

- Écran carte (`MapScreen`) : une action « 62 % » dans la barre d'actions. Un appui affiche l'autonomie estimée.
- Navigation (`NavigationScreen`) : « 62 % → 18 % », batterie actuelle et estimée à l'arrivée.
- Données simulées : préfixe « SIM ». Mesure de plus de 2 min : « ? » et plus d'estimation d'arrivée.

Rien de cela n'a encore tourné sur un écran de voiture ni sur la Desktop Head Unit.

## Limites des templates (vérifiées dans `androidx.car.app` 1.8.0-alpha02)

- `NavigationTemplate` et `MapWithContentTemplate` valident leur barre d'actions avec `ACTIONS_CONSTRAINTS_NAVIGATION` : 4 actions maximum, titres texte autorisés, une seule action primaire, couleur de fond réservée à l'action primaire. En navigation, Organic Maps occupe déjà 3 places (voix, réglages, arrêt) et une 4e en debug (simulation de route). Volt prend la 4e quand la batterie est connue ; la simulation de route revient sinon.
- `NavigationTemplate` n'a pas de zone de texte libre. Les arrêts de recharge passeront par les étapes (`Trip` avec plusieurs destinations / points intermédiaires) et par `TravelEstimate`, pas par un panneau sur mesure.
- La carte, elle, est une surface que l'app dessine entièrement (`ACCESS_SURFACE`). Le style de carte Volt et les icônes de bornes pourront donc y apparaître sans restriction de template.
- Les écrans de liste (recherche, bornes) sont limités en nombre d'éléments et bloqués en roulant selon les règles de l'hôte. Volt ne doit pas chercher à contourner ces règles.

## Tester sans voiture : Desktop Head Unit

1. Installer « Android Auto Desktop Head Unit emulator » via `sdkmanager "extras;google;auto"`.
2. Sur le téléphone : Android Auto > toucher 10 fois « Version » pour activer le mode développeur > menu ⋮ > « Démarrer le serveur de l'unité principale ».
3. `adb forward tcp:5277 tcp:5277` puis lancer `desktop-head-unit` depuis `$ANDROID_HOME/extras/google/auto/`.

Sous WSL2 sans affichage graphique ni accès USB direct, la DHU ne tourne pas : il faut la lancer depuis Windows (SDK Windows ou Android Studio) avec le téléphone branché.

## Installer l'APK de développement pour la voiture

Android Auto masque les apps qui ne viennent pas du Play Store. Pour un usage personnel :

1. Installer l'APK (`adb install` ou fichier).
2. Android Auto > mode développeur (voir plus haut) > menu ⋮ > Paramètres développeur > cocher « Sources inconnues ».
3. Brancher le téléphone en USB à la Peugeot.

C'est le mécanisme officiel prévu pour les développeurs. King Installer ou des outils équivalents ne sont ni nécessaires ni utilisés. Volt n'active aucun contournement des restrictions de conduite.

## Points à vérifier sur le véhicule

- La 208 accepte-t-elle l'app (catégorie navigation, `minCarApiLevel` 7) ? Organic Maps fonctionne sur Android Auto ; aucune raison de penser que l'id `fr.hexoria.volt` change cela, mais rien n'est testé.
- Le Bluetooth OBD et l'Android Auto filaire cohabitent-ils sans coupure audio ni perte de liaison ? À tester.
- Lisibilité de « 62 % → 18 % » sur l'écran Peugeot.
