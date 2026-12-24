# Alpha 6.1 : revue des écrans (23/12/2026)

Base : 1 748 rendus d'ordinateur (320 à 1 000 dp, texte de 100 à 200 %, jour, nuit, paysage). Un rendu ne montre ni la vraie
carte, ni les gestes, ni la fluidité : ces points restent à juger sur le S26.

Gravité : **P0** gêne la conduite ou trompe · **P1** fait perdre du temps ou la confiance · **P2** finition.
État : **fait** dans cette branche · **6.1** prévu, avec son lot dans le [plan](ALPHA61_PLAN.md).

## Constats communs

| Gravité | Défaut | Cause probable | Correction | État |
|---|---|---|---|---|
| P1 | Bleu et cyan servent tous deux de couleur principale, vert et orange changent de sens selon l'écran | écrans écrits à des dates différentes | un rôle par couleur ([design](ALPHA61_DESIGN.md) §2) | 6.1, lot 2 |
| P1 | Trois styles de boutons pour des actions de même rang | styles choisis écran par écran | un bouton principal par écran, le reste en discret | 6.1, lot 2 |
| P1 | Texte secondaire en 11 à 13 sp, y compris en guidage | tailles en dur | 14 sp au moins hors conduite, 16 sp en conduite | 6.1, lot 2 |
| P1 | 95 dialogues, dont des choix sans bouton | dialogue par défaut d'Android | feuille basse à boutons pour choisir ; dialogue réservé aux pertes de données | 6.1, lot 2 |
| P2 | 139 textes de plus de 120 caractères | explications juridiques et techniques dans l'écran | une phrase, puis « En savoir plus » | 6.1, lots 2 et 5 |

## Écran par écran

| Écran | Gravité | Défaut | Cause probable | Correction | État |
|---|---|---|---|---|---|
| Premier démarrage | P0 | L'inscription n'apparaissait pas dans l'APK privée | condition liée à la variante Google Play | choix visible au premier écran | **fait** |
| Premier démarrage | P1 | Position demandée au lancement, fenêtres véhicule et testeurs posées sur la carte | trois ajouts indépendants | trois écrans dans l'ordre, position demandée seulement pour trouver les cartes | **fait** |
| Accueil | P1 | « Saisi il y a 15 min » en orange alors que tout va bien | toute donnée non mesurée était traitée comme une alerte | orange seulement si ancien, inconnu ou simulé | **fait** |
| Accueil | P1 | Panneau replié d'environ 27 % de la hauteur | recherche, véhicule et raccourcis empilés | une ligne véhicule, raccourcis au geste | 6.1, lot 2 |
| Accueil déplié | P2 | Titres « Récents » et « Mes lieux » avec leurs actions quand la liste est vide | titres affichés sans condition | masquer le titre vide | 6.1, lot 2 |
| Recherche | P1 | Deux croix côte à côte : effacer et fermer | champ hérité et barre ajoutée | flèche de retour à gauche, une seule croix | 6.1, lot 4 |
| Recherche | P2 | Onglets Historique et Catégories hérités | base Organic Maps | une liste : récents puis catégories | 6.1, lot 4 |
| Recherche | P2 | « Effacer l'historique » ressemble à un résultat | même modèle de ligne | action discrète dans l'en-tête | 6.1, lot 4 |
| Fiche lieu | P2 | Distance « à vol d'oiseau » alors que l'on conduit | calcul immédiat | garder, puis remplacer par le temps de route quand il est connu | 6.1, lot 4 |
| Borne | P1 | « Station IRVE à moins de 25 m » en tête | terme de la source affiché tel quel | nom de l'opérateur ; la source reste en bas | 6.1, lot 4 |
| Borne | P2 | « Disponibilité inconnue » bien visible | choix d'honnêteté | conserver | — |
| Préparation | P1 | Détail : trois icônes sans libellé à côté de Démarrer | barre d'outils héritée | un menu « Options » libellé | 6.1, lot 3 |
| Préparation | P1 | Marche, transports, vélo et règle proposés d'emblée | modes d'Organic Maps | voiture par défaut, autres modes dans Options | 6.1, lot 3, accord de Guillaume |
| Préparation | P1 | Durée, arrivée et charge répétées dans les cartes et la chronologie | composants ajoutés sans retrait | un résumé, puis la chronologie | 6.1, lot 3 |
| Préparation | P2 | Carré blanc vide sur la carte | bouton affiché avant son icône ; à confirmer sur appareil | masquer sans icône | 6.1, lot 3 |
| Comparaison | P1 | Trois cartes très semblables | tous les champs au même niveau | montrer l'écart : « 12 min de plus, 1 recharge de moins » | 6.1, lot 3 |
| Guidage | P0 | Panneau d'environ 27 % replié et 53 % déplié | trois cases d'énergie en plus de l'heure | une ligne : arrivée, distance, charge à l'arrivée ; le prochain arrêt au-dessus quand il approche | 6.1, lot 3 |
| Guidage, texte à 200 % | P0 | Panneau d'environ 45 % de l'écran | trois cases empilées | même correction, une case au plus | 6.1, lot 3 |
| Guidage déplié | P1 | « Voix », « Réglages vocaux » et « Paramètres », puis six petites icônes | menus réunis sans tri | Son, Ajouter un arrêt, Vue d'ensemble, Arrêter | 6.1, lot 3 |
| Guidage | P1 | Barre de lieux à gauche en permanence | raccourcis d'exploration | la montrer après un toucher de la carte | 6.1, lot 3 |
| Fin de guidage | P1 | « Arrêter la navigation ? » : trois lignes sans hiérarchie | liste de dialogue par défaut | feuille à trois boutons, « Continuer » en premier | 6.1, lot 3 |
| Véhicule | P1 | Mur de texte en deux colonnes étroites sous l'autonomie | explications ajoutées à chaque correction | chiffres et fourchette visibles, reste dans « Comprendre ces chiffres » | **fait** |
| Véhicule | P1 | Titre « Véhicule électrique » pour une voiture essence | titre d'avant les motorisations | « Véhicule et énergie » | **fait** |
| Garage | P1 | Supprimer juste à côté de Modifier | actions sur la même ligne | supprimer dans la fiche du véhicule | 6.1, lot 2 |
| OBD2 | P2 | Le laboratoire est la première action | outil de développement | assistant d'abord, laboratoire dans Avancé | 6.1, lot 2 |
| Recharge | P2 | Barre de charge verte, cyan ou bleue selon l'écran | trois composants | un seul composant | 6.1, lot 2 |
| Cartes | P2 | L'aide cite encore les serveurs Organic Maps dans les APK de test | texte ancien | citer le serveur réellement utilisé | 6.1, lot 5 |
| Réglages | P1 | Trois interrupteurs expérimentaux parmi les réglages courants | ajoutés pour les essais | sous-page « Essais » | 6.1, lot 2 |
| Confidentialité | P1 | Un texte de 702 caractères | tout dit d'un bloc | une phrase par partage, détail à la demande ; textes juridiques inchangés | 6.1, lot 5 |
| Testeurs | P2 | Titre répété dans la barre et la page | gabarits superposés | un seul titre | 6.1, lot 5 |
| Signalement | P1 | Bloc technique au premier plan | utile au support | replié sous « Ce qui sera envoyé », toujours consultable avant l'envoi | 6.1, lot 5 |
| À propos, lancement | P2 | « Votre GPS électrique » alors que l'app gère essence et hybride | signature ancienne | nouvelle signature | accord de Guillaume |
| Paysage | P1 | Boutons étirés sur toute la largeur | mise en page de portrait | largeur bornée, panneau à gauche | **fait** au premier démarrage, lot 3 ailleurs |
| Android Auto | non jugé | Rien n'a été vu, même sur le DHU | aucun essai consigné pour l'Alpha 6 | session DHU avant toute retouche | 6.1, lot 6 |

## Ce qui est bon et doit rester

- Le panneau compact de préparation : destination, durée, arrivée, charge, deux actions.
- La feuille de reprise de trajet.
- La mention de l'origine des données et l'aveu quand une donnée est inconnue.
- Les cibles tactiles et le mode nuit, tenus sur presque tous les écrans.
