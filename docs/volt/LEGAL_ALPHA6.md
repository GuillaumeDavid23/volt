# Version juridique Alpha 6 : matrice des engagements

Demande de Guillaume du 22/12 (19h25 Paris). Les textes juridiques Alpha 6 (politique, CGU, page de suppression, déclarations Google Play et App Store) n'affirment rien qui ne soit **implémenté et vérifié** dans l'app ET sur le serveur.
- Textes Alpha 6 : intégrés dans `website/src/content/legal/` (22/12, pas en ligne). `npm run check:release` bloque la mise en ligne tant qu’il reste un brouillon ou un passage à vérifier.
- Textes en ligne : `website/src/content/legal/`. Ils décrivent l'existant et ne changent qu'avec l'accord de Guillaume.
- Contact unique : contact@hexoria.fr, pour toute demande, y compris RGPD et suppression.
- Vocabulaire : les données liées à un pseudo ou à un identifiant sont **pseudonymisées**. Ne jamais écrire « anonyme ».

Textes : `website/src/content/legal/{confidentialite,cgu,suppression-donnees}.md`. Chaque passage non vérifié est surligné (`<mark data-validate>`). Sources : `docs/volt/IDENTITY.md` et `docs/volt/GOOGLE_PLAY_DATA_SAFETY.md` (branche 6xsel4, 74231e66), `docs/volt/ANDROID_VITALS.md` §5.

Statuts : `prévu` (décidé, pas codé), `codé` (dans une branche, avec des tests), `déployé` (en production), `vérifié` (constaté en production ou sur l'APK réelle, avec une preuve).

## 1. Identité et profil

| Engagement | Fil | App | Serveur | Statut | Preuve |
|---|---|---|---|---|---|
| VoltNav reste utilisable sans compte | Application | | | codé (IDENTITY §1) | |
| Le pseudo est unique et modifiable. Il ne sert jamais de clé ni d'authentification | Testeurs | | testers/server.py | codé, non déployé | |
| L'e-mail est facultatif et ne sert pas à la récupération. Clé par téléphone, code de 20 caractères, profil perdu sans les deux | Testeurs | | | codé, non déployé | |
| Identifiants : user_id, installation_id, vehicle_id, trip_id, session_id (où, qui, durée) | Testeurs | | | prévu | |
| Créer un profil n'active jamais la télémétrie (me/telemetry appelé seulement après le consentement) | Testeurs / Application | | | codé côté serveur ; écrans à faire | |
| L'immatriculation n'est pas gardée ; aucun service tiers (PLATE_LOOKUP.md, pas d'API en Alpha 6) | Énergie | | | décidé | |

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
| Supprimer la télémétrie | Programme de testeurs > « Supprimer seulement ma télémétrie » ; Confidentialité > « Télémétrie seule » | DELETE me/telemetry | contact@hexoria.fr (profil) | codé app + serveur, non essayé sur téléphone |
| Arrêter un niveau (pas une suppression) | Programme de testeurs | arrêt ; effacement sous 30 j ou immédiat | — | codé |
| Quitter le programme de testeurs | Programme de testeurs > « Quitter le programme de testeurs » (avec pseudo) ; sans pseudo « Quitter le test et tout effacer » = tout | DELETE me/programme | contact@hexoria.fr (profil) | codé app + serveur, non essayé sur téléphone |
| Supprimer le compte (profil) | Programme de testeurs > « Supprimer mon profil et toutes mes données » ; Confidentialité > « Tout supprimer » | DELETE me | contact@hexoria.fr + e-mail du profil ou code de récupération (pseudo seul refusé) | codé app + serveur, non essayé sur téléphone |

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

- Google Play, sécurité des données : CSV et réponses dans `docs/volt/GOOGLE_PLAY_DATA_SAFETY.md` (fil testeurs). L'inscription est déclarée comme compte, méthode « Autre ». URL de suppression : https://volt.hexoria.fr/suppression-donnees. RECORD_AUDIO : absente du bundle Google Play (debug seulement), rien à déclarer.
- App Store, étiquettes de confidentialité : à rédiger avec le fil iPhone, sur la même matrice.

## 6. Flux réseau réels

Attendus du fil Application : la liste par variante et une capture réseau réelle de l'APK Alpha 6.
Fil Application (gm7j0x c078f312) : plus aucun serveur Organic Maps (c9ec27da) ; nouveaux flux vers volt.hexoria.fr seulement : traffic/traffic-FR.json + fichier nommé (5 min en guidage, si trafic allumé), packs/fuel/fuel-prices-FR.json (≤ 1/h, véhicule à carburant). Aucune position, destination ni identifiant ; Authorization du testeur sur la version privée seulement. Capture réseau par variante : campagne commune. Relevé de production : audit_retention.sh prêt, demande root = accord de Guillaume.
Déjà décidé : les cartes se téléchargent sans compte, sans invitation et sans télémétrie ; le serveur ne voit que l'adresse IP, pour la limite de débit.

## 7. Décisions de Guillaume (22/12, 21h23 Paris)

- Âge minimal de 15 ans pour le profil ; navigation sans compte pour tous.
- Télémétrie facultative, avec un consentement distinct des CGU.
- Suspension possible pour fraude, abus des API, attaque ou violation grave des CGU. Elle ne coupe ni la navigation hors ligne ni les droits RGPD, et elle prévoit une notification et une contestation. **À implémenter et vérifier** : notification dans l'app et le serveur, et maintien de la suppression des données pour un profil suspendu.
- Les trois actions restent distinctes.
- Publication seulement quand les fonctions sont opérationnelles et vérifiées côté serveur et app.
- Toujours ouvert : le service d'identification par immatriculation (aucun en Alpha 6) et la fiche par testeur (consentement v2, a9892810).

- Volontaire sans profil : suppression depuis l'app seulement (clé du téléphone) ; par e-mail impossible à relier ; mesures 30 j, accès 365 j sans usage (IDENTITY §6).
- S'inscrire ou rejoindre n'ouvre aucun droit d'envoi : demandé au premier niveau choisi.

## 8. Version distribuée vs profil (22/12, 22h30 Paris)

Revue indépendante (fil testeurs) : aucun écran Android ne crée encore de profil à pseudo. Les textes publiés décrivent donc **l'inscription au programme de testeurs** (nom, e-mail facultatif). Sans profil, il y a **deux** gestes : supprimer la télémétrie, et quitter le programme en effaçant tout. Les textes avec le profil et les trois gestes sont gardés dans `website/docs/legal-next/`. Il faut le signaler à Guillaume, qui a demandé trois gestes distincts : le troisième n'existera qu'avec le profil.
Autres corrections : journal OBD2 éteint par défaut (cfb50adb) ; traces sans vitesse ni altitude (PR 93), avec une limite si « Énergie » est aussi choisi ; licence Bison Futé B/C dans les CGU.

## 9. Bascule vers les textes avec profil (23/12)

Le fil Application confirme que « Mon profil » est dans la 2e APK : les textes à trois gestes de `website/docs/legal-next/` sont repris dans `src/content/legal/`, avec les corrections faites depuis (journal OBD2, traces, journaux Docker). Le partage de mesures sans inscription n'existe pas dans cette APK (aucun écran n'appelle `volunteer`). Guillaume a validé les textes sous réserve des preuves (23/12) : un passage non prouvé est réécrit ou retiré, jamais publié tel quel.
