---
title: "Politique de confidentialité"
description: "Ce que VoltNav fait de vos données : ce qui reste sur votre téléphone, ce qui part vers des services tiers, vos droits. Brouillon à valider."
updated: 2026-12-18
status: brouillon
---

<mark data-validate>Brouillon du 18/12/2026, à valider par Hexoria avant toute publication. Il décrit la version de l'application destinée à Google Play après les corrections de confidentialité P1 à P6 décidées le 18/12/2026 (éditeur OpenStreetMap retiré, HTTPS imposé, configuration distante d'Organic Maps ignorée, météo en ligne désactivable, télémétrie absente des versions publiques, liens Organic Maps retirés). Il ne vaut que pour une version qui contient ces corrections, et reste à confirmer par une capture réseau de l'application réelle.</mark>

## En bref

- Il n'y a pas de compte VoltNav. L'application ne contient ni publicité, ni mesure d'audience, ni traceur publicitaire, ni outil d'analyse.
- La navigation, les calculs d'énergie, vos lieux, vos véhicules, vos historiques et les mesures de votre voiture restent sur votre téléphone.
- Hexoria ne reçoit aucune donnée d'utilisation de la version publique de l'application.
- Pour la météo, VoltNav envoie des zones approximatives (environ 10 km) situées le long de votre trajet à l'institut météorologique norvégien. Ce service se coupe dans les réglages. Les autres connexions servent à télécharger des cartes ou des fichiers publics.
- Toutes les connexions de l'application sont chiffrées (HTTPS) ; les connexions non chiffrées sont refusées.
- Le site web VoltNav ne dépose aucun cookie et ne mesure pas l'audience.

## 1. Qui est responsable

Le responsable du traitement est **HEXORIA**, SASU au capital de 100 €, 6 rue Principale, 80150 Boufflers, France, immatriculée au RCS d'Amiens sous le numéro 989 103 247, éditrice de VoltNav.

Contact pour toute question sur vos données : contact (arobase) voltnav.hexoria.fr, ou par courrier à l'adresse ci-dessus. <mark data-validate>Adresse proposée, pas encore opérationnelle : à créer et tester avant publication. Google Play exige un contact de confidentialité qui fonctionne. En attendant : contact (arobase) hexoria.fr.</mark>

Hexoria n'a pas désigné de délégué à la protection des données. <mark data-validate>À confirmer : la désignation n'est pas obligatoire pour une activité qui ne suit pas les personnes à grande échelle, mais la décision appartient à Hexoria.</mark>

## 2. Ce que couvre cette politique

Elle couvre trois choses distinctes :

1. **L'application Android VoltNav**, dans la version distribuée par Google Play (sections 3 à 9).
2. **Le site web VoltNav** (section 10).
3. **La télémétrie de test**, un outil privé réservé à quelques testeurs volontaires, qui n'existe que dans les versions de test et jamais dans la version Google Play (section 11).

VoltNav est construit à partir du code d'Organic Maps, un projet libre indépendant d'Hexoria. Cette politique ne concerne que VoltNav.

## 3. Les données qui restent sur votre téléphone

Les données suivantes sont créées et gardées dans le stockage de l'application sur votre téléphone. Hexoria n'y a pas accès.

| Donnée | À quoi elle sert |
|---|---|
| Votre position | Afficher la carte, calculer l'itinéraire, vous guider. |
| Vos lieux enregistrés (Domicile, Travail, favoris, listes) | Les retrouver et y aller rapidement. |
| L'historique de recherche | Vous reproposer vos recherches récentes. |
| Les traces que vous enregistrez | Seulement si vous lancez vous-même l'enregistrement d'une trace. |
| Vos véhicules (modèle, capacité de batterie, consommation, prix de l'électricité) | Les estimations d'énergie, de recharge et de coût. |
| Le niveau de batterie saisi ou lu, la consommation apprise | Estimer l'autonomie et l'arrivée, et les améliorer au fil des trajets. |
| Les mesures OBD2 et leurs journaux (voir section 5) | Afficher l'état de la batterie et diagnostiquer la liaison. |
| Le trajet en cours | Reprendre le guidage si l'application s'arrête. |
| Les prévisions météo gardées en cache | Éviter de redemander la même zone. |
| Vos retours de trajet (« Comment s'est passé votre trajet ? ») | Les relire, les partager vous-même ou les effacer. |
| Les rapports de plantage (30 au plus) | Les partager vous-même si vous le souhaitez (section 8). |
| Les cartes, la base des bornes et, si vous l'installez, la voix VoltNav Natural | Fonctionner sans réseau. |

Vous pouvez effacer ces données depuis l'application (lieux, retours de trajet, véhicules), depuis les réglages Android (« Effacer les données » de l'application) ou en désinstallant l'application.

## 4. Localisation

VoltNav demande l'accès à la position précise pour la carte et le guidage. Il ne demande pas l'accès à la position en arrière-plan : la position n'est utilisée hors de l'écran que pendant un guidage ou un enregistrement de trace que vous avez lancé, signalé par une notification.

La position est calculée par Android. Sur les téléphones équipés des services Google Play, elle peut être fournie par le service de localisation de Google (« Fused Location Provider »), que vous pouvez désactiver dans Réglages, Confidentialité, « Services de localisation de Google Play ». Le traitement fait par Google pour fournir ce service relève de la politique de confidentialité de Google. <mark data-validate>À confirmer : Google ne publie pas de fiche « Sécurité des données » pour la bibliothèque de localisation des services Google Play.</mark>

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
| Météo en ligne des estimations d'énergie | À la préparation d'un trajet, si le réglage « Météo en ligne » est allumé (il l'est par défaut) | Coordonnées du centre de zones d'environ 10 km le long du trajet (20 au plus), version de l'application ; aucun identifiant | MET Norway (institut météorologique norvégien), api.met.no |
| Téléchargement et mise à jour des cartes | Quand vous téléchargez ou mettez à jour une carte | Version de l'application, nom des régions demandées | Serveurs d'Organic Maps (meta.omaps.app, cdn*.organicmaps.app) |
| Base nationale des bornes | Quand vous lancez la mise à jour | Aucune donnée en dehors de l'adresse IP | transport.data.gouv.fr (État français) |
| État des bornes en temps réel | Quand vous le demandez pour un trajet | Aucune donnée en dehors de l'adresse IP : le fichier national est téléchargé en entier | proxy.transport.data.gouv.fr (données QualiCharge) |
| Infos trafic | Seulement si vous les activez (éteintes par défaut), toutes les 6 minutes pendant le guidage | Aucune donnée en dehors de l'adresse IP : fichier national, sans position | Bison Futé (ministère chargé des transports) |
| Voix VoltNav Natural | Seulement si vous la téléchargez (éteinte par défaut) | Aucune donnée en dehors de l'adresse IP | GitHub et Hugging Face |
| Fond satellite | Seulement si vous saisissez vous-même l'adresse d'un serveur | Coordonnées des tuiles de la zone affichée | Le serveur que vous avez choisi |

Les noms de régions de cartes peuvent révéler une zone qui vous intéresse ; la zone météo indique approximativement votre trajet. Ni Hexoria ni ces services ne reçoivent de VoltNav votre position précise, votre nom ou vos lieux enregistrés.

**Météo en ligne.** Vous pouvez couper ce service dans Réglages, Confidentialité, « Météo en ligne ». Il n'est alors plus rien envoyé à MET Norway et les prévisions gardées sont effacées. Les estimations utilisent la température extérieure lue par l'OBD2 si elle est fiable, sinon une moyenne de saison ; le volet du trajet indique la source utilisée. Les estimations d'énergie peuvent alors être moins précises.

**Cartes.** Les fichiers de cartes viennent aujourd'hui des serveurs d'Organic Maps, un projet indépendant d'Hexoria. De la réponse de leur serveur, VoltNav n'utilise que la liste des serveurs de téléchargement ; aucun autre réglage envoyé par ce serveur n'est appliqué. Une infrastructure de cartes propre à VoltNav est à l'étude : si elle remplace ces serveurs, ce tableau changera.

**Pas de compte tiers.** L'application ne contient pas d'éditeur OpenStreetMap ni de connexion à un compte, qu'il soit VoltNav, OpenStreetMap ou autre.

## 7. Pourquoi et sur quelle base

| Traitement | Finalité | Base légale (RGPD, art. 6) |
|---|---|---|
| Position et données locales | Faire fonctionner la carte, le guidage et les estimations que vous demandez | Exécution du service que vous utilisez (art. 6.1.b) ; ces données ne quittent pas votre téléphone |
| Zone météo envoyée à MET Norway | Améliorer l'estimation de la batterie à l'arrivée | Intérêt légitime d'Hexoria à fournir des estimations fiables (art. 6.1.f) ; vous pouvez vous y opposer à tout moment en coupant « Météo en ligne ». <mark data-validate>Base légale proposée, à confirmer par Hexoria.</mark> |
| Adresse IP reçue par les serveurs contactés | Acheminer la demande | Intérêt légitime (art. 6.1.f) ; chaque service est responsable de ses propres journaux |
| Télémétrie de test (testeurs seulement) | Mesurer la précision des estimations et corriger des défauts | Consentement (art. 6.1.a), retirable à tout moment |

Aucune décision automatisée produisant des effets juridiques à votre égard n'est prise. Aucune donnée n'est vendue ni utilisée à des fins publicitaires.

## 8. Plantages, diagnostics et partages volontaires

En cas de plantage, l'application enregistre un rapport technique dans son stockage privé (30 fichiers au plus, les plus anciens supprimés). Rien n'est envoyé automatiquement dans la version Google Play : aucun service de collecte de plantages n'y est intégré.

Vous pouvez partager vous-même ces rapports, un retour de trajet, votre position, un lieu, une trace ou un journal OBD2. Un lieu partagé contient ses coordonnées, un lien openstreetmap.org et un lien « geo: », visibles par les destinataires. Le partage passe par le menu de partage d'Android, vers l'application et le destinataire que vous choisissez. Ce que devient alors le fichier dépend de ce destinataire. Si vous envoyez un rapport à Hexoria, il sert uniquement à corriger le défaut et il est supprimé <mark data-validate>dans un délai à fixer par Hexoria (proposition : 12 mois au plus, ou dès que le défaut est corrigé)</mark>.

## 9. Sauvegarde Android

Si la sauvegarde Android est activée sur votre téléphone, Mes lieux et une partie des réglages peuvent être copiés dans la sauvegarde de votre compte Google et restaurés sur un nouveau téléphone. Cette sauvegarde est gérée par Google pour votre compte ; Hexoria n'y a pas accès. Vous pouvez la désactiver dans les réglages Android.

## 10. Le site web VoltNav

Le site est statique. Il ne dépose aucun cookie, n'utilise aucun traceur ni outil de mesure d'audience, ne contient aucun formulaire et ne charge aucun service tiers (les polices sont hébergées sur le site).

Comme tout serveur web, le serveur qui héberge le site enregistre des journaux techniques : adresse IP, date et heure, page demandée, navigateur. Ils servent à la sécurité et au bon fonctionnement du site, sur la base de l'intérêt légitime d'Hexoria (art. 6.1.f). Ils sont conservés <mark data-validate>durée à confirmer par Hexoria (configuration du serveur Caddy ; proposition : 30 jours au plus)</mark>, puis supprimés. Le serveur est hébergé par IONOS <mark data-validate>(entité contractante à confirmer : IONOS SE en Allemagne ou IONOS Cloud S.L.U. en Espagne ; centre de données en Espagne d'après Hexoria)</mark>.

## 11. Télémétrie de test (testeurs volontaires seulement)

Pendant la phase de test privé, Hexoria utilise un outil privé de télémétrie pour mesurer la précision des estimations et corriger les défauts. Il obéit aux règles suivantes :

- il n'existe que dans les versions de test destinées aux testeurs, **jamais dans la version distribuée par Google Play** : l'écran et le code d'envoi sont absents des versions publiques, ce que vérifie un contrôle automatique à chaque compilation ;
- il est éteint par défaut ; un testeur l'active lui-même après un écran de consentement, avec un jeton individuel, et peut l'éteindre à tout moment ;
- il transmet des mesures de trajet (niveaux de batterie prévus et constatés, consommation, météo utilisée, liaison OBD2, performances, plantages si le testeur l'accepte séparément) et des positions arrondies à 0,01° (environ 1 km), sauf autorisation précise donnée à part ;
- il ne transmet jamais le nom, les lieux enregistrés, les recherches, les adresses, les identifiants Bluetooth ni le numéro d'identification du véhicule ;
- les données sont envoyées au serveur d'Hexoria (volt.hexoria.fr), protégées par jetons, et supprimées automatiquement après 30 jours ; le testeur peut les supprimer depuis l'application à tout moment.

## 12. Durées de conservation

| Données | Durée |
|---|---|
| Données gardées sur le téléphone | Jusqu'à ce que vous les effaciez ou désinstalliez l'application. Le cache météo efface les prévisions passées de plus de 6 heures. |
| Données transmises aux services tiers (section 6) | Selon la politique de chacun de ces services ; Hexoria ne les reçoit pas. |
| Journaux du serveur du site web | <mark data-validate>À confirmer (proposition : 30 jours au plus).</mark> |
| Télémétrie de test | 30 jours, ou moins si le testeur les supprime. |
| Échanges avec Hexoria (messages, rapports envoyés) | <mark data-validate>À fixer par Hexoria.</mark> |

## 13. Destinataires et transferts hors de l'Union européenne

Hexoria ne transmet vos données à personne. Les destinataires de la section 6 sont contactés directement par votre téléphone, chacun agissant comme responsable de ses propres traitements.

- MET Norway est en Norvège, pays de l'Espace économique européen auquel le RGPD s'applique.
- transport.data.gouv.fr et Bison Futé sont des services de l'État français.
- GitHub et Hugging Face, contactés seulement si vous téléchargez la voix VoltNav Natural, ont leurs serveurs aux États-Unis. Le seul élément qu'ils reçoivent est l'adresse IP, au moment d'un téléchargement que vous déclenchez. GitHub, Inc. est certifiée au cadre de protection des données UE–États-Unis (Data Privacy Framework). Hugging Face a son établissement européen en France (Hugging Face SAS, Paris) et ne mentionne pas ce cadre dans sa politique. <mark data-validate>À relire par Hexoria : vérifier la certification de GitHub sur dataprivacyframework.gov au moment de la publication ; pour Hugging Face, envisager d'héberger les fichiers de la voix ailleurs (par exemple sur le serveur du site) pour supprimer ce transfert.</mark>
- <mark data-validate>À vérifier : localisation des serveurs d'Organic Maps (le code cite des serveurs aux Pays-Bas et au Royaume-Uni ; le Royaume-Uni bénéficie d'une décision d'adéquation de la Commission européenne).</mark>

## 14. Vos droits

Selon le RGPD, vous disposez d'un droit d'accès, de rectification, d'effacement, d'opposition, de limitation du traitement et de portabilité, et du droit de retirer votre consentement à tout moment quand il est la base du traitement.

Comme Hexoria ne détient pas de données sur les utilisateurs de l'application publique, la plupart de ces droits s'exercent directement sur votre téléphone : effacer vos lieux, vos véhicules ou les données de l'application, exporter vos lieux, désactiver une fonction. Pour les données gardées par un service tiers (section 6), adressez-vous à ce service.

Pour toute demande à Hexoria : contact (arobase) voltnav.hexoria.fr (adresse proposée, voir section 1) ou par courrier à l'adresse de la section 1. Une réponse vous sera donnée dans un délai d'un mois.

Si vous estimez que vos droits ne sont pas respectés, vous pouvez adresser une réclamation à la CNIL : [www.cnil.fr/plaintes](https://www.cnil.fr/fr/plaintes).

## 15. Sécurité

Toutes les connexions de l'application se font en HTTPS : la configuration réseau refuse les connexions non chiffrées. Un fond satellite que vous ajoutez vous-même doit lui aussi utiliser une adresse https://. Les données locales sont dans le stockage privé de l'application, protégé par Android. Il n'y a ni publicité, ni traceur, ni revente de données.

## 16. Mineurs

VoltNav est une application d'aide à la conduite automobile. Elle ne s'adresse pas aux enfants et ne collecte sciemment aucune donnée les concernant.

## 17. Modifications

Cette politique sera mise à jour quand l'application ou ses services changent. La date de mise à jour figure en haut de la page. En cas de changement important, une information sera donnée dans l'application ou sur ce site.

Dernière mise à jour : 18 décembre 2026.
