# Test interne Google Play : préparation technique (Alpha 4.5)

État au 18/12/2026, branche `a45/garage`. Préparation dans le dépôt seulement : **aucun bundle signé, aucune clé, aucune console, aucun envoi**. Procédure côté Console : `PLAY_TEST_INTERNE.md` (dossier Alpha 4.5) ; audit : `DOSSIER_CONCEPTION_ALPHA45.md` §8.

**Verdict : pas prêt pour les proches.**
- La licence des cartes Organic Maps bloque (§2).
- Il reste aussi les défauts Alpha 4 n° 1 à 3, les identifiants OSM d'Organic Maps et l'absence de clé d'importation.

## 1. Variante à publier

| Point | État vérifié | Remarque |
|---|---|---|
| Identifiant | `fr.hexoria.volt` (`android/build.gradle`) | Publier le buildType **`release`**, saveur `google`. Ne jamais publier `.beta` ni `.debug` : l'identifiant d'une fiche Play est définitif. |
| Tâche | `./gradlew :app:bundleGoogleRelease` | Pas de `-Parm64` : sans filtre, les 4 ABI sont incluses et Play découpe l'AAB par ABI. |
| Signature | `signingConfigs.release` lit `app/secure.properties`, absent du dépôt (« release signing keys are unavailable ») | Non modifiée. La clé d'importation reste chez Guillaume. Play App Signing garde la clé d'application. |
| versionCode | `tools/unix/version.sh android_code` = 30 000 000 + minutes depuis le 01/01/2026 à l'heure du commit (UTC) | Toujours croissant d'un commit plus récent à l'autre, toutes branches confondues. Exemple au SHA 5b557985 : 30506016. Inscrire chaque bundle dans `docs/volt/releases/RELEASES.json`. Deux bundles du même commit ont le même code : Play refusera le second. |
| versionName | `AAAA.MM.JJ-N-Google` | Visible dans À propos avec le SHA (`VOLT_COMMIT`). |
| Minification | `release` : `minifyEnabled true`, `shrinkResources = true`, `proguard-android-optimize.txt` + `proguard-rules.pro` | Conserver `app/build/outputs/mapping/googleRelease/mapping.txt`, les `.so` non strippés et leur BuildId avec le SHA. |
| SDK | min 23, cible 36, compilation 37 (`gradle.properties`) | La cible exigée par Play pour une nouvelle app est à revérifier dans la Console le jour de l'envoi. |
| Firebase | Désactivé hors `beta` (et seulement si `google-services.json` existe) | Pas de Crashlytics dans `release` : aucun envoi automatique de plantage. |
| Télémétrie de test | `VOLT_TELEMETRY_ALLOWED=false` hors debug, URL vide | La ligne « Données de test » est maintenant **retirée** des réglages hors debug ; avant, elle s'affichait comme « indisponible ». |
| Outils de développement | **Nouveau** : `BuildConfig.VOLT_DEV_TOOLS`, `true` en debug seulement (`app/build.gradle`), lu par `fr.hexoria.volt.app.VoltDevTools` | Voir §4. |
| Permissions | `checkGoogleReleaseApkPermissions` est lancée après `assembleGoogleRelease` (liste blanche de `app/build.gradle`) | Ne s'applique qu'aux APK. Pour l'AAB, lancer `assembleGoogleRelease` une fois, ou vérifier avec `bundletool dump manifest`. |
| Alignement 16 Ko | ELF arm64 alignés (candidate 3) | `bundletool dump config` : attendu `PAGE_ALIGNMENT_16K`. |

## 2. Licence et attributions

**Bloquant, non résolu ici.** Les fichiers `.mwm`/`.bin` téléchargés depuis les serveurs Organic Maps relèvent de leur licence de données (DATA_LICENSE). Pour une app rebaptisée, il faut :
- leur **accord écrit** ;
- la mention « © OpenStreetMap and Organic Maps » avec liens, sur la carte, dans À propos et dans le menu.

Cela vaut même pour 5 proches. Deux voies sont possibles :
- demander l'accord (brouillon à valider par Guillaume, rien d'envoyé) ;
- produire nos propres cartes (étude PR #36).

Vérifié ou ajouté dans cette branche :

| Endroit | Contenu |
|---|---|
| À propos, carte « Données » | « Données cartographiques : © contributeurs OpenStreetMap (lien `openstreetmap.org/copyright`), licence ODbL. Fichiers de cartes : © Organic Maps (lien `organicmaps.app`) ». Les liens sont cliquables. Avant, seul © OpenStreetMap figurait. |
| À propos, rubrique « Projet » | Lignes « Organic Maps » (`organicmaps.app`) et « OpenStreetMap » (`openstreetmap.org/about`). La mention « VoltNav est construit sur Organic Maps… sans lien avec l'équipe » est conservée. |
| Réglages (fin de l'écran principal) | « Données cartographiques © contributeurs OpenStreetMap et © Organic Maps ». Ouvre À propos. |
| Licences open source | `copyright.html` (amont), qui nomme Organic Maps. |
| Cartes autour de vous | « Les cartes viennent des serveurs Organic Maps, avec les données OpenStreetMap ». |
| **Sur la carte** | **Hors périmètre de ce chantier** : `MwmActivity` / accueil. La maquette d'accueil prévoit « © OpenStreetMap · Organic Maps » au-dessus du volet. Elle reste à intégrer et à vérifier sur l'émulateur. |
| **Menu « Plus »** | Pas de mention aujourd'hui (`MwmActivity.getMenuBottomSheetItems`, hors périmètre). |

## 3. Liens « Organic Maps » encore présents

| Lien | Visible ? | État |
|---|---|---|
| `HelpActivity` / `HelpFragment` : site, actualités, Telegram, Instagram, X, Mastodon, FAQ, conditions, confidentialité, don, e-mail « Organic Maps » | **Non** : `pref_help` n'est plus dans `prefs_main.xml`, et le bouton logo de la carte ouvre À propos VoltNav. | Code mort atteignable seulement par un intent explicite. À supprimer ou rebrander plus tard (fichiers amont). |
| `DonationView`, entrée « Faire un don » du menu | Non (retirée du menu « Plus » ; vue seulement dans `HelpFragment`) | OK |
| `PlacePageProductsFragment` (dons Organic Maps sur la fiche d'un lieu) | **À vérifier** : dépend de la configuration « products » servie par le serveur de métadonnées Organic Maps | Hors périmètre (fiche lieu). À tester sur l'émulateur avant l'envoi. |
| Partage de position (« Partager ma position », fiche lieu) | **Oui** : liens `https://omaps.app/…` (C++ `libs/ge0/url_generator.cpp`) | Hors périmètre (C++ amont). Le destinataire voit un domaine Organic Maps. À décider : garder (le lien ouvre aussi Organic Maps) ou remplacer par un lien géo neutre (`geo:`). |
| Commandes de recherche `?emulateBadStorage`, `?emulateJavaCrash`, `?emulateNativeCrash`, `?pushToken` | Oui, dans toutes les variantes, en tapant la commande | Amont (`SearchFragment.java`, hors périmètre). Proposition : ne les enregistrer que si `VoltDevTools.enabled`. |
| Éditeur OSM | Oui : identifiants OAuth d'Organic Maps (`private.h`) | Bloquant de l'audit : créer l'application OSM VoltNav, ou désactiver l'édition dans la variante des proches. |
| Rapport de bug / retour | Non : objet « VoltNav Feedback », `SUPPORT_MAIL` vide, feuille de partage sans destinataire | Déjà Volt. Aucune adresse de support VoltNav pour l'instant (à créer par Guillaume pour la fiche Play). |
| Noter l'app | `REVIEW_URL` = `market://details?id=fr.hexoria.volt` | Déjà Volt |
| Code source | `github.com/GuillaumeDavid23/volt` | Déjà Volt |

Aucun lien purement Volt pointant vers Organic Maps n'a été trouvé dans les écrans de ce chantier : il n'y avait donc rien à corriger dans ce périmètre.

## 4. Outils de développement masqués hors debug

`BuildConfig.VOLT_DEV_TOOLS` vaut `false` par défaut et `true` dans le buildType `debug`. Il est donc `false` en `release`, `beta` et `profileable`. Rien n'est supprimé en debug.

| Outil | Hors debug |
|---|---|
| Laboratoire OBD2 (`ObdLabActivity`) | Lignes masquées (tableau de bord véhicule, écran adaptateur OBD2). L'activité se ferme si un intent l'ouvre quand même. |
| Laboratoire énergétique (`EnergyLabActivity`) | Même chose |
| Simulateur OBD2 (interrupteur « Simulation ») | Ligne masquée |
| Données de test (télémétrie) | Ligne retirée des réglages |

Ce qui reste visible hors debug, hors périmètre de ce chantier (fichiers non modifiés) :
- **Laboratoire de voix** (`VoiceLabActivity`) et **laboratoire VoltNav Natural** (`NaturalLabActivity`) : ouverts depuis `VoiceSettingsActivity` et `NaturalVoiceCard`. À masquer derrière `VoltDevTools.enabled`.
- **Préférence de simulation déjà active** : `VoltSetup.isSimulation` n'est pas filtrée par le drapeau. En pratique, aucune installation Play ne peut l'avoir activée, puisque l'identifiant et la signature diffèrent de debug. `ObdSetupActivity` l'éteint aussi à la configuration d'un vrai adaptateur.
- **Commandes de recherche amont** (§3).
- **Moteur de routage expérimental** (Réglages > Navigation) : fonction, pas outil de développement. Il est conservé.

## 5. Permissions déclarées et justification Play

Permissions de l'APK `googleRelease`, d'après la liste blanche de `app/build.gradle` et les manifestes `app`, `sdk`, `sdk/car`, `libs/car` et `libs/routing` :

| Permission | Usage VoltNav | Déclaration Play |
|---|---|---|
| `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` | Position sur la carte, guidage, cartes autour de vous | Section « Sécurité des données » : position précise, traitée sur l'appareil. |
| `ACCESS_BACKGROUND_LOCATION` | **Non déclarée** | Aucune déclaration « position en arrière-plan ». Le guidage écran éteint passe par un service de premier plan. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION` | Guidage (`libs/routing` : service `location`) et enregistrement de trace (`TrackRecordingService`) | **Formulaire « services de premier plan »** dans la Console : type `location`, cas « navigation ». Vidéo de démonstration à fournir. |
| `FOREGROUND_SERVICE_DATA_SYNC` | Téléchargement des cartes (`DownloaderService`) | Même formulaire, type `dataSync` (« transfert de données lancé par l'utilisateur »). Vidéo. |
| `POST_NOTIFICATIONS` | Notification de guidage, téléchargements, alertes de conduite | Aucune déclaration spéciale (permission d'exécution). |
| `POST_PROMOTED_NOTIFICATIONS` | Live Updates Android 16 de la notification de guidage | Permission normale |
| `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` (`neverForLocation`), `BLUETOOTH`/`BLUETOOTH_ADMIN` (≤ API 30) | Adaptateur OBD2 (lecture seule, services 01/09/22) | Aucun formulaire. Le scan ne sert pas à localiser. Avant Android 12, le scan BLE exige la position (déjà demandée). |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Cartes, bornes, météo, modèles de voix | Section « Sécurité des données » |
| `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` | Bibliothèques AndroidX (JobIntentService, WorkManager) | Aucune |
| `READ_EXTERNAL_STORAGE` (≤ API 22) | Amont, anciens appareils | Aucune |
| `androidx.car.app.NAVIGATION_TEMPLATES`, `ACCESS_SURFACE` | Android Auto (catégorie NAVIGATION) | Opt-in Android Auto au premier envoi. Pas de revue en test interne. |
| `com.google.android.gms.permission.CAR_FUEL` | Niveau de batterie rapporté par la voiture (diagnostic Android Auto) | Aucune |

## 6. Ce que Guillaume fait lui-même

1. **Licence** : décider entre l'accord écrit d'Organic Maps et des cartes propres (§2). Rien ne part avant.
2. **Clé d'importation** : la créer sur son PC (`keytool -genkeypair …`) et écrire `android/app/secure.properties` hors dépôt (`spropStoreFile`, `spropStorePassword`, `spropKeyAlias`, `spropKeyPassword`). Jamais de clé debug sur Play. Sauvegarder la clé hors du PC.
3. **Console Play** :
   - compte développeur ;
   - création de l'app « VoltNav » (`fr.hexoria.volt`, français, gratuite) ;
   - activation de Play App Signing.
4. **Fiche** : nom, descriptions, icône 512 px, image de présentation, captures. Les captures doivent venir d'un vrai téléphone ou de l'émulateur, pas des maquettes.
5. **Règles de confidentialité** : publier une page, puis remplir le questionnaire **Sécurité des données**. Points à couvrir :
   - position : traitée sur l'appareil ;
   - météo : points de l'itinéraire arrondis envoyés à MET Norway ;
   - téléchargements : cartes (serveurs Organic Maps), bornes (transport.data.gouv.fr), modèles de voix (Hugging Face) ;
   - aucune télémétrie ni rapport automatique en `release` ;
   - retours de trajet gardés sur le téléphone.
6. **Déclarations** : services de premier plan `location` et `dataSync` (vidéos), classification du contenu, public cible, publicités (aucune), accès à l'app (aucun compte requis).
7. **Testeurs** : liste d'adresses du test interne (5 à 10 proches, 100 au maximum), puis lien de participation.
8. **Bundle** : `./gradlew :app:bundleGoogleRelease` sur son PC, au SHA validé. Vérifications : `bundletool` (alignement, manifeste, permissions). Archiver `mapping.txt` et les symboles natifs. Inscrire la version dans `RELEASES.json`. Import manuel dans la Console : le plugin `play` est présent, mais aucune clé de service n'est configurée et aucun envoi automatique n'est prévu.

## 7. Contrôles avant l'envoi (checklist)

- [ ] Accord de licence Organic Maps obtenu, ou cartes propres en place.
- [ ] Mention « © OpenStreetMap et Organic Maps » visible sur la carte (accueil) et dans le menu, en plus d'À propos et des Réglages.
- [ ] Identifiants OSM VoltNav, ou édition désactivée.
- [ ] Laboratoires de voix masqués hors debug, et commandes `?emulate…` limitées au debug.
- [ ] Défauts Alpha 4 n° 1 à 3 corrigés.
- [ ] `assembleGoogleRelease` : `checkGoogleReleaseApkPermissions` vert.
- [ ] Bundle installé depuis le canal interne sur un vrai téléphone. Vérifier : pas de laboratoire OBD2/énergie, pas de simulation, pas de « Données de test ».
- [ ] Fiche de dons Organic Maps absente des fiches de lieux (§3).
- [ ] versionCode supérieur au précédent, inscrit dans `RELEASES.json`.
