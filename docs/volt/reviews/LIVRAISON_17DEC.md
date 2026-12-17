# Livraison du 17/12/2026 : rapport consolidé VoltNav

Ce document rassemble l'état des Alpha 2 et Alpha 3, les APK à installer, les tests réellement faits et les protocoles d'essai du jour. Il est déposé dans le dépôt (`docs/volt/reviews/LIVRAISON_17DEC.md`) et dans le dossier du projet (`rapport-matin/`). Règle suivie partout : rien n'est présenté comme validé sur téléphone, en voiture ou sous Android Auto sans y avoir été essayé.

## 1. Quel APK installer aujourd'hui sur le S26 Ultra

**À installer aujourd'hui pour la route et l'OBD2 : l'Alpha 3 `VoltNav-ALPHA3-06759a5b-arm64.apk` (mise à jour de 10h06, heure de Paris).** C'est la version la plus complète. Elle contient l'Alpha 2 stabilisée entière (PR 44 comprise), les jalons Alpha 3, l'association OBD2 par véhicule, le recalcul après recharge et les péages APRR/AREA chiffrés quand toutes les gares sont reconnues. Sa CI est verte, y compris le démarrage sur émulateur. Elle n'a jamais tourné sur un téléphone.

**Secours : l'Alpha 2 stabilisée `VoltNav-26121703-google-debug-621da780.apk`.** À réinstaller si l'Alpha 3 pose un problème pendant les 10 premières minutes de contrôle à la maison (§10, étape 0) ou sur la route.

Attention au retour arrière. Le versionCode de l'Alpha 3 (26121717) est plus grand que celui de l'Alpha 2 stabilisée (26121703). Android refuse donc de réinstaller l'Alpha 2 par-dessus depuis le téléphone. Il y a deux façons de revenir en arrière :
- depuis le PC, `adb install -r -d VoltNav-26121703-google-debug-621da780.apk` : réglages, cartes et packs sont conservés (possible car c'est un APK debug) ;
- ou désinstaller : tout est perdu, cartes comprises.

Ne pas installer l'Alpha 3 de la nuit (8d0c472b) : avec une e-208 choisie dans le catalogue, elle ne lit jamais l'adaptateur. 56088646 est remplacée par 06759a5b.

| APK | Contenu | Commit | Version / versionCode | SHA-256 | Statut |
|---|---|---|---|---|---|
| **Alpha 3 (recommandée)** | Alpha 2 stabilisée + J1 à J7 + OBD2 par véhicule + recalcul après recharge + péages APRR/AREA | 06759a5b (APK construit depuis la référence de fusion de la PR 43, e57fbb13) | 2026.12.17-17 / 26121717 | `55727e86b4ba4859b310b86e06c7bbe3ad4f8cf4bff6521cb281e9148f6fb94f` | expérimentale. CI verte [run 50015117486](https://github.com/GuillaumeDavid23/volt/actions/runs/50015117486), démarrage sur émulateur réussi (premier démarrage en 28,1 s, à froid en 29,0 s) |
| Alpha 3 consolidée de 09h45 (remplacée) | Alpha 2 stabilisée + jalons J1 à J7 + OBD2 par véhicule | 56088646 (APK construit depuis la référence de fusion de la PR 43, 05708fcb) | 2026.12.17-10 / 26121710 | `048c32d2c797110b96e37d1b6b032e9bd9dbe0e3adfe284b1de6c3d5d0825db5` | expérimentale. CI verte [run 50011654803](https://github.com/GuillaumeDavid23/volt/actions/runs/50011654803), démarrage sur émulateur réussi |
| **Alpha 2 stabilisée (secours)** | Alpha 2 + PR 44 (FB-024 à FB-029) + Natural #42 | 621da780 (integration/alpha-2) | 2026.12.17-3 / 26121703 | `72465350454817dbfeb187757e689df9e95845c4c743e5912ec0b00c65d7729c` | CI verte [run 50010491695](https://github.com/GuillaumeDavid23/volt/actions/runs/50010491695), démarrage sur émulateur réussi |
| Alpha 2 du 16/12 (remplacée) | Alpha 2 livrée | bc0ad2c6 | 2026.12.16-128 / 26121699 | `3a1d5f84…9233` | plante au démarrage, ne plus installer |
| Alpha 3 de la nuit (remplacée) | J1 à J7, sans PR 44 | 8d0c472b | 2026.12.16-128 / 26121699 | `272905f6…4703` | OBD2 jamais lu avec un véhicule du catalogue, ne pas installer |

Téléchargement direct :
- dossier du projet : `alpha3/VoltNav-ALPHA3-06759a5b-arm64.apk` et `alpha2-stabilisee/VoltNav-26121703-google-debug-621da780.apk` (empreintes dans `alpha2-stabilisee/SHA256SUMS.txt`) ;
- GitHub (connecté) : artefact `VoltNav-google-debug-arm64-621da780` du run 50010491695, et l'artefact APK du run 50011654803.

Les APK ont tous le versionCode 26121699 : ils s'installent par-dessus l'un l'autre sans désinstaller, et les réglages, cartes, packs Places et données OBD2 sont conservés. Pour revenir en arrière, il suffit d'installer l'Alpha 2 stabilisée.

## 2. Pourquoi les travaux se sont arrêtés cette nuit

- Les rejeux sur émulateur (recherche, zoom, rond-point après recalcul) tournent sur le PC de Guillaume, par Remote Control. Le dernier résultat déposé date de 02h56, heure de Paris (FB-029 conforme). Les rejeux suivants (recherche, zoom, rond-point après recalcul) ne sont jamais arrivés. Ensuite, le PC n'a plus répondu.
- Le fil de stabilisation attendait ces résultats pour fusionner la PR 44, sans relance programmée. Rien ne l'a réveillé. Corrigé ce matin : des relances sont maintenant programmées.
- Le fil Alpha 3 a livré son APK expérimental à 23h33 (8d0c472b).

## 3. PR

| PR | Base | État | Contenu |
|---|---|---|---|
| #44 | integration/alpha-2 | fusionnée le 17/12 à 09h28, heure de Paris (621da780) | correctifs FB-024 à FB-029, sur décision de Guillaume (recherche à vérifier sur le S26) |
| #46 | integration/alpha-2 | fusionnée le 16/12 | annotations ANR du smoke, ruleset des branches |
| #47 | integration/alpha-3 | fusionnée le 16/12 | même chose côté Alpha 3 |
| #45 | integration/alpha-3 | fusionnée le 16/12 | infrastructure de tests Android dans l'Alpha 3 |
| #41 | integration/alpha-2 | fusionnée le 16/12 | démarrage sur émulateur avant toute fusion |
| #42 | integration/alpha-2 | fusionnée le 16/12 | VoltNav Natural chargé sur Android |
| #39, #30 | integration/alpha-2, release/alpha-1 | fusionnées le 16/12 | plantage au démarrage ; radars de l'Alpha 1 |
| **#43** | integration/alpha-3 | **ouverte, brouillon** | Alpha 3 : vision, plan, J1 à J7, OBD2 générique, recalcul après recharge (en cours) ; contient integration/alpha-2 |
| (à venir) | main | non ouverte | integration/alpha-2 → main et tag v0.2.0-alpha.1, après les essais physiques |

## 4. Ce qui est réellement utilisable

### Alpha 2 stabilisée

Tout le contenu de l'Alpha 2 du 16/12 (voir `GLOBAL_ALPHA_2_REVIEW.md` §3), plus :

| Retour | Correctif | Validé sur | Reste à voir |
|---|---|---|---|
| Démarrage (P0) | plus aucun appel natif avant le cœur (#39) | S26 Ultra (Guillaume, 16/12) | — |
| VoltNav Natural | regex `(?U)` (#42), test Android `NaturalTextOnAndroidTest` | émulateur, CI | écoute réelle sur téléphone |
| FB-024 recherche à la saisie | durée de vie minimale de 800 ms ; résultats obsolètes ignorés ; texte validé lancé aussitôt | tests unitaires, compilation | S26 (Guillaume) : mesures émulateur non faites, le PC était hors ligne |
| FB-025 zoom automatique | lissage d'environ 3 s, zone morte de 8 % | tests C++ | émulateur avec la PR 44 et route : non rejoués |
| FB-026 « Sortez du rond-point » | omis quand le numéro de sortie a été annoncé | tests C++ ; émulateur trace-dury : 2 annonces par rond-point au lieu de 3 | « Sortez du rond-point » après un recalcul, ronds-points successifs sur route |
| FB-027 recherche vocale | `<queries>` RECOGNIZE_SPEECH, message si aucun moteur | compilation (micro visible sur émulateur, non reproduit) | S26 : vraie reconnaissance |
| FB-029 arrivée | confirmée (destination dépassée) / probable (bandeau « Terminer ») / simple arrêt ; repère gardé puis retiré | 19 tests C++ ; émulateur a3d734fc : tous les cas conformes | route réelle |
| Panneau de vitesse | la carte de manœuvre ne le masque plus | émulateur | téléphone |

### Alpha 3 (expérimentale)

Bilan des jalons J1 à J7, détaillé dans `docs/volt/reviews/ALPHA3_REVIEW.md` §1, §3 et §4 bis à quater. Les sept jalons sont dans l'app et vérifiés par des tests automatiques et des captures Robolectric. **Aucun n'est validé** au sens demandé par Guillaume : aucun scénario n'a encore été joué sur téléphone ni en voiture, et les flows Maestro `garage.yaml` et `charge.yaml` n'ont pas tourné.

| Jalon | Dans l'app | Validé |
|---|---|---|
| J1 Garage multi-véhicules | oui | tests seulement |
| J2 Catalogue (1 318 véhicules) et configuration initiale | oui | tests et captures ; flow à rejouer |
| J3 Batterie en un geste, consommation apprise | oui | tests ; précision ±5 points non mesurée |
| J4 Arrêt recharge, confirmation au départ, recalcul après recharge (fenêtre « Suite du trajet ») | oui (06759a5b) | tests ; flow à rejouer |
| J5 Coût du trajet | énergie oui, avec des prix indicatifs sourcés et modifiables ; péages APRR/AREA 2026 chiffrés seulement si toutes les gares sont reconnues et la classe choisie dans « Prix », sinon « prix inconnu », jamais gratuit | tests |
| J6 Comparaison des itinéraires | oui | tests et compilation JNI |
| J7 Retours de trajet (locaux) | oui | tests |
| OBD2 par véhicule, toutes marques | oui (matrice `OBD2_COMPATIBILITY.md`) | tests ; aucun profil testé physiquement |
| Android Auto | rien de neuf ; batterie et arrêts suivent le véhicule actif | compilation et tests `libs/car` ; essai DHU ou voiture nécessaire |

## 5. Tests exécutés et résultats

| Test | Où | Résultat |
|---|---|---|
| `routing_tests` complet (C++ Debug), dont 15 `VoltArrival_*`, 4 tests de session d'arrivée, `TurnsSound_*` | cloud | tout vert |
| `drape_frontend_tests` hors GL, dont `SmoothAutoScale_*` | cloud | tout vert (les tests GL ne tournent pas dans le cloud) |
| libs/ev (`SearchThrottleTest`, `ArrivalMarkTest`…), ktlint, detekt | cloud et CI | vert |
| app Robolectric : `NavBottomLayoutTest` (unicité des ids du volet), `SettingsTreeTest` | cloud et CI | vert |
| CI complète sur 621da780 : tests, APK arm64, démarrage sur émulateur | GitHub | vert |
| CI complète sur 05708fcb (Alpha 3) : idem ; premier démarrage en 44,5 s, démarrage à froid en 40,6 s, sous traduction ARM | GitHub | vert |
| Alpha 3 : libs/ev 517 tests, app Robolectric, ktlint, detekt | cloud | vert |
| Rejeu FB-029 sur émulateur, a3d734fc : arrêts à 51 et 140 m, reprise, Terminer, rue voisine, destination dépassée, clair et sombre | PC de Guillaume (émulateur API 37) | conforme (`FB029_ARRIVEE-pr44e.md`) |
| Rejeu FB-026 trace-dury, 6e7d6589 | émulateur | 2 annonces par rond-point au lieu de 3 |
| Rejeux FB-024 (4 et 2 cœurs), FB-025, FB-026 après recalcul | émulateur | **non faits** : PC hors ligne |
| Téléphone, voiture, Android Auto | — | **rien d'essayé** |

Défauts trouvés par les rejeux et corrigés avant la fusion :
- l'id du bandeau d'arrivée était en double, si bien que l'heure d'arrivée était masquée ;
- le bandeau avait une position de retard.

## 6. Performances avant / après

| Mesure (émulateur API 37, x86_64) | Avant (Alpha 2, bc0ad2c6 / 707b321f) | Après (PR 44) |
|---|---|---|
| Recherche « boulangerie amiens » : rien pendant la saisie ; premiers résultats après la dernière lettre | rien pendant 4,2 s de saisie, puis 1,77 s (1,58 s avec pack) | non mesuré cette fois : à vérifier sur le S26 (§10, étape 1) |
| Annonces par rond-point (trace-dury) | 3 | 2 |
| Zoom automatique | pompage à chaque seconde | lissage de 3 s, testé en C++ ; à voir sur route |
| Arrêt à 51 m de la destination | guidage ouvert indéfiniment, sans moyen de le fermer sauf Arrêter | guidage gardé ; bandeau « Terminer » après 21 à 22 s ; masqué moins d'1 s après la reprise |
| Rue voisine à 84 m | bloqué sur « 0 m », sans issue | bandeau « Terminer » après 21,6 s, guidage gardé |
| Destination dépassée | guidage fermé, destination perdue | guidage fermé, destination gardée avec sa fiche |

## 7. Captures

Dossier du projet :
- arrivée : `fb029-arret140-reprise-pr44e.png`, `fb029-terminer-nouvel-itineraire-large-pr44e.png`, `fb029-sombre-bandeau-terminer-pr44d.png`, `fb029-clair-bandeau-terminer-nouvel-itineraire-pr44d.png`, `fb029-rue-voisine-et-depassement-pr44d.png` ;
- avant correctifs : `fb024-*.png`, `fb025-*.png`, `fb027-*.png`, `fb029-*.png` ;
- Alpha 3 : `alpha3/captures/`.

## 8. Anomalies connues

- Dans une rue voisine, après recalcul, la carte de manœuvre affiche « 0 m, tournez à droite » à côté du bandeau d'arrivée. Ce texte vient du routeur d'origine et n'est pas corrigé.
- « Destination reached » s'affiche dès 51 m (annonce d'Organic Maps). Il va dans le même sens que le bandeau, mais il est prématuré.
- Le bandeau d'arrivée n'existe pas dans Android Auto.
- Places : « Mochi Mochi » apparaît dans les résultats de « dagosto ». Point de classement à vérifier.
- Le zoom selon la proximité d'une manœuvre est reporté.
- Sur émulateur x86_64, des ANR apparaissent sur DownloadResourcesActivity, dus à la traduction ARM. Ce n'est pas un défaut de l'app.
- Alpha 3 :
  - péages chiffrés seulement sur APRR et AREA ; ailleurs « prix inconnu » ;
  - retour de trajet demandé en fin de guidage ;
  - profil Intelligent pas par défaut ;
  - pas de température dans le modèle de consommation.

## 9. Blocages

- **Rejeux sur émulateur** : ils tournent sur le PC de Guillaume, hors ligne depuis la nuit. Il faut relancer `claude rc`.
- **Android Auto** : rien n'est bloqué dans le code. Il faut un essai physique, DHU sur le PC ou en voiture.
- **Péages** : seules APRR et AREA sont couvertes. Les autres sociétés (Sanef sur l'A1, l'A16 et l'A26, autour de chez toi) restent « prix inconnu ».
- **OBD2** : aucun profil n'est validé avant l'essai du jour.
- **Tag et release GitHub** : depuis le cloud c'est impossible, ils passent par le PC.

## 10. Protocole de test routier du jour

Base : `docs/volt/ALPHA2_TEST_PROTOCOL.md` (§0 à §9, inchangés). À ajouter pour les correctifs de cette nuit, à l'arrêt ou par un passager :

1. **Recherche (FB-024)**, à l'arrêt :
   - taper « boulangerie amiens » lettre par lettre : des résultats apparaissent pendant la saisie ;
   - effacer deux lettres : la liste se vide puis revient avec des résultats du nouveau texte ;
   - remplacer tout le texte par « pharmacie » : aucun résultat de boulangerie ne reste ;
   - valider au clavier au milieu d'une recherche : ce sont les résultats du texte validé qui s'affichent ;
   - fermer puis rouvrir le volet de recherche.
   Noter le temps ressenti avant les premiers résultats.
2. **Recherche vocale (FB-027)** : toucher le micro. La reconnaissance Google s'ouvre et le texte dicté arrive dans la recherche. Si un message « aucune reconnaissance vocale » apparaît, envoyer la sortie de `adb shell cmd package query-activities -a android.speech.action.RECOGNIZE_SPEECH`.
3. **Rond-point (FB-026)** : pour chaque rond-point, une annonce à l'approche (« dans 300 m… prenez la 2e sortie »), puis une seule autre au rond-point. Pas de « Sortez du rond-point » en plus. Noter tout rond-point annoncé trois fois.
4. **Zoom (FB-025)** : en ville, puis entre 50 et 90 km/h : le zoom change doucement, sans va-et-vient à vitesse stable.
5. **Arrivée (FB-029)**, sur un trajet court vers une adresse connue :
   - a. s'arrêter environ 50 m avant, 30 s : le guidage continue, la ligne « Arrivé ? … Terminer » apparaît. Repartir : la ligne disparaît ;
   - b. feu rouge proche de la destination : le guidage ne s'arrête jamais tout seul ;
   - c. dépasser la destination de 100 à 200 m à petite vitesse : le guidage se termine tout seul, et la destination reste affichée avec sa fiche ;
   - d. « Terminer » à l'arrêt : guidage fermé, destination affichée. Calculer un autre itinéraire : l'ancien repère disparaît ;
   - e. trajet avec une étape intermédiaire ou un arrêt de recharge : rien ne se passe à l'étape.
6. **Panneau de vitesse** : toujours visible à côté de la carte de manœuvre, en portrait comme en paysage.
7. **Avant de partir, Alpha 3 seulement (10 min, à la maison) :**
   - le premier lancement propose « Quel véhicule conduisez-vous ? » une fois. Taper « e-208 » : le véhicule est trouvé en deux gestes ;
   - itinéraire Amiens → Arras : ligne véhicule, niveau de batterie (ou la question « Niveau de batterie au départ ? »), ligne coût lisible avec « péage … prix inconnu » et jamais 0 €, phrase de comparaison si une alternative existe ;
   - toucher la ligne coût et saisir ton prix maison : elle passe à « Vos prix » ;
   - écran véhicule › Recharger : démarrer à 30 %, changer la puissance, « Je repars » préréglé.
   Si l'un de ces écrans plante, ou si la préparation du trajet est moins lisible qu'en Alpha 2, reviens à l'Alpha 2 stabilisée (§1).
8. **Après un trajet guidé de plus de 5 minutes** : le volet « Comment s'est passé votre trajet ? » apparaît une seule fois.

## 11. Protocole OBD2 avec le Vgate iCar Pro BLE

Procédure détaillée : `docs/volt/OBD2_FIRST_TEST.md` (relevés à renvoyer à la fin). Résumé dans l'ordre :

1. Voiture garée, frein de parking serré, en READY. Vgate branché sur la prise OBD (sous le volant). Ne pas appairer le boîtier dans les réglages Bluetooth d'Android : l'app s'y connecte en BLE.
2. Réglages › Véhicule › Adaptateur OBD2 › Laboratoire :
   - simulateur d'abord, avec des valeurs marquées SIM ;
   - le **désactiver** ;
   - « Rechercher » : le Vgate apparaît, connexion en 5 à 20 s.
3. Profil « Peugeot e-208 50 kWh (2019-2023) ». Comparer le SoC lu et celui du tableau de bord. **Approuver** seulement si l'écart est d'au plus 1 point. Sinon, exporter et ne pas approuver.
4. Couper le READY, puis le remettre ; couper le Bluetooth 10 s : les états et la reconnexion doivent suivre ce qu'annonce `OBD2_FIRST_TEST.md`.
5. Trajet de 10 à 20 km avec guidage. Noter le % au départ (OBD2, tableau de bord), puis à l'arrivée (estimé et réel).
6. Exporter le journal et le CSV depuis le laboratoire, puis les envoyer.
7. Aucune alerte ne doit s'afficher au tableau de bord. L'app ne fait que lire (services 01/09/22).

**Alpha 3 seulement : association du véhicule (à faire avant l'étape 2).**
- Réglages › Mes véhicules : la e-208 est le véhicule actif.
- Laboratoire OBD2 : choisir le profil `Peugeot e-208 2019-2023`. Il s'associe au véhicule actif, et le laboratoire affiche « modèle couvert, niveau simulé ».
- Sans cette association, l'adaptateur n'est pas interrogé. C'est voulu, ce n'est pas une panne.
- Ensuite, le laboratoire liste les signaux que la voiture ne fournit pas : les noter.
- Contrôle de non-régression : décocher « Utiliser l'OBD2 ». La saisie du niveau, l'estimation et le coût du trajet continuent de fonctionner.
- Matrice de compatibilité : `docs/volt/OBD2_COMPATIBILITY.md`. Protocole OBD2 détaillé de l'Alpha 3 : `docs/volt/OBD2_ALPHA3_PROTOCOL.md` (copie dans `alpha3/`).
- Recalcul après recharge : à un arrêt, « Je repars ». Le curseur est préréglé sur la mesure OBD2 si elle est fraîche. La fenêtre « Suite du trajet » garde, retire ou propose des arrêts, et l'itinéraire ne change jamais sans ton accord.

## 12. Pour la contre-expertise

- Arrivée : `docs/volt/reviews/ALPHA2_FIELD_FEEDBACK.md` §1 ter, `libs/routing/volt_arrival.*`, `routing_tests/volt_arrival_tests.cpp`.
- Recherche : `SearchFragment.java` (`runSearch`, `onResultsUpdate`, `dropResultsNotFitting`, `flushPendingSearch`), `SearchThrottle.kt`.
- Rejeux sur émulateur : `FB029_ARRIVEE-pr44e.md`, `ALPHA2_FB_REPRODUCTIONS.md`.
- Alpha 3 : `docs/volt/reviews/ALPHA3_REVIEW.md`.
