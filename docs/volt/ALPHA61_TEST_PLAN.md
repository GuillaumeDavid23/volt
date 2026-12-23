# Alpha 6.1 : plan d'essais (23/12/2026)

Chaque étape doit réussir avant la suivante. Un résultat s'écrit avec le commit, l'appareil et la date. Un rendu
Robolectric ne valide jamais un comportement sur téléphone.

## 1. Étapes

| Étape | Où | Quoi |
|---|---|---|
| E1 | nuage | tests JVM, ktlint, detekt, rendus jour, nuit, paysage et texte à 200 % |
| E2 | nuage ou PC | tests C++ des bibliothèques modifiées, bancs de recherche gelés |
| E3 | émulateur du PC | scénarios S1 à S10 sur une seule APK |
| E4 | DHU | tout ce qui touche la carte commune ou Android Auto |
| E5 | S26 de Guillaume | S1 à S10, mesures de recherche et d'images |
| E6 | voiture arrêtée, puis en roulant | S5 à S8, passager aux commandes pour observer |

Le trajet réel ne s'écrit jamais ici : ni lieu, ni jour, ni heure. Les traces restent dans l'espace privé.

## 2. Scénarios

| N° | Scénario | Réussi si |
|---|---|---|
| S1 | **Première ouverture.** App neuve, sans compte, « Plus tard » partout | carte en 3 appuis ; aucune demande d'autorisation ; aucun échange réseau avec le service testeurs |
| S1b | Même chose avec un véhicule, puis « Trouver mes cartes » accepté, puis refusé | tailles affichées avant téléchargement ; refus : liste des régions |
| S1c | App tuée à chaque écran, retour système, rotation | reprise au même écran |
| S1d | Une seule carte belge déjà installée, téléphone en France, position autorisée | l'étape des cartes s'affiche |
| S1e | Premier téléchargement coupé (réseau, puis app tuée), assistant terminé | la carte s'ouvre ; « Vos cartes, À terminer » sur l'accueil ; reprise sans tout reprendre |
| S1f | Une carte déjà installée, position refusée ou inconnue | l'étape des cartes s'affiche, dit que ces cartes ne couvrent peut-être pas l'endroit, et « Continuer » suffit |
| S1g | Cartes reçues, recherche détaillée bloquée (réseau, Wi-Fi, espace) | « Vos cartes, Recherche à compléter » sur l'accueil ; disparaît une fois reçue |
| S2 | **Inscription.** Lien, QR code, puis code saisi | pseudonyme facultatif ; partages éteints ; retour au premier démarrage ; retrait et suppression vérifiés côté serveur |
| S2b | Code faux, service fermé, sans réseau | message compréhensible, code gardé, app utilisable ; aucun appel au service avant l'appui |
| S3 | **Recherche.** Ville, adresse, commerce, borne, faute de frappe, trois lettres | bon résultat dans les 5 premiers ; liste en haut ; aucune ligne qui bouge sous le doigt |
| S4 | **Itinéraire.** Court, long avec recharges, sans solution | trajet entier visible panneau ouvert ; comparaison comprise en une lecture |
| S5 | **Navigation.** Rond-point, sortie, écart volontaire | carte stable ; prochaine action lisible ; recalcul sans bruit inutile |
| S6 | **Reprise.** App tuée en route, téléphone redémarré, premier GPS tardif | un appui pour repartir de la position actuelle |
| S6b | **A → B.** Reprise demandée pour A, puis destination B choisie avant le premier GPS | seul B démarre ; A ne revient pas à sa place |
| S6c | **Départ de borne avant la reprise.** App tuée pendant la charge, voiture repartie avant la réouverture | trajet repris depuis la position actuelle, avec le niveau d'après la charge et son origine |
| S7 | **Énergie.** Avec et sans OBD2, niveau saisi, niveau ancien | origine toujours écrite ; orange seulement si le niveau est à vérifier ; écart d'arrivée noté |
| S8 | **Android Auto.** Recherche, dictée, départ, arrêt, téléphone verrouillé | aucun blocage ; mêmes chiffres que sur le téléphone |
| S9 | **Hors ligne.** Mode avion sur cartes téléchargées, coupure pendant un téléchargement, stockage plein | recherche et guidage disponibles ; reprise ; message clair |
| S10 | **Mise à jour.** Alpha 5 vers 6.1, puis Alpha 6 vers 6.1 | garage, lieux, cartes, OBD2 et choix de partage gardés ; premier démarrage limité au choix encore utile |

## 3. Mesures

| Mesure | Comment | Noté |
|---|---|---|
| Recherche | temps entre la dernière lettre et le premier résultat, puis la liste stable, puis l'ouverture de la fiche | p50, p95, corpus et appareil |
| Pertinence | corpus gelés, plus un corpus nouveau tiré au sort et ouvert une seule fois | 1er et 5 premiers |
| Carte | `tools/volt/perf/map_frames.py`, à éprouver d'abord sur émulateur | p50, p95, p99, part d'images au-delà de 16,7 ms, temps en palier dégradé, sauts vus pendant 30 min |
| Chaleur et batterie | 30 min de guidage, écran allumé | température, pourcentage par heure |
| Premier démarrage | temps jusqu'à la carte, puis temps jusqu'à « prêt hors ligne », séparément | deux durées, réseau et taille |
| Démarrage | à froid, app déjà installée | p50 et p95 sur 10 lancements |

Une mesure d'ordinateur ou de simulateur porte toujours ce nom. Elle ne remplace pas la mesure sur S26.

## 4. État au 23/12

| Élément | E1 | E2 | E3 | E4 | E5 | E6 |
|---|---|---|---|---|---|---|
| Premier démarrage en trois écrans | fait | sans objet | à faire | sans objet | à faire | sans objet |
| Écran véhicule, couleur du niveau | fait | sans objet | à faire | à faire | à faire | à faire |
| Lots 2 à 8 | — | — | — | — | — | — |

## 5. Protocole émulateur du lot 1

À passer après la campagne de l'Alpha 6, sur une APK debug x86_64 :

1. `adb shell pm clear fr.hexoria.volt.debug`, ouvrir l'app : écran Bienvenue, aucune fenêtre système.
2. Continuer sans compte, Plus tard, Plus tard : la carte s'ouvre, sans question sur la position.
3. Toucher le bouton de position : Android pose la question.
4. Effacer les données, recommencer, Trouver mes cartes, accepter : les cartes proches s'affichent avec leur taille.
5. Recommencer et refuser : la liste des régions s'ouvre.
6. Tuer l'app au deuxième écran, relancer : le deuxième écran revient.
7. Ouvrir un lien d'invitation, app neuve : l'inscription s'ouvre directement, puis véhicule et cartes, comme depuis l'accueil.
8. Installer par-dessus l'Alpha 6 avec un véhicule et des cartes : seul le choix sans compte ou testeur apparaît, une fois.
9. Répéter 1 et 2 en nuit, en paysage et avec un texte à 200 %.
