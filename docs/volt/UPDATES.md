# Mises à jour automatiques de VoltNav : audit et proposition d'architecture

État au 19/12/2026, branche de départ `claude/project-thread-gm7j0x` (4.5.1, `8f9910dc`).
Proposition du 19/12 matin, **implémentée le 19/12 après-midi (§11)**. Hébergement `/updates/` en ligne depuis le
19/12 ~15h UTC (accord de Guillaume), vide : **aucune APK ni manifeste publié, aucun workflow activé.** Les clés
existent seulement sur le PC de Guillaume.
Les décisions à prendre par Guillaume sont regroupées au §9.

## 0. Résumé

- Les 26 workflows hérités d'Organic Maps sont désactivés et doivent le rester : ils visent `master`,
  Firebase, Huawei, F-Droid et la fiche Play d'Organic Maps. Seul `volt-android.yaml` tourne, et il ne
  produit que des APK debug. Il faut un workflow **séparé, manuel et protégé** pour les versions.
- **Point bloquant trouvé** : toutes les APK livrées jusqu'ici (Alpha 2 à 4.5.1) sont signées avec la
  clé debug publique de MAPS.ME (`android/app/debug.keystore`, mot de passe `12345678` dans le dépôt
  public). Elle reste valable jusqu'en 2043, mais elle n'est pas à nous : n'importe qui peut signer une
  « mise à jour » acceptée par le téléphone, et elle ne pourra pas servir à l'enregistrement des
  développeurs Android qui s'étend au monde entier à partir de janvier 2027. Aucune clé de version
  n'existe encore (`secure.properties` absent).
- Proposition : une clé privée « VoltNav Privé » créée sur le PC de Guillaume, avec **rotation de clé
  APK v3** depuis la clé MAPS.ME. L'application garde alors son identifiant et toutes ses données :
  pas de désinstallation et pas de cartes à retélécharger.
- Distribution privée : `volt.hexoria.fr/updates/`, dossier statique isolé derrière le Caddy commun,
  un accès par testeur, trois manifestes signés (`alpha`, `beta`, `stable`). L'APK n'est jamais
  reconstruite entre les canaux : une promotion ne fait que re-signer un manifeste.
- Google Play : variante `googleRelease` sans installateur privé (vérifié à la compilation), mises à
  jour via la Play In-App Updates Library. Le test interne Play convient aux proches, pas aux APK
  d'essai de Guillaume (§7).
- Coût : **0 € récurrent** si le VPS a 3 Go libres et ~10 Go/mois de trafic. Les runners GitHub sont
  gratuits (dépôt public). Le compte Play (25 $ une fois) n'est nécessaire que pour Play (§8).

## 1. Audit des workflows GitHub

État lu le 19/12 par l'API : 27 workflows, **26 `disabled_manually`** et un seul actif, `VoltNav Android`.

| Workflow hérité | Déclencheur | Secrets | Verdict |
|---|---|---|---|
| android-release | manuel | RELEASE_KEYSTORE, SECURE_PROPERTIES, GOOGLE_PLAY_JSON, HUAWEI_*, AGCONNECT, PRIVATE_H, SSH… | Ne pas réactiver : publie sur Play, Huawei, F-Droid et crée une release GitHub publique sous les tags OM. On reprend seulement sa façon de décoder le keystore. |
| android-beta | push `master` + manuel | Firebase, keystore | Ne pas réactiver : `master` est le miroir d'upstream, et il distribuerait chaque synchronisation via Firebase. |
| android-monkey | hebdomadaire | Firebase Test Lab, keystore | Ne pas réactiver : sans Firebase, il échoue chaque semaine. |
| android-release-metadata, ios-* | manuel/push | Play, App Store | Fiches d'Organic Maps : hors sujet. |
| android-check, build-cmake*, code-style*, detekt, strings, borders… | push `master` / PR | aucun | Doublons de `volt-android.yaml` ou sujets C++ ; ils ne servent qu'à la synchronisation upstream. Désactivés, ils ne coûtent rien. |

`volt-android.yaml` (seul actif) : permissions en lecture seule, pas de `pull_request_target`, pas de
secret, des actions épinglées par tag majeur. Il construit `googleDebug` signé avec la clé MAPS.ME, garde
les artefacts 90 jours et contient le Version guard (`release_guard.py`) ainsi que le test de mise à
niveau (`smoke.sh --from`). Ces deux contrôles sont réutilisés tels quels.

**Recommandations**
1. Laisser les 26 workflows hérités désactivés. Ne pas les supprimer, pour que les fusions upstream
   restent simples.
2. Ajouter un workflow **`volt-release.yaml`** distinct, déclenché seulement par `workflow_dispatch` :
   aucune distribution sur un push ou une PR (§5).
3. Épingler par SHA les actions qui manipulent des secrets dans ce nouveau workflow.

## 2. Pérennité de la clé de signature (sans exposer de secret)

Empreintes SHA-256 des certificats, lues dans le bloc de signature v2 des APK de `/mnt/project-files` :

| APK | Schéma | Certificat |
|---|---|---|
| Alpha 2 stabilisée 621da780 | v2 | `96d62881…853459f4` |
| Alpha 3 d74475fd | v2 | `96d62881…853459f4` |
| Alpha 4 candidate 3 b8e469db | v2 | `96d62881…853459f4` |

`96d62881…` est le certificat de `android/app/debug.keystore` : `CN=MAPS.ME, O=MapsMe, L=Moscow`,
RSA 2048, valable du 10/09/2015 au 26/01/2043. Cette clé et son mot de passe sont publics, dans le
dépôt Organic Maps et dans le nôtre.

Conséquences :
- **Durée** : pas de problème avant 2043.
- **Propriété** : nulle. Le contrôle « certificat attendu » d'un installateur ne protège de rien tant
  que l'application est signée avec cette clé.
- **Vérification des développeurs Android** : c'est un obstacle. Google étend l'obligation au monde
  entier à partir de janvier 2027. Ensuite, une application non enregistrée ne s'installe ou ne se met
  à jour sur un appareil certifié que par ADB ou par le « parcours avancé » (24 h d'attente). La FAQ de
  Google précise que les mises à jour échouent si ce parcours est désactivé. Il faut donc une clé à
  nous, déclarée dans la console.
- **Identifiant actuel** : `fr.hexoria.volt.debug` (googleDebug, débogable). L'identifiant
  `fr.hexoria.volt` est réservé à Play (Play App Signing, clé d'importation séparée, cf.
  `alpha45/PLAY_TEST_INTERNE.md`).

**Proposition de gestion des clés** (aucune n'est créée tant que Guillaume n'a pas donné son accord) :

| Clé | Rôle | Où elle vit |
|---|---|---|
| K1 « VoltNav Privé » (RSA 4096 ou EC P-256) | Signe les APK hors Play | Créée sur le PC de Guillaume (`keytool`). Deux sauvegardes hors ligne (gestionnaire de mots de passe + clé USB). Secret d'**environnement** GitHub protégé par relecteur. Jamais dans le conteneur cloud ni dans une conversation. |
| K0 MAPS.ME (publique) | Sert une seule fois à signer la lignée de rotation K0 → K1 | Déjà dans le dépôt |
| K2 clé d'importation Play | Signe les `.aab` envoyés à Play ; Google détient la clé de l'application | PC de Guillaume + environnement `play` |
| M1 + M1-secours (ECDSA P-256) | Signent les manifestes de mise à jour | M1 dans l'environnement de publication ; M1-secours hors ligne seulement. Les deux clés publiques sont intégrées dans l'app pour permettre une rotation. |

Si l'on perd la clé de signature, on ne peut plus enregistrer ses paquets (FAQ Google) : les
sauvegardes de K1 sont obligatoires.

**Rotation K0 → K1 (recommandée)** : `apksigner rotate` produit une lignée où K0 signe K1. On publie
ensuite une version « pont » signée avec K1 et cette lignée (schéma v3.1). Le téléphone l'accepte comme
mise à jour de `fr.hexoria.volt.debug` et conserve toutes les données. Une APK signée seulement par K0
doit ensuite être **refusée**, car la capacité « rollback » n'est pas accordée à K0. Ce comportement est
à prouver par un essai réel (§8). La rotation fonctionne à partir d'Android 9, et Google ne la conseille
qu'à partir d'Android 13 (le S26 est bien au-dessus). Les appareils Android 6-8 (minSdk 23) n'en
profiteraient pas : aucun testeur connu n'en a.

## 3. Hébergement privé `volt.hexoria.fr/updates/`

Isolation vis-à-vis du site et de la télémétrie :
- dossier dédié `/srv/voltnav-updates/`, servi par un petit conteneur `voltnav-updates` (caddy:2-alpine,
  `/opt/voltnav/updates/`) qui le monte en lecture seule, sans port sur l'hôte, derrière le Caddy commun
  (`handle_path /updates/*`) : le Caddy commun n'a pas eu à être recréé ;
- un bloc `handle /updates/*` dans le fichier Caddy du domaine, qui ne touche ni `/telemetrie` ni le
  site ;
- accès privé par `basic_auth` Caddy : un identifiant par testeur, les mots de passe sont stockés
  hachés (bcrypt) et peuvent être révoqués individuellement. L'app reçoit son identifiant par un lien
  ou un QR d'inscription, comme les jetons de télémétrie ;
- dépôt des fichiers par CI avec une clé SSH **restreinte** (`rrsync -wo /srv/voltnav-updates/incoming`),
  puis bascule atomique du manifeste. Cette clé ne peut rien faire d'autre sur le VPS ;
- en-têtes : `Cache-Control: no-cache` sur les manifestes, `immutable` sur les APK (nom = versionCode +
  commit). Les requêtes `Range` (reprise) sont gérées nativement par le `file_server` de Caddy.

Arborescence :
```
/updates/v1/alpha.json  alpha.json.sig
/updates/v1/beta.json   beta.json.sig
/updates/v1/stable.json stable.json.sig
/updates/v1/apk/VoltNav-30507590-8f9910dc-arm64.apk
/updates/v1/notes/30507590.fr.json
```

Pourquoi pas une autre solution : une release GitHub serait publique, et la licence des données
Organic Maps bloque toute diffusion publique. Cloudflare R2 ajoute un fournisseur (offre gratuite, mais
c'est un tiers de plus). Le VPS existant ne coûte rien de plus.

## 4. Canaux et manifeste signé

- **Alpha** ⊃ **Bêta** ⊃ **Stable** : un appareil abonné à l'Alpha lit aussi les deux autres manifestes
  et prend la version éligible la plus haute. Changer de canal ne fait jamais redescendre : Android
  interdit d'installer un versionCode plus bas sans désinstaller.
- Une promotion (Alpha → Bêta → Stable) réutilise **les mêmes octets** d'APK. Seul le manifeste change.
- Le registre `docs/volt/releases/RELEASES.json` reste la source de vérité. Les manifestes en sont
  générés par `release_guard.py` (nouvelle sous-commande `manifest`).

Manifeste (`beta.json`), signé par une signature détachée ECDSA P-256/SHA-256 sur les octets exacts du
fichier (`.sig`). Ed25519 n'existe dans Android qu'à partir de l'API 33, alors que le minSdk est 23 :
```json
{
  "schema": 1,
  "channel": "beta",
  "sequence": 42,
  "issued_at": "2026-12-20T09:00:00Z",
  "expires_at": "2027-01-19T09:00:00Z",
  "key_id": "M1",
  "app_id": "fr.hexoria.volt.debug",
  "signing_cert_sha256": ["<K1>"],
  "releases": [{
    "version_code": 30507590,
    "version_name": "2026.12.19-4.5.1",
    "commit": "8f9910dc…",
    "size": 198430445,
    "sha256": "a6f0a890…221c",
    "url": "https://volt.hexoria.fr/updates/v1/apk/VoltNav-30507590-8f9910dc-arm64.apk",
    "min_sdk": 23,
    "abis": ["arm64-v8a"],
    "min_installed_version_code": 30500000,
    "published_at": "2026-12-20T09:00:00Z",
    "notes": { "fr": { "title": "…", "highlights": ["…"] }, "en": { "…": "…" } },
    "critical": false
  }],
  "revoked": [{ "version_code": 30507376, "reason": "…", "replaced_by": 30507590 }]
}
```

Règles côté app : la signature doit être valide avec M1 ou M1-secours. `sequence` ne peut jamais
baisser, ce qui empêche le rejeu d'un vieux manifeste. Un manifeste expiré est ignoré et signalé :
cela évite qu'un serveur « gelé » cache un correctif. `app_id` et `signing_cert_sha256` doivent
correspondre à l'app installée.

**Révocation** : Android interdit le retour en arrière, donc révoquer une version veut dire (1) la
retirer de tous les manifestes, (2) l'inscrire dans `revoked`, (3) publier un correctif de versionCode
supérieur. Une app qui tourne sur une version révoquée affiche un bandeau « Version retirée » et
propose le correctif en priorité, même en données mobiles si Guillaume l'autorise pour ce cas.
`critical: true` sert seulement à ce cas.

## 5. Chaîne de publication (workflow `volt-release.yaml`, non activé)

```
workflow_dispatch(sha, canal, notes)
  ├─ checks        : tests ev + app + ktlint/detekt (comme volt-android)
  ├─ version       : Version guard (versionCode > toutes les APK livrées)
  ├─ build         : assemble<Privé>Release -Parm64, sans secret
  ├─ sign          : environment "voltnav-sign" (relecteur obligatoire = Guillaume)
  │                  apksigner sign K1 + lignée, apksigner verify --print-certs, SHA-256
  ├─ upgrade-test  : émulateur, mise à jour depuis les 2 dernières stables (smoke.sh --from + témoins)
  └─ publish       : environment "voltnav-publish" (2e approbation, branche main seulement)
                     manifeste généré depuis RELEASES.json, signé M1, rrsync vers incoming, bascule
volt-promote.yaml : workflow_dispatch(versionCode, canal cible) → re-signe le manifeste seulement
volt-revoke.yaml  : workflow_dispatch(versionCode, motif)       → retire + revoked
```

Aucun commit n'est distribué automatiquement. La signature et la publication exigent chacune une
approbation explicite dans GitHub. Les secrets ne sont visibles que dans ces deux environnements, donc
jamais dans les PR ni dans `volt-android.yaml`. Les APK debug de CI restent signées par K0 et ne sont
jamais proposées par le système de mise à jour : leur certificat ne correspond pas.

## 6. Application Android

**Variantes** (séparation stricte) :

| Variante | Identifiant | Mise à jour | Contrôle à la compilation |
|---|---|---|---|
| Privée (hors Play) | `fr.hexoria.volt.debug`, conservé pour garder les données | Installateur VoltNav (module `updater`) | Doit contenir `REQUEST_INSTALL_PACKAGES` et l'updater |
| `googleRelease` (Play) | `fr.hexoria.volt` | Play In-App Updates (`app-update-ktx` 2.1.0, la dernière version publiée) | **Ne doit contenir ni** `REQUEST_INSTALL_PACKAGES` **ni** classe `updater` : extension du contrôle aapt2 `check<Var>PublicApkManifest` de la PR 72. Le règlement Play interdit à une app de se mettre à jour par un autre moyen que Play. |
| `googleDebug` de CI | `fr.hexoria.volt.debug`, clé K0 | Aucune | Inchangé |

La variante privée deviendra un type de build `privateRelease` : `initWith release` (R8, non
débogable), suffixe `.debug` historique conservé, télémétrie de test autorisée, signature K1. Elle
remplace les APK debug pour les essais et garde les données de l'installation actuelle grâce à la
lignée de rotation.

**Module** `android/libs/ev` (Kotlin pur, sans `android.*`, testé sur JVM, portable iOS) : analyse du
manifeste, vérification de signature, éligibilité (versionCode, canal, ABI, minSdk, révocation,
`sequence`), machine à états. La partie Android (WorkManager, PackageInstaller, écrans) va dans
`fr.hexoria.volt.app.update`.

**Recherche** : au démarrage (au plus une fois toutes les 6 h) et en `PeriodicWorkRequest` toutes les
12 h, réseau requis.

**Téléchargement** : `CoroutineWorker` en premier plan (notification avec progression, bouton Pause).
Il utilise HTTP `Range` vers `files/updates/<vc>.apk.part` : la reprise se fait après une coupure, un
redémarrage ou une perte de réseau. Contrainte `UNMETERED` par défaut (Wi-Fi seulement, réglable).
Avant de commencer, l'espace libre doit couvrir 2 × la taille + 200 Mo (`StatFs`), sinon un message
clair s'affiche et rien n'est téléchargé. Le SHA-256 est calculé au fil de l'eau. En cas d'erreur
réseau, nouvelle tentative avec un délai croissant ; après 3 échecs d'empreinte, le fichier est
supprimé et l'erreur signalée.

**Vérifications avant installation, toutes obligatoires** :
1. signature du manifeste (M1 ou M1-secours), `sequence`, expiration ;
2. SHA-256 et taille = manifeste ;
3. `getPackageArchiveInfo(GET_SIGNING_CERTIFICATES)` : nom de paquet = le nôtre, versionCode = manifeste
   et > installé, certificat signataire = K1 (lignée comprise) ;
4. minSdk, ABI, versionCode non révoqué.

Un échec à n'importe quelle étape supprime le fichier et n'installe rien.

**Installation** : `PackageInstaller` en session (API officielle) :
- `setRequireUserAction(USER_ACTION_NOT_REQUIRED)` à partir d'Android 12. La première fois (VoltNav
  n'est pas encore « installateur de référence »), Android demande confirmation. Les fois suivantes, la
  mise à jour peut être silencieuse si le système l'accepte. Le comportement exact est à mesurer sur
  le S26 ;
- `setRequestUpdateOwnership` à partir d'Android 14 ;
- `commitSessionAfterInstallConstraintsAreMet` avec `InstallConstraints` (app hors premier plan, sans
  interaction) à partir d'Android 14.

**Garde de conduite** : aucune installation ni invite tant qu'une navigation, une préparation de
trajet ou une session Android Auto est active (`VoltLifecycle`, `CarAppService`). Le téléchargement
peut continuer en arrière-plan, mais l'invite attend la fin du trajet. Une installation tue le
processus : elle n'a donc lieu que lorsque l'app est au repos.

**Données conservées** : une mise à jour en place garde `/data/data/<id>` (préférences, garage,
associations OBD2, historiques, base des trajets) et `Android/data/<id>` (cartes). Le seul risque de
perte est un changement de clé sans lignée, qui oblige à désinstaller : la rotation K0 → K1 l'évite.

**Réglages → Mises à jour** (identité A3 : bleu nuit, pastilles, cartes) :
- état : version installée, canal, dernière recherche, prochaine recherche ;
- carte « Nouveautés » : titre, 3 à 5 points forts, taille et Wi-Fi requis, puis Télécharger, Pause ou
  Installer ;
- choix du canal Alpha, Bêta ou Stable, avec un avertissement pour l'Alpha ;
- interrupteurs « Wi-Fi uniquement » (activé par défaut) et « Rechercher automatiquement » ;
- historique des versions installées et des notes ;
- erreurs en clair : espace insuffisant, empreinte invalide, signature refusée, serveur injoignable,
  version révoquée.

Des captures réelles seront fournies avec le prototype. Pas de maquettes présentées comme des preuves.

## 7. Google Play

- **Alpha 6 (22/12)** : la variante des proches est `googlePlaytest`, décrite dans
  [PLAY_INTERNAL_TEST_PREP.md](PLAY_INTERNAL_TEST_PREP.md). Play met l'application à jour seul ; le point suivant est une
  amélioration non développée.
- **Mises à jour intégrées** (`googleRelease`) : `AppUpdateManager`, flux *flexible* par défaut (en
  arrière-plan, puis « Redémarrer pour installer » au repos), flux *immédiat* seulement si la version
  installée est révoquée. La même garde de conduite s'applique.
- **Test interne Play comme alternative pour les Alpha** :

| | Canal privé VPS | Test interne Play |
|---|---|---|
| Hébergement, deltas | À nous ; APK complète de 190 Mo | Google ; mises à jour delta |
| Variante | Privée, avec télémétrie de test | `googlePlaytest` (Alpha 6) : programme de testeurs, partages choisis, aucun installateur |
| Testeurs | Illimités (par identifiant) | 100 au maximum, compte Google requis |
| Disponibilité | Immédiate | Quelques minutes, 48 h la première fois |
| Préalables | Clé K1, VPS | Compte Play, fiche, Data safety, **licence des données Organic Maps (bloquant)** |
| Signature | K1 | Play App Signing ; identifiant différent, donc les deux applications s'installent côte à côte sans échanger leurs données |

Recommandation : les deux, chacun pour son public. Le canal privé sert à Guillaume et aux essais
techniques (télémétrie, OBD2, builds rapprochés). Le test interne Play sert aux proches dès que la
licence est débloquée. Les deux variantes n'ont pas le même identifiant et coexistent sur un téléphone.

- **Vérification des développeurs 2027** : déclarer `fr.hexoria.volt` (automatique via Play App
  Signing) **et** `fr.hexoria.volt.debug` avec le certificat K1 dans la console. Le compte gratuit « à
  diffusion limitée » (50 appareils) suffirait pour le canal privé si le compte Play n'existait pas.

## 8. Validation prévue (après accord, en une campagne sur le PC)

1. Deux versions privées signées K1 (N et N+1) : mise à jour réelle sur l'émulateur puis sur le S26,
   avec témoins de données (cartes, 2 véhicules, préférences, association OBD2, historique de trajets,
   trajet en cours). On réutilise `smoke.sh --from` et `upgrade-allowed-losses.txt`.
2. Version pont : APK K0 actuelle → APK K1 avec lignée, données conservées. Puis une APK signée
   seulement par K0 avec un versionCode plus haut doit être **refusée**.
3. Injections de fautes :
   - coupure réseau à 40 % puis reprise ;
   - arrêt forcé de l'app pendant le téléchargement ;
   - un octet modifié (empreinte refusée) ;
   - APK d'un autre certificat ;
   - APK d'un autre paquet ;
   - versionCode inférieur ;
   - manifeste falsifié, rejoué ou expiré ;
   - disque plein (fichier de remplissage sur l'émulateur) ;
   - Wi-Fi coupé avec « Wi-Fi uniquement » ;
   - navigation active et Android Auto (DHU) : invite reportée.
4. Captures : Réglages → Mises à jour (clair/sombre, 360 dp, police 200 %), Nouveautés, progression,
   erreurs.
5. Play : `FakeAppUpdateManager` en tests, puis partage d'app interne quand le compte Play sera prêt.

Rien de tout cela ne sera déclaré « fonctionne sur le téléphone » avant l'essai sur le S26.

## 9. Décisions demandées à Guillaume

1. **Clé K1 + rotation depuis la clé MAPS.ME** (recommandé), ou nouvel identifiant avec
   réinstallation (données et cartes perdues sauf export).
2. Hébergement sur le **VPS existant** (`/srv/voltnav-updates`, basic_auth par testeur) : accord de
   principe. L'intervention sur le VPS se fera plus tard, avec un accord distinct.
3. Création des environnements GitHub `voltnav-sign` et `voltnav-publish`, avec Guillaume comme
   relecteur obligatoire (réglage manuel dans GitHub).
4. Feu vert pour le prototype : module updater + Réglages → Mises à jour + `volt-release.yaml` en PR
   brouillon, sans exécution.

## 10. Estimation des coûts

| Poste | Hypothèse | Coût |
|---|---|---|
| Stockage VPS | 3 APK par canal + fallback ≈ 10 × 190 Mo | ~2 Go, inclus si le disque le permet (à vérifier) |
| Trafic VPS | 10 appareils × 4 versions/mois × 190 Mo | ~8 Go/mois, négligeable pour un VPS courant (quota à vérifier) |
| GitHub Actions | Dépôt public, runners standard | 0 € |
| Compte Play Console | Seulement pour la voie Play | 25 $ une fois (s'il n'existe pas déjà) |
| Vérification des développeurs | Via Play Console, ou compte à diffusion limitée | 0 € |
| Cloudflare R2 (alternative) | 10 Go gratuits, sortie gratuite | 0 €, mais un fournisseur de plus |
| Mises à jour delta (plus tard) | Patch binaire, environ −70 % de trafic | Temps de dev seulement |

Total récurrent prévu : **0 €**. Le quota disque et réseau du VPS reste à confirmer.

## 11. État de l'implémentation (19/12/2026)

| Élément | Fichiers | État |
|---|---|---|
| Lecture et vérification du manifeste (schéma 1, https seulement, séquence, expiration, app, certificat K1, canaux, passerelle `min_installed_version_code`, révocations, ABI/SDK) | `android/libs/ev/.../ev/update/` (`UpdateManifest`, `UpdateTrust`, `UpdateCheck`, `DownloadedApkCheck`) | Développé, 12 tests JVM |
| Certificats publics M1 et M1-secours compilés, empreinte K1 | `UpdateKeys` + `android/app/update-keys/` (test de concordance) | Développé |
| Vérification croisée outils serveur → application : manifeste écrit par `update_manifest.py`, signé par `sign_manifest.sh` (openssl, DER), accepté par `UpdateCheck` ; modifié d'un octet, refusé | `libs/ev/src/test/resources/update/` (clés jetables) | Testé (JVM) |
| Vérification toutes les 12 h, téléchargement repris (Range), Wi-Fi seulement en option, contrôle SHA-256 + taille + certificat de l'APK + appli + versionCode, notification | `app/.../app/update/VoltUpdates.kt` | Développé, non essayé sur appareil |
| Installation par `PackageInstaller`, jamais pendant une navigation ou une préparation de trajet | `UpdateInstaller.kt` | Développé, non essayé |
| Écran Réglages › Mises à jour (canal, Wi-Fi, vérification auto, identifiant d'accès, notes de version) | `VoltUpdatesActivity.kt`, `volt_update_strings.xml` (fr, en) | Développé, sans capture |
| Absent des APK publiques : `VOLT_UPDATES_ALLOWED` faux hors debug, permission `REQUEST_INSTALL_PACKAGES` et composants seulement dans `src/debug`, contrôle `volt-public-apk-check.gradle` | `build.gradle`, `groovy/` | Développé |
| Rédaction des manifestes : `add`, `revoke`, `promote` (séquence +1, validité 30 jours, 3 versions gardées, signataire K1 exigé) | `tools/volt/update_manifest.py` | Testé de bout en bout avec des clés jetables |
| Signature du manifeste par M1 (mot de passe par `VOLT_M1_PASS` ou demandé, clé privée seulement dans un tube), revérifiée aussitôt | `tools/volt/sign_manifest.sh` | Testé avec des clés jetables |
| Hébergement `/srv/voltnav-updates` + conteneur `voltnav-updates` + `handle_path /updates/*` avec basic_auth (testeur `guillaume`, mot de passe généré sur le PC, chiffré DPAPI, sauvegardé ; seul le bcrypt est sur le VPS) | VPS | **En ligne** 19/12 : 401 sans accès, 404 avec (vide), `no-cache` sur les manifestes, `Range` 206 ; site et télémétrie non redémarrés |
| Inscription unique d'un testeur : lien ou QR code `https://volt.hexoria.fr/inscription-mises-a-jour#v1&u=…&p=…&c=…` (accès dans le fragment, jamais envoyé au serveur), confirmation une seule fois dans l'app, plus rien à saisir ensuite ; téléchargement automatique en Wi-Fi et installation sans confirmation Android dès que VoltNav s'est mise à jour elle-même une fois (Android 12+) | `UpdateInvite` (libs/ev, 4 tests), `VoltUpdatesActivity`, filtre d'intention debug, `tools/volt/updates_invite.py` (lien + QR, sur le PC) | Développé, non essayé sur appareil |
| Lien vérifié (ouverture directe de VoltNav au scan du QR) : empreinte K1 pour `fr.hexoria.volt.debug` dans `website/public/.well-known/assetlinks.json` | site | Dans le dépôt, **à publier avec la bascule K1** (avant, le lien s'ouvre dans le navigateur) |
| Bascule de signature K0 → K1 (version pont puis lignée stricte) | `UPDATES_KEYS.md` | En attente : sauvegarde personnelle des secrets confirmée par Guillaume |

Publication d'une version (sur le PC de Guillaume, une fois l'hébergement accepté) :

```
python3 tools/volt/update_manifest.py add beta.json --channel beta --apk VoltNav-….apk \
    --version-name 4.5.2 --commit 36b94db2 --notes notes.json [--min-installed N]
bash tools/volt/sign_manifest.sh beta.json          # M1 ; --secours pour M1-secours
# puis copie de l'APK (apk/VoltNav-<versionCode>-<commit>-arm64.apk), de beta.json et beta.json.sig
```

Tant que les APK sont signées K0, l'application refuse tout manifeste (certificat attendu = K1) : rien ne
peut être installé par ce canal avant la bascule, ce qui est voulu.

## Sources

- Vérification des développeurs : [blog Android 2027](https://developer.android.com/blog/posts/android-developer-verification-2027),
  [FAQ](https://developer.android.com/developer-verification/guides/faq?hl=en),
  [diffusion limitée](https://developer.android.com/developer-verification/guides/limited-distribution)
- [Rotation de clé APK v3](https://source.android.com/docs/security/features/apksigning/v3),
  [v3.1](https://source.android.com/docs/security/features/apksigning/v3-1)
- [Propriété des mises à jour (AOSP)](https://source.android.com/docs/setup/create/app-ownership),
  [PackageInstaller.InstallConstraints (API 34)](https://developer.android.com/reference/android/content/pm/PackageInstaller.InstallConstraints)
- [Play In-App Updates, notes de version (2.1.0)](https://developer.android.com/reference/com/google/android/play/core/release-notes-in_app_updates),
  [guide](https://developer.android.com/guide/playcore/in-app-updates)
