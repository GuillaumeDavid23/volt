# Campagne d'essais OBD2 : Peugeot e-208 puis Hyundai Kona électrique

Compatibilité **expérimentale** tant que ces essais ne sont pas faits et documentés. Le premier essai e-208 à l'arrêt est détaillé pas à pas dans [OBD2_FIRST_TEST.md](OBD2_FIRST_TEST.md) ; ce document organise toute la campagne, sans reconstruire l'APK entre deux essais.

## Règles communes

- Lecture seule : VoltNav n'envoie que des lectures (`22…`) et des commandes internes au boîtier. Le garde-fou refuse tout le reste avant l'envoi.
- Premier contact avec chaque voiture **à l'arrêt**, sur P. Aucune manipulation du téléphone en roulant : un passager, ou relevés lus après coup dans le CSV.
- Toute alerte au tableau de bord : débrancher le boîtier, noter l'heure, exporter journal et CSV.
- Débrancher le boîtier en fin de journée (12 V).
- Laisser « Journal de diagnostic complet » allumé (par défaut) : chaque commande, réponse brute, erreur et événement est écrit sur le téléphone avec l'heure UTC.
- Après chaque essai : « Exporter le journal de diagnostic complet » et « Exporter les relevés horodatés (CSV) » depuis le laboratoire, et les envoyer. Je ne mets à jour les niveaux de confiance que d'après ces fichiers.

## Phase A : e-208, à l'arrêt (17/12)

Suivre [OBD2_FIRST_TEST.md](OBD2_FIRST_TEST.md). Résultat attendu : SoC lu = tableau de bord à ±1 point, validé dans le laboratoire (« validation provisoire »).

Ajouts de cette version :

| # | Essai | Attendu |
|---|---|---|
| A1 | Couper le Bluetooth 10 s puis le rallumer | « Liaison perdue », puis reconnexion seule en moins de 60 s |
| A2 | Voiture éteinte 10 min, boîtier branché, app ouverte | « Interrogations arrêtées : voiture muette » au bout d'environ 1 min ; dans le journal, 3 sondes puis `polling stopped (VEHICLE_ASLEEP)` et **plus aucune commande** jusqu'à la fin ; « Lire maintenant » relance 3 sondes au plus |
| A3 | Révoquer la validation | L'écran Véhicule passe aussitôt à « en attente » ou à la saisie manuelle, jamais à l'ancienne mesure |
| A4 | Débrancher le boîtier voiture allumée | Dernière mesure affichée avec son âge, « ? » après 2 min ; si le GPS voit la voiture bouger, passage à « estimé ≈ » |
| A5 | Éteindre « Utiliser l'OBD2 » dans le laboratoire, puis lancer une navigation | Aucune ligne `open` dans le journal ; navigation normale avec la saisie manuelle ou sans batterie ; rallumer ensuite |
| A6 | Exporter le journal de diagnostic complet | Fichier `.tsv` avec heure UTC, commande (`ATSH6B4`, `22D410`…), réponse brute, décodage ou erreur ; aucune adresse Bluetooth en clair |

## Phase B : e-208, en roulant (passager ou relecture du CSV)

| # | Essai | Attendu |
|---|---|---|
| B1 | Trajet de 20 à 40 km, boîtier branché, navigation lancée | SoC OBD2 toutes les 10 s dans le CSV, colonne `feeds_navigation` = `true` après validation |
| B2 | Comparer au tableau de bord à 3 niveaux espacés d'au moins 15 points (sur plusieurs jours) | « Ajouter une comparaison » à chaque fois ; 3 niveaux concordants = dossier pour passer le SoC e-208 en `VEHICLE_VALIDATED` |
| B3 | Signe du courant : accélération franche puis freinage régénératif | Courant de signe opposé ; noter lequel est la décharge |
| B4 | Débrancher le boîtier en roulant (passager) | Bascule vers l'estimation « ≈ », incertitude qui grandit ; rebrancher : recalage immédiat sur la mesure |
| B5 | Trajet sans navigation, app ouverte | Si une saisie manuelle sert de base, elle raccourcit dès que le GPS voit la voiture rouler, puis l'estimation prend le relais |
| B6 | Android Auto et voix actifs pendant B1 | Pas de coupure audio, pas de déconnexion OBD2 ; noter tout incident |
| B7 | Fin de trajet : voiture éteinte, navigation encore active puis app en arrière-plan | Navigation active : `polling stopped (VEHICLE_ASLEEP)` 1 min après l'extinction ; app en arrière-plan : « paused » ; consommation de VoltNav dans les réglages Android > Batterie après une nuit |

## Phase C : Hyundai Kona électrique (à la livraison)

Profil : « Hyundai Kona Electric 2e gén. 48 kWh (2023+) ». **Aucune source publique pour cette génération** : requêtes reprises de la 1re génération, marquées « supposées ». Rien ne va à la navigation avant validation.

| # | Essai | Attendu / à noter |
|---|---|---|
| C1 | À l'arrêt, READY, choisir le profil Kona 2e gén. | État « Connecté au véhicule » ; sinon le journal montre `NO DATA` ou `NRC` sur `220101`/`220105` : exporter, le profil est à refaire |
| C2 | Lire « SoC affiché » (`220105`) et « SoC BMS » (`220101`) | SoC affiché = tableau de bord ±1 point ; le SoC BMS peut différer de quelques points (normal) |
| C3 | SoH, tension, courant, températures min/max | Valeurs dans les bornes du profil (tension 150-500 V, températures proches de l'air extérieur) ; noter la tension lue et celle de la fiche du véhicule |
| C4 | Si C2 concorde : valider dans le laboratoire | Validation liée à ce boîtier et au profil Kona |
| C5 | Phases A2-A4 et B1-B7 comme pour la e-208 | Mêmes attendus |
| C6 | Changement de véhicule e-208 ↔ Kona dans le laboratoire | Saisie manuelle et estimation effacées, validation propre à chaque profil, aucune valeur de l'autre voiture affichée |

Préparation avant la livraison (rien à faire dans la voiture) : le profil Kona 2e gén. est déjà dans l'APK, marqué « expérimental, non validé sur véhicule » ; même boîtier, mêmes exports. Si `220101`/`220105` restent sans réponse voiture en READY, ne rien forcer : certaines générations récentes filtrent l'accès au port diagnostic, VoltNav ne contourne aucun filtrage et n'ouvre aucune session diagnostique ; exporter le journal pour analyse.

Si la 2e génération répond autrement, je ne modifie le profil qu'avec une source ou les relevés exportés, et la `decoderVersion` change : l'ancienne validation tombe d'elle-même.

## Ce que la campagne permettra de déclarer

| Résultat | Statut possible |
|---|---|
| A concluant | Transport BLE et SoC e-208 lus « à l'arrêt, à 1 niveau » |
| A + B2 (3 niveaux) | SoC e-208 `VEHICLE_VALIDATED` (commit dédié, relevés cités dans `OBD2.md`) |
| B3 | Signe du courant e-208 vérifié, puissance instantanée possible |
| C concluant | Profil Kona 2e gén. `CROSS_CHECKED` par l'essai, puis `VEHICLE_VALIDATED` après 3 niveaux |

Tant qu'une ligne n'est pas atteinte, le statut reste « expérimental » dans l'app, la ROADMAP et les rapports.
