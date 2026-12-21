# Accès automobiles appris par les trajets des utilisateurs volontaires : faisabilité (21/12/2026)

Arbitrages de Guillaume du 21/12, §6 : **étude seulement, sans implémentation ni collecte**. Rien n'est codé,
aucune donnée n'est demandée ni envoyée. Tous les chiffres ci-dessous sont des **estimations** sauf mention
contraire.

## 1. Ce que l'on chercherait à apprendre

À l'arrivée près d'une destination, l'application sait (en local, sur le téléphone) :
- la destination prévue (lieu Places, son pin, ses accès candidats q3h) ;
- la trace des dernières centaines de mètres : où le véhicule a quitté la voie publique, s'il s'est garé, où ;
- éventuellement, la réponse de l'utilisateur à une question facultative à l'arrêt (« Était-ce la bonne entrée ? »).

On en tire un **point d'entrée effectif** : la position où la trace quitte le réseau public pour une voie de
service ou un parking, avec le sens d'arrivée. C'est exactement ce que la vérité terrain des corpus C1-C7
relève à la main sur orthophoto.

## 2. Trois niveaux, du plus simple au plus engageant

| Niveau | Contenu | Données qui quittent le téléphone | Bénéfice |
|---|---|---|---|
| 1. Local seul | l'application retient, pour ce lieu, l'entrée réellement prise et la propose la fois suivante | aucune | immédiat pour l'utilisateur qui revient (domicile, travail, borne habituelle) |
| 2. Confirmation locale | après plusieurs passages concordants, ou confirmation à l'arrêt, l'entrée passe « confirmée » localement | aucune | réduit les faux apprentissages (parking d'en face, arrêt pour autre chose) |
| 3. Agrégation volontaire | envoi opt-in, anonymisé, d'une observation « lieu → entrée » ; agrégation serveur ; publication dans un pack après seuil | une observation minimale par arrivée, sur accord explicite | améliore les accès pour tous ; la seule voie qui couvre les commerces que l'équipe ne relèvera jamais |

Le niveau 1 ne pose aucune question de vie privée ni de licence et n'a besoin d'aucun serveur ; c'est le point de
départ recommandé.

## 3. Protection contre les contributions incorrectes (niveau 3)

- Une observation n'est retenue que si : la destination était ce lieu, l'arrêt a duré plus de quelques minutes,
  la trace quitte la voie publique à moins d'environ 150 m du lieu, et la précision GPS est correcte.
- Agrégation par regroupement des points d'entrée ; une entrée n'est publiée qu'avec **plusieurs contributeurs
  distincts** (seuil à fixer, par exemple 3) et sur au moins deux jours différents.
- Les observations d'un même contributeur pour un même lieu comptent pour une.
- Une entrée apprise reste une famille de confiance à part (`learned`), calibrée comme les autres sur les corpus
  de développement, et n'est jamais préférée au pin sous le seuil de l'étude.
- Révision : une entrée non confirmée depuis longtemps perd sa confiance (fermetures, travaux).

## 4. Confidentialité, minimisation, consentement

- Niveaux 1-2 : tout reste sur le téléphone, effaçable avec les données de l'application.
- Niveau 3 : opt-in explicite, séparé de la télémétrie de test existante (qui reste intouchable). On n'envoie
  **ni trace, ni heure précise, ni identifiant d'appareil durable** : seulement `sid` du lieu, point d'entrée
  arrondi (environ 5 m), sens, date arrondie à la semaine, et un jeton de contributeur tournant, pour le seul
  dédoublonnage.
- **Domicile, travail et lieux privés** (favoris personnels, adresses BAN sans établissement) : jamais envoyés.
  Seuls les établissements recevant du public (lieux Places avec catégorie commerciale, bornes IRVE publiques)
  sont éligibles. Cela règle la distinction « accès privé personnel / accès public ».
- Mise à jour de la déclaration Google Play « Data safety » et de la politique de confidentialité avant toute
  collecte (voir AUDIT_CONFIDENTIALITE_PLAY.md). Aucune conclusion juridique automatique : avis à obtenir.

## 5. Licence

Une observation d'utilisateur n'est pas dérivée d'OSM ; une entrée apprise peut donc aller dans le cœur, sous la
licence choisie par Guillaume pour les contributions (conditions d'utilisation à rédiger, cession ou licence
explicite à l'opt-in). Si l'on « accroche » l'entrée apprise à une voie OSM, la partie accrochée va dans la couche
ODbL, comme aujourd'hui.

## 6. Coûts estimés

| Poste | Estimation |
|---|---|
| Stockage local (niveaux 1-2) | quelques dizaines d'octets par lieu visité ; négligeable |
| Envoi (niveau 3) | une requête de moins de 200 octets par arrivée retenue |
| Stockage serveur | 1 million d'observations ≈ 100 Mo bruts ; table publiée ≤ 5 entrées par lieu sur ~2,3 M lieux France, quelques dizaines de Mo au plus |
| Calcul | regroupement mensuel, quelques minutes ; publication = un pack places supplémentaire ou une colonne `src=learned` dans `lot_access` |
| Serveur | le VPS existant suffirait ; **aucun déploiement sans l'accord de Guillaume** |
| Développement | détection d'entrée sur la trace locale (Kotlin, `libs/ev`, testable sur JVM) + écran de confirmation facultatif + agrégateur ; ordre de grandeur de quelques jours pour le niveau 1, davantage pour le niveau 3 |

## 7. Couverture potentielle

Elle dépend entièrement du nombre d'utilisateurs volontaires et de leurs trajets. Avec un cercle de test (une
poignée de conducteurs), le niveau 3 ne couvrirait que leurs lieux habituels ; le gain général n'apparaît qu'à
partir de milliers d'utilisateurs. D'où la recommandation : niveau 1 d'abord (utile dès un utilisateur), niveau 3
seulement quand une diffusion plus large existe.

## 8. Autres données ouvertes à évaluer

Jeux municipaux de stationnement (Nantes, La Rochelle, Saint-Étienne, Metz, Beauvais…) et exploitants (Saemes)
repérés sur data.gouv.fr ; non évalués : le serveur de fichiers `static.data.gouv.fr` reste injoignable depuis le
cloud (dernier essai 21/12 après-midi). La base nationale des lieux de stationnement, elle, est écartée comme
source prioritaire (0/135 sites C6, ACCESS_SOURCES.md).

## 9. Recommandation

1. Après l'Alpha 5 : prototype du **niveau 1** (apprentissage local, sans envoi), mesuré sur les trajets réels de
   Guillaume, comparé au pin et aux accès q3h.
2. Le niveau 3 est une décision structurante (collecte, serveur, licence des contributions) : à présenter à
   Guillaume avec ses conditions avant tout développement.
