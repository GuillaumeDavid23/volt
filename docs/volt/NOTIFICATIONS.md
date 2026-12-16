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

## 6. Alertes de conduite (16/12/2026)

**Désactivées par défaut.** Réglage : écran « Alertes de conduite » (`VoltAlertsActivity`), ouvert depuis Paramètres Android › Applications › VoltNav › Notifications › « Paramètres supplémentaires dans l'application » (filtre `NOTIFICATION_PREFERENCES`). L'entrée dans le hub de réglages de la PR #8 est à ajouter par la branche d'intégration (une ligne `volt_nav_alerts` et une entrée dans `VoltSettings.bind`) ; elle n'est pas faite ici pour ne pas créer de conflit sur `prefs_main.xml`.

### Une seule source de vérité

```
navigation (1 mise à jour/s) ─► VoltNavigationNotification.buildUpdate
                                   └─► DrivingAlertCenter (app, toutes les 5 s, chaque mise à jour à moins de 300 m de l'arrivée)
                                          ├─ instantané : VoltVehicle.provider.lastBattery, arrivalEstimate, étapes ⚡ restantes, position
                                          ├─► DrivingAlertEngine (libs/ev, règles testées en JVM) ─► 0 ou 1 alerte
                                          ├─► DrivingAlertNotifier : une seule notification, remplacée à chaque alerte
                                          ├─► TtsPlayer.speak : si « Annoncer » activé, hors INFO, jamais à moins de 500 m d'une manœuvre
                                          └─► DrivingAlertBoard (libs/ev) : lu par Android Auto (libs/car ne voit pas le module app)
```

Le moteur ne lit la batterie que par `VoltVehicle` : la chaîne de sources de la PR #9 (OBD2 validé, saisie manuelle, simulateur ; Android Auto exclu des calculs) s'applique telle quelle, y compris la durée de validité propre à chaque source (`BatteryState.isStale`). Vérifié en compilant et en lançant les tests du module ev sur la branche d'intégration fusionnée avec ce travail.

### Alertes

| Alerte | Priorité | Condition | Répétition |
|---|---|---|---|
| Batterie critique | Critique (bandeau, son du canal) | lecture fraîche ≤ 7 % | une fois ; réarmée après remontée à 10 % |
| Recharge nécessaire | Critique | estimation à l'arrivée < 0 % et aucun arrêt ⚡ prévu | une fois ; réarmée après 5 min sans condition |
| Batterie faible | Avertissement | lecture fraîche ≤ 15 % | une fois ; jamais après « critique » ; réarmée à 18 % |
| Lecture de batterie perdue | Avertissement | lecture devenue périmée alors que le trajet en dépend (arrêt ⚡ prévu ou arrivée basse ou insuffisante) | une fois ; réarmée au retour de la lecture |
| Arrêt de recharge proche | Info (silencieuse) | étape ⚡ à moins de 2 km à vol d'oiseau | une fois par borne |
| Destination atteinte | Info (silencieuse) | moins de 50 m restants ; batterie affichée si montrable | une fois par trajet |

Seuils alignés sur le planificateur : 15 % correspond à la réserve d'arrivée par défaut (`ArrivalEstimate.LOW_ARRIVAL_SOC_PERCENT`).

Règles communes : une seule alerte par évaluation, la plus urgente ; au moins 60 s entre deux alertes non critiques ; horloge monotone pour les délais (un changement d'heure du téléphone ne relance rien) ; une lecture datée dans le futur de plus d'une minute n'est pas fraîche. Chaque chiffre porte son étiquette : « (mesurée) », « (estimée) » (sortie du modèle, saisie manuelle de la PR #9) ou « [SIMULATION] » (builds de debug seulement). En production, une donnée simulée ne déclenche aucune alerte.

### Ce qui n'est pas fait

- Android Auto n'affiche pas encore l'alerte : `DrivingAlertBoard.current()` est prêt, l'affichage (texte d'arrivée ou `Alert` du template de navigation) relève de la PR #7. Les notifications d'alerte n'ont pas d'extension `CarAppExtender` : rien ne s'affiche en surimpression dans la voiture.
- Les annonces vocales passent par `TtsPlayer.speak`, qui interrompt la phrase en cours. La garde des 500 m évite les instructions de manœuvre proches, mais une annonce de rue lointaine peut être coupée. Avec la PR #6, l'appel passe par son délégué sans changement ici.
- La distance à la borne est à vol d'oiseau. La distance sur la route (`RouteCorridor.kmAhead`, PR #7) pourra la remplacer après fusion.
- L'arrivée n'est détectée que si une mise à jour arrive à moins de 50 m avant que le moteur ne termine l'itinéraire : à vérifier sur la route.

### Validations physiques (alertes)

1. Activer les alertes ; vérifier que rien n'apparaît avec la batterie simulée dans l'APK release, et « [SIMULATION] » en debug.
2. Batterie saisie à la main sous 15 % (PR #9) : une alerte « Batterie faible », libellée « estimée », une seule fois.
3. Destination hors d'autonomie sans arrêt prévu : « Recharge nécessaire » en bandeau, une fois.
4. Débrancher le boîtier OBD2 pendant un trajet avec arrêt ⚡ : « Lecture de la batterie perdue » après 2 min.
5. « Annoncer » activé : l'alerte est dite hors approche de manœuvre, et n'interrompt pas une instruction.
6. Canaux réglables dans Paramètres Android ; aucune alerte empilée (une seule notification).

