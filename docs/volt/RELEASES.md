# Versions et livraisons d'APK

Pourquoi : plusieurs branches (integration/alpha-2, alpha-3, PR de l'Alpha 4…) produisent des APK en parallèle.
Avec l'ancien versionCode (date + nombre de commits du jour **sur la branche construite**), une APK construite
plus tard pouvait avoir un code plus bas qu'une APK déjà livrée : Android refuse alors de l'installer par-dessus
(17/12/2026 : Alpha 4 `5bacee09` = 26121766 < Alpha 3 livrée 26121771).

## 1. versionCode monotone, le même pour toutes les branches

`tools/unix/version.sh android_code` = **30 000 000 + minutes écoulées depuis le 01/01/2026 UTC jusqu'à l'heure du
commit construit**. Ce code :

- augmente avec le temps, quelle que soit la branche : une APK construite depuis un commit plus récent a toujours
  un code plus grand ;
- est le même à chaque reconstruction du même commit (pas l'heure de la compilation) ;
- dépasse tous les codes de l'ancien format livrés en 2026 (2612xxxx) ;
- reste valable plus de 300 ans (limite Google Play, module wear `code × 10 + 1`).

Le nom de version (`2026.12.17-71`) ne change pas. Lire un code : `python3 tools/volt/release_guard.py code 30504919`.

Pour une PR, la CI construit la ref de fusion (commit créé par GitHub à la dernière mise à jour de la PR) : son code
est donc récent, même si la branche de la PR est ancienne.

## 2. Registre des APK livrées

[`docs/volt/releases/RELEASES.json`](releases/RELEASES.json), une entrée par APK donnée à un testeur :

| Champ | Sens |
|---|---|
| `line` | ligne de version (`alpha-2`, `alpha-3`…), avec sa branche et la ligne sur laquelle elle repose (`lines`) |
| `kind` | `stable` (version livrée pour la route) ou `experimental` (essai, candidate) |
| `state` | `current` (à installer), `fallback` (secours), `test` (essai en cours), `obsolete` (ne plus installer) |
| `version_code`, `commit` (40 car.), `run`, `artifact`, `sha256`, `file` | identité de l'APK, artefact CI et copie dans les fichiers du projet |

Chaque branche longue garde sa copie ; le contrôle lit **toutes** les copies (main, integration/*, release/*) et les
fusionne : une APK livrée depuis une branche est connue de toutes les autres. Une APK déclarée `obsolete` dans une
copie le reste partout.

À chaque livraison (dans la même PR de documentation que le tableau de suivi) :

1. `python3 tools/volt/release_guard.py --remote verify-apk <apk>` : refuse une APK dont le code ne dépasse pas
   toutes les APK déjà livrées ;
2. ajouter l'entrée ; passer l'ancienne `current` de la même ligne en `obsolete` (ou `fallback`) ;
3. `python3 tools/volt/release_guard.py tidy /mnt/project-files --apply` : range les fichiers des APK obsolètes dans
   un sous-dossier `obsoletes/`, pour qu'elles ne soient plus installées par erreur.

## 3. Contrôle de la CI avant toute livraison (job « Version guard »)

À chaque construction d'APK (PR prête, push sur integration/**, release/**, main, lancement manuel), avant la
compilation, et bloquant pour « Ready to merge » :

- le versionCode calculé doit **dépasser toutes les APK du registre** (y compris obsolètes) ;
- le commit construit doit **contenir la dernière APK stable en service de sa ligne et des lignes en dessous**
  (une PR vers integration/alpha-3 doit contenir l'Alpha 3 et l'Alpha 2 livrées) : une version expérimentale
  intègre ainsi les correctifs de la version stable sur laquelle elle repose. Sinon : fusionner la branche stable.
  Les APK expérimentales et obsolètes ne sont jamais exigées.

## 4. Test de mise à niveau sans perte de données (job « Start on emulator »)

Après le démarrage à neuf et les tests instrumentés, la CI installe chacune des APK **stables en service** du
registre (au plus deux : celle du téléphone, puis le secours), la démarre, puis installe la nouvelle APK par-dessus
(`tools/volt-e2e/smoke.sh <apk> --from <ancienne>`). Avant la mise à jour, elle dépose un réglage et un fichier
témoins et renomme le premier véhicule du garage (ou en ajoute un si le garage est vide) ; après la mise à jour et un redémarrage à froid, elle vérifie :

- l'installation par-dessus (refusée si le code est plus bas ou la signature différente) et le démarrage ;
- les témoins et le nom du véhicule ;
- qu'aucun réglage enregistré, fichier de données (garage, JSON, favoris, bases) ni véhicule n'a disparu
  (`upgrade-data.txt` dans les artefacts). Une suppression voulue par une migration s'inscrit dans
  `tools/volt-e2e/upgrade-allowed-losses.txt`, avec la raison.

L'APK de départ est l'artefact CI de la livraison (conservé 90 jours), vérifié par son SHA-256. Une APK
expérimentale n'est pas prise comme point de départ : un correctif d'une version stable n'a pas à lire le format
de données d'une alpha plus récente.

## 5. Tableau de suivi

`python3 tools/volt/release_guard.py --remote compat` donne, pour chaque APK : son état, les APK en service qu'elle
remplace, celles par-dessus lesquelles elle sera refusée, et un verdict (« obsolète : ne pas installer »…). Le
tableau de suivi l'affiche à côté de chaque livraison.

Retour arrière sur une APK de code plus bas (debug seulement) : `adb install -r -d <apk>`, sans garantie sur les
données (une version plus ancienne peut ne pas relire un format plus récent).
