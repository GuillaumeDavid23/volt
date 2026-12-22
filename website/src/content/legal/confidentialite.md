---
title: "Politique de confidentialité"
description: "Ce que VoltNav fait de vos données : ce qui reste sur votre téléphone, ce qui part vers des services tiers, vos droits."
updated: 2026-12-20
status: valide
---

## En bref

- Il n'y a pas de compte VoltNav. L'application ne contient ni publicité, ni mesure d'audience, ni traceur publicitaire, ni outil d'analyse.
- La navigation, les calculs d'énergie, vos lieux, vos véhicules, vos historiques et les mesures de votre voiture restent sur votre téléphone.
- Hexoria ne reçoit aucune donnée d'utilisation de la version publique de l'application.
- Pour la météo, VoltNav envoie des zones approximatives (environ 10 km) situées le long de votre trajet à l'institut météorologique norvégien. Ce service se coupe dans les réglages. Les autres connexions servent à télécharger des cartes ou des fichiers publics.
- Toutes les connexions de l'application sont chiffrées (HTTPS) ; les connexions non chiffrées sont refusées.
- Le site web VoltNav ne dépose aucun cookie et ne mesure pas l'audience.

## 1. Qui est responsable

Le responsable du traitement est **HEXORIA**, SASU au capital de 100 €, 6 rue Principale, 80150 Boufflers, France, immatriculée au RCS d'Amiens sous le numéro 989 103 247, éditrice de VoltNav.

Contact pour toute question sur vos données : contact (arobase) volt.hexoria.fr, ou par courrier à l'adresse ci-dessus.

Hexoria n'a pas désigné de délégué à la protection des données : cette désignation n'est pas obligatoire pour son activité, qui ne suit pas les personnes à grande échelle.

## 2. Ce que couvre cette politique

Elle couvre quatre choses distinctes :

1. **L'application Android VoltNav**, dans la version distribuée par Google Play (sections 3 à 9) ;
2. **Le site web VoltNav** (section 10) ;
3. **La télémétrie de test**, un outil privé réservé à quelques testeurs volontaires, qui n'existe que dans les versions de test et jamais dans la version Google Play (section 11) ;
4. **Les mises à jour privées des versions de test**, réservées aux mêmes testeurs (section 12).

VoltNav est construit à partir du code d'Organic Maps, un projet libre indépendant d'Hexoria. Cette politique ne concerne que VoltNav.

## 3. Les données qui restent sur votre téléphone

Les données suivantes sont créées et gardées dans le stockage de l'application sur votre téléphone. Hexoria n'y a pas accès.

| Donnée | À quoi elle sert |
|---|---|
| Votre position | Afficher la carte, calculer l'itinéraire, vous guider. |
| Vos lieux enregistrés (Domicile, Travail, favoris, listes) | Les retrouver et y aller rapidement. |
| L'historique de recherche | Vous reproposer vos recherches récentes. |
| Les traces que vous enregistrez | Seulement si vous lancez vous-même l'enregistrement d'une trace. |
| Vos véhicules (modèle, capacité de batterie, type de chauffage, consommation, prix de l'électricité) | Les estimations d'énergie, de recharge et de coût. |
| Le niveau de batterie saisi ou lu, la consommation apprise | Estimer l'autonomie et l'arrivée, et les améliorer au fil des trajets. La consommation apprise se remet à zéro depuis la fiche du véhicule. |
| Les mesures OBD2 et leurs journaux (voir section 5) | Afficher l'état de la batterie et diagnostiquer la liaison. |
| Le trajet en cours | Reprendre le guidage si l'application s'arrête. |
| Les prévisions météo gardées en cache | Éviter de redemander la même zone. |
| Vos retours de trajet (« Comment s'est passé votre trajet ? ») | Les relire, les partager vous-même ou les effacer. |
| Les rapports de plantage (30 au plus) | Les partager vous-même si vous le souhaitez (section 8). |
| Les cartes, la base des bornes et, si vous l'installez, la voix VoltNav Natural | Fonctionner sans réseau. |

Vous pouvez effacer ces données depuis l'application (lieux, retours de trajet, véhicules), depuis les réglages Android (« Effacer les données » de l'application) ou en désinstallant l'application.

## 4. Localisation

VoltNav demande l'accès à la position précise pour la carte et le guidage. Il ne demande pas l'accès à la position en arrière-plan : la position n'est utilisée hors de l'écran que pendant un guidage ou un enregistrement de trace que vous avez lancé, signalé par une notification.

La position est calculée par Android. Sur les téléphones équipés des services Google Play, elle peut être fournie par le service de localisation de Google (« Fused Location Provider »), que vous pouvez désactiver dans Réglages, Confidentialité, « Services de localisation de Google Play ». Le traitement fait par Google pour fournir ce service relève de la politique de confidentialité de Google.

VoltNav n'envoie votre position à aucun serveur, sauf sous la forme approximative décrite pour la météo (section 6).

## 5. Données du véhicule et OBD2

L'OBD2 est facultatif. Si vous branchez un adaptateur Bluetooth sur la prise de diagnostic de votre voiture, VoltNav peut lire, pour les véhicules pris en charge, le niveau de batterie, la tension et le courant de la batterie, sa température, l'énergie disponible et son état de santé.

- La lecture se fait en Bluetooth entre la voiture et le téléphone. Les mesures restent sur le téléphone ; elles ne sont envoyées à personne.
- VoltNav n'utilise que des demandes de lecture d'une liste fermée. La liste autorise aussi le service d'information du véhicule, qui peut contenir le numéro d'identification (VIN) ; l'application ne le demande pas aujourd'hui. S'il était lu un jour, il resterait sur le téléphone.
- L'application mémorise l'adaptateur associé à chaque véhicule pour s'y reconnecter.
- Vous pouvez exporter les journaux et relevés OBD2 : ce partage ne part que si vous le faites, vers l'application de votre choix.

Si l'écran de votre voiture fournit des informations à Android Auto (modèle, niveau de batterie, autonomie), VoltNav peut les afficher dans un écran de diagnostic. Elles restent sur le téléphone et ne servent pas aux calculs.

## 6. Ce qui part vers des services tiers

Chaque connexion se fait en HTTPS. Chaque service contacté reçoit au minimum l'adresse IP de votre connexion et l'heure de la demande, et les traite selon sa propre politique. VoltNav n'ajoute à ces demandes ni identifiant d'appareil, ni identifiant publicitaire, ni compte.

| Service | Quand | Ce qui est transmis | Destinataire |
|---|---|---|---|
| Météo en ligne des estimations d'énergie | À chaque calcul ou nouveau calcul d'itinéraire, pour les zones absentes du cache ou dont la prévision date de plus de 2 heures, si le réglage « Météo en ligne » est allumé (il l'est par défaut) | Coordonnées du centre de zones d'environ 10 km le long du trajet (20 au plus), version de l'application ; aucun identifiant | MET Norway (institut météorologique norvégien), api.met.no |
| Téléchargement et mise à jour des cartes | Quand vous téléchargez ou mettez à jour une carte | Version de l'application, nom des régions demandées | Serveurs d'Organic Maps (meta.omaps.app, cdn*.organicmaps.app) |
| Base nationale des bornes | Quand vous lancez la mise à jour | Aucune donnée en dehors de l'adresse IP | transport.data.gouv.fr (État français) |
| État des bornes en temps réel | Quand vous le demandez pour un trajet | Aucune donnée en dehors de l'adresse IP : le fichier national est téléchargé en entier | proxy.transport.data.gouv.fr (données QualiCharge) |
| Infos trafic | Seulement si vous les activez (éteintes par défaut), toutes les 6 minutes pendant le guidage | Aucune donnée en dehors de l'adresse IP : fichier national, sans position | Bison Futé (ministère chargé des transports) |
| Voix VoltNav Natural | Seulement si vous la téléchargez (éteinte par défaut) | Aucune donnée en dehors de l'adresse IP | GitHub et Hugging Face |
| Fond satellite | Seulement si vous saisissez vous-même l'adresse d'un serveur | Coordonnées des tuiles de la zone affichée | Le serveur que vous avez choisi |

Les noms de régions de cartes peuvent révéler une zone qui vous intéresse ; la zone météo indique approximativement votre trajet. Ni Hexoria ni ces services ne reçoivent de VoltNav votre position précise, votre nom ou vos lieux enregistrés.

**Météo en ligne.** Vous pouvez couper ce service dans Réglages, Confidentialité, « Météo en ligne ». Il n'est alors plus rien envoyé à MET Norway et les prévisions gardées sont effacées. Les estimations utilisent alors la dernière prévision gardée, sinon une moyenne de saison ; le volet du trajet indique la source utilisée. Les estimations d'énergie peuvent alors être moins précises.

**Cartes.** Les fichiers de cartes viennent aujourd'hui des serveurs d'Organic Maps, un projet indépendant d'Hexoria. De la réponse de leur serveur, VoltNav n'utilise que la liste des serveurs de téléchargement ; aucun autre réglage envoyé par ce serveur n'est appliqué. Une infrastructure de cartes propre à VoltNav est à l'étude : si elle remplace ces serveurs, ce tableau changera.

**Pas de compte tiers.** L'application ne contient pas d'éditeur OpenStreetMap ni de connexion à un compte, qu'il soit VoltNav, OpenStreetMap ou autre.

## 7. Pourquoi et sur quelle base

| Traitement | Finalité | Base légale (RGPD, art. 6) |
|---|---|---|
| Position et données locales | Faire fonctionner la carte, le guidage et les estimations que vous demandez | Exécution du service que vous utilisez (art. 6.1.b) ; ces données ne quittent pas votre téléphone |
| Zone météo envoyée à MET Norway | Améliorer l'estimation de la batterie à l'arrivée | Intérêt légitime d'Hexoria à fournir des estimations fiables (art. 6.1.f) ; vous pouvez vous y opposer à tout moment en coupant « Météo en ligne ». |
| Adresse IP reçue par les serveurs contactés | Acheminer la demande | Intérêt légitime (art. 6.1.f) ; chaque service est responsable de ses propres journaux |
| Télémétrie de test (testeurs seulement) | Mesurer la précision des estimations et corriger des défauts | Consentement (art. 6.1.a), retirable à tout moment |

Aucune décision automatisée produisant des effets juridiques à votre égard n'est prise. Aucune donnée n'est vendue ni utilisée à des fins publicitaires.

## 8. Plantages, diagnostics et partages volontaires

En cas de plantage, l'application enregistre un rapport technique dans son stockage privé (30 fichiers au plus, les plus anciens supprimés). Rien n'est envoyé automatiquement dans la version Google Play : aucun service de collecte de plantages n'y est intégré.

Vous pouvez partager vous-même ces rapports, un retour de trajet, votre position, un lieu, une trace ou un journal OBD2. Un lieu partagé contient ses coordonnées, un lien openstreetmap.org et un lien « geo: », visibles par les destinataires. Le partage passe par le menu de partage d'Android, vers l'application et le destinataire que vous choisissez. Ce que devient alors le fichier dépend de ce destinataire. Si vous envoyez un rapport à Hexoria, il sert uniquement à corriger le défaut et il est supprimé dès que le défaut est corrigé, et au plus tard 12 mois après sa réception.

## 9. Sauvegarde Android

Si la sauvegarde Android est activée sur votre téléphone, Mes lieux et une partie des réglages peuvent être copiés dans la sauvegarde de votre compte Google et restaurés sur un nouveau téléphone. Cette sauvegarde est gérée par Google pour votre compte ; Hexoria n'y a pas accès. Vous pouvez la désactiver dans les réglages Android.

## 10. Le site web VoltNav

Le site est statique. Il ne dépose aucun cookie, n'utilise aucun traceur ni outil de mesure d'audience, ne contient aucun formulaire et ne charge aucun service tiers (les polices sont hébergées sur le site).

Le serveur du site n'enregistre pas de journal des visites. Seules les erreurs techniques (par exemple un service momentanément indisponible) sont journalisées, avec l'adresse IP, la date et l'heure et la page demandée. Elles servent à la sécurité et au bon fonctionnement du site, sur la base de l'intérêt légitime d'Hexoria (art. 6.1.f), et sont conservées environ 30 jours, puis supprimées automatiquement. Si vous ouvrez un lien de la forme volt.hexoria.fr/l/…, Android peut demander au serveur du site un fichier public (assetlinks.json) pour vérifier que l'application VoltNav est autorisée à ouvrir ces liens. Cette demande ne contient que les informations techniques habituelles d'une connexion ; le lieu partagé est placé après le signe « # » du lien et n'est jamais envoyé au serveur.

Le serveur est hébergé par IONOS SARL (Sarreguemines, France), dans un centre de données situé en Espagne (Union européenne).

## 11. Télémétrie de test (testeurs volontaires seulement)

Pendant la phase de test privé, Hexoria utilise un outil privé de télémétrie pour mesurer la précision des estimations et corriger les défauts. Il obéit aux règles suivantes :

- il n'existe que dans les versions de test destinées aux testeurs, **jamais dans la version distribuée par Google Play** : l'écran et le code d'envoi sont absents des versions publiques, ce que vérifie un contrôle automatique à chaque compilation ;
- il est éteint par défaut ; un testeur l'active lui-même après un écran de consentement, avec un jeton individuel, et peut l'éteindre à tout moment ;
- il transmet des mesures de trajet (niveaux de batterie prévus et constatés, consommation, météo utilisée, liaison OBD2, performances, plantages si le testeur l'accepte séparément) et des positions arrondies à 0,01° (environ 1 km), sauf autorisation précise donnée à part ;
- il ne transmet jamais le nom, les lieux enregistrés, les recherches, les adresses, les identifiants Bluetooth ni le numéro d'identification du véhicule ;
- les données sont envoyées au serveur d'Hexoria (volt.hexoria.fr), protégées par jetons, et supprimées automatiquement après 30 jours ; le testeur peut les supprimer depuis l'application à tout moment, ou sans l'application en suivant la page [Supprimer vos données](/suppression-donnees).

## 12. Mises à jour privées des versions de test (testeurs seulement)

Les testeurs reçoivent les nouvelles versions de test par un service privé d'Hexoria (volt.hexoria.fr), et non par Google Play. Ce service **n'existe pas dans la version distribuée par Google Play** : l'écran, le code et l'autorisation d'installer des applications en sont absents, ce que vérifie un contrôle automatique à chaque compilation.

- **Identifiant individuel** : chaque testeur reçoit d'Hexoria un identifiant (un pseudonyme, pas son nom complet) et un mot de passe aléatoire, par un lien ou un QR code d'invitation remis en main propre ou par un canal privé. Le mot de passe est placé dans une partie du lien que le navigateur n'envoie jamais au serveur. L'application demande une seule confirmation, puis garde l'identifiant dans son stockage privé : le testeur n'a plus rien à saisir.
- **Ce que garde le serveur** : l'identifiant et une empreinte irréversible du mot de passe (bcrypt), rien d'autre. Le mot de passe lui-même n'est conservé que sur le téléphone du testeur et dans le coffre chiffré d'Hexoria qui l'a créé.
- **Ce que reçoit le serveur à chaque vérification** (environ deux fois par jour, et au téléchargement) : l'identifiant, l'adresse IP et le fichier demandé. Ces demandes ne sont pas journalisées ; seules les erreurs techniques le sont, comme pour le site (section 10). Le serveur ne reçoit ni la position, ni le modèle du téléphone, ni la liste des versions installées.
- **Ce que garde l'application** : l'identifiant, le mot de passe, le canal choisi, la date de la dernière vérification et, le temps de l'installation, le fichier téléchargé. Ces données sont effacées en vidant les champs dans Réglages › Mises à jour ou en désinstallant l'application.
- **Révocation** : Hexoria peut retirer un identifiant à tout moment ; l'accès est alors refusé dès la vérification suivante, sans effet sur l'application déjà installée ni sur vos données. Un testeur peut demander ce retrait à tout moment (section 15). Les identifiants sont retirés à la fin de la participation du testeur.
- **Sécurité** : chaque version proposée est décrite dans une liste signée par une clé d'Hexoria ; l'application vérifie cette signature, l'empreinte du fichier et le certificat de l'application avant toute installation, et n'installe jamais rien sans l'accord du testeur ni pendant un guidage.

## 13. Durées de conservation

| Données | Durée |
|---|---|
| Données gardées sur le téléphone | Jusqu'à ce que vous les effaciez ou désinstalliez l'application. Le cache météo efface les prévisions passées de plus de 6 heures. Le journal de diagnostic OBD2 est gardé 14 jours (50 Mo au plus) et les relevés OBD2 30 jours. |
| Données transmises aux services tiers (section 6) | Selon la politique de chacun de ces services ; Hexoria ne les reçoit pas. |
| Journaux d'erreur du serveur du site web | Environ 30 jours (rotation quotidienne, suppression automatique). |
| Télémétrie de test et rapports de plantage envoyés par la télémétrie | 30 jours après leur réception (suppression automatique vérifiée toutes les heures), ou moins si le testeur les supprime. |
| Identifiant d'appareil de télémétrie (un pseudonyme et l'empreinte du jeton) | Jusqu'à la fin de la participation du testeur ou sa demande de suppression. |
| Identifiant de mises à jour privées (empreinte du mot de passe sur le serveur) | Jusqu'à la fin de la participation du testeur ou sa demande de retrait. |
| Rapports techniques que vous envoyez à Hexoria (rapports de plantage, journaux, exports OBD2, retours de trajet) | Supprimés dès que le défaut est corrigé, et au plus tard 12 mois après leur réception. |
| Correspondance avec Hexoria (vos messages et nos réponses, sans les rapports techniques joints) | 3 ans après le dernier échange. |

## 14. Destinataires et transferts hors de l'Union européenne

Hexoria ne transmet vos données à personne. Les destinataires de la section 6 sont contactés directement par votre téléphone, chacun agissant comme responsable de ses propres traitements.

- MET Norway est en Norvège, pays de l'Espace économique européen auquel le RGPD s'applique.
- transport.data.gouv.fr et Bison Futé sont des services de l'État français.
- GitHub et Hugging Face, contactés seulement si vous téléchargez la voix VoltNav Natural, ont leurs serveurs aux États-Unis. Le seul élément qu'ils reçoivent est l'adresse IP, au moment d'un téléchargement que vous déclenchez. GitHub, Inc. est certifiée au cadre de protection des données UE–États-Unis (Data Privacy Framework). Hugging Face a son établissement européen en France (Hugging Face SAS, Paris) et ne mentionne pas ce cadre dans sa politique.
- Les serveurs de téléchargement des cartes indiqués dans l'application sont situés aux Pays-Bas et au Royaume-Uni ; le Royaume-Uni bénéficie d'une décision d'adéquation de la Commission européenne.

## 15. Vos droits

Selon le RGPD, vous disposez d'un droit d'accès, de rectification, d'effacement, d'opposition, de limitation du traitement et de portabilité, et du droit de retirer votre consentement à tout moment quand il est la base du traitement.

Comme Hexoria ne détient pas de données sur les utilisateurs de l'application publique, la plupart de ces droits s'exercent directement sur votre téléphone : effacer vos lieux, vos véhicules ou les données de l'application, exporter vos lieux, désactiver une fonction. Pour les données gardées par un service tiers (section 6), adressez-vous à ce service.

Pour toute demande à Hexoria : contact (arobase) volt.hexoria.fr ou par courrier à l'adresse de la section 1. Une réponse vous sera donnée dans un délai d'un mois.

Pour demander la suppression de vos données (compte testeur, télémétrie de test, rapports ou messages envoyés), sans avoir besoin de l'application, suivez la procédure de la page [Supprimer vos données](/suppression-donnees).

Si vous estimez que vos droits ne sont pas respectés, vous pouvez adresser une réclamation à la CNIL : [www.cnil.fr/plaintes](https://www.cnil.fr/fr/plaintes).

## 16. Sécurité

Toutes les connexions de l'application se font en HTTPS : la configuration réseau refuse les connexions non chiffrées. Un fond satellite que vous ajoutez vous-même doit lui aussi utiliser une adresse https://. Les données locales sont dans le stockage privé de l'application, protégé par Android. Il n'y a ni publicité, ni traceur, ni revente de données.

## 17. Mineurs

VoltNav est une application d'aide à la conduite automobile. Elle ne s'adresse pas aux enfants et ne collecte sciemment aucune donnée les concernant.

## 18. Modifications

Cette politique sera mise à jour quand l'application ou ses services changent. La date de mise à jour figure en haut de la page. En cas de changement important, une information sera donnée dans l'application ou sur ce site.

Dernière mise à jour : 19 décembre 2026.
