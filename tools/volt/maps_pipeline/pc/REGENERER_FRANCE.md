# Régénérer les cartes France sur le PC (nouvelle version complète)

Cas d'usage : une correction du générateur exige de refaire les 89 régions (25/12 : radars absents de
toutes les cartes depuis le 16/12, PR 172). Guillaume a donné son accord pour la régénération ; la
**publication reste soumise à son accord**. Rien ne sort du PC dans cette séquence.

Ne pas lancer pendant une campagne émulateur ni une compilation lourde. Procédure de base, pièges et
garde-fous : `PROCEDURE_PC.md` (VHDX, veille Windows, reprise).

## 0. Espace disque, à vérifier avant de commencer

`df -h /mnt/wsl/voltmaps /mnt/d /mnt/c` et `docker system df`.

| Où | Besoin | Pourquoi |
|---|---|---|
| C: (Docker Desktop) | **au moins 50 Go libres avant l'image**, pour en garder 40 après | l'image se compile dans le disque de Docker sur C: (environ 5 à 10 Go de couches, non mesuré précisément) ; aucun garde-fou automatique sur C: |
| VHDX (`/mnt/wsl/voltmaps`) | au moins 60 Go libres | extrait France ~5 Go, données intermédiaires au pic ~45 Go (mesuré en 261220), 89 cartes ~6 Go |
| D: (hôte du VHDX) | au moins 75 Go libres | le VHDX dynamique grossit jusqu'à 60 Go de plus et ne rétrécit pas ; `night.sh` s'arrête proprement sous 15 Go (GUARD) |

Si le VHDX manque de place : garder `work/staging/261220` (référence et retour arrière) et les World ;
ne rien supprimer sans l'accord de Guillaume.

## 1. Code isolé, avec le correctif

```
cd /mnt/wsl/voltmaps/src
git clone --depth 1 --branch claude/project-thread-ewlifn https://github.com/GuillaumeDavid23/volt.git volt-regen
cd volt-regen && git log --oneline -3
```
Le journal doit montrer le commit `[generator] Keep speed cameras the vehicle style no longer draws`.
Ne pas réutiliser `src/volt` (version 261220) ni `~/project/VoltNav/volt`.

## 2. Repartir proprement sans effacer

Les marqueurs de `night/` de la génération 261220 feraient sauter l'image et l'extrait. Les ranger, sans
rien effacer :
```
cd /mnt/wsl/voltmaps/night && mkdir -p done-261220 && mv image.done fetch.done generate.done validate.done done-261220/ 2> /dev/null; ls
```
`alt.done`, `coasts.done` et `config.done` restent : relief, côtes et config sont les mêmes.

## 3. Lancement (version = jour UTC du lancement, plus grande que 261223)

```
cd /mnt/wsl/voltmaps/src/volt-regen
export VOLTMAPS_HOME=/mnt/wsl/voltmaps TMPDIR=/mnt/wsl/voltmaps/tmp VOLTMAPS_VERSION=$(date -u +%y%m%d) \
       VOLTMAPS_CPUS=12 VOLTMAPS_MEM_GB=17 DEADLINE_UTC=none GUARD_DIR=/mnt/d GUARD_MIN_GB=15 \
       REQUIRE_MOUNT=/mnt/wsl/voltmaps
echo "$VOLTMAPS_VERSION" > /mnt/wsl/voltmaps/night/regen.version
tools/volt/maps_pipeline/pc/night.sh start
```
- image : recompile le générateur avec le correctif (30 à 60 min estimées) ;
- fetch : si `work/osm/source.o5m` existe, il est **mis à jour** avec les différentiels Geofabrik jusqu'au
  jour même (osm-public n'est pas utilisé) ; sinon l'extrait France entier est retéléchargé chez Geofabrik
  et son md5 vérifié ;
- generate puis validate. Durée de la 261220 : plus d'un jour pour 89 régions (12 cœurs).

Reprise après coupure : mêmes variables, **même** `VOLTMAPS_VERSION` (relire `night/regen.version`).

## 4. Preuve des radars avant d'aller plus loin

```
find /mnt/wsl/voltmaps/work -path "*logs*" -name "*.log" -newer /mnt/wsl/voltmaps/night/regen.version | head -20 | xargs grep -h "Total cameras count" | head -3
```
Puis, une fois `validate.done` présent, le banc de routage comparé à la 261220 (la référence doit être seule
dans son dossier ; liens durs, aucune place en plus) :
```
mkdir -p /mnt/wsl/voltmaps/tmp/ref/261220 && ln /mnt/wsl/voltmaps/work/staging/261220/*.mwm /mnt/wsl/voltmaps/tmp/ref/261220/
tools/volt/maps_pipeline/pc/validate_france.sh $VOLTMAPS_VERSION /mnt/wsl/voltmaps/tmp/ref
```

## 5. World, WorldCoasts et contrôle complet

Le fil Maps fournit `World.mwm`, `WorldCoasts.mwm`, `packed_polygons.bin` et `SHA256SUMS` construits par
`build_world_fr.sh` (routes du World limitées aux 89 régions). Les copier dans un dossier du VHDX, puis :
```
VPS_HOST=unused tools/volt/maps_pipeline/pc/publish.sh france-world $VOLTMAPS_VERSION <dossier du World>
```
Cette commande vérifie les SHA, date le World du jour de la version (`set_mwm_date.py`), écrit
countries.json (régions servies seulement), relance validate et `check_release.py`, qui refuse notamment une
version sans aucun radar et un World menant hors de la liste. Elle n'envoie rien.

## 6. À rapporter au fil Maps

`night.sh status`, la ligne « Total cameras count » d'une région, la sortie de `france-world` (dont
« speed cameras in X/89 served regions » et le SHA de countries.json), `checks-<version>/SUMMARY.txt`,
`df -h /mnt/wsl/voltmaps /mnt/d /mnt/c`.

## 7. Publication

Seulement avec l'accord de Guillaume : `ONLY_SERVED=1 publish.sh maps <version>` (dépôt, « current »
inchangé). Chaque téléphone retéléchargera toutes ses cartes (même version pour tout l'arbre).
