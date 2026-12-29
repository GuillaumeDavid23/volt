# Mettre VoltNav à jour à distance

État au 29/12/2026. Le code est dans la 6.2 (PR 286). Demande de Guillaume du 27/12 : une expérience proche d'Expo Update, sans React Native et en gardant l'architecture native.

**Première publication en ligne depuis le 29/12/2026, 18h24 (Paris)**, lisible sans compte : les tables de l'app 6.2, plus un fichier de réglages vide. Le code de l'app l'a lue depuis le vrai serveur, sur ordinateur (§5). Rien n'a encore été essayé sur un téléphone, dans Android Auto ou avec Google Play.

## 1. Deux voies, jamais mélangées

| Voie | Ce qui passe par là | Qui installe |
|---|---|---|
| **Données** (serveur VoltNav) | Fichiers signés : cartes, recherche, bornes, tarifs, véhicules, réglages bornés | VoltNav |
| **Application** (Google Play) | Tout ce qui est du code : Kotlin, Java, C++, bibliothèques, styles compilés | Google Play |

Aucun code n'est téléchargé en dehors de Google Play : son règlement l'interdit. La version Google Play ne contient ni `REQUEST_INSTALL_PACKAGES` ni le canal privé (`checkGooglePlaytestPublicApkManifest`, `play_bundle.py`). Le canal privé des APK de test ([UPDATES.md](UPDATES.md)) ne change pas.

## 2. Ce qui se met à jour sans Google Play

| Donnée | Sans nouvelle version ? | Comment |
|---|---|---|
| Prix et enseignes des carburants, trafic | Oui, déjà en service | Service existant, prix toutes les heures |
| Recherche détaillée (adresses, commerces) | Oui, déjà en service, sans compte depuis le 27/12 | Packs signés par pays, vérifiés à l'ouverture de l'app |
| Catalogue automobile, courbes de recharge des véhicules | Oui, dès la première version qui contient ce socle | Table `vehicles` |
| Bornes de recharge | Oui, même condition. La mise à jour manuelle par le fichier national reste possible | Table `chargers` |
| Tarifs des bornes, points de recharge, restauration près des bornes | Oui, même condition | Tables `charge-tariffs`, `charge-points`, `charger-food` |
| Tarifs des péages | Oui, même condition | Table `tolls` |
| Paramètres d'énergie et de planification | Seulement les trois du §4, entre des bornes fixées dans l'app | Table `settings` |
| Fonctions déjà présentes dans l'app | Seulement les trois du §4, pour une part des téléphones | Table `settings` |
| Nouvelle version des cartes | Oui dans les APK de test. Pour Google Play, possible après activation de `maps_from_catalog`, éteint par défaut | Catalogue signé existant |
| Styles de carte, icônes, couleurs | **Non** : compilés dans l'app avec le moteur | Google Play |
| Textes, écrans, nouvelles fonctions, moteur d'itinéraire, corrections de code | **Non** | Google Play |
| Nouveau format d'un fichier | **Non** : l'app ignore un format qu'elle ne connaît pas (`format_schema`, `min_app`) | Google Play d'abord, données ensuite |

Une voiture déjà enregistrée dans « Mes véhicules » garde ses valeurs : le nouveau catalogue sert aux ajouts suivants.

**Côté serveur**, `/packs/XV/` est ouvert à deux endroits : la liste `@voltpublic` du Caddy et le nginx des fichiers publics ([maps_server](../../tools/volt/maps_server/README.md)). Une réinstallation doit garder les deux. Pour tout arrêter, retirer `/packs/XV/*` de la liste et recharger : les téléphones gardent ce qu'ils ont.

## 3. Comment une table arrive sur le téléphone

Rien de nouveau n'est installé sur le serveur : une publication est un manifeste de packs ([DATA_CONTRACT.md](DATA_CONTRACT.md) §3) du pseudo-pays `XV`, signé avec la clé de données existante ([DATA_KEYS.md](DATA_KEYS.md)).

1. **Vérification** une fois par jour en arrière-plan (WorkManager, avec réseau), jamais pendant un guidage, ou avec le bouton « Rechercher des mises à jour ».
2. **Contrôle** de la signature Ed25519, de la date de publication (jamais plus ancienne que la dernière acceptée), de la part de téléphones visée, du format et de la version minimale de l'app.
3. **Téléchargement** des seuls fichiers qui changent. L'ensemble pèse environ 2,5 Mo. Jusqu'à 4 Mo, il passe en données mobiles. Au-delà, il suit le réglage « Gros fichiers en Wi-Fi uniquement ».
4. **Lecture par le vrai code de l'app** : taille, SHA-256, puis au moins 80 % du nombre de lignes en service. Un seul fichier refusé refuse toute la publication.
5. **Attente** : la publication est mise de côté en entier (`TableStore`, fichier d'état remplacé par renommage).
6. **Mise en service au démarrage suivant de l'app, seulement si aucun trajet n'est en cours ou à reprendre.** Un calcul ne change donc jamais de paramètres en route.

Entre le fichier du serveur et celui de l'APK, le plus récent gagne. `replaces` permet de remplacer un fichier erroné de l'APK par un plus ancien.

**Retour arrière**

| Cas | Effet |
|---|---|
| Deux plantages dans les 3 jours qui suivent un changement (Android 11 et plus) | Le téléphone reprend seul la publication précédente et refuse celle-ci pour de bon |
| Fichier abîmé sur le téléphone | Le fichier de l'APK sert aussitôt, le bon est retéléchargé à la vérification suivante |
| `voltmaps-vps rollback-packs XV` sur le serveur | Arrête la diffusion. Les téléphones déjà à jour ne reculent pas : une date plus ancienne est ignorée |
| Nouveau manifeste signé, daté d'aujourd'hui, avec les anciens fichiers | Ramène tous les téléphones en arrière. Ajouter `replaces` si l'APK est plus récent |
| Manifeste signé sans la table | Ramène à celle de l'APK |

La part de téléphones (`rollout`) utilise un nombre tiré au hasard sur le téléphone. Il n'est jamais envoyé.

## 4. Réglages autorisés à distance

Liste fermée, dans `RemoteSettings.kt`. Une valeur hors bornes refuse tout le fichier.

| Nom | Par défaut | Bornes |
|---|---|---|
| `planner.extra_stop_penalty_s` | 1200 | 300 à 2700 |
| `planner.stop_overhead_s` | 300 | 120 à 900 |
| `energy.wltp_to_reference` | 1,2 | 1,1 à 1,4 |
| `junction_view` (vue 3D des voies) | allumée | 0 à 100 % |
| `meal_break` (repas pendant la recharge) | allumée | 0 à 100 % |
| `maps_from_catalog` (nouvelles cartes dans la version Google Play) | éteinte | 0 à 100 % |

Les marges de sécurité de la batterie ne sont volontairement pas réglables à distance. Pour ajouter un réglage : une ligne dans l'énumération, ses bornes, un test, puis une nouvelle version de l'app.

## 5. Publier des données

1. Mettre à jour les tables avec leurs outils (`vehicle_catalog.py`, `charge_tariffs.py`, `irve_pack.py`, `tolls/emit.py` ([TOLLS.md](TOLLS.md)), `charger_food.py`) ou `tools/volt/packs/tables/settings.json`.
2. Dans `tools/volt/packs/tables/release.json`, mettre une nouvelle date `issued_at` et la part de téléphones (`rollout`, par exemple 10, puis 50, puis 100). Une seconde version le même jour s'écrit `"versions": {"settings": "2026-12-28.1"}`.
3. Ouvrir une PR. Le workflow **VoltNav data** construit la publication, la fait lire par le code de l'app et garde les fichiers 90 jours.
4. Sur le PC qui détient la clé, dans le dossier de l'artefact : `publish.sh packs XV <dossier>`. Le serveur vérifie la signature et chaque fichier avant de servir la publication, et garde les précédentes.
5. Contrôler comme un téléphone neuf, depuis `android/` : `VOLT_TABLES_URL=https://volt.hexoria.fr/packs/XV/manifest.json ./gradlew :libs:ev:testDebugUnitTest --tests '*PublishedTablesTest'`. L'essai vérifie la signature avec la clé de l'app, télécharge ce qui change, le lit, puis vérifie qu'une seconde recherche ne retélécharge rien.

Historique : `git log tools/volt/packs/tables/release.json` pour ce qui a été préparé, `state/events.jsonl` sur le serveur pour ce qui a été servi.

## 6. Mises à jour de l'application par Google Play

`app-update` 2.1.0, mode flexible, dans la variante `google` seulement (`src/google`). Les autres variantes ont une version vide (`src/noPlay`). VoltNav ne manipule jamais d'APK.

- Sur la carte, un message propose la nouvelle version, au plus une fois par semaine pour une même version. Elle reste dans Réglages > Mises à jour.
- Google Play demande l'accord, puis télécharge en arrière-plan.
- « Redémarrer » n'est proposé que si rien n'est en cours : ni guidage, ni préparation, ni trajet à reprendre, ni Android Auto connecté, ni véhicule en mouvement. VoltNav ne redémarre jamais de lui-même.
- Google Play garde ses propres mises à jour automatiques : VoltNav ne les commande pas.
- Une APK installée à la main n'interroge pas Google Play.

**À essayer** : il faut deux versions successives sur le canal de test interne, la première contenant déjà ce code. Le parcours n'est vérifié aujourd'hui qu'avec le simulateur de Google (`FakeAppUpdateManager`).

Fiche Google Play : la bibliothèque lit la version de l'app, les modules installés et des informations sur l'appareil pour savoir si une mise à jour existe. Google indique que ces données sont chiffrées et non transmises à des tiers ([source](https://developer.android.com/guide/playcore/in-app-updates#data-safety)). Aucun de ces éléments n'est un identifiant de l'appareil selon cette page, donc `answers.json` n'est pas changé : à relire avant le premier envoi qui contient ce code ([GOOGLE_PLAY_DATA_SAFETY.md](GOOGLE_PLAY_DATA_SAFETY.md)). La licence est celle du [Play Core SDK](https://developer.android.com/guide/playcore#license), sans GPL.

## 7. GitHub Actions

| Changement | Workflow | Aujourd'hui | Pour aller jusqu'au bout |
|---|---|---|---|
| Données | `volt-data.yaml` | Construit, contrôle et garde les fichiers | Signature et envoi depuis le PC |
| Code | `volt-android.yaml` | Tests, APK ; bundle Google Play non signé avec le label `bundle` | Signature et dépôt par Guillaume |

Aucun secret n'a été créé ni demandé. Pour tout automatiser, il faudrait, chacun avec l'accord de Guillaume :

- **Données** : une clé Ed25519 réservée aux tables (celle des cartes et des packs reste sur le PC), sa clé publique ajoutée à une version de l'app, et une clé SSH limitée au dépôt des packs. Les deux dans un environnement GitHub avec validation manuelle. Avec le code actuel, toute clé livrée dans l'app peut signer n'importe quelle donnée : il faut d'abord limiter cette clé aux tables.
- **Canal de test interne** : un compte de service Google Cloud invité dans la Play Console avec le seul droit de publier sur les canaux de test, et la clé d'envoi. Le premier dépôt se fait à la main.

Conseil : garder la signature sur le PC tant que les publications sont rares.

## 8. Code

- `fr.hexoria.volt.ev.tables` : manifeste, stockage, vérification, réglages (tests JVM). `RemoteSettings` est partagé avec l'iPhone.
- `fr.hexoria.volt.app.tables.VoltTables` : démarrage, tâche quotidienne, ouverture d'une table.
- `fr.hexoria.volt.app.playupdate` : Google Play. `fr.hexoria.volt.app.updates` : écran Réglages > Mises à jour.
- `tools/volt/packs/tables_release.py`, `tools/volt/packs/tables/`, `.github/workflows/volt-data.yaml`.
