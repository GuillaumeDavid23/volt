# Testeurs, télémétrie, suppression : scénarios d'émulateur de la 6.1

Pour les points du cahier des charges prouvés seulement par des tests automatiques. Tout se joue sur le PC, avec des
serveurs et des personnes inventés : ni VPS, ni vraie invitation. Un scénario réussi vaut « validé sur émulateur »,
jamais « sur téléphone ». Joué le 25/12 sans l'application (requêtes à la main) : pseudo, réponse d'inscription perdue,
réponse d'effacement perdue.

## Préparer

```
mkdir /tmp/demo && (cd tools/volt/testers && python3 demo.py /tmp/demo 8191) &     # code d'invitation et accès du back-office
echo ok > /tmp/mode && python3 tools/volt-e2e/lossy_proxy.py /tmp/mode &           # 8291 et 8292, devant 8191 et 8192
cd android && ./gradlew assembleGoogleDebug -Px86_64 -Pvolt.testServer=8291
```

`/tmp/mode` règle le réseau à tout moment : `ok`, `down` (rien n'arrive au serveur), `lose DELETE /me` (le serveur fait le
travail, sa réponse se perd). Pour une vraie coupure, le mode avion de l'émulateur.

Ouvrir un lien d'invitation, avec le code affiché par `demo.py` :

```
adb shell am start -a android.intent.action.VIEW -d "'https://volt.hexoria.fr/invitation#CODE.80.62'" fr.hexoria.volt.debug
```

Compter ce que le serveur a reçu de ce téléphone (les `demo-…` sont inventés) :

```
sqlite3 /tmp/demo/telemetry.db "SELECT e.type, count(*), count(DISTINCT e.id) FROM events e JOIN clients c ON c.id = e.device
  WHERE c.label NOT LIKE 'demo-%' GROUP BY 1"
```

## Scénarios

| N° | Points | Gestes | Attendu |
|---|---|---|---|
| E1 | 25.3 | Lien sans carte. Rejoindre sans pseudo, puis avec `Camille_demo`, puis avec un pseudo libre | Refusé deux fois avec une phrase sous le champ, l'invitation sert encore. Puis code de récupération affiché une fois, partages éteints |
| E2 | 25.3 | Pendant E1, `lose POST /enroll` au bon essai, puis `ok` et recommencer | Message de réseau, puis entrée avec le même pseudo ; une seule personne dans le back-office |
| E3 | 25.3 | Installer la candidate `5e6747ea` avec `-Pvolt.testServer=8291`, rejoindre sans pseudo sur un `demo.py` du même commit, mettre à jour l'application, puis ouvrir « Programme de testeurs » | Le pseudo seul est demandé ; partages et accès gardés |
| E4 | 14.9, 26.5 | Installation neuve, lien avec `.80.62`, localisation refusée | Premier lancement : « Somme, Pas-de-Calais ». Les deux cartes sont cochées, rien n'est téléchargé avant l'appui. Le journal du proxy ne montre aucun numéro de département |
| E5 | 27.9, 27.16 | Partage « Stabilité » allumé. Télécharger une carte, couper le réseau au milieu, attendre l'échec, rétablir | Un `download_error` arrive, sans lieu ; `count` et `count(DISTINCT)` égaux |
| E6 | 27.10 | Partage « Navigation » allumé. Itinéraire vers une île sans carte, puis un trajet normal | `route_built` avec l'échec, puis avec la réussite |
| E7 | 27.11 | Partage « Énergie » allumé. Boîtier simulé (`flows/obd-sim.yaml`), couper le lien, le rétablir | `obd_link` dit la perte et le retour ; données marquées simulées |
| E8 | 27.12 | Partage « Énergie », trajet simulé jusqu'à l'arrivée | `energy_prediction` et `trip_end`. La justesse de l'écart attend la voiture |
| E9 | 27.14, 27.16 | `down` pendant un trajet simulé, fermer l'application de force, `ok`, la rouvrir | Tout arrive, une seule fois ; aucun trou dans `seq` pour la session |
| E10 | 28.10 | « Supprimer mon profil » avec `lose DELETE /me` | L'application dit que ce n'est pas confirmé, ne partage plus. Avec `ok`, elle redemande seule et annonce la suppression |
| E11 | 28.9 | « Supprimer mon profil » avec `down`, redémarrer l'émulateur, `ok` | Même fin que E10 après le redémarrage. `SELECT count(*) FROM testers` a baissé de un |
| E12 | 26.18, 27.20 | Après E10 et E11, relancer le compte de la télémétrie | Plus aucun événement ni accès de ce téléphone |
| E13 | 26.6, 26.7, 26.11 à 26.15 | Après E5 à E9, ouvrir le back-office | La version, le téléphone actif, le trajet et l'erreur apparaissent avec les données fictives |
| E14 | 31.17 | Déclarer dans le back-office la version installée, puis « Signaler comme défectueuse » | Au passage suivant, l'application prévient sur la page du programme |
| E15 | 31.4 | APK privées de deux commits, catalogue signé avec une clé d'essai servi par le PC ([UPDATES_KEYS.md](UPDATES_KEYS.md)) | Mise à jour proposée, coupée, reprise, installée ; réglages gardés |

Restent hors de l'émulateur : la répétition de suppression avec le compte pilote de Guillaume sur le vrai serveur
(26.18), les mises à jour par Google Play (31.3, 31.15) et les écarts de consommation réels (27.12).

## Noter le résultat

Pour chaque ligne : commit de l'APK, réussi ou non, une capture, la sortie de la requête s'il y en a une. Une ligne non
jouée reste « testé automatiquement ».
