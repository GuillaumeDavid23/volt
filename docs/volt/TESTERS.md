# Programme de testeurs privés (Alpha 6)

Profils, identifiants et suppressions : [IDENTITY.md](IDENTITY.md).

Demandé par Guillaume le 22/12/2026. **État : prototype complet sur branche, rien de déployé, rien d'essayé sur un
téléphone, en voiture ou dans Android Auto, aucune invitation envoyée.** L'APK Alpha 5 en cours d'essai n'est pas
modifiée.

## 0. Ce que l'Alpha 6 change (22/12)

- **Les proches passent par le test interne de Google Play**, plus par une APK : [PLAY_INTERNAL_TEST_PREP.md](PLAY_INTERNAL_TEST_PREP.md).
  Variante `googlePlaytest`, identifiant `fr.hexoria.volt`, non débogable, mises à jour par Play. L'APK privée reste
  l'outil de développement de Guillaume. **K1 ne bloque donc plus les invitations.**
- **Rien d'obligatoire** : VoltNav s'ouvre aussi « sans invitation », et l'adresse e-mail est facultative ; seul un testeur choisit un pseudo, unique. Les cartes se
  téléchargeront sans invitation, sans compte et sans télémétrie (Guillaume, 22/12), une fois les licences validées.
  D'ici là, le serveur reste fermé.
- La page d'invitation distingue Android et iPhone. Le lien TestFlight reste vide tant qu'il n'existe pas : la page le
  dit et n'invente pas de lien.
- Une version défectueuse est signalée dans l'application ; Play, et lui seul, arrête sa distribution.

## 1. En bref

Un testeur reçoit un lien, un QR code ou un code de 12 caractères. Il installe VoltNav depuis Google Play, donne un
pseudo que personne d'autre n'a (obligatoire, 25/12), choisit ce qu'il partage (rien par défaut), puis conduit. Aucun mot de passe. Chaque téléphone a son propre accès, que
l'on peut couper seul.

| Brique | Choix | Pourquoi |
|---|---|---|
| Service `voltnav-testers` | Python standard + SQLite, conteneur séparé (`tools/volt/testers`) | Mêmes outils que la télémétrie, aucune dépendance, aucun abonnement |
| Télémétrie | Service existant, base séparée, niveaux imposés aussi par le serveur | Le service des testeurs connaît les personnes, jamais les trajets ; la télémétrie connaît des mesures, jamais un nom |
| Mises à jour | Google Play pour les proches ; pour le canal privé, manifeste signé existant ([UPDATES.md](UPDATES.md)) | Le serveur peut seulement **retenir** une version ; seule la signature faite sur le PC l'autorise |
| Accès aux fichiers | `forward_auth` de Caddy à la place du mot de passe commun | L'application envoie déjà le même en-tête, rien à changer pour elle |
| Application | Écran « Programme de testeurs », `googlePlaytest` et debug | `googleRelease` n'en contiennent aucun composant (contrôle `volt-public-apk-check.gradle`) |
| Site | `/testeurs` (publique), `/invitation`, `/testeurs-confidentialite` | Pages statiques du site existant |

```
Invitation#CODE ──► page /invitation ──► Google Play (ou APK privée, billet valable 1 h)
                         │
Application ── code ──► voltnav-testers ── crée un appareil ──► voltnav-telemetry
     │                      ▲    │ forward_auth
     │                      │    ▼
     ├── /updates /maps /packs (Caddy)
     ├── signalements ──────┘
     └── mesures choisies ─────────────────────────────────────► voltnav-telemetry
```

## 2. Invitation et inscription

- Code de 12 caractères (60 bits) sans lettres ambiguës. Le serveur n'en garde qu'une empreinte : il s'affiche une fois.
- **Cartes proposées** : le lien peut finir par des numéros de département, `…/invitation#CODE.80.62`, cinq au plus. Ils
  s'écrivent dans le formulaire d'invitation du back-office, qui ne les envoie pas au serveur : le lien seul les porte.
  La page d'invitation les passe à l'application avec le code. Le testeur retrouve ces cartes cochées dans « Cartes
  autour de vous », même sans donner sa position ; rien ne se télécharge avant son appui. Le code tapé à la main ne les
  porte pas. À l'ouverture d'un tel lien, une application ou une page d'avant le 25/12 ne reconnaît pas le code : la
  page d'invitation du site doit donc être à jour avant le premier lien de ce type.
- Le code est après le `#` du lien : le navigateur ne l'envoie pas en ouvrant la page, il n'est dans aucun journal.
- **Une invitation personnelle ouvre un seul premier téléphone**, quoi qu'on demande au serveur ; celles créées avant le 24/12
  sont ramenées à une place au démarrage. Un lien transmis ou ouvert par quelqu'un d'autre ne mène donc jamais au profil de la
  première personne. Une invitation de groupe a plusieurs places : chacune crée un profil différent.
- Réglables : durée (1 à 365 jours, 30 par défaut), groupe, canal. Une invitation se révoque sans couper les téléphones déjà
  inscrits. Le libellé, souvent un prénom, reste dans le back-office : la page d'invitation ne le reçoit pas.
- **Lien ouvert alors que VoltNav est fermé** : l'écran de démarrage charge les cartes, puis rend la main à l'inscription avec
  le lien et le code (`waitsBehindSplash`). Avant le 23/12 au soir, il ouvrait la carte et l'invitation était perdue.
- **Lien perdu pendant l'installation** : c'est le cas normal, l'application ne reçoit pas le lien de la page. La page garde donc trois chemins : le bouton « Ouvrir VoltNav », rouvrir le lien, ou recopier le code.
- Réponse perdue : la même installation redemande avec le même code, sans rien consommer. Après une désinstallation, le code
  ne marche plus : code de récupération du profil, ou « Nouveau téléphone » dans le back-office. Changement de téléphone : l'ancien affiche un code
  valable 15 minutes, et son accès est coupé quand le nouveau s'en sert. Téléphone perdu : « Nouveau téléphone » dans le
  back-office, puis révocation de l'ancien.
- Trois téléphones au plus par testeur. Une inscription envoyée deux fois donne un seul accès.

## 3. Ce qui est partagé

Cinq choix, tous éteints au départ, modifiables à tout moment. La table unique est
`tools/volt/telemetry/consent_levels.json` ; un test vérifie que l'application applique la même.

| Niveau | Contenu | Jamais |
|---|---|---|
| Stabilité de l'application | plantages, blocages, fluidité, échecs de téléchargement, version, modèle | position |
| Qualité de la navigation | temps de calcul, recalculs, durée des recherches, rang du résultat choisi | mots tapés, destination |
| Énergie et batterie | batterie ou carburant (litres), prévus et réels, consommation, véhicule, altitude, vitesse, longueur des ralentissements annoncés sur l’itinéraire, OBD2 en lecture seule | latitude, longitude |
| Trajets gardés pour les essais (accord séparé, demande « Énergie ») | 12 mois : un résumé par trajet, véhicule, température, distance arrondie, batterie et énergie au fil du trajet, litres | lieu, date, nom |
| Traces détaillées (accord séparé) | positions pendant le guidage seulement | 500 premiers et derniers mètres, alentours de Domicile et Travail |

- L'autorisation de localisation d'Android sert à guider. Elle ne vaut jamais accord d'envoi, et l'écran le dit.
- Le masquage est fait **sur le téléphone** : la fin d'un trajet attend d'être sortie de la zone avant de partir.
- File locale bornée à 32 Mo, compressée, reprise au retour du réseau, sans doublon, « Wi-Fi seulement » en option.
- Quitter le programme coupe les partages choisis depuis l'entrée ; ceux d'avant continuent ([IDENTITY.md](IDENTITY.md) §6).
- Retrait d'un niveau : l'envoi s'arrête, ce qui attendait dans la file est effacé, et le testeur peut demander
  d'effacer aussi ce qui était déjà parti.
- Le serveur refuse lui-même ce qu'un appareil n'a pas choisi, même si une application défectueuse l'envoyait.
- Conservation : mesures 30 jours ; signalements 12 mois au plus ou jusqu'au départ du
  programme, captures 90 jours après clôture ; compte jusqu'à sa suppression.
- **Rien de ce qu'un testeur partage n'est publié**, même sans nom, position ni date : une courbe d'énergie peut confirmer un
  trajet que quelqu'un soupçonne déjà, et ce qui est publié ne s'efface plus. Aucun fichier de testeur dans ce dépôt, ses
  commits, ses PR ou ses journaux de CI.
- **Essais sur données réelles** : le niveau `corpus` garde côté télémétrie un extrait (`corpus.py`) dans une table à part.
  `GET /v1/corpus` ne s'ouvre qu'avec un jeton `tests` (`manage.py add-tests`), qui ne lit rien d'autre. L'extrait reste
  relié à l'accès du téléphone, dans la base seulement, pour être effacé : retrait du niveau, effacement de la
  télémétrie, suppression du compte, ou 12 mois. Un trajet n'est extrait que si l'accord existait avant son départ.
- **15 ans au moins** pour s'inscrire, créer un profil ou devenir volontaire : une case à cocher, vérifiée par le serveur
  (`age_required`). Aucune date de naissance ; seul le moment de la déclaration est gardé.
- « Obtenir mes données » produit un fichier ; « Quitter le test et tout effacer » efface les deux services.

## 4. Signalements

- En conduisant : un bouton « Marquer » dans les commandes du guidage, sans texte ni question. Au-dessus de 5 km/h, le
  formulaire est remplacé par ce seul bouton.
- À l'arrêt : neuf sujets et « Autre », un commentaire facultatif, une capture choisie par le testeur.
- **Accord explicite pour chaque signalement**, capture comprise (décision du 23/12) : une case jamais cochée d'avance, avec
  l'éditeur, le but et les durées. Sans elle rien ne part, et le serveur refuse (`consent_required`). Joindre une capture ou
  changer ce qui part décoche la case. Le serveur garde la version du texte accepté. Le retour après un trajet a son propre
  accord, éteint. « Mes signalements » > « Supprimer » retire l'accord et efface.
- « Ce qui sera envoyé » affiche exactement le contexte transmis. L'endroit et la destination sont à part, éteints.
- Après un trajet, la question « Comment s'est passé votre trajet ? » reste espacée (`TripPromptPolicy`) : jamais
  systématique, et refusable définitivement.
- Le testeur voit l'état de ses signalements et la version qui corrige.

Études : une **capture automatique** montrerait la carte et donc la position : seule la capture choisie est proposée.
Un **commentaire vocal** demanderait le micro, une transcription locale et une conservation d'enregistrements de voix :
non retenu pour cette version ; le clavier vocal du téléphone rend déjà le service, à l'arrêt.

## 5. Versions

Canal `play` (test interne Google Play) pour les proches : le back-office suit la version et la signale comme défectueuse,
Play la distribue et la suspend. Il ne se mélange jamais aux canaux privés : `dev` (développement), `alpha`, `beta`. Dans
ceux-ci : Une version enregistrée arrive **suspendue**. Le back-office
l'ouvre par groupes puis par pourcentage, la suspend ou la retire. Un téléphone qui l'a déjà téléchargée ne l'installera
pas si elle est retenue à sa prochaine synchronisation. Une version défectueuse se corrige par une version plus haute :
Android refuse de revenir en arrière. Vérification automatique, Wi-Fi par défaut, notes lisibles, confirmation Android,
jamais pendant un trajet : mécanisme de [UPDATES.md](UPDATES.md) §6.

### Conservation des données d'une version à l'autre

À exécuter sur le PC (émulateur) puis sur le S26 **avant** la première invitation, dans l'ordre K0 → pont → K1 :

| À créer avant la mise à jour | À vérifier après |
|---|---|
| 2 favoris, Domicile, Travail | présents, mêmes noms |
| 2 véhicules, l'un sélectionné, réserve modifiée | identiques |
| réglages changés (voix, thème, profil d'itinéraire) | identiques |
| 1 carte et 1 pack téléchargés | présents, pas de nouveau téléchargement |
| boîtier OBD2 mémorisé | reconnexion sans recherche |
| identifiant de mise à jour et télémétrie en clair (Alpha 5) | toujours valides, désormais chiffrés |
| 1 signalement et des mesures en attente hors réseau | envoyés une seule fois |

Fait à ce jour, en JVM : la reprise des secrets en clair ; l'inscription sur une installation neuve ; l'inscription sur
une ancienne Alpha (identifiant commun remplacé par l'accès du téléphone, cartes gardées, recherche détaillée reçue
sans autre geste). Le reste ne l'est pas, et rien de ce tableau n'a encore été vérifié sur un téléphone.

## 6. Back-office

`https://volt.hexoria.fr/testeurs/admin/` : vue d'ensemble, testeurs et invitations, signalements, versions, anomalies,
appareils (téléphone, version, véhicule), énergie par véhicule, missions, journal des actions. Une valeur de batterie est
toujours étiquetée **mesurée** (OBD2), **confirmée** (par le conducteur) ou **estimée** ; un trajet simulé ne compte pas. Il n'y a **aucune carte** ni aucun suivi d'une personne : les chiffres
de télémétrie n'arrivent que cumulés. Une comparaison de versions ne s'affiche qu'à partir d'un nombre minimal de
sessions ; en dessous, la page le dit. L'export technique ne contient ni nom, ni commentaire, ni position.

Connexion : mot de passe de 14 caractères au moins (scrypt), code à usage unique, session limitée, blocage après échecs.

## 7. Sécurité

### Audit de la distribution actuelle

| Constat | Gravité | Réponse |
|---|---|---|
| Toutes les APK livrées sont signées par K0, une clé publique : n'importe qui peut fabriquer une fausse mise à jour acceptée par Android | **Bloquant** pour donner cette APK à un proche | Les proches passent par Play ; bascule K1 pour l'app de développement ([UPDATES_KEYS.md](UPDATES_KEYS.md)) |
| `/updates`, `/maps`, `/packs` partagent un mot de passe : le retirer à un testeur le retire à tous | Forte | Un accès par téléphone (`forward_auth`) |
| Le lien `inscription-mises-a-jour` contient un mot de passe réutilisable sans fin | Forte | Remplacé par l'invitation ; à ne plus utiliser |
| Accès et jeton de télémétrie en clair dans les préférences | Moyenne | Chiffrés par une clé du Keystore Android (`SecretBox`) |
| L'APK distribuée est une variante debug : avec le téléphone déverrouillé et le débogage USB actif, ses données sont lisibles | Moyenne | Réglé pour les proches (`googlePlaytest`) ; reste vrai sur le téléphone de développement |
| `phone_model` et `phone_battery_pct` refusés en silence par le filtre | Faible | Renommés |

### Principes

- Aucun secret dans l'APK, le dépôt ou les journaux. Les secrets du serveur sont générés sur le VPS.
- Séparation : le service des testeurs peut créer et effacer un accès de télémétrie, pas lire les mesures ; un second
  jeton lit des chiffres cumulés seulement.
- Limites : 60 requêtes par minute et par adresse, blocage de 15 minutes après 10 échecs, tailles bornées,
  40 signalements par jour et par téléphone.
- `/testeurs/internal/` n'est jamais joignable de l'extérieur.

- Chaque champ d'une mesure que plusieurs partages peuvent envoyer appartient à un partage, ou à la courte liste `shared` de
  `consent_levels.json` ; un champ non déclaré n'est ni écrit par le téléphone, ni gardé par le serveur. Vitesse, accélération
  et altitude relèvent de l'énergie. Toutes les combinaisons sont testées des deux côtés.
- Les 500 derniers mètres sont masqués partout, borne comprise. Le journal joint à un plantage ne contient ni position, ni
  donnée d'énergie d'un testeur.

### Ce que chaque accès ouvre

Les fichiers déjà sur le téléphone restent utilisables dans tous les cas. Tableau essayé par
`test_each_kind_of_access_opens_what_the_table_says`.

| | Navigation, cartes 261223 | Packs de recherche, prix, trafic | APK privées | Signaler, missions | Partager des mesures |
|---|---|---|---|---|---|
| Sans invitation ni profil | oui | non | non | non | non |
| Profil sans invitation | oui | non | non | non | oui, si choisi |
| Testeur, Google Play | oui | oui | non, Google Play seul | oui | oui, si choisi |
| Testeur, canal privé | oui | oui | oui, selon le déploiement | oui | oui, si choisi |
| Suspendu | oui | oui | non | non | ce qui était choisi continue ; rien de nouveau |
| Retiré, ou parti | oui | non | non | non | non |
| Mot de passe commun historique | oui | oui | oui | non | non |

Un accès suspendu garde les données de recherche : les conditions publiées ne citent pas leur arrêt. Le retrait de
l'accès les ferme, si l'abus l'exige.

**Mot de passe commun** : il ne sert plus qu'aux téléphones installés avant les invitations, dont l'Alpha 5. Personne ne
le reçoit plus. Il ne se retire pas d'un coup : chaque téléphone concerné rejoint d'abord avec une invitation (l'app
remplace alors elle-même l'ancien accès), puis Guillaume décide du retrait. Tant qu'il existe, un accès retiré peut être
contourné par qui le connaît : c'est la raison de le fermer avant d'élargir le test.

### Limites connues

- Le masquage des traces ne connaît que Domicile, Travail, le départ et l'arrivée. Un autre lieu privé où l'on passe sans
  s'arrêter n'est pas masqué.
- Traces et énergie choisies ensemble : la vitesse continue d'être envoyée sur les 500 m masqués. Avec la dernière position
  visible, elle donne la distance restante le long de la route, donc un indice sur l'arrivée.
- Le niveau énergie envoie vitesse et altitude. Sans position, une altitude très particulière peut tout de même donner un
  indice ; c'est à dire au juriste.
- Le journal joint à un plantage est filtré, mais reste du texte libre.
- « Marquer » demande deux gestes si les commandes du guidage sont repliées.
- Sur un nouveau téléphone, Android rend les favoris ; véhicules et réglages sont à refaire.
- Si le Keystore d'un téléphone est défaillant, l'accès reste dans les préférences privées, comme avant.

## 8. Capacité

Mesurée avec `bench.py` sur une machine de développement à 4 cœurs, **pas sur le VPS**, avec 1 h de conduite par jour et
par testeur et tous les partages actifs (hypothèse haute).

| Testeurs | Contrôle d'accès (95 %) | Lot de mesures (95 %) | Part de la capacité utilisée | Mesures sur 30 jours | Une APK de 190 Mo pour tous |
|---|---|---|---|---|---|
| 10 | 19 ms | 123 ms | < 0,1 % | 0,8 Go | 1,9 Go |
| 50 | 17 ms | 119 ms | 0,2 % | 4,1 Go | 9,5 Go |
| 100 | 18 ms | 135 ms | 0,4 % | 8,4 Go | 19 Go |
| 500 | 14 ms | 127 ms | 1,8 % | 42 Go | 95 Go |

Mémoire : 28 et 44 Mo. Le VPS (6 cœurs, 5 Go de mémoire et environ 140 Go de disque libres) suffit jusqu'à 100 testeurs
sans rien changer. À 500, le disque tient encore, mais le réseau et la conservation des traces sont à revoir d'abord :
déploiement par pourcentage et 14 jours pour les traces. Le trafic inclus dans l'offre IONOS n'a pas été vérifié.

## 9. Mise en service

Chaque étape demande l'accord de Guillaume. Aucune ne recrée le conteneur Caddy commun (cela couperait ses autres sites).

Avant de commencer, relevé du VPS en lecture seule, à lancer par Guillaume (les chiffres du §8 datent du dernier relevé) :
```
nproc; free -m; df -h /; docker stats --no-stream; du -sh /opt/voltnav/* /srv/voltnav* 2>/dev/null
```

1. **Google Play** : compte, clé d'envoi, premier bundle, essai de Guillaume seul
   ([PLAY_INTERNAL_TEST_PREP.md](PLAY_INTERNAL_TEST_PREP.md) §6 et §7). Renseigner `PLAY_TEST_URL` dans `.env`. La bascule K1
   se fait à part, sur le seul téléphone de Guillaume, avec les contrôles du §5.
2. **Android 2027** (application de développement seulement, Play enregistre lui-même la sienne) : la [vérification des développeurs](https://developer.android.com/blog/posts/android-developer-verification-2027)
   s'étend au monde entier à partir de janvier 2027, progressivement. Le compte gratuit
   [à diffusion limitée](https://support.google.com/android-developer-console/answer/16561738) couvre 50 appareils ;
   au-delà, compte complet (25 $ une fois). Enregistrer `fr.hexoria.volt.debug` avec le certificat K1.
3. **Textes** : §10, puis publication des trois pages du site.
4. **Serveur, étape 1**, avec `deploy/switch.sh`, joué tel quel par la répétition. En root sur le VPS, depuis une archive du
   commit retenu (`git archive <commit> tools/volt/telemetry tools/volt/testers`, dépliée dans un dossier neuf) :
   ```
   S=<dossier>/tools/volt/testers/deploy/switch.sh
   sh $S state       # état, lecture seule
   sh $S telemetry   # copie de la télémétrie, puis nouvelle version sur les mêmes données
   sh $S testers     # service, jetons, sauvegarde de nuit ; encore fermé au dehors
   sh $S check       # un testeur fictif s'inscrit, partage, efface et part ; rien de lui ne doit rester sur le disque
   sh $S open        # route /testeurs/, Caddy rechargé, jamais recréé
   ```
   **Mise à jour d'une version déjà installée** : mêmes étapes `telemetry`, `testers`, `check`, dans cet ordre (le service des
   testeurs s'appuie sur la télémétrie). La copie d'avant les testeurs n'est ni refaite ni touchée. Une application plus
   ancienne que l'accord par signalement voit ses signalements refusés : serveur et APK vont ensemble.
   Chaque étape s'arrête d'elle-même au premier défaut (`STOP`). `close` retire la route ; `back` remet tout comme avant.
   Aucun jeton n'est affiché. Guillaume crée ensuite l'accès à l'espace de suivi, lui seul connaissant le mot de passe :
   `docker exec -it voltnav-testers python3 manage.py set-admin <identifiant>`. Le mot de passe commun marche toujours.
   Tant que l'étape 6 n'est pas faite, ne pas entrer avec une invitation sur un téléphone qui télécharge avec ce mot de
   passe : l'invitation le remplacerait. Un profil seul n'y touche pas.
5. **Essai avec un seul téléphone** : invitation, inscription, partage, signalement, révocation, effacement (compte pilote,
   plus bas).
6. **Serveur, étape 2** : les fichiers privés s'ouvrent aux invités. Sans elle, une invitation donne les cartes (261223, publiques)
   mais ni recherche détaillée (`/packs`, `/catalog.json`), ni prix et trafic, ni mises à jour. Après `open` :
   `sh $S private`. Dans les deux fichiers (`/updates/*` et `voltnav-data.inc`), l'accès propre à chaque téléphone invité s'ajoute
   au mot de passe commun, qui continue de marcher : aucun téléphone en service ne perd ses accès. La règle publique
   (`/maps/261223/`) ne change pas. Le script refuse et ne touche à rien s'il ne trouve pas un seul `basic_auth {` par fichier.
   `sh $S shared` revient au mot de passe seul. Contrôler : sans accès, 401 partout sauf 261223 ; mot de passe commun, 200 ;
   accès d'un testeur, 200 ; le même après révocation, 401.
   Plus tard, pour retirer le mot de passe commun : `manage.py import-access` pour chaque téléphone qui l'utilise encore.
7. **Publication** : envoi du bundle dans le test interne, puis `manage.py release` avec le canal `play`.
8. **Premières invitations** : 2 ou 3 personnes pendant une semaine, puis 10.

**Répétition générale** : `python3 tools/volt/testers/deploy/rehearsal.py <version en service> <image du site>` rejoue sur un
Docker vide les étapes 4 et 5, la vie complète d'un testeur, les trois effacements, une sauvegarde restaurée et le retour
arrière, avec les vrais fichiers de déploiement et un vrai Caddy. Passée le 22/12 (47 contrôles) depuis la version en service
e4ec4fa5, puis le 23/12 avec les fichiers privés. Elle ne remplace ni l'essai sur le VPS ni celui sur un téléphone.

**Compte pilote**, sur le vrai serveur, avant la première invitation. Guillaume tient le téléphone ; le fil des testeurs lit
`manage.py find <e-mail>` et l'espace de suivi à chaque étape. Tout doit réussir sans aide technique :

| # | Geste | Attendu |
|---|---|---|
| 1 | Invitation avec un e-mail à lui, application fermée, puis le même code saisi à la main | Inscrit une seule fois, cinq partages éteints |
| 2 | Refuser tout partage | Cartes et recherche détaillée se téléchargent quand même |
| 3 | Allumer « Stabilité », envoyer un signalement avec capture, retirer le signalement | Reçu, puis plus rien côté serveur |
| 4 | Mode avion, « Supprimer mes données » > « Tout supprimer » | Partage arrêté aussitôt, message « pas encore confirmé » avec contact@hexoria.fr, carte sur l'écran des testeurs |
| 5 | Forcer l'arrêt, rouvrir, remettre le réseau | La demande repart seule ; `find` ne rend plus rien, télémétrie vide |
| 6 | S'inscrire de nouveau, puis révocation depuis l'espace de suivi | Plus rien n'est envoyé ; page et contact proposés, écran resté utilisable |
| 7 | Écrire à contact@hexoria.fr depuis l'adresse de l'inscription | Message reçu ; `find`, puis `erase` ; réponse envoyée |
| 8 | Restaurer la sauvegarde de la veille dans un dossier provisoire avec le `.erasures` du jour | Le compte pilote n'y revient pas |
| 9 | Désinstaller, réinstaller, entrer avec une nouvelle invitation | Nouvel accès, rien de l'ancien |

État : à faire. Les étapes 3 à 6 et 8 passent en essais automatiques avec des serveurs locaux, sauf l'arrêt forcé ; aucune n'a été jouée sur le
serveur en service.

**Ce qu'un effacement atteint** : chaque demande de jeton crée un nouvel accès de télémétrie. L'effacement ne suit donc pas le
dernier, il nomme chaque téléphone du testeur, révoqués compris, et le serveur de télémétrie retrouve tous les accès que ce
téléphone a eus (`/v1/phones/<téléphone>`). Rien n'est confirmé avant sa réponse. Un téléphone révoqué n'est oublié, au bout de
30 jours, qu'une fois ses mesures effacées. Chaque heure, `settle` termine l'effacement d'une personne déjà effacée dont il resterait
des mesures (version d'avant le 24/12, arrêt au mauvais moment, sauvegarde remise). Des mesures d'un téléphone inconnu, sans preuve
d'effacement, ne sont ni devinées ni effacées seules : `manage.py orphans` les liste, `manage.py orphans erase <téléphone>` les efface.

**Demande de suppression par e-mail** : elle vient de l'adresse donnée à l'inscription ou au profil, sinon voir
[IDENTITY.md](IDENTITY.md) §6. `docker exec voltnav-testers python3 manage.py find <e-mail>` donne l'identifiant,
`… manage.py erase <identifiant>` efface la personne et sa télémétrie. Deux personnes sous la même adresse, qui n'est pas
vérifiée à l'inscription : demander une précision avant d'effacer.

**Retour arrière** : `switch.sh shared` (étape 6) ; retirer l'import et arrêter
`voltnav-testers` (étape 4). Les cartes et la navigation déjà sur les téléphones continuent sans serveur. La base de
télémétrie n'a que des colonnes et tables ajoutées : l'ancienne image la lit.

**Sauvegarde** : `deploy/backup.sh` chaque nuit, copie vérifiée, 14 jours. La restauration est testée automatiquement
(`test_backup_restores_a_working_service`), pas encore sur le VPS.

**Sauvegarde vers le NAS** : Guillaume a mis en place un dépôt Restic chiffré sur son NAS en France (Tailscale, SFTP) et
restauré une fois les deux bases avec succès (23/12). La purge automatique tourne chaque nuit depuis le 23/12,
essayée sur une fausse vieille copie ; la première vraie copie à retirer ne le sera que vers le 4 janvier. Règle décidée le 23/12 : 14 jours au plus pour VoltNav, sans toucher aux autres projets.
- **Un dépôt réservé à VoltNav**, chaque sauvegarde étiquetée `voltnav-testers`. `prune` agit sur tout un dépôt : dans un
  dépôt commun, il détruirait aussi ce que les autres projets ont oublié sans l'avoir encore purgé.
- **Contenu** : `deploy/nas_backup.py save` prend une copie fraîche et contrôlée des deux bases, sans arrêter les services, et
  leurs deux fichiers `.erasures`. Jamais `testers-data/backup/` ni `before-testers` : ces copies ont déjà jusqu'à
  14 jours et en dureraient 28.
- **Restauration** : `nas_backup.py verify` restaure la dernière sauvegarde dans un dossier provisoire, compare les
  fichiers à ceux envoyés et contrôle les deux bases.
- **Nettoyage** : `deploy/nas_retention.py apply` compte l'âge depuis aujourd'hui, retire à 12 jours, purge, puis contrôle.
  `restic forget --keep-within` ne convient pas : il compte depuis la dernière sauvegarde, par machine et par dossier, et a
  gardé une copie de 40 jours lors de l'essai.
- **Mise en service**, avec l'accord de Guillaume du 23/12 pour ce dépôt. `RESTIC_REPOSITORY` et `RESTIC_PASSWORD_FILE` dans
  `/root/.voltnav-restic.env`, lisible par root seul :
  1. nouveau dossier à côté de l'ancien dépôt, mot de passe neuf, `restic init`. Guillaume garde le mot de passe ailleurs
     que sur le VPS : sans lui, un VPS perdu rend les sauvegardes illisibles ;
  2. `nas_backup.py save`, puis `verify` ;
  3. `nas_retention.py plan` (essai à blanc, 0 à retirer), puis `trial`, qui n'ajoute et ne retire qu'une sauvegarde vide ;
  4. résultats montrés à Guillaume, puis `/etc/cron.d/voltnav-nas`, à part car `switch.sh` réécrit `voltnav-testers` :
     `50 3 * * * root set -a; . /root/.voltnav-restic.env; set +a; /opt/voltnav/testers/deploy/nas_backup.py nightly >> /var/log/voltnav-nas.log 2>&1`.
     La première vraie purge tombe 12 jours plus tard : contrôler le journal ce jour-là.
  5. alerte (préparée, pas encore installée : accord de Guillaume) : `deploy/nas_watch.py`, sur sa propre ligne, ne dépend
     pas de la tâche de nuit. Il demande à restic l'âge de la dernière sauvegarde (moins de 26 h), vérifie que le journal a
     été écrit dans les 26 h et que sa dernière nuit ne contient ni `FAILED`, ni `REFUSED`, ni `NOT COMPLIANT`. Il prévient
     par un POST de texte à `VOLTNAV_ALERT_URL` (dans `/root/.voltnav-restic.env`, adresse choisie par Guillaume, par
     exemple un sujet ntfy privé ou un webhook Home Assistant) : au premier problème, puis une fois par jour, puis au retour
     à la normale. Il peut aussi prévenir par e-mail via Brevo, choisi par Guillaume le 24/12 : le VPS n'a pas de serveur de
     courrier et son port 25 sortant est fermé. Pour cela, `VOLTNAV_ALERT_EMAIL` (destinataire), `VOLTNAV_ALERT_FROM`
     (expéditeur vérifié dans Brevo) et `VOLTNAV_BREVO_KEY_FILE` (fichier root en 600 qui contient la clé, jamais la clé
     elle-même dans l'environnement). Une clé API `xkeysib-` passe par l'API HTTPS de Brevo, une clé SMTP `xsmtpsib-` passe
     par `smtp-relay.brevo.com:587` avec `VOLTNAV_BREVO_SMTP_LOGIN`. Un envoi réussi par l'une des voies suffit. Un échec
     n'affiche que le type d'erreur, jamais la clé. Le texte ne contient ni chemin, ni mot de passe, ni donnée de testeur.
     Sans aucune voie configurée, seul le code de sortie le dit. Ligne à ajouter dans `/etc/cron.d/voltnav-nas`, après la nuit :
     `0 7 * * * root set -a; . /root/.voltnav-restic.env; set +a; /opt/voltnav/testers/deploy/nas_watch.py >> /var/log/voltnav-nas-watch.log 2>&1`.
     Limite : le VPS éteint toute la matinée ne prévient personne ; seul un contrôle hors du VPS le verrait.
- **Ancienne copie VoltNav du dépôt commun** : jamais le dépôt entier. Montrer à Guillaume `restic snapshots`,
  `restic ls <id>` (rien d'autre que VoltNav dedans), `restic prune --dry-run --max-unused 0` (doit dire 0 : sinon une purge
  toucherait un autre projet) et `restic forget --dry-run --prune <id>`. Retrait seulement après sa réponse.
- **Hors de portée de Restic** : corbeille ou instantanés du NAS, et copie du NAS ailleurs, gardent les fichiers purgés.
  À exclure pour ce dossier. NAS éteint : rien n'est retiré tant qu'il ne répond pas ; deux nuits de marge, puis alerte.

**Restaurer depuis le NAS** : base voulue, mais fichier `.erasures` **le plus récent** (celui du VPS s'il existe encore, sinon
celui de la dernière sauvegarde), sans `-wal` ni `-shm`, avant de démarrer. Essayé avec Restic sur la base des testeurs : sans lui, une personne
effacée revient ; avec lui, non. VPS perdu : les effacements faits depuis la dernière sauvegarde sont à refaire à la main.

**Suppressions et restauration** : chaque effacement, retrait d'accès ou changement de partage est noté dans
`<base>.erasures`, à côté de la base (identifiants tirés au sort et dates, 60 jours), et rejoué à chaque démarrage. Une
copie restaurée ne ramène donc pas un testeur parti. Ne jamais restaurer ni effacer ce fichier avec la base. Un instantané
complet du disque le ramène aussi en arrière : remettre alors la version la plus récente avant de démarrer.

## 10. À faire valider juridiquement

1. Responsable, adresse de contact (contact@hexoria.fr) et exercice des droits.
2. Base légale : consentement individuel, facultatif et révocable pour les cinq partages ; exécution du contrat pour les
   seuls traitements strictement nécessaires à l'accès au programme (Guillaume, 23/12). Signalements : à vérifier à part.
3. Durées : 30 jours, 12 mois (validés par Guillaume le 23/12 pour les signalements), 90 jours, sauvegardes 14 jours au plus,
   accès inutilisé retiré après 12 mois puis effacé 30 jours plus tard.
4. Hébergeur, lieu des serveurs, contrat de sous-traitance IONOS.
5. Âge minimum (15 ans, décidé le 22/12) et cas d'un véhicule conduit par plusieurs personnes.
6. Besoin d'une analyse d'impact pour les traces détaillées.
7. Conditions du test : version d'essai, responsabilité pendant la conduite, fin du programme.
8. Licence des données cartographiques avant une diffusion plus large ([PLAY_INTERNAL_TEST_PREP.md](PLAY_INTERNAL_TEST_PREP.md)).

La [recommandation de la CNIL sur les applications mobiles](https://www.cnil.fr/sites/cnil/files/2024-09/recommandation-applications-mobiles.pdf)
est la référence à fournir au juriste ; elle n'a pas été analysée ici.

## 11. Missions

Facultatives, une à la fois, proposées à l'arrêt : « Essayé, tout va bien », « Il y a un problème », « Pas pour moi ».
Jamais affichées pendant un trajet, sans classement ni récompense, qui pousseraient à manipuler le téléphone.

## 12. Essayer sans rien déployer

```
mkdir /tmp/demo && cd tools/volt/testers && python3 demo.py /tmp/demo 8191    # données fictives
python3 -m unittest test_testers && sh test_caddy.sh
```

**Depuis l'application, sur émulateur.** `demo.py` affiche aussi un code d'invitation fictif, à usage unique. Compiler
une APK debug qui vise l'ordinateur au lieu de volt.hexoria.fr, sur le port de `demo.py` (la télémétrie est sur le
suivant) :

```
cd android && ./gradlew assembleGoogleDebug -Px86_64 -Pvolt.testServer=8191
```

Cette APK ne sert que sur l'émulateur : `10.0.2.2` n'existe pas sur un téléphone. L'option n'agit pas sur les variantes
publiques. À jouer : créer un profil sans code, noter le code de récupération, effacer les données de l'application,
retrouver le profil avec le code, changer de pseudo, supprimer le profil ; puis entrer avec l'invitation et choisir un
pseudo ; vérifier que les cinq partages sont éteints, en allumer un, puis tout effacer.

Les scénarios de la 6.1, avec un réseau qui coupe ou qui perd les réponses : [TESTERS_EMULATOR.md](TESTERS_EMULATOR.md).

## 13. Candidatures depuis le site

Ajouté le 28/12/2026 sur la branche du site V5. **Fermé par défaut, rien de déployé, textes juridiques à relire.** La page
`/devenir-testeur` du site propose un formulaire ; l'admission reste une décision de Guillaume, à la main.

**Ce qui est enregistré** (table `applications`) : adresse e-mail (minuscules, unique), modèle de téléphone, véhicule,
motorisation (`electric`, `plug_in_hybrid`, `hybrid`, `petrol`, `diesel`, `other`), Android Auto et boîtier OBD2
(`yes`, `no`, `unknown`), date, version du texte d'information accepté (`APPLICATION_NOTICE` dans `store.py`, `NOTICE` dans
`website/src/lib/apply.ts` : à augmenter ensemble quand le texte sous le formulaire change), état, date de décision,
invitation liée. Ni nom, ni numéro, ni adresse, ni VIN, ni position. L'adresse IP sert au limiteur en mémoire et n'est
écrite nulle part ; le journal ne contient que l'identifiant tiré au sort de la candidature.

**Interrupteur.** `APPLICATIONS_OPEN=1` dans l'environnement du service (`deploy/.env`, repris par `compose.yaml`). Toute
autre valeur, ou son absence, ferme : `GET /api/v1/apply` répond `{"open": false}`, `POST` répond 403 `closed` sans lire
le corps, et la page du site remplace le formulaire par un lien `mailto:` vers contact@hexoria.fr.

**Ouvrir**, après accord de Guillaume sur les textes (`website/docs/v5/TESTEURS.md`) et mise en ligne du site :
1. écrire `APPLICATIONS_OPEN=1` dans `/opt/voltnav/testers/deploy/.env` (chemin à confirmer sur le VPS) ;
2. recréer le seul conteneur `voltnav-testers` (`docker compose up -d testers`), jamais Caddy ;
3. contrôler : `curl https://volt.hexoria.fr/testeurs/api/v1/apply` dit `"open": true`, et le démarrage écrit
   `applications open` dans le journal du conteneur.
Fermer : remettre `0`, recréer le conteneur. Les candidatures déjà reçues restent dans l'espace de suivi.

**Point d'entrée** `POST /api/v1/apply`, JSON seulement (`Content-Type: application/json`, 4 Ko au plus, aucune clé
inconnue). Réponse unique `{"status": "received"}` pour une première candidature, une adresse déjà connue (rien n'est
modifié), le champ leurre `website` rempli, ou un envoi moins de 3 secondes après l'ouverture de la page (rien n'est
écrit dans ces deux derniers cas). Refus : `bad_<champ>`, `consent_required`, `bad_notice` (400), `stale` (409 : jeton
de page absent, faux ou vieux de plus de 2 heures ; la page en redemande un), `too_many` (429 : 2 envois par minute et
par adresse, /64 en IPv6), `daily_limit` (429 : 50 candidatures enregistrées en 24 heures, toutes adresses confondues).
Le jeton de `GET /api/v1/apply` est un horodatage signé par une clé tirée au démarrage : aucun état n'est gardé.

**Espace de suivi**, onglet Candidatures, avec la session et le jeton CSRF habituels : liste filtrée par état, Accepter,
Refuser, Supprimer, Exporter (JSON, noté au journal). Accepter enregistre la décision, rien d'autre. Le bouton « Créer
l'invitation » fabrique ensuite une invitation ordinaire (§2) et affiche son lien une seule fois : Guillaume l'envoie
lui-même, aucun e-mail ne part du serveur. Pour le test interne Google Play, il ajoute aussi l'adresse à la liste de
testeurs de la Play Console, à la main ; le serveur n'appelle aucune API Google. **Créer l'invitation depuis la carte de
la candidature**, pas depuis l'onglet Testeurs : c'est ce lien qui fait partir la candidature avec le testeur.

**Conservation** (purge horaire, `Store.purge`) : en attente, 12 mois ; refusée, 30 jours après le refus ; acceptée,
tant que son invitation existe (elle disparaît quand le testeur quitte le programme ou est effacé, et la candidature
part alors tout de suite, ou 90 jours après l'expiration d'une invitation jamais utilisée) ; acceptée sans invitation,
12 mois après la décision. Une suppression à la main passe par `<base>.erasures` : une copie restaurée ne la ramène pas.
Les textes existants n'imposaient pas d'autre durée ; celles-ci sont nouvelles et restent à valider (§10, point 3).

**Essais** : `python3 -m unittest test_testers.Applications` (10 tests : fermeture, validation, doublon, leurre, débit,
plafond, cycle d'administration avec CSRF, durées, départ, copie restaurée, base ancienne). Essai local de bout en bout
du 28/12 avec le site construit : `website/docs/v5/TESTEURS.md`. Rien n'a été essayé sur le VPS.
