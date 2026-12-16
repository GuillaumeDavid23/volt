# Revue : finalisation du branding VoltNav

- Branche : `claude/project-thread-xyktyl`, partie de `main` à `ad48bc9f` (alpha consolidée).
- SHA audité (code) : `7a6601f5`. Ce rapport est ajouté dans le commit suivant.
- Rien n'est fusionné dans `main`. Signature, `applicationId` (`fr.hexoria.volt`), namespaces et packages inchangés.
- À fusionner **après** la livraison de l'APK alpha : rien ici n'est nécessaire à l'alpha.

## 1. Ce qui change

| Domaine | Avant | Après | Fichier |
|---|---|---|---|
| Projet Gradle | `rootProject.name = 'Organic Maps'` (affiché « Gradle Root Project » dans la CI) | `'VoltNav'` | `android/settings.gradle` |
| Rapports de bug et avis | Envoyés à `android@`, `googleplay@`, `apk@`, `fdroid@`, `huawei@organicmaps.app`, objet « Organic Maps Bugreport » | Feuille de partage **sans destinataire** (l'utilisateur choisit), objet « VoltNav Bugreport » / « VoltNav Feedback » | `android/app/build.gradle` (`SUPPORT_MAIL` vide), `Utils.java` |
| Presse-papiers | Libellé « Organic Maps: … » | « VoltNav: … » | `Utils.java` |
| Éditeur OSM | « …modifiés avec Organic Maps », « Organic Maps ne permet d'ajouter… », « principale source de données d'Organic Maps » | VoltNav ; le lien vers le guide d'édition reste celui d'Organic Maps et le dit (« Le guide d'Organic Maps ») | `fragment_editor.xml`, `item_feature_category_footer.xml`, `fragment_osm_login.xml` (portrait, paysage), `volt_ui_strings.xml` (en, fr) |
| Partage de ma position | « Je suis ici sur Organic Maps » (aussi transmis au moteur C++) | « Je suis ici sur VoltNav » : l'app redéfinit `share_my_position` du SDK (même nom, en et fr) | `volt_ui_strings.xml` |
| Icône Android 7.1 et moins | PNG Organic Maps (feuilles vertes ; debug : papier quadrillé ; beta : marron) | PNG VoltNav générés depuis la géométrie de l'icône adaptative, carré arrondi et rond, 5 densités | `libs/branding/src/main/res/mipmap-*`, `tools/volt/legacy_launcher_icons.py` |
| PNG inutilisés | `ic_launcher_foreground.png` (main, debug) et icônes debug/beta Organic Maps | Supprimés : debug et beta reprennent l'icône principale, comme déjà sur Android 8+ | `libs/branding/src/{debug,beta}` |
| Couleur des notifications | `logo` = `#006C35` (vert Organic Maps), utilisée par le guidage, le téléchargement, l'enregistrement de trace, la permission AA | `#0079A3` (jour), `#00C8FF` (nuit), palette `docs/branding` | `libs/branding/src/main/res/values*/colors.xml` |
| Workflows et artefacts CI | `Volt Android`, artefact `volt-google-debug-arm64-<sha>` | **Confié au fil « Optimiser la CI GitHub Actions »** pour éviter deux PR sur les mêmes fichiers : `VoltNav Android`, `VoltNav-google-debug-arm64-<sha>`, `VoltNav-ev-test-report` (accord écrit du fil CI). Cette PR ne touche aucun workflow. | `.github/workflows/volt-android.yaml` (PR CI) |

Déjà VoltNav avant ce chantier (vérifié, rien à faire) : nom de l'app (`VoltNav`, `VoltNav Debug`, `VoltNav Beta`), icône adaptative, splash (`ic_splash*`), `logo.xml`, fichier APK `VoltNav-<versionCode>-google-debug[-<sha>].apk`, écran À propos VoltNav, textes Android Auto (`volt_aa_*`, `volt_car_*` des PR #7 et #8 : permission, écran téléphone/voiture), partage de lieu et de favoris, avertissements de stockage et d'enregistrement de trace, entrée « Faire un don » retirée.

## 2. Ce qui reste « Organic Maps », volontairement

| Élément | Raison |
|---|---|
| `NOTICE`, `data/copyright.html`, À propos (« VoltNav est construit sur Organic Maps… », lien vers le projet) | Mentions légales et attribution exigées par la licence Apache 2.0. |
| Packages `app.organicmaps.*`, namespace Gradle, classes `OrganicMaps.java`, JNI, C++ | Identifiants techniques ; les renommer casserait les fusions upstream sans rien apporter à l'utilisateur. |
| Métadonnées de publication du SDK (`groovy/publishing.gradle`, `sdk/build.gradle`, `sdk/car/build.gradle`) | Décrivent le SDK Organic Maps ; VoltNav ne le publie pas. |
| Liens partagés `omaps.app` : « Ouvrir dans Organic Maps ou dans un navigateur », « Obtenir Organic Maps » (`share_open_in_om_or_browser`, `share_get_om`) | Exact : le lien généré pointe vers `omaps.app`, qui ouvre Organic Maps ou le navigateur. Les remplacer par « VoltNav » serait faux. À revoir si VoltNav a un jour son propre domaine de partage. |
| Liens vers la documentation Organic Maps : réauthentification OSM (`alert_reauth_message`), guide d'édition avancée, aide sur les voix Android (`tts_info_link`) | Ce sont les pages techniques valables pour ce code ; VoltNav n'a pas d'équivalent. |
| Écran d'aide hérité (`HelpActivity`, `HelpFragment`, `FaqFragment` : site, réseaux sociaux, « Soutenir Organic Maps », `data/faq.html`) | Plus aucune entrée depuis l'UI 2.0 (`pref_help` absent de `prefs_main.xml`, activité non exportée). Code laissé pour les fusions upstream. |
| Encart « produits » de la fiche lieu (`support_organic_maps`) | Masqué par l'UI 2.0 (`PlacePageView.java`). |
| Module `wear` (`app_name` « Organic Maps ») | Non construit par la CI VoltNav ni livré. |
| Workflows upstream désactivés (`android-*.yaml`, `ios-*.yaml`…) | Fichiers upstream inactifs ; les renommer créerait des conflits à chaque fusion. |
| Fiches magasins (`android/app/src/*/play/`) | Hors APK. À réécrire avant toute publication sur un magasin. |
| Téléchargement des cartes depuis les serveurs Organic Maps | Problème connu (README), hors périmètre : à régler avant diffusion publique. |
| `base_accent` (bleu `#249CF2` hérité) | Relève du thème de l'UI 2.0 (clôturée pour cette version). |

## 3. Limites connues

- Les textes `volt_*` n'existent qu'en anglais et en français, comme le reste de l'UI 2.0 : dans une autre langue, ces écrans affichent l'anglais VoltNav. `share_my_position` garde la traduction Organic Maps dans les langues autres qu'en/fr (la redéfinition ne couvre que `values` et `values-fr`).
- Plus d'adresse de support : un rapport de bug ouvre la feuille de partage sans destinataire. À brancher sur une adresse VoltNav quand Guillaume en aura une (`SUPPORT_MAIL` dans `android/app/build.gradle`).
- Sur Android 7.1 et moins, l'icône debug n'est plus visuellement distincte de la release (c'était déjà le cas sur Android 8+ depuis l'alpha).
- Changer `rootProject.name` invalide le cache de configuration Gradle une fois ; le cache des dépendances (`gradle/actions/setup-gradle`) n'en dépend pas.

## 4. Vérifications

Faites dans le cloud sur `7a6601f5` :

- `./gradlew :app:processGoogleDebugResources :app:compileGoogleDebugJavaWithJavac` : OK. Ressources fusionnées contrôlées : `share_my_position` = « I am here on VoltNav » / « Je suis ici sur VoltNav », `logo` = `#FF0079A3` / nuit `#FF00C8FF`, `BuildConfig.SUPPORT_MAIL = ""`.
- `./gradlew :libs:ev:testDebugUnitTest :libs:ev:ktlintCheck :libs:ev:detektCheck :app:ktlintCheck :app:detektCheck` : OK.
- `:app:lintGoogleDebug` : 5 erreurs, **toutes présentes sur `main` avant ce chantier** et hors des fichiers modifiés (`BleObdTransport.kt:186` et `:269` WrongConstant ; `BaseXmlSettingsFragment.java:37`, `VoltSettingsCards.kt:98-99` RestrictedApi). Le lint ne fait pas partie de la CI VoltNav. Aucune alerte nouvelle sur les fichiers touchés.
- Icônes : rendu des PNG contrôlé visuellement sur fond clair et gris.

Non fait : aucun essai sur téléphone, ni sur Android 7 ou moins, ni dans Android Auto. Le build APK complet (NDK) sera fait par la CI de la PR.

## 5. Pour la contre-expertise

1. Le choix « pas de destinataire » pour les rapports de bug plutôt qu'une adresse VoltNav provisoire.
2. Les liens `omaps.app` et la doc Organic Maps gardés tels quels (§2).
3. La redéfinition de `share_my_position` par nom dans l'app plutôt qu'une modification du SDK upstream.
