# Tester Android Auto

Trois niveaux, du plus rapide au plus proche de la réalité. Un résultat porte toujours le nom de son niveau : une réussite sur ordinateur ou sur émulateur n'est jamais « validée en voiture ».

| Niveau | Ce qui tourne | Téléphone | Quand |
| --- | --- | --- | --- |
| 1. Tests automatiques | les vrais écrans de VoltNav, une voiture imitée (`app-testing`) | non | à chaque PR |
| 2. Voiture simulée | l'app entière et sa carte dans un émulateur Android Automotive, écrans dessinés par l'hôte de Google | non | PR avec l'étiquette `car`, et fusions qui touchent la voiture |
| 3. DHU | le vrai Android Auto d'un téléphone (ou d'un émulateur préparé), fenêtre sur le PC | oui | avant une livraison |
| Voiture | tout | oui | seul essai qui vaut validation |

## Qui prouve quoi

| Point | 1. Automatique | 2. Voiture simulée | 3. DHU | Reste pour la voiture |
| --- | --- | --- | --- | --- |
| Recherche au clavier, choix d'un lieu | oui | oui | oui | taille du clavier |
| Dictée | texte reçu seulement | non | oui | micro et bruit réels |
| Départ, arrêt confirmé, arrivée | oui | départ | oui | |
| Recalcul | l'écran reste en guidage | le moteur recalcule | oui | sur route |
| GPS perdu puis retrouvé | oui | oui | possible | tunnel |
| Cinq écrans d'affilée au plus | oui, règle recopiée de la source publique | oui, vraie règle | oui | |
| Dessin des écrans, trois tailles, jour et nuit | non | oui, thème différent d'Android Auto | oui | écran de la voiture |
| Annonces, musique baissée | code seulement | non | oui | haut-parleurs |
| Branchement et débranchement du téléphone, trajet repris | la reprise seulement | hôte tué puis rouvert, pas de vrai lien | oui | câble ou sans-fil de la voiture |
| Accès depuis le lanceur de la voiture | non | non | oui, même app installée à la main | app venant de Google Play |

## 1. Tests automatiques

`VoltCarJourneyTest` enchaîne de vrais trajets : accueil, recherche, lieu, itinéraire, guidage, recalcul, position perdue, échec puis nouvel essai, arrêt confirmé, arrivée, six trajets de suite. `VoltCarHost` joue la voiture : il demande chaque écran, touche les boutons et refuse ce que l'hôte refuse. Le moteur et le tracé sont remplacés. Les autres tests de `android/libs/car/src/test` prennent les écrans un par un.

```bash
cd android && ./gradlew :libs:car:testDebugUnitTest
```

`tools/volt/check.py` et la CI les lancent déjà.

## 2. Voiture simulée

`tools/volt-e2e/car.sh` installe l'app dans un émulateur Android Automotive, y met la carte de la Somme, choisit une électrique à 62 % (`VoltScenarioReceiver`, version debug seulement), cherche Abbeville depuis Amiens, démarre, touche la carte, passe en nuit, quitte la route, monte puis baisse la batterie à la main, essaie une thermique, accepte une recharge proposée, puis fait rouler la voiture seule (`AUTO_DRIVE`). Ensuite l'hôte est tué et rouvert trois fois en guidage, un autre itinéraire est choisi, une recharge y est ajoutée puis retirée, la position se tait et revient, et l'app est fermée de force : l'itinéraire choisi doit rester (80 % de ses points au moins). Chaque étape donne une capture, les textes affichés et un résultat. Il ne faut ni téléphone ni compte Google.

**Ce n'est pas Android Auto.** Android Automotive tourne dans la voiture elle-même, Android Auto est projeté par le téléphone. Une réussite ici ne s'écrit jamais « validé sur Android Auto ».

- Le même hôte de Google a deux habillages, et l'émulateur ne prévient pas duquel il se sert : cartes arrondies avec la croix sur la carte de trajet, ou cartes carrées sans croix ni icône devant le niveau. Les deux ont été vus avec la même version.
- Elle prouve : l'app entière, son moteur, sa carte et ses écrans fonctionnent avec un hôte de Google, qui applique la limite de cinq écrans ; recherche au clavier, itinéraire, guidage, recalcul ; rien de coupé dans les trois tailles essayées.
- Elle ne prouve pas : l'aspect et les marges d'Android Auto, la taille d'une vraie voiture, l'accès depuis le lanceur, la règle « app venant de Google Play », le branchement et le débranchement du téléphone, le partage de la carte avec l'écran du téléphone, le micro, les annonces et la musique, la fluidité.

Le DHU, lui, utilise le vrai Android Auto du téléphone : projection, lanceur, dictée, son et débranchement. Il ne prouve ni l'écran, ni le micro, ni les haut-parleurs d'une voiture, ni la règle Google Play.

L'APK est à part (`-Pvolt.carEmulator`) : elle seule contient `CarAppActivity`, que l'émulateur demande. Elle n'est jamais livrée.

```bash
cd android && ./gradlew -Px86_64 -Pvolt.carEmulator assembleGoogleDebug
tools/volt-e2e/car.sh setup
VOLT_AVD=voltnav-car VOLT_MEMORY=4096 VOLT_IMAGE='system-images;android-35-ext15;android-automotive;x86_64' tools/volt-e2e/emulator.sh start
VOLT_SCREEN=1920x720x160 tools/volt-e2e/car.sh run android/app/build/outputs/apk/google/debug/*.apk
```

Dans GitHub : `volt-car.yaml`, trois écrans (large, courant, petit), captures en pièces jointes. Ce contrôle n'est pas exigé pour fusionner.

## 3. DHU

`tools/volt-e2e/dhu/dhu.ps1` (Windows, PowerShell) ou `tools/volt-e2e/dhu.sh` (Linux). Écrans : `wide`, `standard`, `small`. L'écran large est une hypothèse, la définition exacte d'une voiture donnée n'est pas connue.

### Captures à prendre pour l'arrivée et la batterie

`.\dhu.ps1` avec `wide`, `standard`, puis `small`, l'app debug et un trajet public (Amiens vers Abbeville). Le niveau et la voiture se donnent sans quitter le guidage, avec les identifiants d'`ELECTRIC` et de `PETROL` dans `car.sh` :

```bash
adb shell "am broadcast -n fr.hexoria.volt.debug/fr.hexoria.volt.app.VoltScenarioReceiver --es car 'openev:peugeot/e_208/2024/e_208' --ei level 62"
```

1. Au repos, de jour puis de nuit : pastille à droite de la carte de Google, bas alignés, aucun chevauchement.
2. Juste après un appui sur la carte : rien ne bouge, « 62 % » en haut à droite.
3. « 62 % » touché, puis « +5 » : retour au guidage, pastille à jour.
4. `--ei level 22`, puis `--ei level 14` : arrivée en jaune, en rouge, ou « Recharge nécessaire ».
5. Recharge acceptée : deux lignes, la borne puis l'arrivée.
6. Voiture thermique : la carte de Google seule.
7. Musique à côté (vue partagée) : pas de pastille, « Arr. 48 % » à la suite des minutes.
8. Près d'un embranchement avec image : la pastille ne passe pas sous elle.

Pour chaque capture, noter la ligne `aa.area` du diagnostic.

### Position simulée, dans l'app debug seulement

```bash
adb shell "am broadcast -n fr.hexoria.volt.debug/fr.hexoria.volt.app.VoltScenarioReceiver --es at 49.8941,2.2958 --ef kt 30"
adb shell "am broadcast -n fr.hexoria.volt.debug/fr.hexoria.volt.app.VoltScenarioReceiver --es at off"
```

La réponse est `simulated`, `real`, ou `refused` (pas une position, ou la voiture suit déjà la route par `dhu.ps1 drive`). `kt` est la vitesse en nœuds, facultative.

- La position réelle est coupée dans cette app, et dans elle seule. La position fictive d'Android n'est pas utilisée : le téléphone et ses autres apps gardent la leur.
- À envoyer avant d'ouvrir l'app, sinon les premiers écrans montrent le lieu réel. Si l'app est tuée, la position réelle revient jusqu'à l'envoi suivant.
- `--es at none` : un tunnel, aucune position, pas même la réelle, jusqu'à l'envoi suivant (`gps.sh silence`).
- Sans nouvel envoi pendant 3 s, la voiture est à l'arrêt au dernier endroit.
- Une seule source mène la voiture. Pour suivre l'itinéraire : `VOLT_GPS=app tools/volt-e2e/gps.sh start 49.8941 2.2958`, puis `drive.py`, qui écrit dans le même fichier. `gps.sh stop` rend la position réelle. Ne pas lancer `dhu.ps1 drive` en même temps : l'app s'arrêterait.
- Absente de Google Play : le code est dans `src/debug`, et `play_bundle.py` refuse un paquet qui le contient ; `volt-public-apk-check.gradle` refuse un APK public qui déclare le récepteur.

### Séance unique après l'audit du 28/12

Un seul branchement : les étapes se suivent, sur l'app debug, avec Amiens vers Abbeville et la position simulée dans l'app seulement. Le téléphone peut rester posé. `[V]` = verrouillé, `[D]` = déverrouillé avec VoltNav ouvert. Chaque étape donne une capture du DHU, l'heure et l'extrait du journal ; un échec est noté, puis la séance continue.

`tools/volt-e2e/dhu/seance.py` joue ces étapes sous WSL et dit à voix haute les gestes à faire (en-tête du fichier). Répété sur émulateur côté téléphone seulement : ses appuis sur l'écran du DHU n'ont pas encore été essayés en direct.

| N° | Écran | Geste | Attendu |
| --- | --- | --- | --- |
| 1 | standard, puis `wide`, puis `small` | Rechercher Abbeville, ouvrir le lieu | Le lieu et « Calcul de l'itinéraire » tout de suite, jamais une roue seule |
| 2 | les trois | Regarder l'aide de « Domicile », les catégories | Aucun texte coupé |
| 3 | standard | Pendant la préparation, toucher la carte hors du tracé | Même destination |
| 4 | standard | Pendant la préparation, toucher un autre itinéraire, puis le choisir dans la liste | L'itinéraire change, pas la destination |
| 5 | standard | Même trajet avec une carte voisine absente | Le trajet reste affiché, un court message, départ possible |
| 6 | standard `[V]` | Préparer sur le téléphone, puis « Démarrer le trajet préparé » en voiture | Carte et guidage ; noter la durée du calcul |
| 7 | les trois | Guidage, puis niveau 14, puis « Ajouter l'arrêt » | Alerte non coupée, distance avant le nom de la borne, pas de `[INVI]` ; ensuite deux lignes |
| 8 | standard `[V]` | En guidage, fermer le DHU 20 s, le rouvrir (3 fois) | Guidage revenu seul |
| 9 | standard `[D]` | La même chose (3 fois) | Guidage revenu seul |
| 10 | standard `[V]` | La même chose avec la musique, en vue partagée | Guidage revenu seul, pas de carte noire, la musique continue |
| 11 | standard `[V]`, puis `[D]` | Retirer le vrai câble, le remettre | Guidage revenu seul |
| 12 | standard `[D]` | « Continuer sur le téléphone », puis fermer et rouvrir le DHU | Le guidage reste sur le téléphone ; « Reprendre la navigation » en voiture |
| 13 | standard `[D]` | « Reprendre la navigation » | Guidage en voiture |
| 14 | standard `[D]` | Fermer le DHU, arrêter le guidage sur le téléphone, en lancer un autre, rouvrir | Le nouveau guidage reste sur le téléphone |
| 15 | standard | En guidage, choisir une autre destination | Une seule destination, la nouvelle |
| 16 | standard | Quitter la route simulée, ou manquer la sortie | Nouvel itinéraire, l'arrêt de recharge est gardé |
| 17 | standard | Arriver à la borne, puis repartir | Question du niveau, puis guidage vers l'arrivée |
| 18 | standard | Changer de véhicule pendant le guidage par l'écran « Véhicule », puis revenir | La même batterie à l'arrivée qu'avant |
| 19 | standard | Toucher la batterie, corriger le niveau ; ouvrir le reste des réglages | Niveau à jour, aucun texte coupé |
| 20 | standard `[V]` | En guidage, batterie +5 puis −5 à la main | 67 % puis 62 %, guidage revenu à chaque fois |
| 21 | standard `[V]` | Plus aucune position (`--es at none`), puis retour | « Position perdue », puis guidage, sans rien toucher |
| 22 | standard `[V]` | Choisir le deuxième itinéraire, couper, ajouter une recharge, couper, la retirer | L'itinéraire choisi reste (80 % de ses points au moins) |
| 23 | standard `[V]` | Fermer l'app d'essai de force en guidage, revenir | Même trajet, même itinéraire, prêt à repartir |
| 24 | les trois `[V]` | Fiche du trajet puis guidage, `day` puis `night` au DHU | Carte claire puis sombre, textes lisibles, heure d'arrivée sur la carte de Google |

À la fin, `aa.area` est relevé pour les trois écrans, l'app debug est retirée et la position simulée coupée. Une réussite s'écrit « vu sur le DHU », jamais « validé en voiture ».

### Téléphone sans fil

Google ne décrit le DHU que par câble USB. Le lien passe par `adb`, qui marche aussi en Wi-Fi : cela doit fonctionner, mais n'a pas encore été essayé ici.

1. Téléphone et PC sur le même Wi-Fi. Options de développement > Débogage sans fil > Associer avec un code.
2. `.\dhu.ps1 pair <adresse:port> <code>`, une seule fois.
3. `.\dhu.ps1 connect <adresse:port>`, avec l'adresse en haut de la page, son port est différent.
4. Android Auto, paramètres pour les développeurs : « Démarrer le serveur de l'unité principale ».
5. `.\dhu.ps1 start wide`. L'écran du téléphone doit être déverrouillé à la connexion.
6. À la fin, `.\dhu.ps1 stop`, puis couper le débogage sans fil.

### Émulateur avec le vrai Android Auto

Les images de Google n'ont qu'un Android Auto vide. Il faut une image Google Play, et l'app Android Auto copiée d'un téléphone : `save-aa` la lit sans rien y changer, `install-aa` vérifie qu'elle est signée par Google, puis l'installe dans l'émulateur. Ensuite, comme un téléphone. Le serveur est à relancer après chaque démarrage à froid.

Pas encore essayé ici. Un [compte rendu de mars 2026](https://helw.net/2026/03/07/running-android-auto-on-an-emulator/) le décrit sur un Mac ARM ; sur un PC Intel ou AMD, l'app copiée d'un téléphone est en ARM et doit passer par la traduction de l'image. C'est donc une piste, pas une base : le niveau 2 la remplace pour les contrôles de chaque version.
