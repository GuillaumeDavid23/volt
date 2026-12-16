# Android Auto : rapport pour contre-expertise

Date : 16/12/2026. Branche `claude/project-thread-8pigaj`, partie de `main` 3dff4b98 (v0.1.0-alpha.1). Indépendante des chantiers refonte UI 2.0 et voix (PR #6) : aucun fichier commun avec la PR #6 (`TtsPlayer.java`, `MwmApplication.java`, `AndroidManifest.xml` de l'app, `prefs_main.xml`, `volt_strings.xml` de l'app ne sont pas touchés).

Règle de lecture : **implémenté** = code écrit ; **compilé** = `compile*JavaWithJavac` passe ; **testé** = test JVM ou Robolectric ; **DHU** = vu sur la Desktop Head Unit ; **voiture** = vu sur l'écran de la Peugeot e-208. À la date de ce rapport, **rien n'a été vu sur DHU ni en voiture**. Seul fait observé sur le matériel, rapporté par Guillaume : VoltNav Debug, installé avec King Installer, apparaît avec son logo dans le lanceur Android Auto du S26 Ultra et peut y être activé. Ce n'est pas une validation fonctionnelle.

## 1. Audit de l'existant hérité d'Organic Maps

### 1.1 Ce qui est en place et conservé tel quel

| Élément | Où | Constat |
|---|---|---|
| `CarAppService` | `app/.../car/AndroidAutoService.java` (hérite de `libs/car/.../CarAppServiceBase`) | Déclaré dans le manifeste de l'app, `exported="true"`, action `androidx.car.app.CarAppService`, catégorie `androidx.car.app.category.NAVIGATION`. Deuxième filtre `androidx.car.app.action.NAVIGATE` (schémas `geo`, `geo.offline`). Inchangé par Volt. |
| Session | `AndroidAutoSession` / `CarAppSessionBase` | Pile d'écrans : carte, téléchargement des cartes monde si besoin, permission de localisation, écran d'attente si l'affichage est pris par le téléphone. Inchangée. |
| Validation de l'hôte | `CarAppServiceBase.createHostValidator()` | Debug : `ALLOW_ALL_HOSTS_VALIDATOR` (pratique standard pour la DHU). Release : liste `hosts_allowlist_sample` de la bibliothèque (hôtes Google signés). Correct, rien à changer. |
| Métadonnées | manifeste de l'app | `com.google.android.gms.car.application` → `@xml/automotive_app_desc` (`<uses name="template"/>`), `androidx.car.app.minCarApiLevel = 7`. |
| Permissions | `sdk/car` et `libs/car` | `androidx.car.app.NAVIGATION_TEMPLATES`, `androidx.car.app.ACCESS_SURFACE`, localisation. Toutes présentes dans la liste blanche `allowedPermissions` de `app/build.gradle`. |
| Dépendances | `gradle/libs.versions.toml` | `androidx.car.app:app` et `app-projected` 1.8.0-alpha02 (voir 1.4). |
| Rendu de la carte | `sdk/car/.../renderer/SurfaceCallback.java` | La surface fournie par l'hôte reçoit un `VirtualDisplay` + `Presentation` qui héberge la même vue carte que le téléphone. Même moteur, donc même choix Vulkan/OpenGL, même style de carte Volt, même marqueur voiture. |
| Voix | `sdk/.../sound/AudioFocusManager.java` | `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE` + `CONTENT_TYPE_SPEECH` : c'est ce qu'exige Google pour que la voix passe sur les haut-parleurs du véhicule. Inchangé. |
| Notification de navigation | `NavigationService` + `CarAppExtender` | Branchée par `CarAppServiceBase.onCreate()`. La refonte de la notification (PR #4) n'a pas retiré cette extension. |
| Simulation de trajet | `NavigationScreen.onAutoDriveEnabled()` | Implémente le rappel officiel `NavigationManagerCallback.onAutoDriveEnabled` (exigé par Google pour l'examen Play). Déclenchable par adb (voir `ANDROID_AUTO.md`). |
| Écrans | `libs/car/.../screens/` | Carte, conduite libre, recherche, catégories, favoris, fiche lieu, réglages, aide, téléchargement, permissions, erreur, navigation. |

### 1.2 Ce que Volt avait déjà modifié (avant ce chantier)

- `MapScreen` : action batterie « 62 % » en tête de la barre d'actions.
- `NavigationScreen` : action batterie « 62 % → 18 % » à la place de « Simulate Route » (debug) quand la batterie est connue, rafraîchie toutes les 30 s.
- `VoltCarUi` : construction de l'action, estimation à l'arrivée, cas « recharge prévue ».

Relu : pas de défaut trouvé. Le rafraîchissement par `invalidate()` redonne un `NavigationTemplate` : c'est un rafraîchissement, pas une nouvelle étape, donc pas de consommation du quota de templates.

### 1.3 Ce qui était désactivé ou cassé par le fork

| Point | Constat | Traitement |
|---|---|---|
| Distribution pour la voiture | `ANDROID_AUTO.md` affirmait que l'option « Sources inconnues » d'Android Auto suffisait. **Faux** : Google indique que cette option ne s'applique pas aux apps construites avec la Car App Library. | Doc corrigée. King Installer documenté comme expérimental ; partage interne Play documenté comme voie officielle. |
| Texte de permission dans la voiture | « Organic Maps in Android Auto needs location permissions… » | Nouveau texte VoltNav (`volt_aa_request_permission_activity_text`, en/fr). La chaîne générée upstream n'est pas modifiée. |
| Couleurs | Bandeau de manœuvre gris Organic Maps, bouton « Démarrer » vert | Marine et bleu VoltNav. |
| Catégories | Carburant en premier, pas de bornes | « Borne de recharge » en premier, carburant retiré. |
| Simulation en debug | Perdue dès que la batterie est connue (4 actions max) | Remplacée par la commande adb `AUTO_DRIVE`, documentée. Pas de changement de code. |
| Nom, icône | Déjà VoltNav (`libs/branding`), confirmé dans le lanceur Android Auto par Guillaume | Rien à faire. |

Aucune régression fonctionnelle du code Android Auto hérité n'a été trouvée.

### 1.4 Paquet, signature, identité

- Id : `fr.hexoria.volt` (release), `fr.hexoria.volt.debug` (debug). Android Auto ne lie rien à l'id `app.organicmaps` : le service est référencé par nom de classe dans le manifeste de VoltNav.
- `Const.AUTHORITY = "app.organicmaps.api"` sert à des URI internes avec composant explicite ; pas de conflit si Organic Maps est installé à côté.
- Signature debug : `android/app/debug.keystore` est versionné, donc tous les APK debug de la CI ont la même signature et s'installent par-dessus la version précédente sans perdre les cartes.
- Partage interne Play : re-signe avec un certificat de test Google, donc incompatible avec une installation debug existante (désinstaller d'abord).
- Release : pas de clé release VoltNav aujourd'hui. Nécessaire pour la piste de test interne. À créer sur le PC de Guillaume, jamais dans le dépôt.
- Version de la bibliothèque : 1.8.0-alpha02 (héritée d'upstream). Google publie 1.7.0 stable et 1.8.0-rc01 (août 2026, avec un correctif de sécurité). Montée de version **non faite** dans cette PR : PR dédiée #12 (car-app 1.8.0-rc01 + minSdk 23), à tester sur DHU.

## 2. Modifications de cette PR

| Changement | Fichiers | État |
|---|---|---|
| Texte VE à côté de l'heure d'arrivée (`TravelEstimate.setTripText`), forme longue et courte (voir `ANDROID_AUTO.md`) ; préfixe « SIM » pour les données simulées ; rien si la lecture batterie a plus de 2 minutes | `CarTripText.kt` (ev), `VoltCarTrip.java` (nouveau), `NavigationScreen.java` (2 lignes, `onBuiltRoute`, rafraîchissement du trajet), `RoutingUtils.java` (surcharge `createTrip(…, tripText)`) | Testé (JVM + Robolectric) |
| Distance au prochain arrêt de recharge le long de la route (approximation géographique, aucun chiffre si plusieurs passages ambigus) | `RouteCorridor.kmAhead()` (libs/ev) | Testé (13 tests JVM, cas adversariaux compris) |
| Catégorie « Borne de recharge » | `CategoriesScreen.java`, `ic_category_charging.xml` | Compilé |
| Couleurs VoltNav | `Colors.java` | Compilé |
| Texte de permission VoltNav | `RequestPermissionsScreenWithApi.java`, `activity_request_permissions.xml`, `volt_strings.xml` (libs/car) | Compilé |
| Diagnostic « Données fournies par la voiture » | `CarReportedEnergy.kt` (ev), `VoltCarDataProbe.java` (nouveau), `HelpScreen.java`, manifeste `libs/car`, `app/build.gradle` (permission `CAR_FUEL`) | Testé (JVM + Robolectric) |
| Documentation | `ANDROID_AUTO.md` (réécrit), `ROADMAP.md`, `ARCHITECTURE.md`, ce rapport | — |

### 2.1 Choix et justifications

1. **Texte de trajet plutôt qu'un nouvel écran.** `NavigationTemplate` n'accepte pas de panneau libre. Le texte de trajet du `TravelEstimate` est le seul emplacement texte prévu par Google près de l'heure d'arrivée. Google précise qu'il peut s'afficher à côté ou à la place de l'heure : c'est le premier point à regarder sur DHU. S'il remplace l'heure d'arrivée et que c'est gênant, on le retirera.
2. **Doublon avec la barre d'actions.** La batterie est à la fois dans la barre d'actions et près de l'arrivée. Volontaire pour l'alpha : l'action existante a été validée par la contre-expertise de la PR #2, le texte de trajet n'est pas encore vu. Après l'essai, garder l'un des deux libère éventuellement la 4e action.
3. **Distance au prochain arrêt.** Le moteur n'expose pas la distance au prochain point intermédiaire. `VoltCarTrip` reprend le profil de route déjà utilisé par le planificateur (`nativeGetRouteEnergyProfile`), cherche le point de route le plus proche de l'arrêt (précision ~1 km) et retranche la distance déjà parcourue (longueur − restant). Copie du profil limitée à une fois par minute, et refaite après un recalcul d'itinéraire (`onBuiltRoute`, ou restant plus long que la route en cache).
4. **Pas d'arrêts comme destinations du `Trip`.** L'API le permet (pour le tableau de bord et l'affichage tête haute), mais `NavigationScreen` d'upstream exige une seule estimation de destination, et il faudrait une heure d'arrivée par arrêt que le moteur ne donne pas. Reporté.
5. **Catégorie bornes : données OpenStreetMap.** La requête « Borne de recharge » correspond au synonyme de `@charging_station` dans `data/categories.txt` (bornes voiture et vélo). C'est la même requête que la barre de catégories du téléphone. Les bornes IRVE du pack Volt n'y figurent pas encore ; leur disponibilité reste inconnue et n'est pas affichée.
6. **Batterie fournie par la voiture : diagnostic seulement.** Android Auto expose `CarInfo.addEnergyLevelListener` (batterie, autonomie), avec la permission `com.google.android.gms.permission.CAR_FUEL`. Google prévient que les données ne sont pas toujours disponibles et dépendent du véhicule. VoltNav les affiche dans Réglages > Aide avec leur statut (« non fournie », « indisponible »…), sans les injecter dans `VoltVehicle`. Si la e-208 les transmet de façon fiable, ce sera une source sans adaptateur OBD2, à intégrer avec une origine distincte (jamais confondue avec une mesure OBD).
7. **Aucun contournement dans le code.** Pas de détection de King Installer, pas de changement de l'installateur déclaré, pas d'action pendant la conduite au-delà de ce que permettent les templates.

### 2.2 Ce qui n'est pas fait

- Bornes IRVE dans la recherche Android Auto, icônes de bornes dédiées sur la carte voiture.
- Recalcul des arrêts pendant la navigation (déjà absent sur le téléphone).
- Montée de `androidx.car.app` (voir §7).
- Clé release et piste de test interne Play.
- Test automatisé de `VoltCarTrip.createTripText` de bout en bout (appelle le moteur natif, non chargeable en JVM) : la décision (`CarTripText`), la mise en forme (`VoltCarTrip.toCarText`) et la distance (`RouteCorridor.kmAhead`) sont testées séparément.

## 3. Vérifications faites

Dans le conteneur cloud (pas de NDK utilisé, pas d'émulateur : pas de KVM) :

```
cd android
./gradlew :libs:car:compileDebugJavaWithJavac :app:compileGoogleDebugJavaWithJavac
./gradlew :libs:ev:testDebugUnitTest :libs:car:testDebugUnitTest      # 121 tests, 0 échec
./gradlew :libs:ev:ktlintCheck :libs:ev:detektCheck :app:ktlintCheck :app:detektCheck
```

clang-format 20 appliqué aux fichiers Java modifiés. L'APK arm64 complet est construit par la CI `volt-android.yaml` sur la PR (artefact `volt-google-debug-arm64`). `lintAllModules` n'a pas été lancé.

## 4. Méthodes de test (résumé, détail dans `ANDROID_AUTO.md`)

| Méthode | Téléphone | DHU | Voiture | Officielle |
|---|---|---|---|---|
| adb / fichier APK | ✅ | probable | ❌ (source non fiable) | oui, pour le développement |
| King Installer | ✅ | ✅ | constaté : visible dans le lanceur | non, expérimental |
| Partage interne d'application Play | ✅ | ✅ | ✅ (source Play) | oui, APK debug accepté, sans examen |
| Test interne Play | ✅ | ✅ | ✅ | oui, AAB release requis |

## 5. Protocole d'essai en voiture

Préparation (à l'arrêt, Wi-Fi) :

1. Installer l'APK de la PR avec King Installer, par-dessus la version actuelle.
2. Ouvrir VoltNav sur le téléphone une fois ; vérifier que les cartes France sont présentes (le téléchargement en voiture est possible mais long).
3. Brancher le téléphone en USB, ouvrir VoltNav sur l'écran de la voiture.

Contrôles, à noter OK / KO avec photo de l'écran :

| # | Contrôle | Attendu |
|---|---|---|
| 1 | Lancement | Carte affichée, nom VoltNav, pas d'écran noir (Vulkan/OpenGL) |
| 2 | Jour/nuit | La carte suit le mode de l'écran Peugeot |
| 3 | Marqueur | Mini voiture VoltNav, orientée dans le sens de la marche |
| 4 | Recherche | Recherche d'une adresse au clavier (à l'arrêt) puis à la voix |
| 5 | Catégorie | « Borne de recharge » en premier ; liste des bornes proches |
| 6 | Itinéraire | Aperçu, bouton « Démarrer » bleu, lancement du guidage |
| 7 | Guidage | Bandeau marine, flèche, distance, rue, voies |
| 8 | Voix | Instructions sur les haut-parleurs de la voiture, la radio baisse pendant l'annonce |
| 9 | Arrivée | Heure, durée et distance restantes ; noter si « Arrivée ≈ … » ou « ⚡ Recharge dans … » s'affiche, et où |
| 10 | Batterie | « SIM » si le simulateur est actif ; avec l'adaptateur OBD2, valeur cohérente avec le combiné |
| 11 | Téléphone verrouillé | Verrouiller le téléphone en cours de guidage : la navigation continue sur l'écran |
| 12 | Téléphone ↔ voiture | Lancer un itinéraire sur le téléphone, brancher : la voiture reprend le guidage ; et l'inverse |
| 13 | Déconnexion | Débrancher 10 s puis rebrancher en guidage : reprise sans plantage |
| 14 | Aide | Réglages > Aide > « Données fournies par la voiture » : noter exactement le texte affiché (modèle, batterie, autonomie) |
| 15 | Bluetooth OBD | Si l'adaptateur est branché : pas de coupure audio ni de perte de liaison Android Auto |

En cas de plantage : sur le PC, `adb logcat -d > voltnav-auto.txt` juste après, et joindre le fichier.

## 6. Points à contre-expertiser

1. Le texte de trajet doit-il rester si l'hôte Peugeot l'affiche à la place de l'heure d'arrivée ?
2. La précision ~1 km de « Recharge dans N km » suffit-elle, ou faut-il interpoler entre points de route ?
3. Remplacer le carburant par les bornes dans la grille de catégories : OK pour une app réservée aux véhicules électriques ?
4. Montée de `androidx.car.app` : voir §7, PR séparée proposée.
5. La permission `CAR_FUEL` pour un diagnostic : acceptable, ou attendre un usage réel ?

## 7. Corrections après la première contre-expertise (16/12/2026)

| # | Demande | Réponse |
|---|---|---|
| 1 | Fraîcheur, validité numérique et bornes des `CarValue` | `CarReportedEnergy` (ev, Kotlin pur) : valeur affichée seulement si `STATUS_SUCCESS`, finie, batterie dans [0, 100] %, autonomie ≥ 0, reçue il y a 2 minutes au plus (même règle que la lecture OBD2). Sinon « valeur invalide » ou « trop ancienne ». L'âge est mesuré depuis la réception (`elapsedRealtime`) : l'horodatage des `CarValue` n'est pas garanti sur tous les hôtes, et une valeur qui cesse d'arriver doit vieillir quand même. |
| 2 | Cycle de vie des écouteurs | `VoltCarDataProbe` : `start()` idempotent ; modèle et énergie inscrits séparément (l'échec de l'un n'efface pas l'autre) ; `removeEnergyLevelListener` appelé seulement si l'inscription a réussi ; tout rappel reçu après `stop()` est ignoré et ne relance pas l'écran ; rappels sur le fil principal comme `start/stop`, donc sans verrou. |
| 3 | Distinguer les causes | Statuts distincts, chacun avec son libellé : en attente, non fournie par la voiture (`UNIMPLEMENTED`), momentanément indisponible (`UNAVAILABLE`/`UNKNOWN`), trop ancienne, valeur invalide, permission refusée (permission non accordée ou `SecurityException`), non prise en charge par Android Auto (autre exception à l'accès à `CarHardwareManager`). Limite : si l'appareil ne déclare pas du tout la permission `CAR_FUEL`, Android la répond « refusée » ; le libellé sera alors « permission refusée ». |
| 4 | Disparition du texte périmé à l'arrêt | Défaut réel trouvé : le rafraîchissement de 30 s ne faisait que `invalidate()`, qui réutilisait le `Trip` en cache, donc l'ancien texte restait affiché tant qu'aucune position n'arrivait. Il reconstruit maintenant le trajet (`updateTrip`), ce qui recalcule le texte. Délai maximal : 2 min 30 s. Testé : à distance et durée identiques, seul l'horloge avance, le texte passe de « Arrivée » à rien (`CarTripTextTest`). |
| 5 | Contraintes des templates, petits écrans | Barre d'actions inchangée (4 actions max respectées). Texte de trajet en `CarText` avec une variante courte (≤ 12 caractères, « SIM » compris, testé) que l'hôte prend quand la place manque. Ligne de diagnostic : 2 lignes de texte, maximum autorisé pour une ligne de liste ; texte compact « Batterie 54 % · autonomie 182 km ». Catégories : la grille est tronquée à la limite de l'hôte (`CONTENT_LIMIT_TYPE_LIST`), les bornes sont en tête donc toujours visibles. Rien de tout cela n'est vu sur un écran réel. |
| 6 | Tests ciblés | 26 nouveaux tests : `CarReportedEnergyTest` (6), `CarTripTextTest` (5), `VoltCarDataProbeTest` (10, Robolectric, `CarInfo` simulé), `VoltCarTripTest` (5, Robolectric, textes réels en français). Pour cela `libs/car` charge ses ressources dans les tests et fixe Robolectric en SDK 34 (`robolectric.properties`) ; les 15 tests existants du module passent toujours. |
| 7 | Montée de la Car App Library | Étudiée, **non faite ici** (PR séparée). Version actuelle 1.8.0-alpha02 (juin 2025, après le correctif CVE-2024-10382 de 1.7.0-beta03). 1.8.0-rc01 (26/08/2026) contient un correctif de sécurité non détaillé par Google. Obstacle : depuis 1.8.0-alpha03, la bibliothèque exige minSdk 23 alors que VoltNav (comme upstream) est en minSdk 21. Options : monter VoltNav en minSdk 23 (Android 6 ; aucun impact pour un S26 Ultra), ou attendre qu'upstream le fasse. Proposition : PR dédiée « minSdk 23 + car-app 1.8.0-rc01 », testée sur DHU avant fusion. |

Télémétrie commune : la demande (sources Android Auto, OBD2, saisie manuelle, simulation) est portée par le chantier OBD2. Cette PR n'introduit pas d'interface concurrente : `CarReportedEnergy` ne fait que classer ce que la voiture rapporte et pourra devenir l'adaptateur de la source « Android Auto ». Les données Android Auto restent hors des calculs.

## 8. Contre-expertise globale (16/12/2026, section 3)

Réponses point par point, niveaux de preuve et SHA audité : [`reviews/GLOBAL_REVIEW_PR7.md`](reviews/GLOBAL_REVIEW_PR7.md).

## Sources

- Google, « Test Android apps for cars » (sources de confiance, option « Sources inconnues », mode développeur) : https://developer.android.com/training/cars/testing
- Google, « Test your app using the Desktop Head Unit » : https://developer.android.com/training/cars/testing/dhu
- Google, « Build a navigation app » (`onAutoDriveEnabled`, commande `AUTO_DRIVE`, audio de guidage, `TravelEstimate`) : https://developer.android.com/training/cars/apps/navigation
- Google, « Car hardware APIs » (`CarInfo`, `EnergyLevel`, `CAR_FUEL`) : https://developer.android.com/training/cars/apps/library/car-hardware-api
- Google, notes de version `androidx.car.app` : https://developer.android.com/jetpack/androidx/releases/car-app
- Aide Play Console, partage interne d'application : https://support.google.com/googleplay/android-developer/answer/9844679
- Aide Android Developer Console, vérification des développeurs : https://support.google.com/android-developer-console/answer/16561738
