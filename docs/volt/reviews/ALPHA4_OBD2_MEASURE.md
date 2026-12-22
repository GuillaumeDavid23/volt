# Alpha 4 : couche de mesure OBD2 et laboratoire énergétique

Rédigé le 17/12/2026, branche `alpha4/obdmeas`. Rien de ce qui suit n'a été essayé sur la voiture ni dans Android Auto : les calculs sont vérifiés par des tests JVM, l'app compile, les écrans n'ont été ni lancés ni capturés.

## 1. Données disponibles

Seul l'export du premier essai (`alpha4/releves/e208-vgate-parked.txt`, 69 lignes, 24 échanges, voiture garée contact mis) était accessible. Les exports complets du 16 et du 17/12 cités dans le retour de Guillaume (684 échanges, 206 SOC, 107 tensions, 107 intensités, 41 énergies, 11 SOH, 34 erreurs Bluetooth) ne l'étaient pas : les chiffres ci-dessous qui en dépendent restent des **hypothèses à confirmer** en déposant ces fichiers dans `android/libs/ev/src/test/resources/obd/` (le chargeur des tests les prend tels quels, export du laboratoire ou journal `.tsv`).

L'export de 15 h 35 est copié dans les ressources de test. Seule modification : le nom d'appareil « Buds3 Pro de … » est remplacé par « Buds3 Pro de X ». Les adresses étaient déjà tronquées (suffixe seul).

## 2. Constats face aux chiffres de Guillaume

| Constat | État dans cette branche |
|---|---|
| `BATTERY_TEMP_AVG` invalide sur toutes les réponses, D877 = `30`, `31`, `32` | Corrigé avant cette branche (un octet − 40, OBDb `208_BAT_AVG_T`). Vérifié par test : `30` = 8 °C, `31` = 9 °C, `32` = 10 °C. Les deux réponses `30` de l'export, rejetées à l'époque, donnent 8 °C. |
| `ATFCSM1` répond « ? » | Retiré de l'initialisation avant cette branche. Le bloc de synthèse des exports compte désormais les commandes refusées (`unknown_commands ATFCSM1=2` sur l'export de 15 h 35). |
| Galaxy Buds3 Pro choisis comme adaptateur | La sélection venait du **laboratoire OBD2**, qui listait tout appareil nommé (journal : `adapter selected: Buds3 Pro … BLE`). Corrigé dans les trois sélecteurs (§6). |
| 34 erreurs de connexion Bluetooth | Non reclassables sans le fichier. Hypothèse forte : l'ancien journal écrivait `link lost` à chaque tentative de réouverture ratée (reprises à 2, 4, 8, 16 s… voiture garée ou téléphone hors de portée), pas seulement à chaque vraie perte. Les nouveaux journaux séparent pertes et tentatives (§5). |
| Sémantique de D865 | Analyse au §4, sans conclusion possible avec un seul niveau. |
| Données décodées « validées » | Aucune valeur n'est passée `VEHICLE_VALIDATED`. Les valeurs calculées sont étiquetées comme telles. |
| trajet court vers la ville voisine : 37 % → 30 %, 34 % prévu | Mesuré par le laboratoire énergétique (§7) ; la correction du modèle appartient au chantier énergie. |

Toutes les réponses `22xxxx` de l'export décodent aujourd'hui en valeurs plausibles : D410 37,57 %, D815 390,88 V, D816 0,84 / 0,91 / 0,55 A, D877 8 °C, D865 13,52 kWh, D860 90,56 %. Les valeurs écrites dans le journal à l'époque sont retrouvées à 0,01 près.

## 3. Puissance et énergie mesurées

`libs/ev/.../obd/MeasuredEnergy.kt` :

- P = U × I seulement si tension et intensité ont été lues à **2 s** d'écart au plus ; chaque lecture ne sert qu'une fois (sur l'e-208, D815 puis D816 partent à quelques dizaines de ms d'intervalle toutes les 20 s).
- Intégration par trapèzes entre deux puissances distantes de **45 s** au plus, coupée au passage par zéro pour séparer consommation et récupération. Au-delà, ou après une perte de liaison, un arrêt ou la veille, le temps est un **trou** compté à part ; rien n'est extrapolé.
- Seules les lectures `MEASURED` comptent ; le simulateur ne fabrique jamais de compteur.
- Résultat : `EnergyMeter(usedKwh, regenKwh, coveredS, gapS)`, valeurs **calculées** par VoltNav. Elles n'alimentent pas la navigation.

### Signe du courant D816

Toujours **inconnu**. Le seul relevé réel est voiture garée, contact mis : +0,55 à +0,91 A sous 391 V, soit 200 à 350 W. C'est compatible avec la consommation des auxiliaires et une décharge positive, mais un décalage du zéro donnerait la même chose : ce n'est qu'un indice. Le profil garde donc `CurrentSign.UNKNOWN`.

`CurrentSignDetector` établit le signe sur un trajet réel : baisse (ou hausse) du niveau d'au moins 2 points pendant qu'au moins 1 Ah a été intégré sur 5 min ou plus. Le verdict et sa justification s'affichent dans le laboratoire énergétique et dans l'export, sans être écrits dans le profil. Tant que le signe est inconnu, le laboratoire montre l'énergie par polarité (courant positif / négatif), jamais « consommée / récupérée ».

## 4. Énergie disponible D865 : analyse

| Grandeur | Valeur |
|---|---|
| D865 lu à 37,57 % | 13,52 kWh |
| Énergie pleine si D865 est proportionnel au niveau | 13,52 ÷ 0,3757 = **35,99 kWh** |
| Capacité utile neuve (ev-database) | 46,3 kWh |
| Utile × SOH lu (90,56 %) | **41,93 kWh** |
| Brute × SOH (50 kWh) | 45,28 kWh |
| Écart 35,99 / 41,93 | −14 % |

Hypothèses compatibles avec ce point unique :

1. **Réserve basse exclue** : D865 = 0,4193 kWh/point × (niveau − 5,3 %). L'énergie atteindrait zéro vers 5,3 % affichés (≈ 2,2 kWh mis de côté).
2. **Estimation nette du BMS sur une autre base** : énergie proportionnelle au niveau, pleine à 36 kWh, soit 78 % de 46,3 kWh. Cela contredit le SOH de 90,56 % si les deux décrivent la même capacité ; le SOH pourrait porter sur autre chose (résistance, capacité brute).
3. **Énergie disponible à la température actuelle** : batterie à 8 °C, le BMS annoncerait l'énergie restituable à froid (−14 % est un ordre de grandeur plausible). Se vérifie en comparant deux relevés au même niveau et à des températures différentes.
4. **Échelle ou unité différente** de /64 kWh : écartée grossièrement par la borne « 50 à 105 % de la capacité » d'`EnergyCheck`, pas finement.

**Aucune conclusion sans trois niveaux.** `EnergyCheck.fit()` donne désormais, dès le premier couple : le rapport énergie ÷ niveau (35,99 kWh), puis avec deux niveaux ou plus la droite (kWh pour 100 points = base de capacité, niveau d'énergie nulle = réserve basse, écart maximal), et une lecture (`PROPORTIONAL`, `BOTTOM_RESERVE_EXCLUDED`, `ENERGY_BELOW_ZERO_DISPLAYED`, ou « trop peu de niveaux »). Le laboratoire énergétique l'affiche à côté de « utile × SOH ». Les règles de validation d'`EnergyCheck.evaluate` sont inchangées.

Ce qui départagera : 3 niveaux espacés de 20 points ou plus (par exemple 80, 55, 30 %), si possible un même niveau à deux températures de batterie.

## 5. Qualité de la liaison Bluetooth

`libs/ev/.../obd/LinkQuality.kt`, branché dans `ObdVehicleDataProvider` :

| Cause (`LinkLossReason`) | Classe |
|---|---|
| `STOPPED` : app en arrière-plan sans navigation, réglage changé, arrêt | normale |
| `VEHICLE_ASLEEP` : 60 s de silence de la voiture, sondes arrêtées | normale |
| `LINK_ERROR`, `PERMISSION` : erreur Bluetooth sur une liaison ouverte | normale à l'arrêt, **anormale** en navigation ou en roulage (`active`) |
| `POLL_FAILURES` : 5 échecs de requête de suite | **anormale**, sauf voiture déjà muette et à l'arrêt |

- Seule la perte d'une liaison **ouverte** compte ; une réouverture ratée est comptée à part (`failedAttempts`).
- Le temps de reconnexion est mesuré pour les pertes qui ne viennent pas d'un arrêt ou de la veille.
- Journal : une ligne `link loss kind=… reason=… moving=…` par perte, `adapter ready … (reconnected after N s)`. Chaque export commence par `# summary …` (échanges, valeurs décodées et rejetées par signal, commandes refusées, erreurs par type, pertes par classe et en mouvement) et, depuis le laboratoire, par le résumé `LinkQuality`.

Transport SPP : la lecture jusqu'à l'invite `>` est sortie dans `ElmStream` (libs/ev, testée en JVM). Corrections : `open()` ferme toujours le socket RFCOMM précédent avant d'en ouvrir un autre (les adaptateurs n'en acceptent qu'un) ; une fin de flux (-1) pendant la purge des octets en retard, avant un échange ou après un délai dépassé, arrête la purge (perte de liaison) au lieu d'être lue comme un caractère. Une fin de flux pendant un échange reste une perte de liaison, pas un délai dépassé (test). La reprise (2 s à 60 s, réinitialisée après un cycle réussi) n'avait pas de défaut évident ; elle est inchangée. Le transport BLE est inchangé.

## 6. Filtrage des appareils

`DeviceFilter` (libs/ev) : classe Bluetooth majeure (audio/vidéo, objet connecté, téléphone, ordinateur, imagerie, jouet, santé) et noms d'écouteurs, casques, enceintes, montres, kits mains libres. Un nom d'adaptateur connu (Vlink, Vgate, OBDLink…) ne l'emporte pas sur une classe audio.

- Assistant, écran « adaptateur appairé » et laboratoire OBD2 : ces appareils ne sont ni listés par défaut ni présélectionnés, même mémorisés. « Afficher tout » (laboratoire, assistant) ou « Afficher les appareils audio et connectés » (écran adaptateur) les montre en dernier, étiquetés, et leur choix demande une confirmation.
- Le laboratoire suit maintenant les règles de classement de l'assistant (`ObdSetup.rank`) ; l'adaptateur en service reste toujours visible.
- L'écran « adaptateur appairé » n'affiche plus l'adresse complète, seulement son suffixe.

## 7. Laboratoire énergétique

Réglages › Véhicule › Laboratoire énergétique, et bouton dans le laboratoire OBD2. Écran secondaire, lecture seule :

- trajet en cours ou dernier : niveau mesuré au départ et maintenant (avec son origine), arrivée prévue au départ et maintenant, points consommés mesurés contre prévus pour la distance parcourue, écart, écart à l'arrivée et rapport réel ÷ prévu ;
- énergie calculée U × I (ou par polarité tant que le signe est inconnu), temps mesuré, trous, dernière puissance ;
- contributions du moteur énergétique : `EnergyLabRecorder.reportSource` est branché depuis le 17/12 (`VoltSetup`, `EnergyLabViews`) sur la route restante en navigation, sinon la dernière route suivie ou préparée ; « non disponible » sans route ou avec l'ancien moteur ;
- valeurs OBD2 avec leur confiance et leur statut (navigation, vérifiée sur cette voiture, laboratoire seulement, simulée) ;
- calibration : approbation du niveau, `EnergyCheck` (résultat, niveaux, droite, lecture) ;
- sources et replis : origine du niveau, bases de l'autonomie, version du moteur ;
- liaison : résumé `LinkQuality` ;
- export CSV par le `FileProvider` existant : identifiant de véhicule pseudonyme (SHA-256 salé par installation), ni adresse ni nom, positions GPS seulement si la case est cochée (elles ne sont gardées qu'en mémoire).

Un échantillon toutes les 30 s pendant la navigation, en mémoire. Seuls les niveaux `MEASURED` comptent comme consommation réelle. Le trajet court vers la ville voisine, rejoué en test, donne −4 points à l'arrivée et une consommation réelle 2,33 fois la prévision.

## 8. Tests

37 nouveaux tests JVM dans `libs/ev` (`fr.hexoria.volt.ev.obd`), 698 tests `libs/ev` au total, tous verts ; ktlint et detekt (ev et app) passent, l'app compile.

- `ObdRealJournalTest` (+ chargeur `ObdJournalFixtures`) : chaque réponse `22` de chaque journal réel décode en valeur plausible, les valeurs du journal sont retrouvées, D877 `30`/`31`/`32`, synthèse de l'export ;
- `MeasuredEnergyTest` : intégration exacte, décalage tension/intensité, trous, perte de liaison, passage par zéro, signe inconnu, simulateur exclu, détection du signe dans les deux sens, voiture garée sans verdict ;
- `LinkQualityTest` : règles de classement, temps de reconnexion, fournisseur réel avec pertes en mouvement, à l'arrêt, réouvertures ratées, veille ;
- `DeviceFilterTest`, `ElmStreamTest`, `EnergyCheckFitTest` (hypothèses D865), `EnergyLabTripTest` (trajet court vers la ville voisine, export sans position).

## 9. À faire sur la voiture

1. Déposer les exports complets du 16 et du 17/12 dans les ressources de test et relancer `ObdRealJournalTest` ; lire leur bloc `# summary`.
2. Un trajet en navigation de 20 min ou plus avec l'OBD2 : le laboratoire énergétique doit établir le signe du courant ; exporter.
3. Une recharge AC ou DC voiture allumée : le signe doit sortir opposé.
4. Trois niveaux espacés de 20 points (et un même niveau à deux températures) pour trancher D865.
5. Vérifier dans les trois sélecteurs que les écouteurs n'apparaissent plus sans « Afficher tout ».
6. Couper le Bluetooth du téléphone en roulant : une perte `ABNORMAL moving=true`, puis le temps de reconnexion.
