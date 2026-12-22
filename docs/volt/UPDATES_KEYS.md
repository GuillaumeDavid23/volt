# Clés de VoltNav : création, rotation, signature locale et secours

Décision de Guillaume (19/12/2026) : clé privée K1 « VoltNav Privé » avec rotation APK v3 depuis la
clé debug MAPS.ME (K0), sous réserve de validation technique. La signature se fait **localement sur
son PC**. Confier la clé à GitHub Actions sera une décision ultérieure.
Contexte : [UPDATES.md](UPDATES.md) §2.

Règles :
- la clé K1 est créée sur le PC de Guillaume, **jamais** dans le conteneur cloud. Ni elle ni ses mots
  de passe ne vont dans une conversation ou dans le dépôt ;
- les mots de passe sont tapés quand l'outil les demande, jamais en argument d'une commande (sinon ils
  restent dans l'historique) ;
- seuls circulent les éléments publics : l'empreinte SHA-256 du certificat K1, les certificats des
  manifestes et le fichier de lignée.

## 1. Validation technique avec des clés de TEST (19/12)

Clé K1 de test jetable (`CN=VoltNav TEST K1 ne pas distribuer`, SHA-256 `a9a40407…f91fc016d`), créée dans
le conteneur cloud. Ce n'est pas la vraie clé, qui n'existe pas encore. Cinq APK ont été produites à
partir de la même APK 8f9910dc (versionCode 30507590), dans
`/mnt/project-files/mises-a-jour/essai-rotation-TEST/` :

| APK | Signature | Résultat attendu sur un téléphone qui a A |
|---|---|---|
| A-orig-K0 | K0 (telle que livrée) | — |
| B-rot-K0toK1 | K1 + lignée K0→K1, K0 restreinte | Mise à jour acceptée, données conservées |
| C-K1-sans-lignee | K1 sans lignée | Refusée |
| A (réinstallée après B) | K0 seule | Refusée (pas de capacité rollback) |
| E-K0-vc+1 | K0 seule, versionCode + 1 (ce que n'importe qui peut fabriquer) | Refusée |
| F-rot-K1-vc+1 | K1 + lignée, versionCode + 1 (prochaine mise à jour normale) | Acceptée, données conservées |

`apksigner verify` (fait) : B et F sont vérifiées en v3.1 avec rotation ; C et E portent seulement leur
signataire. **Résultat de l'essai sur émulateur (PC, Android 17, 19/12, clé K1 de test jetable refaite sur le PC)** :
la lignée « stricte » de départ (K0 sans la capacité permission) est **refusée** par Android quand elle
est installée par-dessus une version K0 (`INSTALL_FAILED_DUPLICATE_PERMISSION`). La migration fonctionne
en deux versions :
1. **version pont** : K1 + lignée pont (K0 garde installed-data **et** permission) : acceptée par-dessus
   K0, l'app démarre, les réglages, fichiers et véhicule de test sont conservés ;
2. **versions suivantes** : K1 + lignée stricte : acceptées par-dessus le pont, données conservées.
Après le pont, les APK signées K0 sont refusées, même avec un versionCode plus haut ; une APK K1 sans
lignée est refusée par-dessus K0. Export, désinstallation puis restauration (§8) : réglages et garage
retrouvés. Non testé : cartes téléchargées (aucune sur l'émulateur), vrais trajets et associations
OBD2, téléphone Samsung. `rotation_test.sh` a été réécrit en conséquence (six APK, pont et stricte
séparés).

Le versionCode de E et F a été changé directement dans le manifeste binaire (un seul entier), sans
recompilation : le reste des octets est identique à 8f9910dc.

## 2. Risques de la clé K0 publique

K0 (`android/app/debug.keystore`, mot de passe `12345678`) se trouve dans le dépôt Organic Maps et dans
le nôtre. C'est aussi la clé de toutes les versions debug d'Organic Maps et de MAPS.ME.

**Aujourd'hui, avant la rotation** :
- n'importe qui peut fabriquer une APK `fr.hexoria.volt.debug` signée K0. Si elle est installée par
  dessus VoltNav (en la téléchargeant soi-même, ou via ADB), Android l'accepte comme une mise à jour.
  Elle hérite alors de toutes les données : trajets, positions, garage, associations OBD2, jeton de
  télémétrie de test. Il faut que quelqu'un l'installe sur le téléphone, mais aucun avertissement de
  signature ne s'affiche ;
- toute app signée K0 obtient les permissions « signature » de VoltNav. Aujourd'hui il n'y en a qu'une,
  générée par AGP (`DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`) : impact faible ;
- l'app ne peut pas être enregistrée de façon crédible auprès de Google (vérification des développeurs
  dès 2027).

**Après la rotation, avec la lignée restreinte** : la lignée de production garde pour K0 la seule
capacité « données installées », nécessaire au passage K0 → K1 avec les données. Toutes les autres sont
retirées :

| Capacité de K0 | Valeur | Effet |
|---|---|---|
| installed-data | oui | Indispensable pour la mise à jour K0 → K1 avec conservation des données |
| rollback | **non** | Une APK signée K0 ne remplace plus une version K1 (essais A et E) |
| permission | **non** | Une app signée K0 n'obtient plus nos permissions « signature » |
| shared-uid, auth | **non** | Non utilisés par VoltNav, retirés par précaution |

Version pont : pour la toute première version K1, K0 doit **garder** la capacité permission (sinon
`INSTALL_FAILED_DUPLICATE_PERMISSION`, voir §1). Elle ne lui est retirée qu'à partir de la version
suivante. Un téléphone resté en K0 doit donc toujours recevoir le pont d'abord : le manifeste de mise à
jour l'impose par `min_installed_version_code` (la version stricte exige un versionCode installé ≥ celui
du pont).

**Risques qui restent** :
1. **Android 9 à 12** : par défaut, `apksigner` n'applique la rotation qu'à partir d'Android 13 (v3.1,
   recommandation AOSP). Sur un appareil plus ancien, l'app reste vue comme signée K0, donc
   remplaçable. Le S26 n'est pas concerné. Les proches passeront par Play (clé différente). On peut
   forcer la rotation dès Android 9 (`--rotation-min-sdk-version 28`) si un testeur privé a un vieil
   appareil.
2. **Fenêtre de transition** : tant que la version pont n'est pas installée, le téléphone reste en K0.
   Il faut donc l'installer vite et ne plus jamais distribuer d'APK K0 de cette app. Les APK de CI
   restent en K0, mais elles ne sont plus qu'un intermédiaire, re-signé avant toute livraison.
3. **Build débogable** : `fr.hexoria.volt.debug` reste débogable, donc un ordinateur branché en ADB
   (débogage USB activé et autorisé) peut lire ses données. C'est assumé pour l'Alpha. C'est aussi ce qui
   rend possible le secours du §8. Une future variante non débogable aura besoin d'un export intégré à
   l'app.
4. **Perte ou fuite de K1** : perte = plus de mise à jour possible (désinstallation) et plus
   d'enregistrement Google. D'où les deux sauvegardes obligatoires (§6). Fuite = nouvelle rotation K1 →
   K2, selon la même méthode.

## 3. Prérequis sur le PC

Commandes PowerShell. `keytool` est fourni avec le JDK d'Android Studio
(`"$env:ProgramFiles\Android\Android Studio\jbr\bin\keytool.exe"`), et `apksigner`/`aapt2` avec le SDK
(`"$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\"`). Le script de signature se lance dans Git Bash ou
WSL, là où tournent déjà `smoke.sh` et les campagnes.

```powershell
mkdir $HOME\voltnav-keys ; cd $HOME\voltnav-keys
```

## 4. Création des clés (une seule fois)

**Fait le 19/12/2026** sur le PC de Guillaume, en Remote Control avec son accord : mots de passe
aléatoires générés sur place et gardés seulement chiffrés par DPAPI (`voltnav-keys\secrets\`), jamais
affichés ; sauvegarde AES-256 (OpenSSL, restaurable sous Linux, macOS ou Git Bash) testée, copie sur le
NAS ; `Sign-VoltNav.ps1` signe sans ressaisie. Empreintes publiques : K1 `83a854f4…6b5f`, M1
`b9bd6f93…e521`, M1-secours `8e29c9f6…3189` (fichiers dans `android/app/update-keys/`). Reste à faire par
Guillaume lui-même : recopier les 4 secrets dans son gestionnaire (`Afficher-Secrets-VoltNav.ps1`), seule
condition avant la bascule. Les commandes de référence restent ci-dessous.

K1, signature des APK hors Play :
```powershell
keytool -genkeypair -v -storetype PKCS12 -keystore voltnav-private.p12 -alias voltnav-private `
  -keyalg RSA -keysize 4096 -validity 10950 -dname "CN=VoltNav Private, O=Hexoria, C=FR"
```
Mot de passe long et unique, à enregistrer dans le gestionnaire de mots de passe. En PKCS12, le mot de
passe de la clé est le même que celui du magasin.

M1 et M1-secours, signature des manifestes de mise à jour (EC P-256) :
```powershell
keytool -genkeypair -v -storetype PKCS12 -keystore voltnav-manifest-m1.p12 -alias m1 `
  -keyalg EC -groupname secp256r1 -sigalg SHA256withECDSA -validity 10950 -dname "CN=VoltNav Manifest M1, O=Hexoria, C=FR"
keytool -genkeypair -v -storetype PKCS12 -keystore voltnav-manifest-m1-secours.p12 -alias m1secours `
  -keyalg EC -groupname secp256r1 -sigalg SHA256withECDSA -validity 10950 -dname "CN=VoltNav Manifest M1 secours, O=Hexoria, C=FR"
```

Lignée K0 → K1, puis restriction de K0 (les mêmes commandes ont été validées au §1 avec la clé de
test) :
```powershell
copy <dépôt>\android\app\debug.keystore .\k0-mapsme-debug.keystore
apksigner rotate --out lignee-brute.bin `
  --old-signer --ks k0-mapsme-debug.keystore --ks-key-alias debug `
  --new-signer --ks voltnav-private.p12 --ks-key-alias voltnav-private
apksigner lineage --in lignee-brute.bin --out voltnav-k0-to-k1.lineage `
  --signer --ks k0-mapsme-debug.keystore --ks-key-alias debug `
  --set-installed-data true --set-rollback false --set-permission false --set-shared-uid false --set-auth false
apksigner lineage --in voltnav-k0-to-k1.lineage --print-certs -v
```
`apksigner` demande les mots de passe : `12345678` pour K0 (déjà public), le tien pour K1. La dernière
commande doit afficher, pour le signataire 1 (MAPS.ME), `installed data: true` et `false` pour toutes les
autres capacités.

Lignée pont (première version K1 seulement), déduite de la stricte avec K0 seule :
```powershell
apksigner lineage --in voltnav-k0-to-k1.lineage --out voltnav-k0-to-k1-pont.lineage `
  --signer --ks k0-mapsme-debug.keystore --ks-key-alias debug --set-permission true
```
Fait le 19/12 : les deux lignées sont dans `android/app/update-keys/` (stricte SHA-256 `3c3fd9d4…ebd6`,
pont `60d68e47…50b2`, identique à celle du PC).

## 5. Signer une version (localement, sur le PC)

```bash
tools/volt/sign_private.sh VoltNav-<...>-arm64.apk     # → VoltNav-<...>-arm64-K1.apk
```
Le script prend l'APK de CI (signée K0) et la re-signe avec K1 + lignée. `apksigner` demande le mot de
passe K1. Le script vérifie le paquet, la rotation v3.1 et que le certificat est bien K1 (empreinte
attendue dans `android/app/update-keys/k1.sha256`). Il affiche ensuite la taille et le SHA-256 à reporter
dans `RELEASES.json`. Le script a été testé dans le conteneur avec la clé de test : sa sortie est
identique, octet pour octet, à l'APK B du §1.

À déposer dans le dépôt après la création, car ce sont des éléments publics :
`android/app/update-keys/k1.sha256`, `voltnav-k0-to-k1.lineage`, `m1.crt`, `m1-secours.crt`.
```powershell
keytool -list -v -keystore voltnav-private.p12 | Select-String "SHA256:"
keytool -exportcert -rfc -keystore voltnav-manifest-m1.p12 -alias m1 -file m1.crt
keytool -exportcert -rfc -keystore voltnav-manifest-m1-secours.p12 -alias m1secours -file m1-secours.crt
```

## 6. Sauvegarde sécurisée des clés (obligatoire)

1. Les mots de passe dans le gestionnaire de mots de passe : une entrée par clé, avec l'alias.
2. Une archive chiffrée de `voltnav-private.p12`, `voltnav-manifest-m1*.p12` et
   `voltnav-k0-to-k1.lineage` : 7-Zip, AES-256, nom de fichiers chiffré, avec une phrase de passe
   distincte stockée dans le gestionnaire.
   `& "$env:ProgramFiles\7-Zip\7z.exe" a -t7z -mhe=on -p voltnav-keys-AAAAMMJJ.7z *.p12 *.lineage`
   (7-Zip demande la phrase de passe).
3. Deux copies hors ligne de l'archive, dans deux lieux distincts (par exemple une clé USB rangée à part
   et une seconde clé USB ou un disque chez un proche). Pas de copie sur un cloud synchronisé non
   chiffré.
4. Essai de restauration tout de suite, puis une fois par an : extraire l'archive dans un dossier
   temporaire, lancer `keytool -list -keystore voltnav-private.p12`, comparer l'empreinte avec `k1.sha256`,
   puis supprimer le dossier.
5. M1-secours ne vit **que** dans ces sauvegardes. Elle ne sert que si M1 est perdue ou compromise.

## 7. Ordre de bascule (après la validation sur émulateur)

1. Guillaume crée les clés (§4) et dépose les éléments publics (§5).
2. Export de secours des données du S26 (§8).
3. Version pont : la prochaine APK livrée est signée avec `sign_private.sh --pont` (ou `Sign-VoltNav.ps1 -Pont`). Elle s'installe par-dessus
   la version actuelle, comme d'habitude.
4. Contrôle sur le S26 : données présentes, et `apksigner` sur l'APK installée
   (`adb shell pm path fr.hexoria.volt.debug`) montre K1.
5. Les versions suivantes sont signées avec la lignée stricte (`sign_private.sh` sans option).
6. Plus aucune APK signée K0 n'est livrée pour cette app. Les APK de CI sont marquées « intermédiaire,
   ne pas installer » dans `RELEASES.json`.

## 8. Secours : export et restauration des données

`tools/volt-e2e/data_backup.sh` fonctionne par ADB pour un build débogable :
```bash
tools/volt-e2e/data_backup.sh export  ~/voltnav-backups/$(date +%Y%m%d)   # avant toute opération risquée
tools/volt-e2e/data_backup.sh restore ~/voltnav-backups/<date>            # après une réinstallation
```
- L'export comprend les réglages, le garage, les associations OBD2, les trajets et bases de données
  (`files`, `shared_prefs`, `databases`, `no_backup` via `run-as`), les cartes téléchargées
  (`Android/data/<app>/files` via `adb pull`), la version et un `SHA256SUMS`.
- La restauration vérifie d'abord les empreintes, puis remet les fichiers dans l'app installée, qui
  doit avoir le même identifiant.
- L'essai émulateur du §1 teste toute la chaîne : export, désinstallation, réinstallation, restauration.
- Limite : il faut un build débogable et le débogage USB. Pour une variante non débogable, un export
  dans Réglages est prévu dans l'implémentation (archive locale, sans réseau).

## 9. Plus tard, avec un accord distinct

- Confier K1/M1 à GitHub Actions (environnement `voltnav-sign`, relecteur obligatoire) : seulement si la
  signature locale devient un frein.
- Clé d'importation Play (K2) : même méthode, fichier distinct, voir
  [PLAY_INTERNAL_TEST_PREP.md](PLAY_INTERNAL_TEST_PREP.md) §6. Google garde la clé de l'application : la bascule K1 ne
  concerne donc pas les proches.
