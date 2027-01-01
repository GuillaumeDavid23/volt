# Android Auto et VoltNav

VoltNav garde l'intégration Android Auto d'Organic Maps telle quelle (service `AndroidAutoService`, catégorie navigation, carte dessinée sur la surface fournie par la voiture, écrans de recherche, de catégories, de favoris et de guidage). Volt n'y ajoute que de petites touches, listées plus bas. Le rapport détaillé pour contre-expertise est dans `ANDROID_AUTO_REVIEW_REPORT.md`.

## État au 16/12/2026

| Élément | Implémenté | Compilé | Testé (JVM / Robolectric) | Vu sur DHU | Validé en voiture |
|---|---|---|---|---|---|
| App visible et activable dans le lanceur Android Auto (nom, icône VoltNav) | ✅ hérité | ✅ | — | ⬜ | 🟡 lanceur du S26 Ultra seulement (installation King Installer) |
| Carte, recherche, itinéraire, guidage (code Organic Maps) | ✅ hérité | ✅ | ✅ tests upstream | ⬜ | ⬜ |
| Voix de guidage sur les haut-parleurs (`USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`) | ✅ hérité | ✅ | — | ⬜ | ⬜ |
| Batterie dans la barre d'actions (« 62 % ») | ✅ | ✅ | ✅ | ⬜ | 🟡 vue en voiture, ancien texte avec « ≈ » |
| Batterie à l'arrivée à côté des minutes restantes (batterie avec drapeau, 48 %) | ✅ | ✅ | ✅ distance au prochain arrêt | ⬜ | ⬜ ancienne ligne vue en voiture, remplacée |
| Catégorie « Borne de recharge » (à la place du carburant) | ✅ | ✅ | — | ⬜ | ⬜ |
| Bandeau de manœuvre marine, bouton « Démarrer » bleu VoltNav | ✅ | ✅ | — | ⬜ | ⬜ |
| Textes VoltNav à la place d'Organic Maps sur l'écran voiture (localisation, écran pris par le téléphone, erreur de stockage) | ✅ | ✅ | — | ⬜ | ⬜ |
| Diagnostic « Données fournies par la voiture » (modèle, batterie, autonomie via Android Auto) dans Aide | ✅ | ✅ | — | ⬜ | ⬜ |
| Alpha 4 : tuiles Domicile et Travail en tête de l'écran carte, un appui lance le calcul de l'itinéraire (`reviews/ALPHA4_ANDROID_AUTO.md`) | ✅ | ✅ | ✅ ordre, limite de l'hôte, textes | ⬜ | ⬜ |

## Ce que Volt affiche dans la voiture

- Écran carte (Alpha 4) : tuiles « Domicile » et « Travail » avant Rechercher, Catégories, Favoris et Paramètres. Lieu défini : distance à vol d'oiseau (ou son nom sans position), un appui ouvre la préparation de l'itinéraire. Lieu non défini : « À définir », un appui rappelle de le choisir sur le téléphone (aucun formulaire dans la voiture). Si l'hôte limite la grille à moins de 6 tuiles, les lieux non définis disparaissent d'abord, puis Catégories, puis Favoris.
- Écran carte : une action « 62 % » dans la barre d'actions (« Batterie ? » sans niveau récent). Un appui corrige le niveau, comme en guidage.
- Navigation :
  - barre d'actions : le niveau actuel seul, avec une batterie (« 62 % », « Batterie ? » sans niveau récent, rien pour un véhicule sans batterie à recharger), puis son et réglages. Un appui sur le niveau ouvre six tuiles (−10, −5, −2, +2, +5, +10), chacune avec une jauge ronde et le niveau obtenu (`LevelTile`) ; en haut de cet écran, une icône ouvre la saisie d'un autre niveau, à l'arrêt seulement, et une autre « Véhicule et batterie ». La place des boutons est choisie par Android Auto : en haut à gauche sur l'écran d'essai du PC, en haut à droite dans la voiture simulée. Un niveau mesuré par l'OBD2 ne se corrige pas : l'appui ouvre « Véhicule et batterie » ;
  - carte de trajet de Google, toujours donnée : l'heure, la durée, la distance et la croix sont composées par l'hôte. La règle NF-2 des [critères de qualité pour la voiture](https://developer.android.com/docs/quality-guidelines/car-app-quality) veut l'heure d'arrivée sur ce composant, et permet de dessiner d'autres informations utiles au trajet dans la zone libre de la carte ;
  - pastille de VoltNav (`TripBadgesView`), en plein écran, à droite de cette carte et sur la même ligne basse : la batterie seulement, jamais l'heure, et rien à toucher. Elle se place dans la zone visible que l'hôte donne, donc jamais sous ses cartes ; elle ne bouge pas après un appui, car cette zone garde son bord bas, et son bord gauche suit la carte de Google. La voiture reste au-dessus d'elle (`getCoveredBottom`) ;
  - sans place sûre (zone inconnue, moins de 430 dp de large ou 250 dp de haut, écran partagé), la batterie revient sur la carte de Google (`setTripText`, `setTripIcon`), jamais aux deux endroits. L'hôte choisit alors la variante, et peut ne montrer ni l'icône ni la couleur : le texte se suffit. `CardsPlace` décide :

    | Cas | Pastille, en plein écran | Sans pastille : un rang de la carte de Google | Vue partagée : à la suite des minutes |
    |---|---|---|---|
    | Arrivée | picto de Guillaume et sa jauge, « 48 % », « À l'arrivée » ; en vert, jaune sous 15 %, rouge sous 5 % | « 48 % à l'arrivée », sinon « Arr. 48 % » | Arr. 48 % |
    | Recharge prévue, niveaux connus | éclair « 15 % · Borne dans 85 km », et dessous picto « 42 % · À l'arrivée » | « 15 % à la borne · 42 % à l'arrivée », sinon « Borne 15 % · Arr. 42 % » | Borne 15 % · Arr. 42 % |
    | Recharge prévue, un niveau inconnu | la ligne du niveau connu, ou la distance de la borne | éclair, « Recharge : Lidl · 85 km · 15 % prévus », sinon « Recharge dans 85 km » | Borne 85 km |
    | Batterie insuffisante | en rouge : Recharge · Nécessaire pour arriver | en rouge : Recharge nécessaire | la même |
    | Borne prévue hors de portée | la borne en rouge (0 %), puis en rouge : Recharge · Nécessaire pour arriver | en rouge : Recharge nécessaire | la même |
    | Niveau perdu en route | Batterie · Niveau inconnu, puis la distance de la prochaine borne | Niveau de batterie inconnu | Batterie inconnue |
    | Véhicule sans batterie à recharger | aucune | aucun rang | rien |

    Les niveaux à la borne et à destination viennent du calcul en route (`VoltEnRouteCharge`), jamais de la préparation. À moins de 500 m, le niveau d'arrivée disparaît : c'est le niveau actuel. Une position perdue ou une zone de danger s'écrit sur la carte de Google ; la position perdue retire la pastille.

    Lu sur l'hôte de Google dans la voiture simulée (Android Automotive, pas Android Auto) : la zone visible commence 12 px à droite de la carte de trajet et finit à son bord bas, au repos comme après un appui, dans les trois tailles. **À vérifier sur Android Auto** : la même chose (état `aa.area` du diagnostic), et la lisibilité en roulant.

    `setTripText` et `setTripIcon` demandent le niveau 5 de l'API ; VoltNav demande 7 (`minCarApiLevel`), donc aucun hôte qui l'ouvre ne les ignore faute de niveau.

    Origine du niveau : en haut à droite, l'icône porte un éclair si le niveau est mesuré (OBD2), un crayon s'il est saisi ou estimé, et « ? » suit un niveau trop ancien ; « SIM » s'écrit devant un niveau simulé. Le niveau à l'arrivée est toujours une prévision, et ses mots le disent : ni « ✎ » (l'hôte en fait un emoji), ni « ≈ ».
  - arrêt du guidage : une seule croix, celle de la carte de Google, qui arrête tout de suite. « Arrêter le guidage » reste la première ligne des réglages pendant le guidage.
  - seconde instruction : seulement s'il y a un vrai changement de direction, comme sur le téléphone, avec une seule ville du panneau.

  Le texte disparaît dès que la lecture batterie a plus de 2 minutes, même voiture immobile : le trajet est reconstruit toutes les 30 s sans attendre une position GPS.
- Données simulées : préfixe « SIM ». Lecture de plus de 2 minutes : rien n'est estimé (« ? » dans la barre d'actions, pas de texte près de l'heure d'arrivée). La batterie affichée vient uniquement de l'adaptateur OBD2 ou du simulateur. Android Auto prévoit un niveau de batterie fourni par la voiture (`CarInfo.addEnergyLevelListener`), mais sa présence dépend du constructeur : VoltNav l'affiche seulement dans le diagnostic ci-dessous.
- Réglages > Aide > « Données fournies par la voiture » : ce que la voiture transmet elle-même à Android Auto (marque, modèle, année, batterie, autonomie). Une valeur n'est affichée que si elle est récente (moins de 2 minutes), numérique et plausible (batterie entre 0 et 100 %, autonomie positive ou nulle). Sinon le statut est affiché, chacun avec son libellé : « en attente », « non fournie par la voiture », « momentanément indisponible », « trop ancienne », « valeur invalide », « permission refusée », « non prise en charge par Android Auto ». C'est un diagnostic : ces valeurs ne servent ni à l'affichage batterie ni au planificateur tant qu'un essai n'a pas montré qu'elles sont fiables sur la e-208. Permission `com.google.android.gms.permission.CAR_FUEL`, déclarée seulement par la version debug : la ligne et la permission sont absentes des APK et AAB publiques.
- Catégories : « Borne de recharge » en premier. Les résultats viennent des données OpenStreetMap des cartes téléchargées, pas encore du pack IRVE. Leur disponibilité n'est pas connue. Avec le réglage « Masquer les bornes de moins de 22 kW » du téléphone, les listes de la voiture suivent la même règle (`VoltCarChargers`, fourni par `VoltCarChargersSource`) : une borne de puissance inconnue reste, et une borne lente ne revient que si aucune plus rapide n'est à portée, avec « borne lente : aucune plus rapide à portée » sur sa ligne. Les icônes de la carte ne changent pas. Rien vu en voiture.

## Alpha 6 : recherche vocale (P0), micro VoltNav, véhicule et batterie

État : développé et testé en JVM / Robolectric. **Rien vu sur DHU ni en voiture.**

### Recherche vocale : ce qui est établi et ce qui ne l'est pas

Constat de Guillaume : sur l'écran de recherche, le micro d'Android Auto écoute, puis ni texte ni résultat. Dans un `SearchTemplate`, c'est l'hôte (Android Auto) qui écoute et transcrit ; VoltNav ne reçoit que du texte par `onSearchTextChanged` et `onSearchSubmitted`. Deux familles de causes restent donc possibles : l'hôte n'envoie rien, ou VoltNav perd ce qu'il reçoit. **La cause en voiture n'est pas prouvée**, et rien ne démontre que King Installer soit en cause.

Côté VoltNav, l'audit a trouvé des défauts réels, corrigés (`SearchScreen`, `CarSearchInput`) :

| Défaut | Effet possible |
|---|---|
| Texte reçu pendant que la dictée masque l'écran : résultats arrivés sans personne pour les écouter | ni texte ni résultat |
| Écran masqué puis repris : recherche annulée, jamais relancée, même en redisant le même texte | aucun résultat |
| Champ vidé par l'hôte juste après la dictée, pris pour un effacement par le conducteur | texte et résultats effacés |
| Écran renvoyé à l'hôte pendant que le conducteur parle (résultats partiels, changement de mode de position) | dictée interrompue (comportement de l'hôte non documenté par Google ; constaté par un autre projet avec le clavier) |
| Recherche terminée sans réponse | attente sans fin |

Au passage, une ligne touchée ouvre le lieu affiché et non celui qui occupe le même rang dans une liste plus récente.

### Ce qu'un autre projet a mesuré sur DHU (22/12)

[kalinjul/PowerTrip, pull request 231](https://github.com/kalinjul/PowerTrip/pull/231) a journalisé une vraie dictée Android Auto (Pixel 7, DHU). L'hôte vide le champ avant chaque texte partiel, **valide la dictée avant sa fin**, vide parfois le champ juste après, puis envoie le texte final comme une simple modification. Même symptôme que chez nous : texte reconnu, champ vide, aucun résultat. L'ancien écran VoltNav perdait bien le texte dans cet ordre ; `SearchScreenTest` le rejoue. C'est l'explication la plus probable, pas une preuve pour la e-208.

Limite de l'hôte constatée par ce projet : quand Android Auto a vidé le champ, il ignore souvent le texte renvoyé par l'app. Les résultats sont justes mais le champ reste vide. VoltNav met donc aussi le texte entendu dans l'indication grise du champ (à vérifier sur DHU).

Une phrase naturelle est comprise : « emmène-moi à Chartres » cherche « Chartres » (`SpokenDestination`, français et anglais).

### Un seul micro ; essai du micro VoltNav dans l'Aide

Décision de Guillaume (22/12) : une seule recherche vocale, celle d'Android Auto. Le micro VoltNav n'est plus dans la recherche. Il reste **temporairement** dans Paramètres > Aide > « Essai du micro (diagnostic) », à l'arrêt, versions de test (debug) seulement : `RECORD_AUDIO` n'est déclarée que dans `app/src/debug`, et une APK publique qui la déclarerait est refusée (`volt-public-apk-check.gradle`). À supprimer une fois la dictée d'Android Auto validée en voiture (`VoltCarVoice`, sa ligne dans `HelpScreen`, la permission).

| Point | État |
|---|---|
| Règles Android Auto | L'API est officielle (`CarAudioRecord`) et suit la [page de Google](https://developer.android.com/training/cars/apps/library/car-microphone) : permission demandée à l'usage, focus audio avant d'enregistrer, arrêt à sa perte. |
| Google Play | Rien à déclarer tant que le micro reste dans les versions debug. S'il devait être publié : fiche Sécurité des données et politique de confidentialité à compléter, car le moteur du téléphone peut envoyer le son sur Internet. |
| Guidage | Une consigne ou un appel coupe l'essai (testé en JVM). L'essai ne coupe jamais une consigne à venir, mais une consigne en cours s'arrête au moment de l'appui. |
| Musique | Focus exclusif et temporaire, rendu après un texte, une erreur, un silence du moteur ou la sortie de l'écran (testé en JVM). La reprise dépend ensuite de l'app de musique : à vérifier en voiture. |
| Moteurs | Moteur hors ligne s'il annonce la langue, sinon moteur par défaut. Tous n'acceptent pas un son fourni par l'app (`EXTRA_AUDIO_SOURCE`) : un refus donne un message et un code dans le diagnostic, avec la liste des moteurs du téléphone. S26 inconnu. |
| Sans Internet | Marche en principe si la langue est installée dans le moteur hors ligne d'Android ; sinon le message le dit. Non essayé. |
| Téléphone verrouillé | **Inconnu.** Le micro est celui de la voiture, mais Android limite la permission micro aux apps au premier plan et peut refuser. Le diagnostic note « phone locked ». La permission elle-même se donne téléphone déverrouillé. |

La dictée d'Android Auto ne dépend d'aucune de ces permissions : micro, musique, verrouillage et moteur y sont gérés par Google. Seuls les points 1 et 2 du protocole la concernent.

### Diagnostic

Paramètres > Aide sur l'écran de la voiture, ligne « Dernière recherche en voiture » : aucun texte reçu d'Android Auto / texte reçu, pas de réponse / aucun résultat / résultats trouvés, et l'application qui a installé VoltNav. Le détail (`aa.search`, `aa.voice` : durées, longueurs, nombre d'envois, codes d'erreur, version de l'hôte) va dans le diagnostic local du téléphone. Le texte recherché n'est jamais enregistré.

### Véhicule et batterie

Un appui sur la batterie ouvre deux lignes : le véhicule, et la batterie (niveau, origine et âge, autonomie). Toucher la batterie corrige le niveau par pas de 5 points (impossible si l'OBD2 mesure en direct) ; le niveau exact et tous les autres réglages restent sur le téléphone. Toucher le véhicule en change s'il y en a plusieurs. Les deux exigent l'arrêt (`ParkedOnlyOnClickListener`), et changer de véhicule est refusé pendant un guidage. Les données sont celles du téléphone (`VoltGarage`, `VoltSetup.enterManual`).

Questions au conducteur : la voiture affiche la question en attente du tableau commun (`DriverQuestions.board`, fil énergie), avec les mots du téléphone (`VoltQuestionText`), et n'a aucune règle à elle.

- En guidage : une alerte de 30 s au plus avec deux boutons (`VoltCarQuestion`). Fermée ou expirée, elle ne répond rien.
- Une seule alerte par question (`QuestionAlert`, `libs/ev`, prévu aussi pour CarPlay) : ni de nouveaux chiffres, ni un itinéraire recalculé, ni une reconnexion ne la ramènent. Elle revient si le conducteur a répondu et que la logique énergie repose la question, si elle devient critique, ou après 10 minutes sans objet.
- Critique (`DriverQuestion.critical` : le véhicule risque de ne pas arriver) : triangle rouge. Un conseil n'a pas de signe.
- Ajout de l'arrêt : la voiture annonce « ajout en cours », puis « arrêt ajouté » ou « arrêt non ajouté, l'itinéraire continue ».
- Niveau à vérifier sur longue route : « C'est bon » ou « Corriger », qui ouvre quatre lignes (−5, −2, +2, +5) utilisables en roulant. La liste ne se redessine pas et se ferme avec sa question. Dans l'écran Véhicule et batterie, les corrections sont déjà sous la question.
- Ensuite : la question reste en haut de l'écran Véhicule et batterie, avec toutes ses réponses. Hors guidage, c'est son seul emplacement.
- Une réponse donnée sur un écran la retire de l'autre, page ouverte comprise. Entrer un niveau exige l'arrêt.
- Posée aujourd'hui : la recharge en route. La confirmation du niveau, le niveau après une recharge et la charge à destination sont prêtes à l'affichage, le fil énergie ne les pose pas encore.

L'écran suit la motorisation du véhicule sélectionné (`Powertrain`). Essence, diesel, hybride simple : ni batterie ni recharge, le bouton de la carte devient « Véhicule », les catégories proposent le carburant au lieu des bornes, et rien n'est affiché sur la batterie pendant le guidage. Hybride rechargeable : bornes et carburant. Sans véhicule choisi : électrique, comme avant.

Essence, diesel, hybrides : une ligne « Carburant » dit ce qui reste, d'où vient le chiffre (saisi, estimation), l'autonomie ou le plein à prévoir, puis les litres, la consommation et le coût du trajet (`VoltFuel`, `VoltFuelText`, fil énergie). Un chiffre manquant est demandé, un prix inconnu n'est pas affiché. Le niveau se saisit sur le téléphone. La station proposée en route (`AddFuel`, critique seulement si la panne sèche menace) et « Avez-vous fait le plein ? » (`FuelFilled`) passent par la même alerte et le même écran que les recharges.

### Aspect des écrans (6.1)

L'hôte dessine les écrans : VoltNav choisit les icônes, les couleurs proposées, les textes et leur ordre, rien d'autre.

- Toute icône passe par `VoltCarIcons`. Une icône au trait est teintée par l'hôte (`IMAGE_TYPE_ICON`, `CarColor.DEFAULT`). Sans cela, nos traits blancs restent blancs et disparaissent sur un écran clair, de jour.
- Les tuiles (`ic_volt_tile_*`, grille de 48) portent leur propre disque et ne sont jamais teintées. Bleu : partir quelque part (Domicile, Travail, Recherche). Ardoise : le reste. Vert : recharge, comme sur le téléphone.
- Un seul bouton plein par écran, bleu VoltNav `#0A72E8` de jour comme de nuit : le blanc y reste lisible (4,6:1).
- Jaune et triangle : à vérifier avant de partir. Rouge et triangle : le véhicule risque de ne pas arriver.
- Une tuile a la place d'un mot : libellé court (« Recharge »), la recherche garde le nom complet de la catégorie.
- Écran du trajet : titre fixe « Trajet » et ligne « Itinéraire » toujours là, pour que l'hôte compte un nouvel état comme un rafraîchissement.

Vérifié sur des rendus dessinés par nos soins à partir des vrais templates, qui imitent l'hôte. À revoir sur DHU, de jour et de nuit, puis sur l'écran Peugeot.

### Aucun bouton ne s'appuie tout seul

Un bouton marqué `Action.FLAG_DEFAULT` est pressé par l'hôte de Google au bout d'un court délai. Vu le 27/12 dans la voiture simulée (Android Automotive) : « Démarrer » a lancé le guidage et « Télécharger » le téléchargement d'une carte, sans personne. Le même drapeau aurait lancé « Démarrer quand même » vers une destination hors de portée. Il est retiré des deux écrans. Inconnu : si l'hôte d'Android Auto fait de même.

### Événements routiers (Bison Futé)

Mêmes règles que le téléphone (`RoadEventsAlongRoute`, `RoadEventRules`, puis `RoadEventsAhead` et `RoadEventsBoard`, `libs/ev`). `TrafficCenter` les publie pendant le guidage, si le réglage « Afficher les infos trafic » du téléphone est allumé et si l'app connaît un serveur VoltNav qui fournit le fichier national.

- Paramètres > « Événements sur l'itinéraire », en guidage et s'il y en a : les plus proches d'abord, avec distance, état (confirmé, non confirmé, prévu, ancien), producteur et heure. La ligne prend la place de la translittération, car l'hôte peut limiter la liste à 6 lignes.
- Alerte de 10 s, sans voix, une fois par événement : seulement une fermeture, un accident, un obstacle ou un ralentissement **confirmé** à moins de 10 km, et jamais par-dessus une question au conducteur.
- Sens de circulation : rien d'ajouté si l'événement concerne le sens suivi, « Sens opposé » et aucune alerte s'il concerne l'autre, « Sens de circulation non vérifié » si le fichier ne permet pas de le savoir (`RoadEventOnRoute.sameWay`).

### Déconnexion et reconnexion

Quand la session voiture se ferme, la bibliothèque `androidx.car.app` demande elle-même à l'app d'arrêter la navigation. VoltNav retire son rappel avant que cette demande n'arrive : l'itinéraire et le guidage restent sur le téléphone (`VoltCarDisconnectTest`, avec le vrai `NavigationManager`). À la reconnexion, l'écran de guidage reprend l'itinéraire en cours et la question en attente, sans rejouer une alerte déjà fermée. **Inconnu** : si Android Auto envoie un arrêt explicite avant de couper la liaison, VoltNav le suit et arrête le guidage, car rien ne le distingue d'un arrêt voulu. Étape 9 du protocole.

### Continuité entre le téléphone et la voiture

Le téléphone et la voiture partagent le même trajet en mémoire : destination, itinéraire choisi, étapes, recharges, véhicule, batterie, préférences. Un seul écran a la carte à la fois.

| Situation à l'ouverture dans la voiture | Ce que montre la voiture |
| --- | --- |
| VoltNav fermé, ou téléphone verrouillé (même si VoltNav s'affiche par-dessus le verrouillage), ou une autre app devant | « Trajet » avec « Démarrer », ou le guidage en cours, sans rien toucher |
| VoltNav visible sur le téléphone, trajet prêt | « Démarrer le trajet préparé » |
| La voiture guidait, la liaison s'est coupée puis revient, guidage toujours en cours | rien à toucher : la carte et le guidage reviennent dans la voiture |
| VoltNav visible sur le téléphone, guidage repris ou lancé là | « Reprendre la navigation » |
| VoltNav visible sur le téléphone, trajet incomplet (batterie, itinéraire, portée) ou absent | « Afficher dans la voiture », puis « Trajet » dit ce qui manque |
| Trajet repris, recharges pas encore vérifiées | Aucun « Démarrer » : la voiture suit `VoltTripPrep.canStart()`, comme le téléphone |
| Trajet fermé ou guidage terminé sur le téléphone pendant que la voiture attend | Le bouton change aussitôt ; la voiture revient à la carte, sans l'ancien trajet, et l'écran de guidage est fermé |
| « Démarrer » refusé (position attendue, départ prévu plus tard) | La voiture le dit : le message du téléphone n'est vu de personne |

Un trajet préparé ne démarre jamais seul. Au débranchement, le téléphone reprend la carte avec le même trajet. Si Android a fermé VoltNav entre-temps, le trajet est recalculé : l'itinéraire choisi à la main peut redevenir le principal, et un niveau de batterie saisi depuis plus de 30 minutes est redemandé.

Preuve : tests sur ordinateur (`AndroidAutoSessionContinuityTest`, `DisplayManagerTest`). À voir dans Android Auto : préparer un trajet, verrouiller le téléphone, brancher ; débrancher en guidage, rebrancher ; refaire les deux avec VoltNav ouvert sur le téléphone. Guidage repris sur le téléphone (« Continuer »), puis arrêté là : la voiture ne doit plus annoncer de guidage, ni dans son lanceur ni au tableau de bord.

### Protocole d'essai

DHU, dans la campagne Alpha 6 (fil Application) :

1. Recherche > micro du champ > « Chartres », puis « Emmène-moi à la gare d'Orléans ». Attendu : résultats, et texte visible dans le champ ou en gris. Puis « Zorblax » deux fois de suite, puis « Chartres » : « Zorblax » vide l'ancienne liste, la seconde demande cherche de nouveau (`aa.search` dans le journal), et « Chartres » revient.
2. Aide > « Dernière recherche en voiture ». Attendu : « texte reçu, résultats trouvés ».
3. Même dictée avec une musique en cours, puis pendant un guidage, puis téléphone verrouillé, puis en mode avion.
4. Aide > « Essai du micro (diagnostic) » : permission, puis « Chartres », mêmes quatre situations. Avec la commande DHU `mic reject on` : message clair, musique qui reprend.
5. Batterie > corriger le niveau, enregistrer : même valeur sur le téléphone.
6. Véhicule essence sélectionné : aucune batterie sur la carte, en guidage ni dans l'écran véhicule ; catégorie carburant présente. Revenir à la e-208 : tout réapparaît.
7. Guidage simulé avec une batterie trop basse : alerte de recharge, « Continuer » la retire du téléphone ; recommencer, répondre sur le téléphone ; recommencer, laisser expirer puis répondre depuis l'écran batterie ; « Ajouter l'arrêt » garde le guidage actif, les étapes et la destination, et la voiture annonce le résultat. Conseil sans signe, risque de ne pas arriver avec triangle rouge. Après « Continuer », rien ne revient tant que l'arrivée prévue ne perd pas 3 points.
8. APK release : `checkGoogleReleaseApkPermissions` et `checkGoogleReleasePublicApkManifest` passent, ni ligne « Essai du micro », ni ligne « Données fournies par la voiture ».
9. Guidage avec une étape, question de recharge fermée : couper la DHU (fermer la fenêtre, puis débrancher le câble), attendre une minute, reconnecter. Attendu : guidage continu sur le téléphone, même étape et même destination dans la voiture, pas d'alerte rejouée, question toujours dans l'écran véhicule. Si le guidage s'arrête, garder le logcat (`onStopNavigation`).
10. Véhicule diesel avec niveau saisi : ligne « Carburant » identique aux chiffres du téléphone. Niveau trop bas pour le trajet : station proposée, « Ajouter l'arrêt » garde le guidage, puis question du plein après l'arrêt.
11. Réglage trafic allumé et serveur en service : guidage simulé passant près d'un accident confirmé. Attendu : une alerte, sans voix, avec producteur et heure ; la même information dans Paramètres > « Événements sur l'itinéraire » ; rien après l'avoir dépassé.

VoltNav 6.1, sur la DHU (tests JVM seulement à ce jour) :

12. Destination hors d'autonomie directe, véhicule électrique, niveau connu : « Vérification de l'autonomie et des recharges… » sans bouton « Démarrer », puis le nombre de recharges et le bouton. Le guidage passe par les mêmes bornes que sur le téléphone. L'écran ne doit ni clignoter ni se fermer (limite de templates de l'hôte).
13. Même trajet, niveau inconnu : bouton « Indiquer la batterie » à la place de « Démarrer » ; niveau enregistré, retour : la préparation reprend seule.
14. Destination impossible (niveau très bas, aucune borne atteignable) : avertissement et « Partir quand même ». Changer le niveau sur le téléphone, puis appuyer aussitôt sur l'ancien bouton : « Le trajet vient de changer », aucun guidage.
15. Localisation du téléphone coupée, choisir une destination : « En attente de votre position ». La rallumer : l'itinéraire se calcule sans autre geste.
16. En guidage, couper la localisation : « Position perdue » (message et texte près de l'arrivée), panneau de vitesse masqué. Même chose après 30 secondes sans position. La rallumer : tout revient.
17. Mode avion, départ vers une région absente ou calcul en échec : « Réessayer » relance le calcul.
18. Reprise depuis la voiture seule (application arrêtée, téléphone non ouvert) : avec position, puis localisation coupée. Attendu : même trajet, même véhicule, mêmes arrêts, en préparation ; « Démarrer » seul lance le guidage, et seulement depuis la position actuelle. Refaire avec l'application tuée deux fois, une recharge ouverte, un trajet de plusieurs heures avec deux arrêts, puis un trajet fermé dans la voiture (il ne revient pas).
19. Catégorie « Recharge » : la liste arrive d'un coup, complète, sans « rien trouvé » passager.
20. Trajet avec recharge : même durée dans la voiture et sur le téléphone avant de démarrer.
21. Options de trajet changées en guidage : un message dit qu'elles s'appliquent au prochain calcul.
22. Question de batterie affichée à l'entrée d'une zone de danger : la question reste, l'alerte de zone vient après.
23. Destination envoyée à VoltNav pendant un guidage : « Changer de destination ? ». « Continuer » garde le guidage, « Changer » prépare le nouveau trajet.
24. Arrivée : l'annonce est entendue en entier ; un guidage arrêté en route se tait tout de suite.
25. Trajet préparé avec plusieurs itinéraires et une recharge : icône d'itinéraire en haut de l'écran « Trajet ». Attendu : mêmes itinéraires que sur le téléphone, le choisi coché, puis les recharges prévues. En choisir un autre : le téléphone change aussi, et inversement.
26. En guidage avec recharge, écran Véhicule et batterie : ligne « Prochaine recharge », même borne et même niveau que sur le téléphone, distance qui baisse.
27. Recherche à la voix : « Rentrer à la maison », puis « Trouve une borne près d'ici ». Attendu : Domicile en premier (ou l'invitation à le définir), puis des bornes.
28. VoltNav fermé, demander à l'Assistant ou à Gemini « Navigue vers Chartres avec VoltNav ». Sans voix : `adb shell am start -a androidx.car.app.action.NAVIGATE -d "geo:0,0?q=Chartres"` n'essaie que le téléphone ; sur la DHU, passer par le micro. Attendu : la destination n'est pas perdue au démarrage.
29. Même demande pendant un guidage : étape 23. « Ajoute une étape à… » : message clair, guidage inchangé.
30. Le plus long parcours : Accueil, Catégories, Recharge, une borne, puis Options ; retour ; Itinéraires et recharges ; retour ; « Indiquer la batterie » et corriger le niveau. Recommencer depuis une liste de favoris. Attendu : jamais d'erreur ni de fermeture. L'accueil peut passer un instant.
31. Écran « Trajet » ouvert par ce même parcours : changer cinq fois une option de trajet, puis toucher cinq lieux de suite sur la carte. Attendu : jamais d'erreur ni de fermeture.
32. Voix, téléphone en français : consignes à 100, 250, 750 m et 1,5 km. Attendu : « Dans cent mètres », « Dans un kilomètre et demi », et « Prenez la sortie 12 » plutôt que « Sortie sur 12 ».
33. Trajet, Options : « Éviter les petites routes », « Éviter Paris », « Éviter les grandes villes » à côté des péages et des autoroutes. En activer un, revenir : l'itinéraire est recalculé et le téléphone montre le même choix. L'hôte accepte souvent six lignes : « Éviter les routes non pavées » n'apparaît alors que si elle est active, le téléphone garde tout.
34. Ouvrir Itinéraires et recharges dès la première route affichée : quand d'autres routes arrivent, la liste se ferme avec un message, et les montre toutes une fois rouverte.
35. Guidage vers une sortie d'autoroute puis une bifurcation, de jour et de nuit. Attendu : à moins de 300 m (360 m à 130 km/h), une image fixe de l'embranchement dans la carte de guidage, avec la bonne branche en couleur ; elle disparaît après. Noter ce que l'hôte cache pour la montrer (voies, étape suivante, heure d'arrivée).
36. Guidage avec la batterie connue. Attendu en plein écran : la carte de trajet d'Android Auto en bas à gauche, avec sa croix, et la pastille de VoltNav à sa droite, sur la même ligne basse, sans la toucher : le picto, « 48 % » et « À l'arrivée ». Après un appui : ni l'une ni l'autre ne bouge ; « 62 % » avec sa batterie, son et réglages en haut à droite, sans deuxième croix. Toucher « 62 % », puis « +2 » : le niveau change et le guidage revient. En vue partagée avec la musique : pas de pastille, « Arr. 48 % » à la suite des minutes. Avec le simulateur de batterie : arrivée basse en jaune, sous 5 % en rouge, deux lignes (borne, arrivée) avec un arrêt prévu, « Recharge nécessaire » en rouge sur la carte. Avec un véhicule thermique : ni pastille ni niveau. De jour et de nuit, et sur un écran à molette.
37. Sans aucun véhicule choisi (« Plus tard » au premier lancement). Attendu : bouton « Véhicule » et non « Batterie ? », écran véhicule sans ligne batterie, bornes et stations dans les catégories, guidage sans information de batterie. Puis avec une électrique sans OBD2 et un niveau saisi à l'arrêt : l'icône à crayon pour la valeur saisie, puis estimée en roulant.
38. Écran « Trajet », avec puis sans recharge prévue. Attendu : l'itinéraire entier, recharges et autres itinéraires compris, dans la partie de la carte que la fiche laisse libre. Déplacer la carte : elle reste où on l'a mise, même quand une recharge s'ajoute ; elle est cadrée de nouveau pour une autre destination. Retour : la carte revient sur la voiture.

Voiture à l'arrêt (Guillaume, APK consolidée, 5 minutes) : étapes 1 et 2, puis 4 seulement si aucun texte n'arrive, puis 5. Finir par partager le diagnostic depuis le téléphone.

| Ligne d'Aide après l'étape 1 | Conclusion |
|---|---|
| aucun texte reçu d'Android Auto | l'hôte n'a rien transmis : comparer avec la même révision installée par Google Play |
| texte reçu, pas de réponse / aucun résultat | défaut côté VoltNav, à corriger avec le diagnostic |
| texte reçu, résultats trouvés, mais écran vide | défaut d'affichage du template |

Comparaison King Installer / Google Play : même commit, même téléphone, même voiture, étapes 1 et 2 seulement, une installation après l'autre. Google Play re-signe l'APK : l'installation précédente doit être désinstallée, donc exporter les données avant.

Critères de Google un par un, et règle des cinq écrans : [ANDROID_AUTO_CONFORMITE.md](ANDROID_AUTO_CONFORMITE.md).

## Limites des templates (vérifiées dans `androidx.car.app` 1.8.0-alpha02)

- `NavigationTemplate` et `MapWithContentTemplate` limitent leur barre d'actions à 4 actions (une seule primaire, couleur de fond réservée à la primaire). En navigation, VoltNav en occupe 2 (voix, réglages) ; une autre sert à la batterie, ou à la simulation de route en debug si la batterie est inconnue.
- `NavigationTemplate` n'a pas de zone de texte libre. Le seul texte libre près de l'arrivée est le texte de trajet du `TravelEstimate` ; sur l'écran de la e-208, il s'affiche sur sa propre ligne, au-dessus de la durée. Il accepte une icône et les couleurs standard d'Android Auto, rien d'autre.
- La carte est une surface dessinée entièrement par l'app (`ACCESS_SURFACE`) : le style de carte Volt et le marqueur voiture y passent par le même moteur que sur le téléphone.
- Les écrans de liste sont limités en nombre d'éléments et bloqués en roulant selon l'hôte. VoltNav ne contourne pas ces règles.

## Méthodes de test

### 1. Desktop Head Unit (DHU) : à faire en premier

Sur un PC Windows avec le téléphone en USB (sous WSL2, la DHU ne voit ni l'écran ni l'USB : la lancer depuis Windows).

1. Android Studio > SDK Manager > SDK Tools > « Android Auto Desktop Head Unit Emulator ». Il s'installe dans `%LOCALAPPDATA%\Android\Sdk\extras\google\auto\`.
2. Téléphone : Paramètres > Applications > Android Auto > « Paramètres supplémentaires dans l'application » > À propos > toucher 10 fois « Version et autorisations » > OK. Puis menu ⋮ > « Démarrer le serveur de l'unité principale ».
3. Installer l'APK VoltNav Debug (`adb install -r VoltNav-*-google-debug.apk`), écran du téléphone déverrouillé.
4. PowerShell :
   ```
   adb forward tcp:5277 tcp:5277
   cd $env:LOCALAPPDATA\Android\Sdk\extras\google\auto
   .\desktop-head-unit.exe
   ```
   Variante recommandée par Google pour la DHU 2.x : `.\desktop-head-unit.exe --usb` (peut nécessiter le pilote WinUSB et gêner adb ; revenir à `adb forward` en cas de souci).
5. Résolution de la Peugeot (à confirmer) : fichier `%USERPROFILE%\.android\headunit.ini` avec `[general]`, `resolution = 1280x720` (ou `800x480`), `dpi = 160`. Modèles dans `extras\google\auto\config\`.
6. Touches utiles : `N` bascule jour/nuit, `Shift+N` jour, `Ctrl+N` nuit.

Si VoltNav n'apparaît pas dans la DHU, c'est probablement la règle de source d'installation décrite au point 3 : installer avec King Installer ou passer par le partage interne Play.

Simulation de trajet sans rouler (n'importe quelle version, une fois le guidage lancé) :

```
adb shell dumpsys activity service fr.hexoria.volt.debug/app.organicmaps.car.AndroidAutoService AUTO_DRIVE
```

C'est le rappel officiel `onAutoDriveEnabled` d'Android Auto : la position suit l'itinéraire entre 25 et 50 km/h jusqu'à la fin de la session. Il remplace le bouton « Simulate Route » quand la batterie occupe la 4e place.

### 2. Installation locale (adb, fichier APK)

Suffisante pour le téléphone et normalement pour la DHU. **Pas pour la voiture** : selon la documentation Google (« Test Android apps for cars », section « Allow unknown sources »), l'option « Sources inconnues » d'Android Auto vaut pour les apps média, messagerie et stationnement, mais **pas pour les apps construites avec la Car App Library**, dont VoltNav. Pour un écran de voiture, l'app doit venir d'une source de confiance comme Google Play. L'ancienne version de ce document disait le contraire ; elle était fausse.

### 3. King Installer : méthode expérimentale actuelle

King Installer installe un APK en se déclarant comme le Play Store ; Android Auto considère alors l'app comme fiable. C'est ainsi que VoltNav Debug est apparu dans le lanceur Android Auto du S26 Ultra le 16/12/2026.

- Aucune dépendance dans le code : VoltNav ne détecte ni n'exige King Installer.
- Contournement côté téléphone uniquement, à usage personnel. Android Auto peut le bloquer à tout moment par une mise à jour.
- Mettre à jour VoltNav avec la même méthode (une installation adb remet la source à « inconnue »).
- L'APK debug de la CI est toujours signé avec `android/app/debug.keystore` : une nouvelle version s'installe par-dessus sans perdre les cartes.

### 4. Google Play : partage interne d'application (méthode officielle la plus rapide)

- Compte Google Play Console (frais d'inscription uniques, vérification d'identité).
- Créer une app dans la Console, puis Configuration > Partage interne d'application. Google accepte les APK et AAB **debug** et n'impose pas de versionCode nouveau ; pas d'examen Google.
- Le fichier est re-signé avec un certificat de test Google : il ne peut pas remplacer une installation signée avec la clé debug. Désinstaller d'abord (les cartes sont à retélécharger).
- Sur le téléphone : Play Store > Paramètres > À propos > toucher 7 fois la version > activer « Partage interne d'application », puis ouvrir le lien.
- Liens valables 60 jours, 100 téléchargements par lien.
- À vérifier lors de la création : l'id du paquet envoyé doit sans doute être celui de l'app de la Console. Le build debug est `fr.hexoria.volt.debug`, la future version publique `fr.hexoria.volt`.

### 5. Google Play : test interne (étape suivante)

Piste de test interne, jusqu'à 100 testeurs, sans examen préalable. Exige un AAB **release** (non debug), donc une clé de signature d'envoi et la signature d'application Play. VoltNav n'a pas encore de clé release : à créer sur le PC de Guillaume, jamais dans le dépôt. En release, `CarAppServiceBase` n'accepte que les hôtes de la liste d'Android Auto (`hosts_allowlist_sample`) ; en debug, il accepte tout hôte, comme upstream.

À noter : la vérification des développeurs Android (applications installées hors adb sur les appareils certifiés) s'étend au monde entier en 2027 ; adb reste exempté. Un compte Play Console vérifié couvre aussi ce point.

## Essai dans la Peugeot

Procédure pas à pas : `ANDROID_AUTO_REVIEW_REPORT.md`, section « Protocole d'essai en voiture ».

## Points encore inconnus

- Affichage réel du texte près de l'heure d'arrivée sur l'écran Peugeot.
- Cohabitation Bluetooth OBD + Android Auto filaire (coupure audio, perte de liaison).
- Comportement téléphone verrouillé et déconnexion/reconnexion du câble (le code upstream gère la reprise ; jamais vérifié avec VoltNav).
- Vulkan ou OpenGL sur la surface de la voiture : la carte Android Auto est rendue par le même moteur que le téléphone, sur un écran virtuel. Le plantage Vulkan corrigé en 3771137d concernait les deux.
