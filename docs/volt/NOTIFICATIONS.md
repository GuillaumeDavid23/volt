# Notifications de navigation et alertes de conduite

État au 16/12/2026 : notification de navigation (PR #4, fusionnée) et alertes de conduite (section 6, désactivées par défaut). **Compilé et testé en JVM, jamais vu sur un téléphone ni dans Android Auto.** Les validations physiques sont en fin de document.

## 1. Audit de l'existant (hérité d'Organic Maps)

| Notification | Classe | Canal | Constat avant ce chantier |
|---|---|---|---|
| Navigation (service de premier plan, type `location`) | `libs/routing/.../NavigationService.java` | `NAVIGATION`, importance basse | Petite icône = feuille Organic Maps (`ic_splash`) ; fond colorisé vert `#006C35` (`@color/logo`) sauf sur Xiaomi ; titre = distance seule, texte = rue ; une seule action « Arrêter » ; mise à jour à chaque position GPS (≈ 1 fois/s) même si rien ne change ; aucune heure d'arrivée, aucun temps ni distance restants ; pas de style déployé |
| Téléchargement des cartes | `app/.../downloader/DownloaderNotifier.java` | `downloader` | Petite icône Organic Maps |
| Enregistrement de trace | `app/.../location/TrackRecordingService.java` | `TRACK RECORDING` | Petite icône Organic Maps |
| Android Auto | `libs/car/.../CarAppServiceBase.java` + `AndroidAutoService.java` | extension `CarAppExtender`, importance MIN côté voiture | Rien à changer : l'extension est conservée telle quelle |
| Montre (Wear OS) | `WearBridge` | données, pas une notification | Inchangé |

Points déjà sains, conservés : canal à importance basse (ni son ni vibration), `setOnlyAlertOnce`, catégorie `navigation`, visibilité publique sur l'écran verrouillé, arrêt propre du service si la permission de localisation manque ou si le démarrage en arrière-plan est refusé (Android 14+), aucune mise à jour si `POST_NOTIFICATIONS` est refusée.

Nom de l'application (en-tête des notifications) : `app_name` vaut « VoltNav » en release, « VoltNav Debug » en debug, « VoltNav Beta » en beta, « VoltNav Profile » en profileable depuis v0.1.0-alpha.1. Avant cela il valait « Volt » (`android/libs/branding/src/*/res/values/donottranslate.xml`, `app/src/profileable`).

## 2. Ce qui change

### Icônes

- Nouvelle petite icône `ic_volt_notification` (`libs/branding`), monochrome, générée par `tools/volt/notification_icon.py` à partir du symbole VoltNav (flèche + éclair). La découpe autour de l'éclair est élargie (5 au lieu de 3,5 unités) pour rester lisible à la taille de la barre d'état. Utilisée par les trois notifications (navigation, téléchargement, trace).
- Grande icône : le pictogramme de la prochaine manœuvre (ressources d'Organic Maps), teinté en bleu VoltNav `#0088B8`. Cette nuance garde un contraste d'au moins 4:1 sur fond clair (`#FFFFFF`) comme sur fond sombre (`#1F1F1F`), puisque les fonds de notification suivent le thème du système et non celui de l'app. Les pictogrammes redessinés au style Volt restent à faire (ROADMAP, phase 4).
- Icônes d'action : Material Icons (Apache 2.0) `volume_up`, `volume_off`, `close`, `open_in_new`.

### Contenu et hiérarchie

| Zone | Contenu | Quand |
|---|---|---|
| Titre (ligne la plus visible) | `300 m · Tournez à droite` | Toujours ; « Navigation en cours » tant que le routeur n'a rien donné |
| Texte | Nom de la route suivante, sinon « Sur <rue actuelle> » | Si un nom existe |
| Sous-texte (en-tête) | `Arrivée 18:42 · 1 h 05 · 82 km` | Seulement les parties connues ; heure au format 12/24 h du téléphone |
| Déployée, Android ≤ 15 | Texte + « Puis tournez à gauche vers … » | La 2e manœuvre seulement quand le moteur la juge proche (même règle que le panneau de l'app) |
| Déployée, Android 16+ | Barre de progression du trajet (`ProgressStyle`) | Indéterminée si l'avancement est inconnu |
| Puce de barre d'état (Live Update) | `300 m` | Android 16+, si la promotion est accordée |

Rien n'est inventé : une valeur absente fait disparaître sa ligne (pas de « -- » ni de 0). Les règles sont dans `fr.hexoria.volt.ev.notification.NavigationNotificationFormatter`, testé en JVM (`NavigationNotificationTest`).

### Actions rapides

1. **Ouvrir** : rouvre l'app (même effet que toucher la notification).
2. **Couper la voix / Activer la voix** : bascule les instructions vocales (`TtsPlayer.setEnabled`, réglage partagé avec l'app ; coupe aussi la phrase en cours). Masquée si aucune voix n'est utilisable (moteur TTS absent ou langue non installée).
3. **Arrêter** : arrête la navigation (comportement hérité).

Les actions passent par `NavigationService` (`ACTION_TOGGLE_VOICE`, `ACTION_STOP_NAVIGATION`) : pas de nouveau composant déclaré dans le manifeste. Un appui tardif après la fin de la navigation arrête le service sans rien faire.

### Rafraîchissement et batterie

`NotificationUpdateGate` :

- un contenu identique n'est jamais re-posté (la distance n'est formatée qu'au pas d'affichage, l'heure d'arrivée à la minute) ;
- au plus une mise à jour par seconde ;
- exception immédiate quand la manœuvre change (nouveau titre) ou après une action de l'utilisateur.

Le pictogramme n'est recalculé que lorsqu'il change. Pas de son : canal à importance basse, `setSilent(true)`, `setOnlyAlertOnce(true)`. `FOREGROUND_SERVICE_IMMEDIATE` affiche la notification dès le démarrage du service (Android 12+ peut sinon la différer de 10 s).

Position perdue (30 s sans position, ou localisation coupée), recalcul ou sortie d'itinéraire : la notification le dit et retire la distance, l'heure d'arrivée et la progression jusqu'à la position suivante. Sans position, la dernière manœuvre reste donnée comme la dernière connue (6.1, testé en JVM seulement).

### Android 16 : Live Updates et Samsung One UI

Sur Android 16 (API 36) et plus, la notification demande la promotion en Live Update (`setRequestPromotedOngoing`, `setShortCriticalText`, `ProgressStyle`, permission normale `POST_PROMOTED_NOTIFICATIONS`). Conditions d'Android respectées : notification continue, titre présent, pas de `RemoteViews`, **pas de colorisation**, canal au-dessus de MIN. C'est pour cela que le fond vert colorisé d'Organic Maps disparaît : il empêche la promotion. Sources : [Live updates](https://developer.android.com/develop/ui/views/notifications/live-update), [Progress-centric notifications](https://developer.android.com/about/versions/16/features/progress-centric-notifications).

Limites :

- La promotion n'est pas garantie : l'utilisateur peut la refuser (Paramètres > Notifications de l'app), et le système décide. Sans promotion, c'est une notification normale, avec la barre de progression en vue déployée. Aucune invitation à activer le réglage n'est ajoutée pour l'instant.
- Samsung One UI 8 affiche les Live Updates d'Android 16 dans la barre d'état et la Now Bar ; pendant la bêta, il fallait l'option développeur « Live notifications for all apps » ([Android Authority](https://www.androidauthority.com/one-ui-8-live-updates-support-3573794), [SamMobile](https://www.sammobile.com/news/one-ui-8-now-bar-integrates-android-16-live-updates/)). Le comportement sur la version d'One UI du S26 Ultra **n'est pas vérifié**.
- Sous Android 16, le style déployé ne montre pas la ligne « Puis … » (ProgressStyle n'a pas de grand texte).

### Android Auto, montre, écran verrouillé

- L'extension `CarAppExtender` est appliquée comme avant : en voiture, la notification reste à l'importance MIN et ouvre l'écran de navigation de l'app voiture.
- Les données envoyées à la montre (`WearBridge`) ne changent pas.
- Écran verrouillé : visibilité publique, comme les autres GPS (manœuvre et rue visibles sans déverrouiller). Les actions « Couper la voix » et « Arrêter » ne demandent pas de déverrouillage (`setShowsUserInterface(false)`), « Ouvrir » si.

### Thèmes

Notification sans couleur de fond imposée : le système applique son thème clair ou sombre. Seuls la petite icône, les boutons et le pictogramme prennent l'accent `#0088B8`. La couleur de l'en-tête et du fond n'est pas maîtrisée par l'app : sur Samsung, One UI peut appliquer sa propre teinte.

## 3. Architecture

```
NavigationService (libs/routing, upstream)          fr.hexoria.volt.ev.notification (libs/ev, JVM)
  ├─ onStartCommand : STOP / TOGGLE_VOICE             ├─ NavigationSnapshot → NavigationNotificationFormatter
  ├─ onLocationUpdated ──► NotificationRenderer ──┐   ├─ NotificationUpdateGate
  └─ legacy builder si aucun renderer             │   └─ EvNotificationEvent + EvNotificationPolicy
                                                  ▼
               fr.hexoria.volt.app.notification.VoltNavigationNotification (app)
               installé par MwmApplication.initNavigationService()
```

Points d'accroche dans des fichiers upstream : `NavigationService.java` (interface `NotificationRenderer`, deux actions, `CHANNEL_ID` public, icône du constructeur hérité), `libs/routing/.../AndroidManifest.xml` (permission), `MwmApplication.java` (une ligne), `DownloaderNotifier.java` et `TrackRecordingService.java` (icône), `app/build.gradle` (permission autorisée). Le constructeur hérité reste en place pour ne pas casser `NavigationServiceLifetimeTest`.

### Notifications électriques à venir

`EvNotificationEvent` décrit les futures informations : prochaine recharge, arrivée à une borne, autonomie estimée, alerte batterie. Toutes passent par `EvNotificationPolicy.decide` :

- donnée simulée : masquée en production, affichée avec la mention « [SIMULATION] » seulement si l'appelant l'autorise (builds de debug) ;
- lecture de plus de 2 minutes : masquée ;
- valeur issue du modèle (autonomie, SoC à l'arrivée à la borne) : étiquetée estimée même si le SoC de départ est mesuré ;
- disponibilité d'une borne : jamais présentée comme sûre (règle de `CHARGING_DATA.md`).

Ces règles servent désormais aux alertes de conduite (section 6). Prévu ensuite :

- arrêts de recharge sous forme de points verts sur la barre de progression (`progressPoints`, déjà géré par le rendu) : demande la distance de chaque point intermédiaire, que le moteur n'expose pas encore ;
- ~~alertes batterie sur un canal séparé~~ : fait, voir section 6.

## 4. Tests réalisés

- `:libs:ev:testDebugUnitTest` : 13 tests `NavigationNotificationTest` (hiérarchie, valeurs absentes, rond-point, ligne « Puis », bornes de la progression, correspondance des manœuvres, limitation des rafraîchissements, politique des données électriques) et le reste de la suite.
- `:libs:ev:ktlintCheck :libs:ev:detektCheck :app:ktlintCheck :app:detektCheck` : OK.
- `:app:compileGoogleDebugKotlin`, `:app:compileGoogleDebugJavaWithJavac` : OK (cloud, sans NDK). L'APK complet est produit par la CI.
- Icône : rendu vérifié à 240 et 51 px sur fond sombre et clair (capture locale, non versionnée).

Non testé : aucun essai sur téléphone, émulateur, Android Auto (DHU ou voiture) ni montre.

## 5. Validations physiques restantes (S26 Ultra)

1. Lancer une navigation, verrouiller : notification visible, petite icône VoltNav nette dans la barre d'état, pas de son ni vibration.
2. Vue compacte : manœuvre + distance en titre, rue, « Arrivée … · durée · distance » ; vue déployée : barre de progression qui avance.
3. Live Update : puce de distance dans la barre d'état et carte dans la Now Bar ; si absent, vérifier Paramètres > Notifications > Volt > Live Updates (ou équivalent One UI) et noter le résultat.
4. Thèmes clair et sombre du système : lisibilité de l'icône, du pictogramme et des boutons.
5. Bouton voix : coupe immédiatement la phrase en cours, le libellé change, l'état est le même dans l'app ; bouton absent si aucune voix n'est installée.
6. Bouton Arrêter depuis l'écran verrouillé : la navigation s'arrête, la notification disparaît.
7. Ouvrir : l'app revient sur la navigation.
8. Arrière-plan 30 min, écran éteint : la navigation continue, pas de notification en double (navigation + autre), consommation batterie comparable à avant (Paramètres > Batterie).
9. Permission notifications refusée : la navigation fonctionne, aucune erreur.
10. Android Auto : la notification n'apparaît pas en surimpression en voiture, l'écran de navigation reste normal.
11. Arrivée : la notification disparaît.

## 6. Alertes de conduite (16/12/2026, révisées après la contre-expertise de db1f5594)

**Désactivées par défaut** et expérimentales jusqu'à validation sur la route. Réglage : écran « Alertes de conduite » (`VoltAlertsActivity`), ouvert depuis Paramètres Android › Applications › VoltNav › Notifications › « Paramètres supplémentaires dans l'application » (filtre `NOTIFICATION_PREFERENCES`). L'entrée dans le hub de réglages de la PR #8 est à ajouter par la branche d'intégration (une ligne `volt_nav_alerts` et une entrée dans `VoltSettings.bind`) ; elle n'est pas faite ici pour ne pas créer de conflit sur `prefs_main.xml`.

### Une seule source de vérité

```
navigation (1 mise à jour/s) ─► VoltNavigationNotification.onNavigationUpdate ─► DrivingAlertCenter.onNavigationUpdate
tic de 10 s pendant la navigation (sans GPS : tunnel, arrêt) ──────────────► DrivingAlertCenter (évaluation toutes les 5 s au plus)
fin d'itinéraire du routeur (nativeIsRouteFinished) ─► NotificationRenderer.onRouteFinished ─► arrivée
fin de navigation (NavigationStateListener) ─► retrait des alertes du trajet (sauf l'arrivée), remise à zéro

DrivingAlertCenter (app)
  ├─ une seule lecture de la source batterie (TelemetryInput), modèle de consommation lu une fois
  ├─ trajet : km et temps restants, prochain arrêt ⚡ placé sur l'itinéraire (RouteCorridor.kmAhead), id d'arrêt
  ├─► DrivingAlertEngine (libs/ev, JVM) ─► AlertUpdate(alerte à délivrer ou rien, conditions terminées)
  ├─► DrivingAlertNotifier : 3 canaux, 1 emplacement par priorité, retrait quand la condition cesse
  ├─► DriverAnnouncements (libs/ev) ─► file vocale VoltNav (PR #6) ; aucune voix sans elle
  └─► DrivingAlertBoard (libs/ev) : lu par Android Auto (libs/car ne voit pas le module app)
```

### Télémétrie : un instantané par décision

`DrivingAlertCenter.readTelemetry` est la seule lecture de la source : batterie, provenance, `usable` et source configurée viennent d'une même lecture ; le moteur calcule l'estimation d'arrivée et celle du prochain arrêt **à partir de cette lecture**, jamais d'un second appel. Invariants vérifiés dans le moteur, quel que soit le drapeau reçu : lecture autorisée (`usable`), non périmée (`BatteryState.isStale`, durée propre à la source), pas datée de plus d'une minute dans le futur, SoC fini. Une lecture qui ne passe pas ces contrôles ne déclenche rien **et ne réarme rien** (une remontée de batterie lue sur une donnée périmée ne relance pas « batterie faible »).

Sur `main`, la lecture est `VoltVehicle.provider.lastBattery` lue une fois. Après fusion de la PR #9, elle devient `VoltVehicle.snapshot(nowMs)` (contrat docs/volt/TELEMETRY.md) : `TelemetryInput(now, t.battery, t.usable, t.status != NO_SOURCE, marge 5 points si saisie manuelle)`, ce qui exclut en plus les sources d'affichage seul (données de l'hôte Android Auto). Un changement de provenance (boîtier puis saisie manuelle, par exemple) relance les alertes d'estimation sur la nouvelle base.

### Anticipation de la recharge

Pour le tronçon en cours (jusqu'au prochain arrêt ⚡ s'il y en a un, sinon jusqu'à la destination), `ChargeOutlook` compare le SoC estimé à la fin du tronçon à la réserve :

| Niveau | Condition | Alerte | Canal |
|---|---|---|---|
| Information | estimation ≥ réserve, mais estimation − marge < réserve | « Recharge à prévoir » | info, silencieux |
| Recommandation | estimation < réserve | « Recharge recommandée » | avertissement, sans son |
| Urgence | estimation < 0 % | « Recharge nécessaire » | critique, bandeau |

- Réserve à destination : choisie par le conducteur (10 à 30 %, 15 % par défaut, comme le planificateur). Réserve à un arrêt : celle du planificateur (`stationMinSocPercent`, 10 %).
- Marge d'incertitude : 15 % de l'énergie restant à consommer, au moins 2 points, plus 5 points pour un niveau saisi à la main.
- Un arrêt prévu ne masque jamais un arrêt hors de portée : avec un arrêt ⚡ devant, c'est le tronçon jusqu'à cet arrêt qui est évalué (« Arrêt de recharge hors de portée », « Arrêt de recharge juste »). Si l'arrêt ne peut pas être placé sur l'itinéraire, aucune estimation n'est donnée plutôt qu'une fausse.
- Escalade : chaque niveau supérieur alerte ; un niveau déjà annoncé ne se répète pas. Il ne se réarme qu'après 5 minutes d'amélioration constatée sur des lectures utilisables. Un nouveau tronçon (arrêt atteint, nouvel itinéraire) repart de zéro.

### Alertes

| Alerte | Priorité | Condition | Répétition / retrait |
|---|---|---|---|
| Batterie critique | Critique | lecture utilisable ≤ 7 % | une fois ; réarmée et retirée à 10 % |
| Recharge nécessaire | Critique | tronçon : estimation < 0 % | voir ci-dessus ; retirée quand le niveau baisse |
| Batterie faible | Avertissement | lecture utilisable ≤ 15 % | une fois ; jamais après « critique » ; réarmée et retirée à 18 % |
| Recharge recommandée | Avertissement | tronçon : estimation < réserve | idem |
| Lecture de batterie perdue | Avertissement | plus de lecture utilisable alors que le trajet en dépend (arrêt ⚡ devant ou estimation sous « OK ») ; rien si une autre source utilisable (saisie manuelle fraîche) prend le relais | une fois ; retirée au retour d'une lecture utilisable |
| Recharge à prévoir | Info | tronçon : marge sous la réserve | idem |
| Arrêt de recharge proche | Info | arrêt ⚡ à moins de 2 km **sur l'itinéraire** | une fois par id d'arrêt (rang de l'étape et position, pas le nom) |
| Destination atteinte | Info | événement de fin d'itinéraire du routeur ; batterie affichée si montrable | une fois ; gardée à la fin de la navigation |

Règles communes : une seule alerte par évaluation, la plus urgente ; au moins 60 s entre deux alertes non critiques ; horloge monotone pour les délais. Chaque chiffre porte son étiquette : « (mesurée) », « (estimée) » (sortie du modèle, saisie manuelle) ou « [SIMULATION] » (builds de debug seulement). En production, une donnée simulée ne déclenche aucune alerte. Une donnée manquante ne retire jamais une alerte : seule une lecture utilisable montrant que la condition a cessé la retire.

### Canaux Android

| Canal | Importance | Comportement |
|---|---|---|
| `volt_alerts_critical` | haute | bandeau, son du canal, pas de vibration |
| `volt_alerts_warning` | par défaut | pas de bandeau, pas de son ni de vibration |
| `volt_alerts_info` | basse | silencieux |

Un emplacement de notification par priorité : une information ne remplace jamais une alerte critique encore valable. `DrivingAlertBoard` garde de même une entrée par priorité et donne la plus urgente à Android Auto. Les alertes sont retirées quand leur condition cesse, à la fin de la navigation (sauf l'arrivée), et dès que le conducteur désactive les alertes. L'ancien canal `volt_alerts_urgent` du premier build de la PR #10 est supprimé.

Depuis la 6.1, ce signal est donné avant le contrôle de l'autorisation des notifications : la refuser n'éteint plus les alertes à l'écran et à la voix, la vitesse, les événements routiers ni les propositions d'arrêt.

### Voix

Plus aucun appel à `TtsPlayer.speak` (qui coupait l'instruction en cours). Les alertes passent par le contrat `fr.hexoria.volt.ev.announce` : `DriverAnnouncements.submit(DriverAnnouncement(id, texte, SECONDARY|URGENT, validité), vitesse)`. Le moteur vocal (PR #6, `VoltNavVoice.announce` sur sa `SpeechQueue`) décide seul du moment, d'après le temps avant la manœuvre, la vitesse, l'urgence et l'état réel de la lecture audio ; une manœuvre urgente n'est jamais coupée. Sur « pas maintenant » (`RETRY_LATER`), l'alerte est resoumise avec la validité qui lui reste, jusqu'à 60 s ; sur `DROPPED` (doublon encore en file, voix coupée) elle ne l'est pas. Les infos ne sont jamais dites. Tant qu'aucun moteur n'est enregistré (main sans la PR #6), les alertes restent muettes et le réglage l'indique. L'enregistrement est porté par la PR fusionnée en second ; l'adaptateur pour la branche d'intégration est dans project-files `integration/DriverAnnouncerAdapter.kt`.

### Ce qui n'est pas fait

- Android Auto n'affiche pas encore l'alerte : `DrivingAlertBoard.current()` est prêt, l'affichage relève de la PR #7.
- La notification de navigation Android 16+ (Live Update, Now Bar) ne montre pas encore le SoC estimé à l'arrivée ni les arrêts de recharge : le format est à poser avec la PR #8 et l'essai Samsung (non bloquant pour l'alpha).
- L'entrée du hub de réglages (intégration) et l'habillage VoltNav 2.0 de l'écran des alertes (PR #8).
- Seuils de marge (15 %, 2 points, 5 points) et délais (60 s, 5 min) à calibrer sur route.

### Validations physiques (alertes)

1. Activer les alertes ; vérifier que rien n'apparaît avec la batterie simulée dans l'APK release, et « [SIMULATION] » en debug.
2. Batterie saisie à la main sous 15 % (PR #9) : une alerte « Batterie faible », libellée « estimée », une seule fois, sur le canal Avertissements, sans son.
3. Destination juste hors réserve puis hors d'autonomie, sans arrêt : « Recharge à prévoir » (silencieuse), puis « recommandée », puis « nécessaire » en bandeau.
4. Itinéraire avec arrêt ⚡ volontairement trop loin : « Arrêt de recharge hors de portée ».
5. Débrancher le boîtier OBD2 pendant un trajet avec arrêt ⚡ : « Lecture de la batterie perdue » après la péremption, même à l'arrêt (sans GPS) ; rebrancher : l'alerte disparaît.
6. Arrivée : « Destination atteinte » au moment où le routeur termine, et elle reste après la fin de la navigation ; les autres alertes disparaissent.
7. Avec la voix VoltNav : l'alerte est dite hors approche de manœuvre et n'interrompt jamais une instruction.
8. Canaux réglables dans Paramètres Android ; une info n'efface pas une alerte critique ; écran verrouillé, Now Bar et Android 12 à 15.
