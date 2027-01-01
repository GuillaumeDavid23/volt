# Décisions techniques et limites connues

## Décisions

| Date | Décision | Raison |
|---|---|---|
| 15/12/2026 | Branche `main` pour Volt, `master` suit upstream sans modification | Fusions upstream simples, historique lisible |
| 15/12/2026 | id `fr.hexoria.volt`, nom « Volt » | Installation à côté d'Organic Maps ; noms de packages Java inchangés pour limiter les conflits |
| 15/12/2026 | Nouveau module `android/libs/ev` en Kotlin sans API Android | Tests JVM rapides, code isolé d'upstream |
| 15/12/2026 | OBD en Bluetooth Classic SPP d'abord | Pas de GATT propre à chaque fabricant ; cohabite avec Android Auto USB |
| 15/12/2026 | Liste blanche des commandes OBD (services 01, 09, 22 + AT locales) | Aucune écriture ni action possible sur les calculateurs, même par erreur |
| 15/12/2026 | Interrogation toutes les 10 s, BMS seulement | Alertes tableau de bord observées sur d'autres Stellantis sous trafic OBD soutenu |
| 15/12/2026 | Seuls SoC et tension exposés ; autres PID lus en interne après validation | Une seule source pour SoH, énergie, température, courant |
| 15/12/2026 | Donnée « fraîche » = moins de 2 min | Au-delà, l'affichage marque l'incertitude et coupe les estimations |
| 15/12/2026 | Planificateur Dijkstra (arrêt, SoC entier) | Optimise le temps total, explore « charger plus et sauter une borne », reste explicable |
| 15/12/2026 | IRVE statique (Licence Ouverte 2.0) pour la V1 des bornes | Gratuit, hors ligne, complet en France, sans clé |
| 15/12/2026 | Pack IRVE versionné dans le dépôt (gzip, 1,1 Mo), régénéré par script | Hors ligne, reproductible, pas de téléchargement de 131 Mo sur le téléphone |
| 15/12/2026 | Mise à jour du pack dans l'app par un portage Kotlin du script (`IrveCsv`), même format de sortie | Pas de recompilation pour rafraîchir les bornes ; le CSV est lu en flux et jamais stocké ; un seul lecteur (`IrvePack`) pour les deux origines |
| 15/12/2026 | Arrêts ajoutés automatiquement une seule fois par destination, jamais si l'utilisateur a mis ses propres étapes | Éviter la boucle de recalcul et ne pas écraser un choix de l'utilisateur |
| 15/12/2026 | Nouvelle fonction JNI pour le profil de route plutôt que la vitesse moyenne | La moyenne sous-estime de 20 à 30 % la consommation sur autoroute (aéro en v²) |
| 15/12/2026 | Apprentissage seulement sur des lectures MESURÉES | Une donnée simulée ne doit jamais entraîner le modèle |
| 15/12/2026 | Courbe DC prudente (test Fastned) | Le modèle donne 34 min pour 10→80 % contre 28 annoncées : préférer arriver avec de la marge |
| 15/12/2026 | Marqueur voiture = maillage 3D texturé en gris, teinté par le moteur | Une seule ressource pour 9 couleurs ; réutilise `Arrow3d` (ombre, perspective, orientation) sans nouveau shader |
| 15/12/2026 | Couleur et halo ajoutés à `Arrow3dCustomDecl` plutôt qu'un nouveau rendu | Trois petits points d'accroche dans drape, aucun changement de shader sur GL, Vulkan et Metal |
| 15/12/2026 | Couleurs OM redirigées vers des jetons `volt_*` | Palette centralisée, peu de lignes upstream modifiées |
| 15/12/2026 | Police système, pas de police embarquée | APK plus léger ; chiffres tabulaires pour la stabilité des valeurs |
| 15/12/2026 | Barre de catégories permanente au lieu du menu circulaire | Un geste au lieu de deux en conduisant ; bornes de recharge en premier |
| 16/12/2026 | Profils OBD séparés des transports ; quatre niveaux de confiance par valeur | Ajouter une voiture ou un boîtier sans toucher à l'autre ; ne jamais présenter un décodage non sourcé comme sûr |
| 16/12/2026 | Navigation alimentée seulement par des valeurs recoupées (ou validées sur la voiture) | Les générations sans source (e-208 51 kWh, Kona SX2) restent dans le laboratoire jusqu'à un essai réel |
| 16/12/2026 | Tension e-208 rétrogradée en « une source » | Ses deux références WiCAN ont la même origine |
| 16/12/2026 | BLE : UUID connus puis découverte générique, chaque canal sondé par `ATI` | Pas de service série BLE standard ; le Vgate iCar Pro est BLE seul |
| 16/12/2026 | Source OBD en pause quand l'app est en arrière-plan sans navigation | Économie de batterie du téléphone et du 12 V |
| 16/12/2026 | Laboratoire OBD2 en activité séparée avec une seule entrée | Ne pas concurrencer les écrans Véhicule / Adaptateur de la PR #8, limiter les conflits |
| 16/12/2026 | `TelemetrySource` + combinateur de sources, données Android Auto exclues des calculs | Préparer OBD2, Android Auto, saisie manuelle et simulateur sans brancher de source non validée |
| 16/12/2026 | Mesure OBD2 dans les calculs seulement si `VEHICLE_VALIDATED` ou SoC approuvé par le conducteur | Demande de Guillaume : pas de donnée expérimentale dans le calculateur sans validation explicite |
| 16/12/2026 | Saisie manuelle du SoC, périmée après 30 min | Repli sans réutiliser une mesure périmée ; le SoC baisse en roulant |
| 15/12/2026 | Nom affiché « VoltNav », icône adaptative VoltNav, APK `VoltNav-<versionCode>-…apk` | Cohérence avec le dépôt pour v0.1.0-alpha.1 ; `fr.hexoria.volt`, signatures et packages Java inchangés (une mise à jour s'installe par-dessus) |
| 16/12/2026 | Interface VoltNav 2.0 : thème global plutôt que des styles par écran ; réglages en hub de 10 catégories dans un seul `prefs_main.xml` (écrans imbriqués) | Toutes les fonctions et clés existantes conservées, aucun écran upstream à réécrire ; les écrans Organic Maps non refaits héritent quand même des boutons, interrupteurs, dialogues et rayons Volt |
| 16/12/2026 | Pendant le guidage voiture, plus de cap GPS sous 5 km/h ni si sa précision dépasse 35° | Le cap Android est du bruit à l'arrêt : la carte tournait aux feux. Le moteur garde alors le dernier cap ou celui de la route ; filtre côté Java, moteur C++ inchangé |
| 16/12/2026 | Entrée « Faire un don » retirée du menu, bouton logo de la carte vers « À propos de VoltNav » | Ces entrées menaient aux dons et à la présentation d'Organic Maps ; les attributions (Organic Maps, OpenStreetMap, IRVE, licences) sont dans À propos |
| 16/12/2026 | Révision (UI 2.1, option A) : plus de bouton logo sur la carte ; À propos accessible seulement depuis Réglages. Barre inférieure remplacée par un volet unique, « Signets et parcours » renommé « Mes lieux » | Décision de Guillaume du 16/12 (10h31) : la carte ne doit porter que des commandes de conduite ; voir `docs/design/UI_2_1_PROPOSALS.md` §8 |
| 16/12/2026 | Cap GPS : hystérésis (accepté dès 6 km/h, abandonné sous 4 km/h) et rejet des valeurs NaN/infinies | Évite que la carte bascule à chaque relevé dans une file à 5 km/h ; une valeur invalide ne doit jamais atteindre le moteur |
| 16/12/2026 | Fiche lieu : encart d'UNE station IRVE (la plus proche à moins de 60 m), les voisines seulement listées avec leurs propres données ; titre avec la distance au-delà de 25 m | Le point IRVE et l'objet OSM d'une même borne sont souvent distants de 20 à 50 m ; la distance affichée évite de faire croire qu'un commerce voisin est une borne. Disponibilité toujours affichée comme inconnue |
| 16/12/2026 | Préparation d'itinéraire : même ligne batterie que la navigation (texte, couleurs, calcul partagés) | Préparation, guidage et notification ne peuvent pas se contredire |
| 16/12/2026 | VoltNav Voice : commencer par un moteur vocal installé à part (API `TextToSpeech`), pas de moteur GPL dans l'APK ; Kokoro et Piper à mesurer sur le S26 via ces moteurs | Garde la licence Apache 2.0 ; Piper ≈ 120 à 200 ms et Kokoro 1 à 3 s par phrase sur CPU cloud, à confirmer sur ARM ; voir `VOICE.md` |
| 16/12/2026 | Option E validée par Guillaume comme architecture de VoltNav Voice ; voix naturelle utilisable en navigation derrière un interrupteur expérimental éteint par défaut, voix système en repli ; aucune voix choisie avant les essais sur le S26 Ultra | Permet de tester en conduite réelle sans régression quand l'interrupteur est éteint ; garde Apache 2.0 et aucun service cloud obligatoire |
| 16/12/2026 | Une seule Alpha 2 (plus de 1.1, 1.2, 2, 3) intégrée dans `integration/alpha-2` ; `main` reste l'Alpha 1 (`ad48bc9f`) jusqu'à la livraison | Réutiliser les chantiers avancés (#11, #13, #14, #16, #17) sans multiplier les livraisons ; garder une référence stable et un retour arrière (`ALPHA2_PLAN.md`) |
| 16/12/2026 | UX 2.1 option A : volet unique rétractable sur plusieurs niveaux, plus de barre inférieure permanente, recherche en bas, « Mes lieux » au lieu de « Signets et parcours », À propos seulement dans les réglages (remplace « bouton logo de la carte vers À propos ») ; exploration, recherche, préparation et navigation active nettement distinctes | Retours FB-012, FB-013, FB-014 ; interface centrée sur la carte (`ALPHA2_PLAN.md` §6.1) |
| 16/12/2026 | Cartes hors ligne : rayon 25 km par défaut (50 ou 100 km au choix), taille et confirmation avant téléchargement, plafond 10 régions / 1 Go par lot, téléchargement automatique éteint par défaut tant que la question des serveurs Organic Maps n'est pas réglée | Retours FB-006 à FB-008 ; aucun téléchargement massif silencieux |
| 16/12/2026 | La touche Rechercher du clavier laisse les résultats visibles (comportement Organic Maps modifié) | Retour FB-009 |
| 16/12/2026 | Portabilité iOS et CarPlay comme contrainte d'architecture de tous les chantiers, sans développement iOS pendant l'Alpha 2 (`reviews/PORTABILITY_IOS.md`) | Pouvoir sortir VoltNav iOS sans réécrire les moteurs : logique dans `libs/ev` ou `libs/` C++, JNI mince, fichiers C++ déclarés aussi dans Xcode, formats de données neutres ; aucune dépense ni compte Apple sans Guillaume |
| 16/12/2026 | Kotlin Multiplatform retenu pour partager `libs/ev` avec la future version iOS ; préparation seulement pendant l'Alpha 2 (preuve de concept `android/libs/ev-kmp-poc`, inventaire et étapes dans `KMP.md`) | Réutiliser les moteurs sans réécriture ; la preuve de concept compile le modèle énergétique pour la JVM et iOS depuis Linux sans toucher l'APK |
| 16/12/2026 | Alpha 3 : provenance commune (`Provenance` : mesurée, constructeur, fournisseur, manuelle, estimée, simulée, inconnue) portée par chaque valeur du garage, des tarifs et des coûts ; `DataOrigin` et `DataTrust` restent pour la télémétrie et se convertissent | Principe 7 de `VISION_PRODUCT.md` : une estimation n'est jamais affichée comme une mesure ; pas de réécriture du contrat de télémétrie existant |
| 16/12/2026 | Coût électrique selon la convention « premier entré, premier sorti » : l'énergie de départ est consommée d'abord, puis celle de chaque arrêt ; on distingue énergie utilisée, payé en route et énergie achetée conservée à l'arrivée | Comparer des itinéraires sans double comptage (identité testée dans `TripCostEngineTest`) |
| 16/12/2026 | Un prix inconnu (péage, borne, électricité, carburant) rend le total inconnu, jamais nul ; un tarif de péage n'est jamais déduit du sens inverse | Principe 8 : pas de fausse certitude sur le coût |
| 29/12/2026 | 6.3 : l'économie d'un trajet compte les péages et les recharges, plus seulement l'énergie | Le mode économique de la 6.2 ne proposait presque jamais rien ; ses protections (demi-tours, petites routes, distance) sont gardées |
| 29/12/2026 | 6.3 : « Intelligent » vaut 2 minutes par euro, au plus 45 minutes de plus ; « Économique » 10 minutes par euro, au plus 90 minutes | Mesuré sur 22 trajets publics (`BENCHMARK_PLANIFICATEUR.md`) ; à confirmer par l'usage |
| 29/12/2026 | 6.3 : « Le moins cher » disparaît dès qu'un prix manque, et un total n'est jamais partiel | Un classement faux est pire que pas de classement |
| 29/12/2026 | 6.3 : la version d'essai s'installe à côté de la 6.2, sans mise à jour automatique (`-Pvolt.beside`) | Ne pas remplacer la 6.2 de test |
| 28/12/2026 | Les prix lus dans les grilles publiques de Vinci Autoroutes et de Sanef sont publiés avec leur source et leur date, sans recopier les documents (accord de Guillaume) ; les gares sont reconnues par leur position, plus par leur nom ; ces grilles donnent un seul prix pour les deux sens | Couvrir les grandes sociétés sans service payant ([TOLLS.md](TOLLS.md)) |
| 22/12/2026 | iPhone : architecture hybride. C++ commun (carte, routage, recherche), Kotlin de `libs/ev` compilé en place pour iOS, interfaces natives (`IOS.md`) | Un seul moteur énergétique ; 885 tests d'Android passent en natif sous Linux et les résultats y sont identiques, sans modifier le build Android |

## Limites connues

- Mise à jour du 23/12 : l'Alpha 5 a roulé avec le S26, l'adaptateur OBD2 et Android Auto. L'Alpha 6 n'a encore roulé ni en voiture ni dans Android Auto. (Texte d'origine, 16/12 : rien n'avait été testé sur la voiture ni sur un adaptateur réel.)
- OBD2 : transport BLE, laboratoire et profils Kona écrits et testés en JVM seulement ; premier essai réel prévu le 17/12 avec un Vgate iCar Pro BLE (voir `OBD2_FIRST_TEST.md`).
- Batterie lisible uniquement voiture allumée (READY). Pendant une recharge voiture éteinte, Volt n'a pas de données.
- L'insertion automatique des arrêts n'a été vérifiée que par les tests et la compilation, jamais sur un vrai trajet ni dans Android Auto.
- Pas de recalcul des arrêts en cours de navigation : la pastille batterie d'Android Auto montre le SoC d'arrivée estimé, mais Volt ne déplace pas les arrêts si la batterie baisse plus vite que prévu.
- Bornes : IRVE seulement (France, quelques stations belges). Une borne d'autoroute sur la chaussée d'en face compte comme proche. Disponibilité inconnue.
- Mise à jour IRVE depuis l'app : conversion vérifiée sur le fichier national complet en JVM, puis 9 tests fonctionnels réussis sur le S26 Ultra (15/12/2026). Seule cette mise à jour est validée sur téléphone : le calcul des arrêts de recharge et la planification énergétique ne le sont pas.
- Le modèle énergétique ignore la météo (température non renseignée) ; la vitesse vient des temps du routeur, pas du trafic.
- L'estimation de batterie à l'arrivée dans Android Auto utilise encore la vitesse moyenne du trajet restant.
- Sur le téléphone, la batterie n'apparaît que pendant la navigation (estimation à l'arrivée dans le panneau inférieur) ; pas encore de pastille sur la carte hors navigation.
- La refonte visuelle (marqueur voiture, panneaux, carte nocturne) est compilée mais **n'a pas encore été vue sur un téléphone** ni dans Android Auto.
- Adresses de support et liens « noter l'app » renvoient encore vers Organic Maps.
