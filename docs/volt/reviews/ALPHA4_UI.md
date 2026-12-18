# Alpha 4 : préparation du trajet, responsive et système de design (chantier « UI »)

Branche `alpha4/prep-ui`, base `0a0d391a` (planificateur et navigation Alpha 4 fusionnés). Retours de l'essai S26 Ultra :
feuille de préparation trop chargée, bornes affichées deux fois, boutons de carte cachés, textes tronqués.

**Statut honnête** : vérifié par tests JVM, tests Robolectric (liaison et captures), ktlint, detekt, compilation.
Rien n'a été vu sur émulateur, téléphone, voiture ni Android Auto.

## Ce qui change, par écran

### Feuille de préparation (voiture électrique)
- **Repliée** (ce que l'on voit sans glisser) : « Vers Royan », durée totale recharges comprises en grand et distance
  sur la même ligne, puis « Arrivée 02:25 · 3 recharges (2 h 17) », puis « 15 % à l'arrivée · ≈ 38,40 € d'énergie ·
  péage, prix inconnu » (toucher = indiquer ses prix), puis le véhicule. Le péage est soit chiffré (grille APRR/AREA),
  soit dit « sans péage », « péage, prix inconnu » ou « péage inconnu » : jamais compté pour zéro.
- **Supprimé car répété** : ligne batterie verte (le niveau de départ est la première étape de la frise), ligne coût
  (dans le résumé), phrase « Par rapport à l'autre itinéraire… » (remplacée par l'écart sur chaque carte), ligne
  « Conduite · Recharges » (dans les détails), double représentation des bornes.
- **Itinéraires** : cartes compactes défilant horizontalement, une étiquette au plus (« Le plus rapide », « Sans
  péage », « Le moins cher », « Moins de recharges », attribuée seulement si l'écart est net), durée totale, distance,
  recharges, coût, péage, et l'écart avec l'itinéraire affiché (« +24 min · −3,20 € · +1 recharge »), calculé par
  `TripComparison` une fois l'itinéraire affiché contrôlé. Toucher une carte = la choisir (logique existante).
  Les préférences d'itinéraires (variantes sans péage, avec péage) ne sont pas modifiées.
- **Frise unique** : départ (niveau et provenance, toucher = corriger), étapes du conducteur, recharges, arrivée
  (heure, niveau). Une recharge : nom lisible, « 180 km · arr. 18:53 · 14 % → 72 % », « Recharge 45 min · ≈ 13,80 €
  (estimé) », barre de niveau. Toucher la recharge ouvre la ligne technique (puissance borne, puissance max de la
  voiture, disponibilité inconnue sauf signalement récent) et les actions « Remplacer » (exclusion + nouveau plan,
  logique `removeStop` existante ; « Retirer » pour une borne du conducteur) et « Détails ».
- **Plus de détails** (replié) : conduite/recharges, raisons du choix des bornes, péage détaillé, nature des prix
  (« Prix indicatifs, non mesurés » ou « Vos prix »), « Indiquer mes prix », « Vérifier l'état des bornes ».
- Recherche de bornes en cours : simple ligne avec indicateur, plus de cadre ; seul un vrai problème garde le cadre
  d'alerte.
- Noms de bornes : `ChargerNames.tidy` met en casse normale les noms écrits tout en capitales (« IONITY AIRE DE
  BAPAUME » → « Ionity Aire de Bapaume », « TOTALENERGIES » → « TotalEnergies »), garde les sigles (chiffres,
  1-2 lettres, sans voyelle, syndicats d'énergie connus : « SDE80 », « TE », « BP ») et ne touche pas un nom déjà en
  casse mixte. Affichage seulement : l'identité d'une borne reste son id. Utilisé partout où `readable` l'était
  (préparation, points d'itinéraire, replanification, navigation).

### Navigation
- Le prochain arrêt (temps de recharge, niveau à l'arrivée) et le niveau à destination lisent maintenant la
  `TripOption` contrôlée de l'itinéraire suivi (même objet que la feuille), avec repli sur le contrôle et le plan
  comme avant. Mêmes valeurs qu'avant en pratique ; une seule source et le même nom lisible.

### Système de design (P2)
- `values/volt_sheet_styles.xml` : `Volt.TextAppearance.TripTotal`, `.Tag`, `.Strong`, `Volt.SheetSection`,
  `Volt.RouteCard`, `Volt.TimelineStep`, `Volt.Disclosure`, dimensions (carte, rail de frise, cible tactile 48 dp,
  barre de niveau) ; `drawable/volt_progress_soc.xml` (arrivée en vert énergie, recharge en bleu).
- Boîtes de dialogue des écrans Volt (garage, zones à éviter, tarifs, choix des bornes, véhicule du trajet, retours
  d'essai, labo OBD2, gabarit, changements d'itinéraire) : `MaterialAlertDialogBuilder` au lieu de
  `AlertDialog.Builder` AppCompat, pour les coins, boutons et typographie du thème Volt.
- Boutons `<Button>` bruts (garage, zones à éviter) → `MaterialButton` `Volt.Button` / `Volt.Button.Text` (plus de
  gris en capitales).
- Nom du véhicule du trajet sur deux lignes au lieu d'être tronqué.

## Responsive
- **Boutons de carte derrière la feuille** : la hauteur repliée valait tout le panneau (frise comprise), la feuille
  couvrait la carte et poussait/cachait les boutons. Elle s'arrête maintenant au résumé (`VoltTripPanel.peekHeight`,
  accroche dans `RoutingPlanFragment.updateSheetHeights`), recalculée après chaque mise à jour de la préparation.
- **Paysage et tablette** : la feuille est un panneau latéral (380 dp) qui recouvrait le bouton des couches ; celui-ci
  passe à côté du panneau (`VoltNavButtons.besidePlanningSheet`).
- **Largeur mal utilisée** : itinéraires, frise et détails sont sous la ligne du résumé, sur toute la largeur (avant :
  colonne réduite par les boutons inverser/réglages sur toute la hauteur).
- Démarrer reste dans la barre fixe du bas (déjà collante) : jamais besoin de défiler.
- Durées avec espaces insécables, cartes défilant horizontalement, textes sans `maxLines` tronquants dans la frise.
- Vérifié en captures Robolectric : 360×640 dp, 412×915 dp (S26 Ultra), paysage 915×412, tablette sw600dp, police
  130 %, clair et sombre.

## Tests
- JVM `libs:ev` : `TripSheetTest` (7 : la feuille lit l'option affichée, pas de feuille sans itinéraire, frise dans
  l'ordre avec étapes du conducteur et noms lisibles, borne du conducteur inutile signalée, étiquettes et écarts des
  cartes, pas d'écart avant contrôle, pas d'étiquette sur égalité), `ChargerNamesTest` (+3). Suite : 650 tests,
  0 échec. Non-régression Amiens et Royan inchangée et verte.
- Robolectric `app` : `VoltTripSheetViewTest` (6 : totaux Royan = `TripOption` (9 h 42 = 7 h 25 + 2 h 17, arrivée
  02:25), cartes = totaux de chaque option et écart, frise, « Remplacer » → borne exclue, Amiens sans recharge,
  pendant la recherche aucun chiffre de recharge). Suite `app:testGoogleDebugUnitTest` : 244 tests, 20 ignorés
  (captures), 0 échec.
- Captures (`VoltPrepScreenshots`, scènes `VoltPrepScenes`, données `VoltTripSamples`) : avant dans
  `/tmp/shots-ui/before` (rendu Alpha 3 reconstitué), après dans `/tmp/shots-ui/after`.

## À valider sur téléphone
- Hauteur repliée réelle et glissement de la feuille (comportement `BottomSheetBehavior`, encoches, barre gestuelle).
- « Contenu qui défile derrière le sélecteur de mode » : non reproduit sans appareil (le sélecteur est hors de la
  liste défilante) ; à revoir sur le S26 avec la nouvelle feuille, plus courte.
- Masquage des boutons de droite quand la feuille est dépliée (logique upstream conservée).
- Libellés réels de bornes IRVE après `tidy` sur un long trajet ; heures d'arrivée aux bornes (au prorata du temps
  de conduite du routeur).
- OBD2 réel et Android Auto : non concernés, rien n'est affirmé.
