# Contre-expertise de la mise à jour IRVE (PR #1)

15/12/2026. Réponse point par point à la contre-expertise « GO sous conditions » de la mise à jour du pack IRVE depuis l'app. Chaque constat a été vérifié dans le code de la PR avant correction.

Les mesures ci-dessous viennent d'une JVM (Linux, conteneur de développement) avec un tas limité pour approcher un téléphone. La validation sur téléphone est en fin de document.

## Constats et corrections

| # | Constat | Vérifié dans le code | Correction |
|---|---|---|---|
| 1 | `isUpdating` pouvait rester vrai | **Confirmé** : `reloadPack()` était hors du `runCatching`, une exception non `IOException` laissait l'état bloqué et ne prévenait pas l'écran | `IrvePackStore.runUpdate` : `try`/`catch`/`finally`, l'état final est publié dans `finally` quoi qu'il arrive |
| 2 | Pas de repli si le pack téléchargé est abîmé | **Confirmé** : `open()` choisissait sur l'en-tête seul ; un corps illisible laissait l'app sans aucune borne | `IrvePackChecks.loadNewest` : lit les candidats du plus récent au plus ancien et garde le premier utilisable (lecture complète, stations > 0, moins de 1 % de lignes cassées, date valide) ; sinon le pack de l'APK |
| 3 | Remplacement du pack | **Partiel** : le pack était déjà relu avant le `rename`, mais un échec du rechargement pouvait vider l'index | Pack relu en entier avant installation, index construit avant installation, puis un seul `rename` atomique (voir deuxième passe) |
| 4 | Cycle de vie Android | **Confirmé** : le rappel visait l'ancienne instance du fragment ; une nouvelle instance ne voyait jamais la fin | État observable `IrvePackStore.State` + `Listener` (même modèle que `VehicleDataProvider.Listener`), abonné dans `onStart`, désabonné dans `onStop`, état courant livré à l'abonnement |
| 5 | Lancement non atomique | **Confirmé** : test puis affectation sur un `@Volatile` | `AtomicBoolean.compareAndSet` dans `IrvePackUpdater.update` ; un second appel lève `AlreadyRunningException` |
| 6 | Intégrité du CSV | **Confirmé** : une fin de fichier dans des guillemets était acceptée en silence | `CsvReader` lève une erreur sur fin de fichier entre guillemets ; `IrveCsv` refuse une ligne plus courte que l'en-tête ; le nombre d'octets lus doit égaler `Content-Length` (transfert demandé sans compression). Le seuil de 80 % reste, documenté comme garde-fou contre une source presque vide, pas comme preuve d'intégrité |
| 7 | Dates sources | **Confirmé** : aucune vérification | Refus si la date est absente, invalide (`yyyy-MM-dd` strict, vrai jour du calendrier), dans le futur ou plus ancienne que le pack chargé |
| 8 | Progression et annulation | **Confirmé** : rien | Mo lus / Mo attendus, phases « vérification » et « installation », bouton Annuler ; l'annulation agit à la lecture suivante et laisse le pack installé intact |
| 9 | Test sur le fichier national | **Fait en JVM**, pas sur téléphone | Voir « Mesures » |
| 10 | Libération des ressources | **Confirmé** : `GZIPOutputStream.finish()` sans `close()` ne libère pas le `Deflater` natif avant le ramasse-miettes | `IrveCsv.toPack` ferme maintenant le flux gzip (documenté : il ferme `out`). Les lectures (`readGzip`, `readHeaderGzip`) passaient déjà par `useLines`, qui ferme le `GZIPInputStream` |
| 11 | Parité Python / Kotlin automatisée | **Absent** | `IrvePackUpdateTest.kotlinConverterMatchesPythonScript` lance `tools/volt/irve_pack.py` et `IrveCsv` sur `src/test/resources/irve_sample.csv` (839 lignes réelles de l'IRVE, dont accès réservés, puissances en W, tarifs avec guillemets et retours à la ligne) et compare les stations ligne à ligne. Ignoré seulement si `python3` manque |
| 12 | Tests d'échec | **Absents** | `IrvePackUpdateTest` : fichier coupé dans des guillemets, dernière ligne courte, `Content-Length` non atteint, date absente, invalide, future ou plus ancienne, trop peu de stations, aucune station, échec du remplacement, annulation, deux mises à jour simultanées, repli au démarrage (pack plus ancien, corps abîmé, gzip coupé, sans date, pas du gzip) |

## Écarts trouvés par la mesure sur le fichier national

La comparaison sur le fichier complet a révélé 48 stations différentes entre le script et le portage Kotlin, invisibles sur l'échantillon synthétique de la première version :

- espaces insécables (`U+00A0`, `U+202F`) : Python les compte comme des espaces dans `split()`, pas la regex `\s` de Kotlin ;
- puissance `7.400000095367432` : Python écrit `7.4` (`%g`, 6 chiffres significatifs), Kotlin écrivait la valeur brute ;
- troncature du tarif à 80 caractères : Python compte des points de code, Kotlin des unités UTF-16.

Les trois sont corrigés et couverts par des tests unitaires. Après correction, les lignes de stations sont **identiques** octet pour octet entre les deux convertisseurs sur le fichier national.

## Mesures (fichier national du 15/12/2026)

Source : `transport.data.gouv.fr/resources/84013/download`, 131 183 446 octets, 182 018 lignes.

| Mesure | Résultat |
|---|---|
| Stations retenues | 44 480 (identique au script Python) |
| Lignes de pack cassées | 0 |
| Taille du pack | 1 139 870 octets (Python : 1 127 059, compression gzip 9 contre 6) |
| Conversion + vérification + installation, tas limité à 96 Mo | 2,1 s, environ 80 Mo utilisés au pic (mesure grossière, échantillonnée à chaque Mo lu) |
| Tas limité à 64 Mo | 2,2 s |
| Tas limité à 48 Mo | 9,1 s (ramasse-miettes sous pression), réussit |

Le fichier était lu depuis le disque : la durée réelle sur téléphone sera dominée par le téléchargement de 131 Mo. Un téléphone récent est plus lent qu'une JVM serveur ; à mesurer sur le S26 Ultra.

## Désaccords argumentés

- **Seuil de 80 %** : gardé, mais il n'est plus présenté comme une garantie d'intégrité. Les vraies garanties sont la structure du CSV, `Content-Length` et la relecture complète du pack. Le seuil évite seulement d'installer une source quasi vide publiée par erreur.
- **`Content-Length` absent** : si le serveur n'envoie pas la taille, la vérification d'octets est sautée (la progression affiche alors seulement les Mo lus). Les autres contrôles restent. Refuser toute mise à jour dans ce cas bloquerait l'utilisateur sans gain clair.
- **Pas de `WorkManager` ni de service** : la mise à jour vit dans le processus de l'app. Si Android tue le processus, la mise à jour est perdue mais l'ancien pack reste valide (fichier temporaire, remplacement atomique). Ajouter une dépendance pour ce cas a été jugé disproportionné pour l'instant.
- **Pas de reprise de téléchargement** : une coupure réseau fait échouer la mise à jour, qu'il faut relancer. Le serveur redirige par trois hôtes, la reprise serait fragile.

## Deuxième contre-expertise (note 9,1/10)

| # | Constat | Vérifié dans le code | Correction |
|---|---|---|---|
| A | Deux `rename` successifs dans `install()` : un processus tué entre les deux laissait seulement le `.bak` | **Confirmé** : la fenêtre existait, et rien ne relisait le `.bak` au démarrage | Plus de sauvegarde : un seul `rename(2)` du fichier temporaire sur le pack. Sur les systèmes de fichiers d'Android (ext4, f2fs), il remplace la destination de façon atomique : à tout instant, le pack sur disque est l'ancien ou le nouveau, entier. Au démarrage, `cleanLeftovers()` supprime un `.tmp` laissé par un processus tué (et un éventuel `.bak` de la version précédente de la PR) |
| B | `cancelRequested` remis à `false` au début de `update()` : un Annuler pendant la connexion HTTP était perdu | **Confirmé** : la connexion était ouverte avant `update()`, et le drapeau était effacé à l'entrée | Chaque mise à jour a son propre `IrvePackUpdater.Run`, créé au clic sur le thread principal, avant toute connexion. Annuler agit sur ce `Run` : vérifié avant la connexion, à chaque lecture et avant l'installation. La connexion est ouverte dans `update()` et `Run.whenCancelled` la coupe (`disconnect`) au lieu d'attendre le délai réseau. Un ancien Annuler ne peut plus toucher une nouvelle mise à jour |
| C | Cohérence disque / mémoire si la construction de `GridStationIndex` échoue | **Confirmé** : le pack était installé sur disque avant de construire l'index ; un échec laissait le nouveau pack sur disque et l'ancien en mémoire | `update()` prend une étape `prepare` exécutée après la vérification et **avant** le `rename` : l'index (`VoltRouteCharging.Stations`) y est construit. S'il échoue, rien n'est installé. Ensuite, l'index et sa date sont publiés ensemble par une seule affectation, qui ne peut pas échouer. Le chargement au démarrage n'écrase jamais des bornes qu'une mise à jour a installées entre-temps |

Tests de régression ajoutés dans `IrvePackUpdateTest` :

- `cancelBeforeTheWorkerStartsIsNotLost` : Annuler avant le démarrage, aucune connexion ouverte ;
- `cancelWhileConnectingAbortsTheConnection` : Annuler pendant la connexion coupe la connexion et garde le pack ;
- `cancelStopsAndKeepsThePack` : un nouveau `Run` n'hérite pas d'un ancien Annuler ;
- `failingIndexBuildInstallsNothing` : `OutOfMemoryError` simulée pendant la construction de l'index, ancien pack intact ;
- `failedRenameKeepsThePreviousPack` : échec du `rename`, ancien pack intact ;
- `oldPackStaysInPlaceUntilTheSingleRename` : jusqu'au `rename`, le pack sur disque est l'ancien, entier, sans `.bak` ;
- `leftoversOfAKilledUpdateAreRemoved` : `.tmp` et `.bak` laissés par un processus tué sont supprimés, le pack reste.

Le fichier national complet repasse par le nouveau chemin (`prepare` compris) : sortie toujours identique au script Python, 44 480 stations.

Limite : l'atomicité du `rename` vient du système de fichiers Linux d'Android, pas d'une API Java (`Files.move` avec `ATOMIC_MOVE` demande l'API 26, Volt vise l'API 21). Elle n'a pas été vérifiée sur un téléphone en tuant le processus.

## Ce qui n'était pas testé avant l'essai sur téléphone

- Rien sur un téléphone physique ni sur l'émulateur : durée, mémoire réelle, comportement en 4G, rotation de l'écran pendant la mise à jour, processus tué pendant l'installation, Annuler pendant la connexion.
- L'écran Réglages > Véhicule électrique n'a été vérifié que par la compilation de la CI.
- Les redirections HTTP (`transport.data.gouv.fr` → `www.data.gouv.fr` → `proxy.transport.data.gouv.fr`) ont été suivies par `curl`, pas par `HttpURLConnection` sur Android.

## Commandes

```bash
cd android && ./gradlew :libs:ev:testDebugUnitTest :libs:ev:ktlintCheck :libs:ev:detektCheck :app:ktlintCheck :app:detektCheck
```

En local (pas de SDK Android dans l'environnement de développement), les tests de `libs/ev` ont tourné dans un projet Gradle JVM pointant sur les mêmes sources, avec ktlint 1.8.0 et detekt 1.23.8 : 50 tests, 0 échec, 0 ignoré. La compilation de l'app et l'APK sont vérifiés par la CI `volt-android`.

## Validation sur téléphone et fusion

- Troisième contre-expertise : GO pour les essais sur téléphone (note indicative 9,5/10), aucune refonte demandée.
- APK testé : `volt-google-debug-arm64`, CI `Volt Android` run 49655856746, commit `33905b184c3c1d16b826d01efd9c9ed8fd3409d2`.
- 15/12/2026 : Guillaume a réalisé **9 tests fonctionnels de la mise à jour IRVE** sur son Samsung Galaxy S26 Ultra, tous réussis. Le détail des 9 tests n'est pas consigné ici ; il est à compléter par Guillaume si besoin.
- Contre-expertise finale : fusion validée.

**Portée de la validation** : seule la mise à jour IRVE depuis l'app est validée sur téléphone. L'insertion des arrêts de recharge, la planification énergétique, l'apprentissage de la consommation, l'OBD2 et Android Auto **ne sont pas validés en conditions réelles** par ces essais.

