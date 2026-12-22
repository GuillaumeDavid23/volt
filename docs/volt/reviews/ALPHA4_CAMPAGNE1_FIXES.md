# Alpha 4 — corrections de la campagne 1

Source : `RAPPORT_CAMPAGNE_ALPHA4.md` et captures de la campagne 1 (émulateur, 17/12/2026). Branche `alpha4/fixes`,
base `03155381`. Rien n'a été essayé sur téléphone, sur la voiture ni sur Android Auto : chaque point est à rejouer
sur l'émulateur (colonne « À rejouer »), puis en conditions réelles.

Les numéros de ligne des causes sont ceux de la base `03155381`. Ceux des correctifs sont ceux de la branche.

## Vérifications

- `:libs:ev:testDebugUnitTest :libs:ev:ktlintCheck :libs:ev:detektCheck :app:ktlintCheck :app:detektCheck
  :app:compileGoogleDebugJavaWithJavac` : OK.
- `-Parm64 app:testGoogleDebugUnitTest` : 246 tests, 0 échec. Les 20 tests ignorés sont les captures, qui ne
  tournent que si `VOLT_SCREENSHOTS_DIR` est défini.
- C++ : `search_tests` construit en local (`build-claude`). Les 100 tests passent, dont les 14 de `LocalityScorer`
  (2 nouveaux). Le format n'a pas été vérifié avec clang-format 23 : seul clang-format 18 était disponible.
- Captures Robolectric avant/après (`VoltPrepScreenshots`, 7 variantes × 6 scènes) : `avant/` rendu depuis
  `03155381`, `apres/` depuis la branche. Ces captures ne viennent pas d'un trajet réel.

## A1 — Amiens 30 % → 50 % : état d'itinéraire périmé

**Cause.** À 50 %, `onPlanned` ne trouve plus de recharge nécessaire. Il retire donc les arrêts de l'ancien plan :
`VoltTripPrep.kt:425` appelle `apply(ctx, emptyList())`. L'itinéraire reconstruit repasse ensuite par `start()`, qui
s'arrête tôt (`VoltTripPrep.kt:295` : clé identique et plan déjà réglé). `settleWithoutStops` n'est donc jamais appelé :
l'arrivée, le % et le coût restaient ceux du trajet avec recharge.

En plus, `VoltRouteAlternatives.refresh` (`VoltRouteAlternatives.kt:45-49`) avait mis en cache les variantes de
l'itinéraire *passant par la borne*. D'où les cartes « 57 min · 61 km » et « 56 km sans péage » restées affichées.

Le « $ » rouge n'est pas un repère de borne : c'est l'alerte de début de péage d'Organic Maps (`warning-paid_road`).

**Correctif.**
- `TripPreparation.clearingStops`/`stopsCleared` (`TripPreparation.kt:185-200`) marquent la requête qui retire les
  arrêts. `VoltTripPrep.onRouteBuilt` (`VoltTripPrep.kt:236`) règle alors l'itinéraire sans arrêts et relit ses
  alternatives.
- `VoltRouteAlternatives.refresh(…, routeIsTheTrip)` ne remplace le cache que pour un itinéraire sans arrêts VoltNav
  (`VoltTripPrep.kt:346`).

**Tests.** `Campagne1Test` : séquence 30 → 50 %, requête plus ancienne ignorée, aucun retrait pour un plan qui a des
arrêts.

**À rejouer.** départ rural → Amiens à 30 % puis 50 %. Attendu à 50 % : « sans recharge », arrivée et % recalculés, et
des cartes d'alternatives qui ne passent plus par la borne.

## A2 — « Remplacer » doit proposer d'autres bornes et ne remplacer que cet arrêt

**Cause.** `VoltTripPanel.replaceCharger` (`VoltTripPanel.kt:120-123`) appelait `removeStop` : la borne était exclue
et tout le trajet replanifié. Les journaux montrent une cascade :
- un détour routier de 22 km a fait exclure une autre borne par `badDetours` (`VoltTripPrep.kt:596`) ;
- il en est sorti un plan à 3 arrêts, dont 55 min à Thouars ;
- les exclusions sont conservées pour la destination, si bien que la suite restait dégradée.

**Correctif.**
- `StopReplacement.choices` (`libs/ev …/trip/StopReplacement.kt:62`) cherche les bornes à ±40 km de l'arrêt remplacé,
  entre l'arrêt précédent et le suivant (bornes de la fenêtre incluses).
- Chaque borne est vérifiée tronçon par tronçon avec les autres arrêts (`PlanCheck`). Si les marges ne tiennent pas, les
  arrêts précédents sont gardés et la suite est replanifiée depuis cette borne.
- Les choix sont classés comme le planificateur classe les bornes : temps, euros, préférences de réseau
  (`ChargeChoicePrefs.penaltyS`, extrait du planificateur).
- `ui/VoltReplaceDialog` affiche chaque choix : nom · réseau · kW, écart de temps, coût, détour, et « les arrêts
  suivants sont replanifiés » le cas échéant.
- « Laisser VoltNav choisir » conserve l'ancien comportement.
- `VoltTripPrep.replaceStop` (`VoltTripPrep.kt:771`) passe le plan choisi à `TripPreparation.replaced`. La borne
  choisie est épinglée : `PlannerPreferences.pinnedStationIds` ne l'élague jamais, et elle est exemptée de
  `badDetours` puisque le conducteur a vu son détour.

**Tests.**
- `StopReplacementTest` : autres arrêts gardés, classement, suite replanifiée, identifiant inconnu, borne épinglée
  jamais élaguée.
- `VoltCampagne1Test.aReplacementLine…` : ligne du dialogue.

**À rejouer.** Trajet vers Royan à 96 %, « Remplacer » IONITY Longué. Attendu : une liste de bornes proches ; un choix
qui garde Relais Maresche et Portes d'Angers Sud ; quelques minutes d'écart, pas 40.

## A3 — Recherche de Royan et du Mans

**Cause.** Le commit Volt `0fbf4a01` (`libs/search/doc_vec.cpp:169,184`) donne à une correspondance par faute de frappe
le même poids qu'une correspondance exacte.
- « royan » est à égalité avec Roman, Roanne…
- « Le Mans » devient « mans » une fois le mot vide retiré, à égalité avec Manila, Manisa…

Le rang (population) départage alors les égalités, et la petite ville sort des 10 localités gardées
(`LocalityScorer`, `kMaxNumCities`). Les deux noms sont pourtant bien dans `World.mwm`.

**Correctif.** `kMisprintWeight = 0.8` (`doc_vec.cpp:35`) : un jeton ou un préfixe trouvé seulement par faute de frappe
compte 0,8 d'un jeton exact. Les tests de fautes déjà présents (St Riquier) passent toujours.

**Tests.** `locality_scorer_test.cpp` : `ExactSmallTownBeforeMisprintedBigCities` et `LeMansBeforeMisprintedBigCities`.

**À rejouer.** Rechercher « Royan », « Le Mans » et « le mans », puis une faute (« Royn », « Amien »).

## A4 — Nom brut « Zunder/294918 »

**Cause.** Le pack IRVE contient deux lignes pour le même site (49,13872 ; 0,57877), toutes deux du réseau Zunder :
- `ESZUNP…` nommée « Zunder/294918 » ;
- `FRZUNP…` nommée « Aire de Risle et Charentonne ».

Le planificateur prend l'une ou l'autre. Or `ChargerNames.isIdentifier` ne reconnaissait pas la forme
« opérateur/référence ».

**Correctif.**
- `ChargerNames.OPERATOR_REF` (`ChargerNames.kt:16`) reconnaît cette forme.
- `ChargerNames.withSiteNames` (`ChargerNames.kt:90`), appelé par `IrvePack.read` (`IrveStations.kt:49`), donne à une
  borne nommée par un identifiant le nom d'une borne nommée du même site et du même réseau. Les identifiants ne
  changent pas.

**Tests.** `ChargerNamesTest` : `operatorAndReferenceIsAnIdentifier`, `aSiteKeepsOneNameWhateverRowThePlannerPicks`,
`anotherNetworkOrSiteKeepsItsOwnName`.

**À rejouer.** Le trajet de la campagne passant par l'aire de Risle et Charentonne : le nom de l'aire doit s'afficher.

## A5 — Itinéraire par défaut selon le temps total recharge comprise ; recharge 22 → 27 %

**Cause.**
- Le routeur choisit son itinéraire par défaut sur le seul temps de conduite. Rien ne recomparait les itinéraires une
  fois la recharge comptée : à Amiens 30 %, il y avait 1 h 04 avec 7 min de charge et 1,78 € contre 1 h 02 sans charge
  et 1,11 €.
- La charge 22 → 27 % vient de la réserve d'arrivée de 15 %, appliquée à l'estimation prudente.

**Correctif.**
- `TripOptions.preferred` (`TripOption.kt:265`) choisit un autre itinéraire de la même requête lorsqu'il bat nettement
  celui affiché. Conditions : pas plus lent, pas plus d'arrêts, pas plus cher, pas de péage ajouté, et meilleur d'un
  arrêt, de `MEANINGFUL_MINUTES` ou d'un coût significatif.
- `VoltTripPrep.considerPreferred` (`VoltTripPrep.kt:603`) l'affiche une fois par trajet et par niveau, jamais à la
  place d'un choix du conducteur.
- **Les réserves ne sont pas assouplies** : le propriétaire signale déjà un moteur trop optimiste (Hesdin : 34 % prévu,
  30 % réel). La recharge 22 → 27 % disparaît parce que l'itinéraire sans recharge est désormais choisi.

**Tests.** `Campagne1Test` :
- chiffres 1 h 04 / 1 h 02 ;
- pas de bascule si l'itinéraire affiché est plus rapide ou si l'autre ajoute un péage ;
- rien avant la vérification ;
- itinéraire nettement plus rapide préféré.

**À rejouer.** départ rural → Amiens à 30 % : l'itinéraire sans recharge doit être affiché. Choisir ensuite l'autre carte :
le choix du conducteur doit rester.

## A6 — Durée de la carte de reprise

**Cause.**
- `VoltTripResume.kt:143` : `remainingS = info.totalTimeInSeconds`, soit la conduite seule.
- `VoltTripResume.kt:216` : formatage par `nativeFormatRoutingDuration` (« 0:57 »).

**Correctif.** La durée restante est celle de `VoltNavTrip.summary`, recharges comprises, avec repli sur le routeur.
Elle est formatée par `VoltNavTrip.duration` (« 1 h 04 », comme le volet de trajet).

**Tests.** `VoltCampagne1Test.resumeCardShowsHoursAndMinutesLikeTheTripSheet`.

**À rejouer.** Lancer un guidage avec une recharge, tuer l'application, la relancer : la carte doit afficher
« Reste … km et 1 h xx ».

## A7 — Niveau saisi perdu après un changement de véhicule

**Cause.** `VoltSetup.onVehicleChanged(clearBattery = true)` (`VoltSetup.kt:276-281`) efface le niveau saisi
(`manual.clear()`) et ses préférences à chaque changement.

**Correctif.** `garage.ManualLevels` (moteur pur) conserve le dernier niveau saisi de chaque véhicule, avec
son heure d'origine : un changement ne rajeunit jamais une valeur. Câblé le 17/12 : `VoltGarage.update` passe
l'identifiant du véhicule quitté à `VoltSetup.onVehicleChanged`, qui range son niveau saisi
(`ManualLevels.switchVehicle`, préférence `volt_manual_levels`) et reprend celui du nouveau véhicule actif
(`VoltGarage.selected`, déjà enregistré, le même que lit `start()`) s'il est encore valable.

**Tests.** `ManualLevelsTest` : aller-retour e-208 → Megane → e-208, retour avec son véhicule seulement, péremption, oubli, aller-retour texte, texte abîmé.

**À rejouer.** Saisir 96 % sur la e-208, passer à la Megane, revenir dans les 30 min : 96 % doit être
repris sans nouvelle question.

## A8 — Autonomie du tableau de bord incohérente avec le planificateur

**Cause.**
- Le tableau de bord affiche l'estimation centrale à 80 km/h (`VoltVehicleActivity.kt:239-240`), sans dire sur quelle
  base.
- Le planificateur prend l'estimation prudente sur autoroute, avec réserves : 314 km affichés, mais une recharge
  prévue à 198 km vers Royan.

**Correctif.**
- `RangeEstimate.motorwayKm` (même énergie à 130 km/h) et `outsideTempC`.
- La tuile « Autonomie » indique sa base (« estimation centrale à 80 km/h, X °C »), le chiffre autoroute et la
  fourchette.
- Une note explique pourquoi le planificateur recharge plus tôt.

Aucun changement n'est nécessaire dans `VoltVehicle.kt` : les nouveaux champs sont remplis par `RangeEstimator`.

**Tests.** `RangeAuditTest.theMotorwayFigureAndTemperatureAreGivenWithTheRange`.

**À rejouer.** Écran Véhicule électrique : vérifier la tuile Autonomie (base, autoroute, note).

## Points mineurs

| Point | Cause | Correctif | À rejouer |
|---|---|---|---|
| « 9 h » affiché pour 9 h 01 | `NavMenu.java:257` masque les minutes quand elles valent 0 après arrondi (comportement upstream verrouillé par `NavMenuTest`) | Minutes toujours affichées, sur deux chiffres après les heures (« 9 h 00 ») ; `NavMenuTest` adapté | Guidage long (≥ 9 h) |
| Bulle « Oise · TÉLÉCHARGER » | `OnmapDownloader.java:115` : bulle masquée en guidage seulement | Masquée aussi pendant la préparation d'un itinéraire | Préparer un trajet au-dessus d'une région non téléchargée |
| « Tout mettre à jour (38 Mo) » | Probablement la carte Somme laissée par l'installation de l'Alpha 3 avec des données plus anciennes : non lié à Volt, **non vérifié** | Aucun | Vérifier la version des cartes sur l'émulateur |
| Sélecteur « 40 kWh · 38 kWh » (brut ou utile ?) | `volt_garage_strings.xml:58` : « %1$s kWh » sans précision | « %1$s kWh utiles » | Sélecteur de véhicule |
| Toucher le libellé Simulation | Seul l'interrupteur réagissait | La ligne `volt_simulation_row` bascule l'interrupteur | Écran Véhicule électrique |

## Visuel

Captures avant/après : `avant/` et `apres/` (voir le rapport de remise pour le dossier).

- **V1 — résumé de préparation sur toute la largeur.** Le résumé (faits, énergie, état, première borne, question)
  était dans la colonne gauche de l'en-tête, à côté des boutons. Il est déplacé dans `volt_trip_summary.xml`, inclus
  pleine largeur sous la ligne du titre (`altitude_chart_panel.xml`). `VoltTripSheetView.summaryOf` le retrouve.
  Comparer `71-prep-royan-*`.
- **V2 — ligne véhicule coupée en 360×640.** La ligne `volt_route_vehicle` était dans la même colonne étroite
  (« Peugeot e-208 / (2020) » sur deux lignes). Elle est maintenant pleine largeur. Comparer
  `71-prep-royan-small-light.png`.
- **V3 — paysage : texte sous la barre des modes.** La liste `manage_route_list` a désormais des bords estompés : le
  texte qui défile s'efface au lieu d'apparaître à moitié. **Non corrigé** : le chevauchement de la barre d'état. La
  carte est bord à bord, et il faudrait un voile sous la barre d'état. À traiter avec la refonte du volet paysage.
