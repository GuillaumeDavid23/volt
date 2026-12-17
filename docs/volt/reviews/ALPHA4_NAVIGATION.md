# Alpha 4 — Navigation active

Branche `alpha4/nav`, partie de l'Alpha 4. Retours d'essai réels (Samsung S26 Ultra) traités : Royan, retour arrière, panneau du bas, notification.

## Changements

### P0 Royan : heure d'arrivée recharge comprise
- Constat : planification 9 h 42 dont 2 h 17 de recharge ; navigation 7 h 24 et arrivée 00:08 au lieu de 02:25. Le panneau n'affichait que le temps de conduite du routeur.
- `TripTimes.remaining` (contrat commun avec la planification) : arrivée = maintenant + (conduite + recharges restantes).
- `NavTripSummary.compute` : recharges des arrêts non passés (durées du plan, ou du contrôle `PlanCheck` du trajet final s'il existe) ; pendant une session de recharge ouverte (`VoltChargeStore`), le temps restant de la session remplace celui de l'arrêt en cours. Un arrêt sans durée connue (trajet restauré après redémarrage) est signalé « + recharge » au lieu d'être compté pour zéro en silence.
- Heure d'arrivée à destination et arrivée au prochain arrêt sont distinctes : le chiffre « Arrivée » (drapeau) est toujours celui de la destination ; le prochain arrêt a sa ligne et sa propre heure (« arr. 18:53 »), estimée au prorata de la distance (le routeur ne donne pas de temps vers un point intermédiaire).

### P0 Retour arrière
- Avant : le retour pendant le guidage appelait `resetToPlanningStateIfNavigating()` et arrêtait la navigation sans rien demander.
- Maintenant : `MwmActivity.handleBackPress` ferme d'abord menus, volet de navigation déplié, fiche, recherche ; ensuite `VoltNavBack` demande « Continuer la navigation » / « Arrêter et conserver l'itinéraire » (retour à la planification, l'itinéraire reste prêt à relancer) / « Arrêter la navigation ». Retour ou toucher hors du dialogue = continuer. Le geste retour passe par le même chemin (`enableOnBackInvokedCallback="false"` au niveau application).
- Quitter l'app ou verrouiller le téléphone : vérifié dans le code, rien n'arrête le guidage. `NavigationService` est un service de premier plan de type `location`, `stopWithTask="false"` ; `MwmApplication` garde la localisation en arrière-plan tant que la navigation est active (« Navigation is in progress, keeping location in the background ») ; le service ne s'arrête que sur fin de navigation, arrivée, bouton Arrêter de la notification, ou absence de permission de localisation. Test instrumenté existant : `NavigationServiceLifetimeTest` (non rejoué ici, pas d'émulateur). Aucun `cancel()` dans `onStop`/`onDestroy` de l'activité.

### P1 Panneau de navigation
- Ligne principale inchangée en place : arrivée destination, temps restant total (recharge comprise, « dont ⚡ 2 h 17 » sous la durée), distance restante.
- Ligne batterie à plat (plus de grande boîte verte) : niveau actuel + provenance courte (OBD2, SIM, manuel, estimé) → niveau à destination avec sa nature (« à l'arrivée · estimé » d'après le niveau en direct, « à l'arrivée · prévu » d'après le plan quand des recharges sont devant, « Recharge nécessaire avant l'arrivée »). Cachée sans lecture fraîche ni chiffre de plan : rien n'est inventé. Toucher la ligne ouvre l'écran Véhicule (comme avant).
- Ligne prochain arrêt (remplace « Recharge prévue sur le trajet ») : nom de la borne, distance, heure d'arrivée estimée, SoC prévu à l'arrivée, durée de recharge prévue.
- Boutons de carte (`VoltNavButtons`) : placés au-dessus de la hauteur réelle du volet replié (au lieu d'une marge fixe de 80 sp qui les cachait derrière un volet plus haut) ; en paysage, la colonne de gauche passe à côté du volet latéral.
- Espaces insécables dans les durées (« 2 h 17 ») pour ne jamais couper un chiffre en grande police.

### P1 Notification
- Titre : distance + manœuvre (inchangé) ; texte : rue suivante ; en-tête : arrivée (recharge comprise) · temps restant · distance.
- Vue dépliée (BigText avant Android 16, texte multi-ligne du `ProgressStyle` en Android 16) : manœuvre suivante, « Royan · Arrivée 02:25 », « Batterie 62 % (OBD2) → 15 % à l'arrivée · prévu », « Recharge : Ionity Poitiers Sud · 180 km · arr. 18:53 · 14 % à l'arrivée · ⚡ 45 min ».
- La notification initiale du service affiche déjà la manœuvre et le trajet quand le guidage tourne (app rouverte, service relancé) au lieu de « Navigation en cours » jusqu'au prochain point GPS.
- Actions conservées : Ouvrir, Couper/Activer la voix, Arrêter.

## Points d'accroche upstream
`MwmActivity.java` (un appel dans `handleBackPress`), `NavMenu.java`, `layout_nav_bottom.xml`, `layout_nav_bottom_numbers.xml`. Listés dans `ARCHITECTURE.md`. Android Auto non modifié.

## Tests
- JVM `libs:ev` : `TripTimesTest` (3), `NavTripSummaryTest` (5, dont régression Royan 16:43 + 9 h 42 = 02:25), `NavigationNotificationTripTest` (2). Suite `libs:ev` complète : 624 tests, 0 échec.
- Robolectric `app` : `VoltNavTripTest` (6 : libellés Royan en français, provenance jamais présentée comme mesurée, lecture absente, trajet restauré, liaison du panneau, dialogue retour à trois choix et retour = continuer). Suite `app:testGoogleDebugUnitTest` : 231 tests, 13 ignorés (captures), 0 échec.
- ktlint et detekt `libs:ev` et `app`, compilation Kotlin + Java : OK.
- Captures Robolectric (`VoltNavScreenshots`, scènes `VoltNavScenes`) : petit (360×640 dp) et grand (411×891 dp) téléphone, clair/sombre, paysage, police 130 %, avant/après.

## À valider sur téléphone ou en voiture
- Rendu réel de la notification sur One UI (Now Bar, Live Update, écran verrouillé) : la cause exacte du « Navigation en cours » vu sur le S26 n'a pas pu être reproduite sans appareil ; la notification initiale est maintenant renseignée, et les mises à jour suivent chaque point GPS comme avant.
- Comportement verrouillé / app en arrière-plan sur un long trajet (Doze, optimisation batterie Samsung).
- Distance au prochain arrêt : calculée par la géométrie de l'itinéraire (`RouteCorridor.kmAhead`) ; peut être absente sur un itinéraire qui repasse près de l'arrêt.
- Paysage sur petit téléphone : la colonne de boutons de gauche (barre POI + recherche) reste trop haute pour 411 dp et touche la carte de manœuvre (déjà le cas en Alpha 3).
- OBD2 réel et Android Auto : non concernés par ces changements, rien n'est affirmé sur leur fonctionnement en voiture.
