# Profil utilisateur et identifiants

Contrat commun Android et iOS, 22/12/2026. Il fait évoluer le service des testeurs (`tools/volt/testers`, [TESTERS.md](TESTERS.md)) : **pas de second système**. Rien n'est déployé. Le premier test interne n'attend pas ce chantier.

## 1. Trois choses séparées

| | Ce que c'est | Sans elle |
|---|---|---|
| **Profil** | Un pseudo réservé et un accès par téléphone | VoltNav fonctionne en entier, cartes comprises |
| **Télémétrie** | Niveaux choisis un par un, éteints au départ, avec ou sans profil | Rien ne part |
| **Programme de testeurs** | Invitation, avec un pseudo **obligatoire** : versions en avance, missions | Aucune différence pour naviguer |

Créer un profil n'allume jamais la télémétrie. Le canal (Google Play, TestFlight, version privée) ne décide d'aucune des trois.

**Pseudo obligatoire pour les testeurs** (décision de Guillaume du 25/12) : il faut un pseudo que personne d'autre n'a pour entrer dans le programme, l'e-mail reste facultatif. Le serveur refuse l'inscription d'une nouvelle personne sans pseudo (`username_required`) sans consommer l'invitation. Un testeur d'une version antérieure, inscrit sans pseudo, garde son accès : l'application lui demande seulement d'en choisir un. Naviguer et refuser la télémétrie n'en demandent jamais.

## 2. Identifiants

| Nom | Créé par | Forme | Durée de vie |
|---|---|---|---|
| `user_id` | Serveur | UUID v4 | Le profil. Seule clé des autres tables |
| `username` | La personne | 3 à 20 caractères, unique, modifiable | Libéré à la suppression ou au changement |
| `installation_id` | Téléphone | UUID v4 | Une installation. Le serveur n'en garde que l'empreinte et lui associe `device` (`d-…`), l'identifiant à afficher |
| `vehicle_id` | Téléphone (garage) | UUID v4 | Le véhicule dans le garage. **Jamais** dérivé de l'immatriculation ni du VIN |
| `trip_id` | Téléphone | UUID v4 (champ `trip` actuel) | Un trajet |
| `session_id` | Téléphone | Champ `sid` actuel | Un lancement de l'application |

La télémétrie ne reçoit ni `user_id`, ni pseudo, ni e-mail. Elle connaît un client `device-…` par installation ; le service des testeurs garde la correspondance. Une fuite d'une seule base ne relie donc pas un trajet à un pseudo. `vehicle_id` s'ajoute aux événements `session_start` et `trip_start`.

**Pseudo** : lettres (accents compris), chiffres, `.`, `_`, `-`. « Zoé », « zoe » et « z.o.e » sont le même pseudo. Les noms qui imitent l'équipe sont refusés. Ce n'est **jamais** une preuve d'identité.

## 3. Authentification sans mot de passe

1. À la création, le serveur tire une clé de 256 bits pour ce téléphone. Il n'en garde que l'empreinte. Le téléphone la chiffre avec le Keystore (Android) ou la garde dans le trousseau (iOS). La personne ne voit rien.
2. Elle peut noter un **code de récupération** de 20 caractères. Affiché une fois, remplacé à chaque usage.
3. Changer de téléphone, l'ancien en main : code valable 15 minutes, l'ancien accès est coupé.
4. Un téléphone perdu se coupe seul, sans toucher aux autres. Trois téléphones au plus.

**Ce qui n'est pas récupérable.** Sans l'ancien téléphone **et** sans le code, le profil est perdu. Personne ne peut le rendre, l'équipe non plus : elle n'aurait aucun moyen de vérifier la demande. Véhicules, lieux et réglages restent sur le téléphone et ne dépendent pas du profil. L'application le dit avant de fermer l'écran du code.

**E-mail.** Facultatif, non vérifié et **sans pouvoir de récupération** pour l'instant : il faudrait un service d'envoi et une vérification. L'application ne doit pas laisser croire le contraire.

**Étude, plus tard : clés d'accès (passkeys).** Même geste sur Android et iOS, récupération par le compte Google ou Apple, sans mot de passe. Demande une bibliothèque de vérification côté serveur et `assetlinks.json` définitif. C'est la bonne suite, pas un préalable.

## 4. API (`https://volt.hexoria.fr/testeurs/api/v1/`)

Accès : HTTP Basic, `device` et sa clé. Corps JSON. Erreurs : `{"error": "<code>"}`.

| Appel | Accès | Corps | Réponse |
|---|---|---|---|
| `POST username` | non | `username` | `available`, `reason` (`taken`, `reserved`, `bad_username`) |
| `POST profile` | non | `username`, `email`?, `age_15`, `install_id`, `version_code`, `platform` | `device`, `key`, `recovery_code`, profil |
| `POST volunteer` | non | `age_15`, `install_id`, `version_code`, `platform` | Comme `profile`, sans pseudo : télémétrie volontaire sans profil |
| `POST recover` | non | `recovery_code`, `install_id`, `version_code`, `platform` | `device`, `key`, nouveau `recovery_code` |
| `POST enroll` | non | `code`, `username` (obligatoire pour une nouvelle personne, inutile avec un code de changement de téléphone), `age_15`… | Refus `username_required`, `taken`, `bad_username` sans consommer le code ; `recovery_code` rendu une seule fois quand un pseudo est envoyé |
| `GET me` | oui | | `user_id`, `username`, `email`, `tester`, `telemetry`, `suspension`… |
| `POST me/profile` | oui | `username`?, `email`? (vide : l'effacer) | Profil. Premier pseudo d'un testeur invité ou d'un volontaire : avec `recovery_code`, une seule fois |
| `POST me/recovery` | oui | | Nouveau `recovery_code` ; l'ancien ne vaut plus rien |
| `POST me/appeal` | oui | `message` (2 000 caractères) | Profil. Seulement si le compte est suspendu ; `appeal_waiting` tant que la précédente n'a pas de réponse |
| `POST me/join` | oui | `code` | Devient testeur |
| `POST me/telemetry` | oui | | `telemetry_token`. **Appelé seulement après le consentement** ; ni l'inscription ni la synchronisation n'en donnent |
| `DELETE me/programme` | oui | | Quitte le programme de testeurs (§6) |
| `DELETE me/telemetry` | oui | | Coupe et efface la télémétrie de tous ses téléphones |
| `GET me/export` | oui | | Tout ce que le service détient |
| `DELETE me` | oui | | Efface profil, téléphones, signalements et télémétrie |

L'application appelle `username` après une pause de frappe. `profile` peut encore répondre `taken` : c'est lui qui fait foi. Hors réseau, l'étape se passe et se retrouve dans Réglages. Une réponse perdue ne perd pas le pseudo : le même `install_id` qui redemande le même nom retrouve son profil, avec une clé et un code neufs.

**Écran Android** (`VoltProfileActivity`, variantes debug et `googlePlaytest`) : Réglages > Mon profil, ou « Pas de code ? Créer un profil » sur la page d'invitation, ou la ligne « Mon profil » de l'espace testeur. Le code de récupération s'affiche une fois, survit à une rotation et n'est jamais écrit sur le téléphone ; l'accès est chiffré par le Keystore. Un profil hors programme n'ouvre aucun fichier privé et ne remplace donc pas un accès aux cartes saisi à la main ; une invitation, elle, le remplace. Comme l'inscription, il remet à zéro les partages choisis auparavant sur ce téléphone, télémétrie de développement comprise.

## 5. Tableau de bord

Une fiche par profil **qui partage** : pseudo, téléphones, plateforme, version, véhicules, trajets (date, distance, durée, énergie prévue et réelle), erreurs et plantages, précision, qualité de recherche et de navigation. Filtres : motorisation, véhicule, appareil, plateforme, version.

Garde-fous, demandés par Guillaume le même jour :
- **ni carte, ni position, ni adresse de départ ou d'arrivée** dans la fiche, même si « Traces détaillées » est choisi ;
- 30 jours au plus, comme la télémétrie ; rien n'est recopié dans le service des testeurs ;
- seulement les niveaux choisis : sans « Énergie », pas de trajet ;
- chaque consultation d'une fiche est inscrite au journal des actions.

Le texte de consentement (version 2) dit que les trajets se voient avec le pseudo. Le serveur n'ouvre pas de fiche pour un accord donné sur la version 1, et l'application repose la question.

Fait, non déployé : page « Fiches » de l'espace de suivi (`GET /admin/api/profiles`, `/profiles/{id}`), servie par `GET /v1/analysis/sheets` de la télémétrie. Un essai vérifie qu'aucune position n'en sort. Trajets au jour près, sans heure. Les litres consommés n'y sont pas : l'application ne les envoie pas encore. Un véhicule se reconnaît par (téléphone, `vehicle_id`), l'identifiant ancien n'étant unique que dans un garage.

## 6. Suppression et déclarations

Trois gestes distincts :

| Geste | Appel | Ce qui part | Ce qui reste |
|---|---|---|---|
| **Quitter le programme** | `DELETE me/programme` | Le rôle de testeur, l'invitation, les réponses aux missions, les signalements et leurs captures. Les partages choisis pendant le programme **s'arrêtent**, sur tous ses téléphones | Profil, réglages, et partages choisis avant d'entrer. Un testeur **sans pseudo** : tout est effacé |
| **Supprimer la télémétrie** | `DELETE me/telemetry` | Toutes les mesures de tous ses téléphones, et leur droit d'en envoyer | Profil, programme, signalements |
| **Supprimer le compte** | `DELETE me` | Profil, téléphones, e-mail, pseudo, signalements, captures, télémétrie | Rien côté serveur, sauf la liste des suppressions (60 jours) et les copies de secours (14 jours) |

**Quels partages sont liés aux tests** (décision de Guillaume du 23/12) : les cinq peuvent l'être. Ce n'est pas leur nature qui compte, mais le moment du choix. Un partage activé depuis l'entrée dans le programme s'arrête au départ. Un partage que la personne avait activé avant, avec son seul profil, et n'a jamais coupé depuis, continue. Invité directement, sans profil avant : tout s'arrête. Les mesures déjà envoyées s'effacent sous 30 jours, les « trajets gardés pour les essais » aussitôt. Après le départ, un nouveau choix dans « Mon profil » compte normalement ; un choix fait avant et resté sans réseau ne rouvre rien. Le serveur le calcule avec le journal des accords (`end_programme`), l'application de son côté (`leftProgramme`). Si la télémétrie ne répond pas, le serveur refuse le départ (`telemetry_unreachable`) et ne change rien ; le téléphone, lui, a déjà arrêté ces partages.

**Le téléphone d'abord, le serveur ensuite.** Dès la demande, le téléphone cesse de partager et vide ce qui attendait, quelle que soit la réponse. Il ne dit « supprimé » que si le serveur l'a confirmé. Sinon il l'écrit, garde son accès pour pouvoir redemander, et redemande seul dès qu'il y a du réseau, même après un redémarrage (`TesterStore.withdrawals`). Une réponse perdue après l'effacement : redemandé, le serveur répond `erased` pendant 60 jours, d'après la liste des suppressions. Un accès retiré reçoit 401 : l'application dit qu'elle ne peut pas confirmer et donne contact@hexoria.fr. S'inscrire de nouveau, ou faire oublier l'accès au téléphone, n'efface pas cette demande : un rappel reste sur l'écran des testeurs, avec le contact, jusqu'à ce que la personne dise que c'est réglé (`TesterStore.oldRequest`). Une réponse ne vaut que pour l'accès qui a posé la question : arrivée après un nouveau compte, elle ne change rien à celui-ci (`VoltTesters.call`). Les autres téléphones de la personne s'arrêtent quand le serveur a traité la demande.

**Retirer un signalement** : `DELETE reports/{id}`, même pendant une suspension ; il part avec sa capture, et une restauration ne le ramène pas.

Désactiver un niveau de partage n'est aucun des trois : l'envoi s'arrête, ce qui est parti s'efface sous 30 jours ou tout de suite, au choix.

- Dans l'application, Réglages > Programme de testeurs : « Supprimer seulement ma télémétrie », « Quitter le programme de testeurs » (seulement avec un pseudo) et « Supprimer mon profil et toutes mes données ». Sans pseudo, la dernière ligne dit « Quitter le test et tout effacer », car c'est ce que fait le serveur. Réglages > Confidentialité > « Supprimer mes données » propose « Tout supprimer » ou « Télémétrie seule ».
- Un volontaire **sans profil** exerce ses droits depuis l'application : la clé de son téléphone est sa preuve. Par e-mail, rien ne permet de relier une personne à ses mesures ; aucun identifiant n'est affiché, car le recopier ne prouverait rien. Application désinstallée : les mesures partent au bout de 30 jours, l'accès au bout de 365 jours sans usage.
- Autres voies pour un profil : Sur le web : `/suppression-donnees`, par contact@hexoria.fr.
- Ces données sont **pseudonymisées, jamais anonymes** : le service des testeurs peut relier un téléphone à un profil.
- La demande par e-mail doit être vérifiée : répondre depuis l'adresse du profil, ou donner le code de récupération. **Un pseudo seul ne suffit pas**, sinon n'importe qui effacerait le profil d'un autre.
- Google Play : le profil est un **compte** pour tous. Méthode « Autre », lien de suppression obligatoire. Le CSV et la politique changent avec la première version qui contient le profil, pas avant.
- **Immatriculation** : ni enregistrée, ni journalisée, ni envoyée à la télémétrie. Un service externe qui la recevrait serait un partage à déclarer.
- **15 ans au moins** pour un profil, une inscription ou une télémétrie volontaire : `age_15: true`, sinon `age_required`. La personne coche une case, aucune date de naissance n'est demandée. Le serveur garde seulement le moment de la déclaration. Naviguer sans compte n'a pas d'âge minimal.

## 7. Suspension

Motifs, les seuls admis par le serveur : fraude (`fraud`), abus des API (`api_abuse`), attaque informatique (`attack`), violation grave des CGU (`terms`). Une personne de l'équipe la décide ; rien n'est automatique.

| | Pendant la suspension |
|---|---|
| Arrêté | Versions privées, signalements, missions, changement de téléphone, nouvelle ouverture de la télémétrie (`403 suspended`) |
| Conservé | Navigation, cartes et leur téléchargement ; export, rectification, code de récupération, et les trois suppressions |

- **Notification** : `suspension` dans le profil (`reason`, `message`, `since_ms`, `appeal`, `answer`). L'application affiche une carte et une notification à la synchronisation suivante, au plus tard le lendemain avec du réseau. Aucun e-mail automatique : il n'y a pas de service d'envoi. L'équipe peut écrire à la main si une adresse est connue.
- **Contestation** : depuis la carte (`POST me/appeal`) ou par contact@hexoria.fr. L'espace de suivi la signale ; la réponse revient par le même chemin, et une réponse peut être contestée à son tour.
- **Levée** : tout revient, et le motif, le message et la contestation sont effacés. Le journal des actions garde qui, quand et le motif.
- **Limites** : la télémétrie déjà choisie continue tant que la personne ne la coupe pas. Rien n'empêche de créer un autre profil : le reconnaître demanderait un identifiant durable du téléphone, écarté.
- Une copie de secours restaurée peut ramener une suspension levée depuis, ou en perdre une : à revoir après une restauration.

## 8. Qui fait quoi

| Fil | Part |
|---|---|
| Testeurs | Ce contrat, serveur, client commun dans `libs/ev`, tableau de bord, CSV |
| Application | Écrans du premier démarrage, reprise, cartes proposées ; déploiement |
| Énergie | Véhicule, `vehicle_id` en UUID, `vehicle_id` et motorisation dans la télémétrie |
| iPhone | Mêmes appels, clé dans le trousseau, mêmes textes |
| Site | Politique, page de suppression : profil, vérification de la demande |
