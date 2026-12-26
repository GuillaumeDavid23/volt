# Simulateur de la vue 3D des embranchements

Dessine la vue sur un ordinateur, sans Android ni émulateur, avec le code même de l'app (`JunctionSceneBuilder`, `JunctionPainter`). Outil de développement, absent de l'APK.

```bash
cd tools/volt/junction_sim && ../../../android/gradlew -p . -q installDist
SIM=/tmp/volt-junction-sim/install/volt-junction-sim/bin/volt-junction-sim
SCENES=../../../android/libs/ev/src/test/resources/junctions

$SIM --scenarios $SCENES --at 150,60,5 --out /tmp/vues            # tous les scénarios, jour et nuit
$SIM --scenarios $SCENES --only sortie-1-voie-sur-4 --themes night
$SIM --scenarios $SCENES --only sortie-1-voie-sur-4 --film 10     # une image par 1/30 s
$SIM --scenarios $SCENES --bench 1                                # temps et mémoire
python3 ../compare_screens.py AVANT APRES --out DIFFERENCES       # deux versions
```

## Page de conduite

`$SIM --scenarios $SCENES --serve 8765`, puis ouvrir http://localhost:8765 (cet ordinateur seulement).

- Choisir un embranchement, avancer au ralenti ou jusqu'à dix fois plus vite, figer (barre d'espace), aller à une distance précise.
- Changer d'écran (téléphone, couché, image d'Android Auto), de thème et de qualité.
- « Garder comme référence » enregistre 8 captures par embranchement (`--out`, par défaut `/tmp/volt-junction-reference`). Après un changement du code, relancer et « Comparer à la référence » : seules les captures qui ont changé s'affichent, avant et après.

`--at` est la distance à l'embranchement en mètres (négative après), `--opening` le basculement de la carte (0 à 1), `--size` la taille en pixels.
