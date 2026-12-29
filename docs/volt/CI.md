# CI VoltNav (GitHub Actions)

## Depuis le 25/12/2026 : protection du socle 6.1

Méthode et niveaux de contrôle : [METHODE.md](METHODE.md) §3. Ce qui a changé dans le workflow :

- La candidate `claude/voltnav-61-candidate` est vérifiée en entier après chaque fusion : une exécution va au bout, puis seule la tête la plus récente repart. Elle écrit aussi les caches lus par ses PR.
- Le job « Plan » choisit les suites C++ que la modification peut atteindre (`tools/volt/modules.py ci`) ; après une fusion, toutes.
- Tâches ajoutées et exigées par « Ready to merge » : « App and Android Auto tests » (avec le SDK), « Server and tool tests », « Engine tests (C++) ».
- Tâches ajoutées, non exigées, lancées après une fusion dans la candidate, à la main, ou par étiquette sur une PR : « Trips on emulator » (étiquette `e2e`), « Whole trip » (étiquette `trip`, cartes VoltNav en service) et « Google Play bundle » (étiquette `bundle`).
- Avant une livraison : « VoltNav delivered app » (`volt-delivered-trip.yaml`, à la main ou étiquette `delivered`) joue sur émulateur la variante Google Play compactée : installation neuve, mise à jour depuis la version livrée avant, autre itinéraire choisi puis suivi, trajets entiers thermique et électrique. Ni arm64, ni découpage et signature par Google Play, ni arrêt à la borne. Les cartes de la destination et leurs index de recherche sont gardés d'un essai à l'autre (`tools/volt-e2e/phone_data.py`) : chaque fichier est contrôlé avant d'aller sur le téléphone, et le nom du cache change avec les cartes ou les index en service. Les premières cartes viennent toujours de notre serveur, et un essai par série (`VOLT_FRESH`) télécharge tout, comme sur un téléphone neuf.
  Une seule partie, par étiquette : `delivered-freeze` (version gelée ; la campagne entière ajoute `delivered-batch`, `delivered-energy`, `delivered-live` et `e2e`, sans essai en double), `delivered-low` (batterie), `delivered-new` (installation neuve, recharges), `delivered-replan` (arrêts changés après une recharge, mise à jour pendant un trajet, carte qui arrive pendant le guidage, état des bornes coupé ou ancien), `delivered-reference` (trajets de référence publics, chacun avec niveau corrigé, position perdue, réseau coupé, app tuée et reprise ; sortie manquée sur la vraie autoroute, parking près de l'arrivée), `delivered-answers` (Bruxelles et Luxembourg pour l'avertissement hors de France, recharge devenue inutile, recharge ajoutée en route), `delivered-added` (borne ajoutée en roulant, seule, avec ce que fait chaque fil du programme), `delivered-chargers` (bornes dessinées sur la carte et leur état, seules), `delivered-screens` (réglages ouverts un par un, bornes dessinées sur la carte, état des bornes), `delivered-energy` (vitesse réelle, environ 2 h), `delivered-restart`, `delivered-fix`, `delivered-meal`, `delivered-toll`.
- Chaque tâche de tests affiche ce qui a tourné, échoué, et ce qui s'est ignoré tout seul (`tools/volt/test_report.py`). Une suite vide est un échec : le premier passage des tests C++ était vert sans avoir rien lancé.
- Campagne énergétique ([ENERGY_CAMPAIGN.md](ENERGY_CAMPAIGN.md)) : 258 trajets simulés, joués avec les tests de `libs/ev` à chaque passage.
- Plafonds de taille et de durée : `tools/volt/budgets.json`.
- Depuis le 26/12/2026, « Trips on emulator » se partage entre quatre émulateurs (deux groupes d'écrans, itinéraires, interruptions) avec une seule APK x86_64, et le démarrage et la mise à jour tournent en même temps. Les mêmes scénarios tournent, `check_test.py` vérifie qu'aucun n'est oublié et que chaque module Android qui a des tests est lancé. Mesures : [CHECKS.md](CHECKS.md).

Données nationales : `.github/workflows/volt-data.yaml` (« VoltNav data ») ne tourne que si une table ou son outil change. Il construit et contrôle la publication, sans secret ([REMOTE_UPDATES.md](REMOTE_UPDATES.md) §7).

Pour l'application, un seul workflow actif : `.github/workflows/volt-android.yaml` (« VoltNav Android »). Il tourne sur les PR et les push de `main`, des branches d'intégration `integration/**` (par exemple `integration/alpha-2`) et des branches de correctifs d'une alpha publiée `release/**` (par exemple `release/alpha-1`), avec les mêmes règles ; les PR vers ces branches sont traitées comme celles vers `main`. Les workflows upstream restent désactivés dans les réglages du dépôt.

Alpha 6 : les PR des fils vers la branche d'intégration `claude/project-thread-gm7j0x` passent par le même job « Plan » : compilation native complète (NDK) dès que `libs/`, `data/` ou la construction changent, contrôles rapides sinon. La tête figée de cette branche est compilée par un seul lancement manuel avant chaque campagne ; le commit, la version et l'empreinte de l'APK essayée vont dans le rapport de campagne.

## Ce qui tourne, et quand

| Événement | Contrôles rapides | APK complet arm64 |
| --- | --- | --- |
| PR, modification exclusivement documentaire (`docs/**`, `*.md`, `LICENSE*`) | non | non |
| PR brouillon, sans fichier natif ni de build | oui | non |
| PR brouillon, avec fichier natif ou de build | oui | oui |
| PR prête pour revue (non brouillon), chaque push | oui | oui |
| Passage brouillon → prête (`ready_for_review`) | oui | oui |
| Push sur `main` ou `release/**` (fusion) | oui | oui, pour chaque commit |
| Push sur `integration/**` | oui, sauf push exclusivement documentaire | oui, sauf push exclusivement documentaire |
| Lancement manuel | oui | oui, sauf si ce commit a déjà un APK réussi ou en cours |

- Contrôles rapides (job « Tests and style ») : tests JVM `libs/ev`, ktlint et detekt (`ev`, `app`), tests unitaires Android Auto (`libs/car`) et `app` (Robolectric). Aucun test n'a été retiré : les tests `car` et `app` tournaient après l'APK, ils tournent maintenant à chaque push de code, APK ou non.
- Fichiers « natifs ou de build » qui déclenchent l'APK même en brouillon : `libs/`, `3party/`, `cmake/`, `data/`, `android/sdk/` (JNI), `android/gradle/`, `android/groovy/`, `*.gradle(.kts)`, `android/gradle.properties`, `CMakeLists.txt`, `.gitmodules`, `tools/unix/version.sh`, `.github/`.
- Lancement manuel : avant de compiler, le job « Plan » cherche un autre run de ce workflow sur le même commit dont l'APK a réussi ou est en cours, et renvoie vers lui. L'entrée `force` recompile quand même. Une PR construit le commit de fusion avec `main` : si `main` a bougé depuis, relancer avec `force`.
- Concurrence : un groupe par type d'événement. Une PR annule son run précédent ; un lancement manuel n'annule plus la compilation d'une fusion dans `main` ; chaque commit de `main` a son propre groupe, donc aucune fusion n'est sautée.

## Caches

Les caches (Gradle, ccache, SDK Robolectric) sont écrits par `main` et par les branches `integration/**` et `release/**`, et seulement lus par les PR, qui voient ceux de leur branche cible. Avant ce réglage, seule `main` écrivait : sur `integration/alpha-2`, aucune entrée Gradle n'était trouvée (celles de `main` viennent de l'ancien workflow), les plugins étaient donc retéléchargés depuis le portail Gradle à chaque build, et le job APK échouait par moments en 15 s sur « Plugin com.github.triplet.play 4.1.1 was not found » (runs 49777544764 et 49782246363, réussis à la relance).

Push exclusivement documentaire sur `integration/**` : le job « Plan » compare `before...sha` (API compare) avec le même filtre que pour les PR. Au moindre doute, il compile tout : nouvelle branche, force-push, historique divergent, 300 fichiers ou plus, comparaison indisponible. `main` reste compilée à chaque fusion.

## Exigence avant fusion

Le job « Ready to merge » est le seul contrôle à rendre obligatoire. Il réussit seulement si tout ce que la modification exige a réussi sur la révision testée : contrôles rapides pour du code, APK complet pour toute PR non brouillon. Sur un brouillon sans APK, il échoue volontairement avec « Full build pending » : une PR brouillon ne peut pas être fusionnée, et le passage en « prête » relance tout avec l'APK. Pour une PR purement documentaire, il réussit sans compilation.

Ruleset « main, integration, release : CI obligatoire » (actif depuis le 16/12/2026, étendu le même jour à la demande de Guillaume) sur `main`, `integration/**` et `release/**` : fusion seulement par PR (aucune approbation exigée), contrôle `Ready to merge` de l'app GitHub Actions réussi, ni suppression ni force-push, aucun contournement (pas même l'administrateur). Le contrôle ne demande pas une branche à jour de sa base : cela imposerait une nouvelle compilation à chaque fusion voisine ; le build du commit de fusion poussé sur la branche longue (push) vérifie l'état réellement fusionné. Les branches de travail (`claude/*`, etc.) ne sont pas protégées.

Une PR prend le workflow de son commit de fusion : une branche qui contient ce workflow produit `Ready to merge`, une branche tirée d'un `main` qui ne l'a pas encore ne le produit jamais et reste bloquée. D'où la PR « CI seule » qui porte ce workflow sur `main` sans rien changer à l'app. `release/alpha-1` n'a pas ce workflow : sa première PR de correctif doit l'apporter, sinon elle reste bloquée.

Avertissements ANR : en CI, l'APK arm64 tourne sous traduction sur l'émulateur x86-64. Le splash dépasse alors les 5 s du seuil ANR (voir `E2E_TESTS.md`), et `smoke.sh` note un `WARN` au lieu d'un échec. Choix accepté temporairement par Guillaume le 16/12/2026. Le `WARN` est écrit dans `summary.txt`, avec sa trace, et annoté sur l'exécution et la PR (`::warning`). Il reste toujours visible. Sur un ABI natif (APK x86-64 en local, appareil), un ANR fait échouer le test. Les crashs Java et natifs de l'app échouent dans tous les cas.

Version guard et mise à niveau (17/12/2026, `RELEASES.md`) : avant chaque APK, le job « Version guard » vérifie que le versionCode dépasse toutes les APK du registre `releases/RELEASES.json` et que le commit contient les APK stables de sa ligne ; le job « Start on emulator » met ensuite à jour en place depuis les APK stables en service (au plus deux) et vérifie que les données du conducteur sont gardées. Les deux bloquent « Ready to merge ».

## Mesures (87 runs, 15/12 18h23 → 16/12 09h45 UTC)

- Dépôt public : les runners standard sont gratuits et ne consomment pas de minutes facturées ; le cache est limité à 10 Go par dépôt (au-delà, facturé seulement si la limite est relevée). Le coût réel est donc l'attente, pas l'argent. Source : [How use of GitHub Actions is measured](https://docs.github.com/en/billing/concepts/product-billing/github-actions).
- 65 runs de PR, 13 manuels, 9 push sur `main`. Environ 621 minutes-job (arrondies à la minute par job, comme le compte GitHub), dont 124 (20 %) dans des jobs annulés ou échoués.
- Durées médianes des jobs réussis : contrôles 1 min 39 s, APK 5 min 48 s (max 9 min 03 s). Avant ce changement, les deux s'enchaînaient : environ 7 min 30 s avant un résultat sur chaque push de PR.
- Doublons : 2 commits compilés deux fois (PR + manuel, branche d'intégration), et le push `main` `ad48bc9f` annulé par un lancement manuel sur le même commit (même groupe de concurrence).
- Gradle : dépendances restaurées en 2 à 5 s (300 à 530 Mo). Le cache de build Gradle (sorties de tâches) n'était pas conservé entre runs ; il l'est maintenant, écrit seulement depuis `main` (entrée `cache-build-outputs` de l'action `setup-gradle`).
- ccache : environ 80 % de succès sur les PR ordinaires (223/278 compilations), clé enregistrée seulement depuis `main` (500 Mo max, 0,2 à 0,3 Go utilisés). 0 % sur la branche d'intégration du 16/12, cohérent avec un changement de drapeaux de compilation (minSdk de la PR #12) ; le cache se reconstruira au premier build de `main`. Les ~55 échecs constants restants sont à expliquer avec `CCACHE_DEBUG` (piste : unités « unity » qui incluent des fichiers générés).
- Robolectric : les SDK `android-all` étaient retéléchargés depuis Maven à chaque run (cause des échecs 429 relancés à la main). Ils sont maintenant mis en cache (`.github/actions/robolectric-cache`, écrit depuis `main`) et, faute de cache, téléchargés depuis le miroir Google de Maven Central (`robolectric.dependency.repo.url`). Premier run de cette PR : échec de `LocationUnavailableTest` sur ce téléchargement, cache encore vide.

## Effet attendu

- Push sur une PR brouillon Kotlin : environ 4 min (contrôles et tests unitaires ; 3 min 52 s mesurées sur la PR #17, cache Robolectric encore vide) au lieu d'environ 7 min 30 s, sans APK.
- PR prête : APK et contrôles en parallèle, environ 7 min (6 min 51 s mesurées sur la PR #17) : la même attente qu'avant, avec en plus les tests `car` et `app` exigés avant fusion.
- PR documentaire : quelques secondes.
- À mesurer après fusion sur une semaine de runs, et à reporter ici.
