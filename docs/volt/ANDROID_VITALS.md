# Android vitals : suivi technique par Google Play

État au 22/12/2026. Android vitals **complète** la télémétrie VoltNav, il ne la remplace pas. Aucun SDK n'est ajouté : Google Play mesure lui-même, sans code dans l'application.

**À retenir**

- Le bundle contient de quoi lire un plantage : symboles C++ avec les lignes, table R8 et commit. `tools/volt/play_bundle.py` **refuse** un bundle à qui il en manque un.
- Android vitals sera probablement **presque vide pendant le test interne**. Il faut assez d'utilisateurs pour que Google publie un chiffre. La télémétrie VoltNav reste la source principale pendant les tests.
- Rien n'est encore vérifié dans une vraie Console : aucune version n'a été envoyée.

## 1. Ce que contient le premier envoi

| Élément | Source | Vérifié |
|---|---|---|
| Symboles C++ de `liborganicmaps.so`, avec fichiers et lignes | `ndk.debugSymbolLevel = 'full'` (`app/build.gradle`) | Oui, dans un bundle `googlePlaytest` compilé le 22/12 : 260 Mo, 59 Mo compressés, même `build-id` que la bibliothèque livrée |
| Table R8 (`proguard.map`) | `minifyEnabled true` | Oui, même bundle |
| Commit Git | `META-INF/version-control-info.textproto` | **Corrigé le 22/12.** Le module Android cherche `.git` à côté de `gradlew` et écrivait `NO_SUPPORTED_VCS_FOUND`. `app/build.gradle` y écrit maintenant le commit |
| Symboles d'ONNX Runtime (voix) | Bibliothèque livrée sans symboles | Absents. Un plantage dans cette bibliothèque reste illisible |

Google n'applique les symboles qu'aux **plantages suivants** : ils doivent être dans l'envoi, pas après ([aide](https://support.google.com/googleplay/android-developer/answer/9848633?hl=en)). Ses pages donnent deux tailles maximales, 800 Mo et [1,6 Go](https://developer.android.com/build/include-native-symbols) ; nous sommes loin des deux.

**Du plantage au code.** La Console donne le `versionCode`, et l'API le commit lu dans le bundle. `play_bundle.py` affiche `version_code`, `commit` et `build_ids`, à recopier dans `docs/volt/releases/RELEASES.json`. Le même `versionCode` figure dans la télémétrie : les deux sources se rejoignent par lui, jamais par une personne. Archiver le bundle : il contient les symboles et la table.

## 2. Ce qui est suivi

| Sujet | Android vitals | Télémétrie VoltNav (si le niveau est choisi) |
|---|---|---|
| Plantages | Taux et piles regroupées. Alerte à **1,09 %** des utilisateurs du jour | Rapport détaillé, dernières lignes du journal |
| Blocages (ANR) | Taux et piles. Alerte à **0,47 %** | Sorties `ANR` avec trace |
| Batterie du téléphone | Verrous de veille (alerte à 5 % des sessions, plus de 3 h), réveils, Wi-Fi et réseau en arrière-plan | Niveau du téléphone par session |
| Fluidité, démarrage | Démarrage lent, rendu lent | Images par seconde, latence |
| Mémoire | Mémoire, bitmaps, arrêts par manque de mémoire | Mémoire par session |
| Recherche, navigation, énergie, OBD2, Android Auto | **Rien** | Tout le suivi métier |

Seuils : [Android vitals](https://developer.android.com/google/play/vitals), évalués sur 28 jours. Le rendu lent mesure les vues Android : il dit peu de la carte, dessinée par notre moteur C++.

## 3. Limites, surtout en test interne et fermé

Écrit par Google :

- seulement les appareils **certifiés**, l'application **installée depuis Google Play** et les personnes qui ont accepté, dans Android, de partager l'usage et les diagnostics. Une APK installée à la main n'apparaît jamais ;
- rien ne s'affiche sans assez de données, pour protéger les personnes. Le seuil n'est pas publié ;
- mise à jour quotidienne ; 90 jours dans la Console, 3 ans par l'API ([aide](https://support.google.com/googleplay/android-developer/answer/9844486?hl=en-GB)) ;
- l'API sait isoler les testeurs (`userCohort: APP_TESTERS`, « utilisateurs inscrits comme testeurs ») ([référence](https://developers.google.com/play/developer/reporting/reference/rest/v1beta1/vitals.crashrate/query)).

**Google ne dit pas, dans les pages consultées, si le test interne ou fermé est inclus ou exclu.** L'existence du groupe `APP_TESTERS` laisse penser que des testeurs sont comptés. Avec quelques proches (100 au plus en test interne), les taux seront sans doute vides ; des piles isolées peuvent apparaître. À constater après le premier envoi.

Ne pas confondre avec le **rapport avant lancement**, que Google fait sur ses propres appareils.

## 4. API Play Developer Reporting : étude

**Recommandation : ne pas la brancher pour l'Alpha 6.** Elle n'aurait rien à afficher avec quelques testeurs. À reprendre au test fermé, quand la Console montre des chiffres.

- **Ce qu'elle donne** : plantages, ANR, démarrage lent, rendu lent, réveils, verrous de veille, mémoire, arrêts par manque de mémoire, anomalies, groupes d'erreurs et piles, avec `vcsInformation`. Filtres par `versionCode`, modèle, version d'Android, pays ([ressources](https://developers.google.com/play/developer/reporting/reference/rest)). Le nombre d'utilisateurs est arrondi.
- **Accès** : OAuth `playdeveloperreporting`, compte de service Google Cloud avec la seule permission « Voir les informations sur l'application (lecture seule) ». La création du compte de service et sa clé reviennent à Guillaume ; la clé reste sur le VPS, jamais dans le dépôt.
- **Intégration prévue** : une lecture par jour depuis le serveur des testeurs, un tableau de chiffres agrégés par `versionCode` à côté des nôtres, avec la mention « Google Play ». Aucune jointure avec un testeur : ces données n'ont pas d'identifiant.
- **Coût et quota** : pas trouvés dans les pages consultées, à lire dans la console Google Cloud avant d'activer.

## 5. Confidentialité

- **CSV : inchangé.** Google définit « collecter » comme l'envoi de données par l'application hors de l'appareil. Ici, c'est Google Play et Android qui mesurent, avec l'accord donné dans Android. C'est notre lecture : la page de Google ne cite pas Android vitals. Les journaux de plantage et diagnostics sont de toute façon déjà déclarés pour notre propre télémétrie.
- **Politique : une phrase à ajouter.** « Si vous avez accepté de partager l'usage et les diagnostics dans Android, Google Play nous transmet des statistiques techniques et des rapports de plantage sans votre identité. Ce réglage se change dans Android, pas dans VoltNav. »
- « Désactiver la télémétrie » dans VoltNav n'agit donc pas sur Android vitals. À dire clairement.

## 6. À faire après le premier envoi

1. Console > Explorateur d'app bundles > Téléchargements : la table et les symboles sont listés.
2. Une semaine plus tard, Android vitals : noter ce qui s'affiche réellement pour le test interne, et corriger le §3.
3. À chaque version : regarder plantages, ANR et verrous de veille avant d'élargir le groupe.
