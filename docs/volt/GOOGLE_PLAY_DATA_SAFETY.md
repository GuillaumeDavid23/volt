# Google Play, « Sécurité des données » : réponses et preuves

État au 01/01/2027. Relu pour la 6.3 (`8037c2950`, 30526461) : l’agenda est lu sur le téléphone et jamais envoyé ; la recherche en ligne reste fermée sur le serveur. État d’ensemble avant examen : [EXAMEN_GOOGLE.md](EXAMEN_GOOGLE.md). À mettre à jour en même temps que `tools/volt/data_safety/answers.json` (§9).

**À retenir**

- Une application présente **seulement en test interne** est dispensée de ce formulaire ([règle Google](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en)). Il devient obligatoire au premier test fermé, ouvert ou à la production.
- La page de suppression est en ligne et le serveur des testeurs est en service : la réponse « suppression » est « Oui » (§5).
- La **recherche sur Internet n'est pas ouverte** : ne pas cocher « Historique des recherches » avant la version qui l'ouvre (§3).
- VoltNav n'est distribuée sur Google Play qu'en test interne.
- Méthode : lecture du code et du bundle compilé. **Aucune capture réseau n'a été faite sur un téléphone** (§8, point 5).

## 1. Fichiers

`voltnav-google-play-data-safety.csv` décrit `googlePlaytest`, la seule version prévue pour Google Play, quel que soit le canal de test ou de production. Google ne tient qu'**un formulaire par application** : il décrit la somme de toutes les versions distribuées.

`googleRelease` existe encore dans le code, sans programme de testeurs ni télémétrie. Elle n'est pas destinée à Google Play.

### Trois statuts, sans lien avec le canal d'installation

| Statut | Ce qui part | Comment on y entre |
|---|---|---|
| **Utilisateur standard** | Rien vers Hexoria, sauf les téléchargements. Zone météo vers MET Norway, désactivable | À l'installation. Aucun compte, aucune télémétrie |
| **Testeur volontaire** | Les niveaux choisis un par un, tous éteints au départ, et les signalements qu'il écrit | Une invitation acceptée, puis au moins un niveau choisi |
| **Testeur, télémétrie désactivée** | Son accès, la version installée et les signalements qu'il écrit | Aucun niveau choisi, ou tous retirés |

Quitter le programme ou supprimer ses données ramène au statut standard. Lieux, réglages, véhicules et cartes restent sur le téléphone. **Les cartes se téléchargent sans compte, sans invitation et sans télémétrie** (décision de Guillaume du 22/12). Ce service est ouvert depuis le 27/12.

L'installateur de mises à jour privé est absent de `googlePlaytest`. La télémétrie volontaire ne dépend pas de lui.

**Structure du CSV.** Cinq colonnes et 782 lignes. Le modèle publié par Google date de 2021. Il a été complété par les lignes que portent les exports actuels de la Console (méthodes de création de compte, trois réponses sur la suppression, comptes externes), relevées à l'identique dans plusieurs exports publics. Seul un export de **cette** Console garantit la structure exacte : le générateur le prend tel quel comme modèle (§9).

## 2. Réponses générales

| Question | Réponse | Pourquoi |
|---|---|---|
| Collecte ou partage de données | Oui | La zone météo suffit, même sans compte |
| Chiffrement en transit | Oui | HTTPS imposé : `network_security_config.xml` (`cleartextTrafficPermitted="false"`), `TelemetryHttp.validUrl` |
| Création de compte | **Autre** | §4 |
| Comptes créés hors de l'application | Non | Le profil et l'accès naissent dans l'application |
| Demande de suppression | **Oui** | §5 |
| Politique Familles, audit indépendant, badge UPI | Vide | Sans objet |

## 3. Données déclarées

Aucune n'est éphémère : elles sont enregistrées, ou peuvent l'être par le destinataire. Toutes sont facultatives : l'application fonctionne sans inscription, sans partage et sans météo en ligne. Une seule est **partagée** au sens de Google. IONOS héberge le serveur pour le compte d'Hexoria : c'est un prestataire, pas un partage.

| Type Google | Ce qui part réellement | Quand | Finalités | Conservation prévue | Code |
|---|---|---|---|---|---|
| Position approximative, **collectée et partagée** | Centre de zones de 0,1° (environ 80 km²) le long du trajet, vers MET Norway | Préparation d'un trajet, météo en ligne allumée (par défaut) | Fonctionnement | Fixée par MET Norway, inconnue | `VoltWeather.kt`, `Weather.kt` (`MetNoForecast.url`, `WeatherCell`) |
| Position précise | Traces pendant le guidage ; position et destination d'un signalement | Niveau « Traces détaillées », ou case cochée dans le signalement | Analyse | 30 jours (traces), 12 mois (signalements) | `VoltTelemetryHost.kt`, `TraceGuard.kt`, `ReportContext.place` |
| Nom | Pseudo du profil. Demandé pour entrer dans le programme de testeurs ; facultatif pour l'application, puisque le programme l'est | Inscription, profil | Gestion du compte | Jusqu'au départ | `TesterClient.enroll`, `register` |
| Adresse e-mail | Facultative | Inscription | Communications, gestion du compte | Jusqu'au départ | `TesterClient.enroll`, `register` |
| Identifiants utilisateur | Identifiant du testeur et de l'accès du téléphone | Inscription, puis chaque échange | Fonctionnement, gestion du compte | Jusqu'au départ | `TesterClient.kt`, `testers/store.py` |
| Identifiants de l'appareil ou autres | Identifiant d'installation tiré au sort. Ni IMEI, ni identifiant publicitaire | Inscription, télémétrie | Fonctionnement, analyse, gestion du compte | Jusqu'au départ ; 30 jours (télémétrie) | `TesterStore.installId`, `TelemetryPrefs.kt` |
| Photos | Capture d'écran jointe à un signalement | Choisie par le testeur | Analyse | 90 jours après clôture | `VoltReportActivity.kt` |
| Autres contenus de l'utilisateur | Texte des signalements, réponses aux missions | Écrit par le testeur | Analyse, communications | 12 mois | `VoltReportActivity.kt`, `TesterClient.report` |
| Journaux de plantage | Erreur, pile, dernières lignes du journal | Niveau « Stabilité » | Analyse | 30 jours | `VoltDiagnostics.kt`, `TelemetryHttp.postCrashReport` |
| Diagnostics | Fluidité, mémoire, batterie du téléphone, modèle, version d'Android | Niveau « Stabilité » | Analyse | 30 jours | `consent_levels.json` (`tech`) |
| Autres données de performance | Erreurs graphiques et de téléchargement, écart des prévisions d'énergie | Niveaux « Stabilité » et « Énergie » | Analyse | 30 jours ; 12 mois pour le résumé des trajets, avec l'accord « Trajets gardés pour les essais » | `event_schema.json` |
| Interactions avec l'application | Durée d'une recherche, nombre de caractères, rang choisi, recalculs. **Jamais les mots tapés** | Niveau « Navigation » | Analyse | 30 jours | `SearchQualityMeter.kt` |
| Autres actions | Trajets (distance, durée, vitesse, altitude), véhicule, motorisation, consommation, mesures OBD2 | Niveau « Énergie » | Analyse | 30 jours | `EnergyTripTelemetry.kt`, `VoltEnergyTelemetry.kt` |

Pour un **utilisateur standard**, seule la première ligne s'applique. Les autres sont déclarées parce que Google demande la somme de ce que l'application *peut* envoyer ; elles sont toutes marquées facultatives.

Une position arrondie à 0,01° reste « précise » pour Google : la surface est inférieure à 3 km².

### Ce qui n'est pas déclaré, et pourquoi

| Sujet | Raison |
|---|---|
| Historique de recherche | Reste sur le téléphone. Le complément de recherche en ligne (`VoltOnlineSearch.kt`) a une adresse depuis la 6.2, mais **le serveur ne l'ouvre pas** (404 constaté le 01/01/2027) et l'application ne propose de l'activer que s'il répond : aucune recherche ne part. À l'ouverture : déclarer « Historique des recherches dans l'application », collecté et partagé, pour le fonctionnement de l'application. La position envoyée sera arrondie à 0,05° (environ 20 km²), donc approximative, ligne déjà déclarée |
| Voix, audio | La dictée est faite par l'application vocale du téléphone, qui rend un texte. Aucune permission de micro dans les versions Google Play (`RECORD_AUDIO` est réservée à `debug` et refusée ailleurs, PR 79) |
| Favoris, Domicile, Travail, historiques, garage | Restent sur le téléphone. La sauvegarde Android copie les favoris dans le compte Google de la personne, sans passer par Hexoria. Elle ne copie plus `settings.ini` depuis la 6.1 : le moteur y écrit les dernières recherches, adresses comprises, et la dernière zone affichée |
| Agenda | Rendez-vous lus sur le téléphone seulement, après autorisation ([AGENDA.md](AGENDA.md)). Ni enregistrés, ni envoyés. Une adresse que le conducteur ouvre dans la recherche suit la ligne « Historique de recherche » |
| Adaptateur OBD2 | Bluetooth local. Rien ne part sans le niveau « Énergie » ; ni VIN ni adresse Bluetooth |
| Partage d'un lieu, d'un rapport, d'une trace | Geste de l'utilisateur vers l'application de son choix : cas exclu par Google |
| Adresse IP | Reçue par tout serveur contacté. Ni exploitée ni reliée à une personne par VoltNav |
| Téléchargement des cartes et des lieux | Nom des régions demandées, sans identifiant de personne. Ce n'est pas une position, mais il peut révéler une zone : à dire dans la politique. Le service limite le débit par adresse IP et tient des sommes par jour, sans journal des adresses |
| Bornes, disponibilités, trafic, voix | Fichiers nationaux ou publics téléchargés en entier, sans position ni requête personnelle |
| Vérification des mises à jour | L'installateur privé est absent des versions Google Play. Elle envoie son numéro avec l'identifiant déjà déclaré |

## 4. Le programme de testeurs est-il une création de compte ?

**Retenu : oui, méthode « Autre ».** Google définit un compte comme une identité unique, proposée à la personne, utilisable sur plusieurs appareils et qui permet de s'authentifier ([règle](https://support.google.com/googleplay/android-developer/answer/13327111?hl=en)). Ici un code à usage unique crée une fiche de testeur et un accès par téléphone, et « Changer de téléphone » transporte la même identité. Il n'y a pas de mot de passe : un code de récupération le remplace. Google ne cite pas ce cas : c'est une lecture prudente, pas une certitude. Dans la Console, « Mon appli ne permet pas aux utilisateurs de créer un compte » doit donc rester décoché.

Conséquence : Google exige un chemin de suppression **dans l'application** et un **lien web** qui fonctionne sans elle.

Un utilisateur standard ne crée aucun compte et garde toute l'application.

## 5. Suppression

| Élément | État |
|---|---|
| « Quitter le test et tout effacer » (Programme de testeurs) | Dans l'application ; serveur en service depuis le 27/12 (`1e8c7c1d`) |
| Réglages > Confidentialité > « Supprimer mes données » | Dans toutes les versions |
| Page `https://volt.hexoria.fr/suppression-donnees` | **En ligne**, relue le 28/12 : télémétrie, programme et compte |
| Adresse qui reçoit les demandes : **contact@hexoria.fr** | En service |

La réponse est donc **Oui**, avec cette page pour les deux liens (compte et données). **Prouvé sur le serveur en service** : un testeur fictif y a tout effacé, sans rien laisser sur le disque (`switch.sh check`, 24 contrôles réussis le 23/12 sur `dab0588d`, puis le 28/12 sur `1e8c7c1d`, la version en service). **Reste à prouver** : la suppression demandée depuis l'application jusqu'à ce serveur. À faire avec un profil d'essai avant d'envoyer cette déclaration à Google. La réponse « supprimées automatiquement sous 90 jours » serait fausse : les signalements sont gardés 12 mois.

## 6. Conservation : prévu et vérifié

| Donnée | Durée | Vérifié ? |
|---|---|---|
| Télémétrie | 30 jours | Réglage lu sur le serveur en service. La purge passe chaque heure, mais n'a encore rien eu à supprimer : première suppression vers le 17/01 |
| Résumés de trajets, accord « Trajets gardés pour les essais » | 12 mois, ou au retrait de l'accord | Code et essais automatiques seulement (`corpus.py`, `test_corpus.py`) ; mise en service à vérifier |
| Accès retiré | 30 jours | Corrigé le 22/12 dans le code (avant : jamais effacé) ; en service depuis le 27/12 (`1e8c7c1d`), effet pas encore relevé sur le serveur |
| Accès sans connexion depuis 12 mois | Retiré, puis effacé 30 jours après | Même état |
| Données effacées, dans le fichier de la base | Écrasées aussitôt, et au plus une heure après dans le journal d'écriture | Même état (`secure_delete`, `wal_checkpoint`) |
| Liste des suppressions, rejouée à chaque démarrage | 60 jours. Identifiants tirés au sort et dates, sans nom | Même état ; testé en restaurant une vraie copie de base (`erasures.py`) |
| Signalements | 12 mois au plus, au départ du programme, ou quand le testeur supprime le sien ; captures : 90 jours après clôture | Corrigé le 23/12 (quitter le programme les gardait) ; durées testées à un jour près (`test_the_durations_announced`) ; en service depuis le 27/12 (`1e8c7c1d`), effet pas encore relevé sur le serveur |
| Invitation jamais utilisée (son libellé peut être un prénom) | 90 jours après son expiration | Même état |
| Journal d'administration (identifiants tirés au sort, sans nom) | 12 mois | Code |
| Copies de secours des testeurs | 14 jours au plus. Avant le 23/12, la commande gardait une copie un quinzième jour et plus | Corrigé, testé nuit après nuit avec le script réel (`DeployBackup`) ; en service depuis le 27/12 (`1e8c7c1d`), effet pas encore relevé sur le serveur |
| Copies de secours de la télémétrie sur le VPS | Aucune copie régulière | Choix : ces mesures ne vivent que 30 jours |
| Sauvegarde chiffrée des deux bases sur le NAS de Guillaume, en France | 14 jours au plus, purge chaque nuit depuis le 23/12 | Relevé du VPS le 23/12 : sauvegarde, restauration identique et retrait d'une fausse vieille copie réussis. Première vraie copie à retirer vers le 4 janvier : à contrôler ce jour-là. Une mesure peut donc exister 44 jours, un signalement 12 mois et 14 jours |
| Ancienne copie de la télémétrie (18/12) | — | Absente du relevé du 22/12, qui ne montre que la base en service |
| Erreurs du Caddy commun (peuvent contenir une adresse IP) | 30 jours, 40 fichiers au plus | Réglage lu sur le serveur le 22/12. Aucun journal des accès réussis dans la configuration relevée |
| Journaux Docker du site, des mises à jour et de la télémétrie | **Sans limite aujourd'hui** (800 Ko au plus au 22/12) | Relevé du 22/12. Télémétrie : 4 Mo au plus et plus aucun identifiant de trajet, de session ou d'appareil, corrigé dans le code, mise en service à vérifier. Site et mises à jour : à limiter |
| Instantanés et pack de sauvegarde IONOS | Aucun | Relevé par Guillaume dans le Cloud Panel le 23/12. VPS en Espagne, ville non communiquée |

**Limite.** Un instantané complet du disque ramènerait aussi l'ancienne liste des suppressions. Après une telle restauration, il faut remettre la liste la plus récente avant de démarrer les services ; si elle est perdue, les suppressions faites depuis l'instantané sont à refaire à la main.

## 7. Alpha 5 et Alpha 6

| | Alpha 5 (`b458f0dd`) | Alpha 6 (cette branche) |
|---|---|---|
| Version Google Play | Aucune | `googlePlaytest` |
| Données déclarées | Sans objet | 13 types, tous facultatifs |
| Compte | Sans objet | « Autre », pour les seuls testeurs |
| APK actuelle sur le S26 | Version de développement : hors formulaire, interdite sur Google Play | — |
| Modèle du téléphone | Envoyé par Android dans l'en-tête technique de plusieurs téléchargements | Corrigé : l'en-tête ne dit plus que « VoltNav » et la version |

## 8. Problèmes à corriger avant de distribuer

**Avant le premier test interne**

1. Fichiers et serveurs d'Organic Maps dans le bundle : en cours (fil Cartes). `tools/volt/play_bundle.py` refuse le bundle tant qu'il en reste. Les mêmes règles (origine et licence des fichiers, serveurs, mentions) valent pour toute livraison Android ou iOS : `tools/volt/release_content.py` et sa liste `release_content.tsv`.
2. Politique en ligne : corrigée. Relue le 28/12, elle décrit le profil facultatif, les statuts et la version Google Play. Deux restes : les pages du site disent encore « pas encore disponible sur Google Play », et le passage sur la recherche sur Internet sera publié juste avant son ouverture.
3. Politique en ligne : cartes servies par Hexoria, fait.

**Avant tout test fermé, ouvert ou public**

4. Jouer une suppression complète depuis l'application sur le serveur en service (§5). La page est publiée.
5. Capture réseau sur un téléphone, version réellement distribuée : démarrage, trajet avec et sans météo, téléchargement, inscription, signalement.

   Sur l'émulateur, une capture par ligne, app fraîchement installée, puis `tools/volt-e2e/netflow.py capture.pcap --base sans-app.pcap`
   (`adb emu network capture start|stop`). **Pas encore faite.** Attendu d'après le code :

   | Séance | Hôtes attendus | Ne doit pas apparaître |
   |---|---|---|
   | Appareil sans VoltNav, 2 min | (référence) | |
   | Premier lancement, « Continuer sans code », 5 min | `volt.hexoria.fr`, pour le catalogue des cartes et des fichiers | tout autre hôte |
   | Trajet, météo coupée, aucun accord | `volt.hexoria.fr` (prix, trafic, bornes) | `api.met.no` ; octets envoyés au-delà des demandes |
   | Même trajet, météo active | les mêmes, plus `api.met.no` | tout autre hôte |
   | Inscription, puis aucun accord | `volt.hexoria.fr` | `/telemetrie/` dans le journal du serveur |
   | Chaque accord seul, même trajet | `volt.hexoria.fr` | un champ d'un autre accord dans la télémétrie reçue |

   L'outil ne déchiffre rien : il donne l'hôte et les octets. Ce qui part vers `/telemetrie/` se lit donc du côté du serveur.
6. Relevé des journaux et des sauvegardes du serveur (§6).

## 9. Mettre à jour la déclaration

À chaque version envoyée à Google Play :

1. Comparer les adresses contactées, les permissions et les niveaux de partage avec le §3. Une adresse, un champ de télémétrie ou une bibliothèque de plus : relire la ligne concernée.
2. Changer `tools/volt/data_safety/answers.json` **et** ce document dans le même commit. Déclarer ce que fait la version envoyée, jamais ce qui est prévu.
3. Dans la Console : Contenu de l'application > Sécurité des données > « Exporter au format CSV ».
4. Remplir cet export :
   ```sh
   python3 tools/volt/play_data_safety.py googlePlaytest --template export.csv -o voltnav-google-play-data-safety.csv
   ```
   L'outil ne change que la colonne des réponses. Il s'arrête si la Console pose une question qu'il ne connaît pas.
5. Importer le CSV (il **remplace** toutes les réponses), relire l'aperçu, enregistrer. L'envoi à Google reste une décision de Guillaume.
6. Vérifier que la politique en ligne dit la même chose.
