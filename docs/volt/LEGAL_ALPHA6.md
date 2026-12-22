# Version juridique Alpha 6 : matrice des engagements

Demande de Guillaume du 22/12 (19h25 Paris). Les textes juridiques Alpha 6 (politique, CGU, page de suppression, déclarations Google Play et App Store) n'affirment rien qui ne soit **implémenté et vérifié** dans l'app ET sur le serveur.
- Brouillons Alpha 6 : `website/docs/legal-alpha6/`. Ils sont hors build et ne sont pas publiés.
- Textes en ligne : `website/src/content/legal/`. Ils décrivent l'existant et ne changent qu'avec l'accord de Guillaume.
- Contact unique : contact@hexoria.fr, pour toute demande, y compris RGPD et suppression.
- Vocabulaire : les données liées à un pseudo ou à un identifiant sont **pseudonymisées**. Ne jamais écrire « anonyme ».

Statuts : `prévu` (décidé, pas codé), `codé` (dans une branche, avec des tests), `déployé` (en production), `vérifié` (constaté en production ou sur l'APK réelle, avec une preuve).

## 1. Identité et profil

| Engagement | Fil | App | Serveur | Statut | Preuve |
|---|---|---|---|---|---|
| VoltNav reste utilisable sans compte | Application | | | prévu | |
| Le pseudo est unique et modifiable. Il ne sert jamais de clé ni d'authentification | Testeurs | | | prévu | |
| L'e-mail est facultatif. Ses limites de récupération sont décrites | Testeurs | | | prévu | |
| Identifiants : user_id, installation_id, vehicle_id, trip_id, session_id (où, qui, durée) | Testeurs | | | prévu | |
| Créer un profil n'active jamais la télémétrie | Testeurs / Application | | | prévu | |
| L'immatriculation n'est pas gardée après l'identification (service tiers éventuel nommé) | Application | | | prévu | |

## 2. Télémétrie et programme de testeurs

| Engagement | Fil | App | Serveur | Statut | Preuve |
|---|---|---|---|---|---|
| Statuts : standard / testeur consentant / testeur ayant désactivé la télémétrie, sans lien avec le canal d'installation | Testeurs | | | codé (PR 77) | |
| Entrée sur invitation seulement | Testeurs | | | codé (PR 77) | |
| 4 niveaux éteints par défaut : stabilité, navigation, énergie, traces | Testeurs | | | codé (PR 77) | |
| Position envoyée seulement avec « Traces », précise, mais avec les 500 m de début et de fin masqués, ainsi que Domicile/Travail | Testeurs | | | codé (PR 77) | |
| Plantages envoyés seulement avec « Stabilité » | Testeurs | | | codé (PR 77) | |
| Mises à jour privées coupées pour les installations Google Play | Application | | | codé (contrôle Gradle) | |

## 3. Les trois suppressions (à bien distinguer)

| Action | Chemin dans l'app | Effet serveur | Hors app | Statut |
|---|---|---|---|---|
| Désactiver la télémétrie | Programme de testeurs | Arrêt ; effacement sous 30 j, ou tout de suite au choix | contact@hexoria.fr | codé (PR 77) |
| Quitter le programme de testeurs | Réglages > Programme de testeurs > « Quitter le test et tout effacer » | Testeur, téléphones, télémétrie et signalements effacés ; l'usage normal reste | contact@hexoria.fr | codé (PR 77) |
| Supprimer le compte (profil) | à définir | à définir | contact@hexoria.fr, /suppression-donnees | prévu |

## 4. Conservation et purge effective

| Donnée | Durée annoncée | Mécanisme | Statut |
|---|---|---|---|
| Événements et plantages de télémétrie | 30 j après réception | purge horaire (store.py) | déployé ; durée réelle à relever |
| Accès retiré | effacé après 30 j | PR 77 | codé |
| Accès inactif | 12 mois | PR 77 | codé |
| Sauvegardes | 14 j | backup.sh | codé ; instantanés IONOS à relever |
| Liste de suppressions (identifiants aléatoires et date) | 60 j, rejouée au démarrage | PR 77 | codé |
| Copies backup-pre-crash-reports-20261218 | à supprimer | VPS | à faire (fil Application) |
| Journaux Docker | limite à poser | compose | à faire |
| Erreurs Caddy | ~30 j (roll keep 720h) | Caddyfile.prod | relevé du 20/12, à confirmer |
| Effacement définitif SQLite (secure_delete) | — | store.py télémétrie | à faire |

## 5. Déclarations des boutiques

- Google Play, sécurité des données : CSV et réponses dans `docs/volt/GOOGLE_PLAY_DATA_SAFETY.md` (fil testeurs). L'inscription est déclarée comme compte, méthode « Autre ». URL de suppression : https://volt.hexoria.fr/suppression-donnees. Permission RECORD_AUDIO (PR 79) à déclarer.
- App Store, étiquettes de confidentialité : à rédiger avec le fil iPhone, sur la même matrice.

## 6. Flux réseau réels

Attendus du fil Application : la liste par variante et une capture réseau réelle de l'APK Alpha 6.
Déjà décidé : les cartes se téléchargent sans compte, sans invitation et sans télémétrie ; le serveur ne voit que l'adresse IP, pour la limite de débit.
