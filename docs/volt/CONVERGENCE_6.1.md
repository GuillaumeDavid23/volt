# VoltNav 6.1 : tableau de convergence

État au 27/12/2026, version candidate `de674636`, remise aussi pour essai sur téléphone ; elle n'a pas encore fait sa campagne complète sur émulateur. Le détail et la preuve de chaque point sont dans le [cahier des charges](CAHIER_DES_CHARGES_6.1.md). L'essai physique regroupé est dans [ESSAI_PHYSIQUE_6.1.md](ESSAI_PHYSIQUE_6.1.md).

**Rien de la 6.1 n'a encore été vu sur un vrai téléphone, en voiture ou dans Android Auto.** Les listes entre les marques « cahier » sont recalculées par `tools/volt/cahier.py`.

## 1. Par chantier

« Vu fonctionner » réunit l'émulateur et les services en ligne. Les autres colonnes d'état ne sont pas des preuves de fonctionnement. Les quatre dernières colonnes disent d'où viendra la prochaine avancée. Les demandes bloquées, reportées ou réglées par un document comptent dans le total sans colonne d'état.

<!-- cahier:chantiers -->

| Chantier | Sections | Demandes | Vu fonctionner | Tests seuls | Compilé seulement | Code à finir ou à brancher | Suite : code | Suite : émulateur | Suite : téléphone ou voiture | Suite : Guillaume ou extérieur |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Navigation et itinéraires | 1, 2, 3, 18, 19, 20 | 83 | 44 | 26 | 9 | 2 | 4 | 16 | 56 | 5 |
| Énergie et véhicules | 4, 5, 9, 10, 11 | 68 | 29 | 34 | 4 | 0 | 0 | 22 | 44 | 0 |
| OBD2 | 6 | 16 | 4 | 9 | 3 | 0 | 0 | 0 | 16 | 0 |
| Recherche et lieux | 12, 13 | 51 | 32 | 16 | 0 | 3 | 3 | 5 | 38 | 3 |
| Recharge | 7, 8 | 29 | 16 | 11 | 2 | 0 | 0 | 11 | 17 | 1 |
| Design, carte et écrans | 15, 16, 17, 23 | 60 | 45 | 7 | 7 | 1 | 0 | 5 | 53 | 2 |
| Android Auto et voix | 21, 22 | 29 | 2 | 16 | 7 | 0 | 0 | 0 | 26 | 2 |
| Testeurs et données | 25, 26, 27, 28 | 70 | 50 | 15 | 1 | 2 | 0 | 12 | 32 | 6 |
| Google Play | 31 | 17 | 1 | 1 | 6 | 4 | 1 | 2 | 0 | 9 |
| Serveurs, cartes et site | 14, 29, 30 | 60 | 47 | 6 | 0 | 6 | 6 | 6 | 11 | 8 |
| Tests et qualité | 32 | 38 | 21 | 1 | 4 | 4 | 3 | 7 | 8 | 2 |
| iPhone et idées pour plus tard | 24, 33 | 19 | 0 | 5 | 0 | 7 | 9 | 0 | 0 | 3 |
| **Total** |  | 540 | 291 | 147 | 43 | 29 | 26 | 86 | 301 | 41 |

<!-- /cahier:chantiers -->

## 2. Défauts restants

P0 : fait perdre ou trompe gravement. P1 : à régler avant les proches. P2 : gêne ou finition.

### P0

Aucun P0 connu et ouvert dans le code. Le plantage au démarrage avec Vulkan, apparu le 25/12 avec la PR 203, est corrigé (PR 206) et le démarrage a été revu sur émulateur. Un point empêche de déclarer le P0 clos : le plantage natif vu en roulant avec l'Alpha 5. Sa cause probable est corrigée (PR 154), son déclencheur n'a jamais été reproduit (O9). Il se juge sur le téléphone puis en voiture.

### P1

| Défaut ou manque | Points | Qui | Suite |
| --- | --- | --- | --- |
| Trois itinéraires : comparaison vue sur émulateur ; choix d'une route à péage et variantes trop proches à relever | 2.3, 2.4, 2.12, 2.13, M11 | Navigation, Application | émulateur |
| Cartes 261226 avec les zones de danger en service depuis le 27/12 ; alerte de zone à voir | 14.7, 18.11 | Application | émulateur |
| Pseudo obligatoire intégré, à voir à l'écran ; serveur pas encore mis à jour | 25.3 | Testeurs, Application, Guillaume | émulateur, puis serveur sur accord |
| Hybride rechargeable et station conseillée vues sur émulateur ; horaires, prix hors ligne et autonomie totale à relever | 9.13 à 9.17, 9.20, 10.5, 10.6, 32.20 | Énergie, Application | émulateur |
| Longs trajets sans autoroute : 420 calculs sur 420 aboutissent au banc (PR 211), à voir à l'écran | D4, D7 | Application | émulateur |
| Longs trajets électriques recalculés au banc, pas encore vus à l'écran | D1, D3, D5, D8, M3, M10, 7.13 | Énergie, Application | émulateur |
| Android Auto de la 6.1 jamais affiché, dictée comprise | section 21, A52 | Android Auto | simulateur puis voiture |
| Android Auto pouvait fermer VoltNav au cinquième écran d'affilée : corrigé et intégré, à voir | 21.1, 21.7 | Android Auto, Application | simulateur |
| Redémarrage pendant un trajet vu sur émulateur ; pendant une charge, pas encore joué | 7.21 | Application | émulateur |
| Répétition complète de l'effacement avec le compte pilote | 26.18, 27.20, 32.33, C4, C6 | Testeurs, Application | émulateur et serveur |
| Capture réseau avec et sans accord | 28.12, 28.13, 31.11, A45 | Testeurs, Application | PC |
| Installation neuve : le premier téléchargement de carte échouait en parlant de place manquante ; corrigé et intégré (PR 238), à rejouer | 14.10 | Testeurs, Application | émulateur |
| Essai sur Android 8 et 10 ; Android 13 fait | 31.13, 32.9 | Application | émulateur |
| Panne du serveur et alerte automatique | 29.13, 29.14, 29.23 | Application | code puis émulateur |
| Recherche « gare amiens » : bonne depuis Abbeville sur émulateur, mais depuis Amiens la gare principale ne sort que 4e (candidate ebbb1a22, lot de recherche 0039 compris) : Saint-Roch, en double, et la gare routière passent devant. Corrigé dans le lot 0040, 1re au banc et intégré, à rejouer | 12.7, 12.11, 17.13 | Application | émulateur |
| Ancien accès de test à remplacer | C5 | Guillaume | accord |

### P2

| Défaut ou manque | Points | Qui | Suite |
| --- | --- | --- | --- |
| Fiche de l'itinéraire sans véhicule : corrigée (PR 220), à rejouer ; la batterie après « Reprendre » est vue | 2.13, 20.9 | Application | émulateur |
| Revue visuelle du 26/12 (33 écrans, jour et nuit). Menus, réglages, cartes, recherche et premier lancement : corrigés et revus sur émulateur (candidate 37b02fac), fond des boutons compris (candidate ebbb1a22). Restent à revoir : titre coupé, feuilles jusqu'au bas de l'écran, couleurs de nuit des panneaux, heure lisible après le passage en nuit (PR 244) | 17.6, 17.7, 17.12, 17.13, 17.17, 17.23 | Écrans, Application | émulateur |
| Mention d'OpenStreetMap : la voiture et la feuille du trajet sont corrigées et revues (PR 245, candidate ebbb1a22) ; en recherche plein écran elle se posait sur l'heure, corrigé et intégré (PR 249), à revoir ; nom sous le zoom après le passage en nuit à revoir | 15.1, 17.23 | Écrans, Carte | émulateur |
| Niveau de batterie saisi à la main : expire après 30 minutes, parfois juste après que « Reprendre » l'a proposé (candidate ebbb1a22). Corrigé et intégré (PR 251), à rejouer | 20.1 | Énergie, Application | émulateur |
| Trajet qui traverse une carte absente : les cartes manquantes sont maintenant nommées (vu sur émulateur), mais après près de 3 minutes de calcul sur un ordinateur chargé | 14.10, 17.19 | Navigation, Application | téléphone |
| Vue d'embranchement aux sorties d'autoroute, redemandée par Guillaume le 26/12 : intégrée (PR 246), comme le tracé qui marque les sorties (PR 248) ; vues en rendu sur ordinateur seulement | R8 | Application | émulateur |
| Téléchargement de carte hors ligne : message et fichiers restants après annulation ; corrigé et intégré (PR 236), à rejouer | 14.17, 29.23 | Application | émulateur |
| Choix de la voiture : quand le clavier change le nom (« Kong » pour « Kona »), aucune voiture n'était trouvée. Vu deux fois sur l'émulateur de la CI, où il faisait échouer l'essai de recalcul ; une lettre fausse est maintenant acceptée, testé automatiquement | 11.8 | Écrans, Application | émulateur |
| Message « ne répond pas » au premier lancement, vu une fois en CI (de674636) : machine de test saturée, l'application attendait le processeur et n'était pas bloquée. Le chargement du moteur occupe quand même le fil principal, durée à mesurer | 32.1 | Écrans, Régressions | téléphone |
| Transitions vues sur émulateur, sans flash ; fluidité à mesurer, et images noires quand Android a ses animations coupées | 17.20, 15.21 à 15.24 | Écrans, Carte | téléphone |
| Lumière et profondeur de la carte, boussole à pied : intégrées, vues seulement en rendu sur ordinateur | 15.6, 15.7, 15.9, 19.9 | Carte, Application | émulateur puis téléphone |
| Carte noire environ 2 s au passage en nuit : corrigé et intégré (PR 206) | 16.4 | Carte, Application | émulateur |
| Première recherche à froid : environ 10 s sur émulateur, dont 6 s de lecture des cartes | 12.1, 12.28 | Recherche, Maps | téléphone |
| Faute de frappe dans un nom de commune : 90 % en tête au banc | 12.19, 12.29, S7 | Recherche | émulateur |
| Recherche avec Internet codée mais coupée : service autorisé le 27/12, à déployer sans historique des recherches | 12.3, 12.4, 12.27, 29.6 | Recherche, Application | développement |
| Routes fermées contournées : intégré ; le relais de trafic doit être mis à jour sur le serveur pour que cela serve | 3.4 à 3.6, T9 | Application | serveur, puis émulateur |
| À l'étranger : ni borne, ni péage, ni prix, ni recherche détaillée ; cartes à refaire | 14.13, 14.14, 32.17 | Maps, Énergie | cartes sur accord ; données étrangères après la 6.1, à confirmer par Guillaume |
| « Éviter les petites routes » : intégré, pas encore vu à l'écran ; « Éviter Paris » et « grandes villes » vus | 2.11 | Navigation, Application | émulateur |
| Choix des cartes dans l'invitation : intégré, à voir à l'écran | 14.9, 26.5 | Testeurs, Application | émulateur |
| Une nouvelle version des cartes fait tout retélécharger | 14.22, 33.9 | Maps | étude faite |
| Textes VoltNav en anglais dans les langues autres que le français : pas dans la 6.1. Le français et l'anglais sont complets (2 063 textes) ; chaque autre langue demande environ 13 500 mots relus par quelqu'un qui la parle, et les premiers testeurs parlent français | E10 | Écrans | après la 6.1, à confirmer par Guillaume |
| Mise à jour mensuelle des lieux écrite, jamais lancée en vrai ; cartes encore fabriquées à la main | 13.1, 13.19, 29.12 | Recherche, Guillaume | sources de janvier, puis accord |

Les autres points ouverts des audits demandent surtout un essai : ils sont dans la dernière partie du cahier des charges.

## 3. Ce qui reste à coder ou à brancher

<!-- cahier:code -->

- **1.17** Exploiter les données serveur pour enrichir la navigation lorsque Internet est disponible. Le trafic n'influence pas l'itinéraire.
- **3.4** Prendre en compte les routes fermées. Correctif du relais de trafic à mettre sur le serveur (déploiement courant, accord donné le 27/12), puis à voir sur émulateur.
- **3.5** Prendre en compte les travaux. Correctif du relais de trafic à mettre sur le serveur (déploiement courant, accord donné le 27/12), puis à voir sur émulateur.
- **3.6** Prendre en compte les incidents et perturbations. Correctif du relais de trafic à mettre sur le serveur (déploiement courant, accord donné le 27/12), puis à voir sur émulateur.
- **12.3** Améliorer la recherche en ligne. Service à déployer, réglage de confidentialité, puis comparaison des recherches locale, distante et réunie.
- **12.4** Mettre en place une véritable recherche hybride. Ajouter les résultats en ligne sans bloquer ni déplacer la liste, avec le service de 12.3.
- **12.27** Exploiter le VPS pour les recherches nécessitant davantage de données. Déployer et contrôler que rien n'est gardé dans les journaux.
- **14.13** Gérer les trajets entre plusieurs pays. Cartes étrangères et carte du monde à refaire puis à publier. Bornes, péages, prix et recherche détaillée ne couvrent que la France : l'application compte déjà les kilomètres hors de France où elle ne connaît pas les bornes ; vérifier qu'elle n'annonce jamais réalisable un trajet électrique dont la recharge n'est pas couverte.
- **14.14** Intégrer les cartes Belgique et Luxembourg selon leur disponibilité. Non publiées ; elles n'ont pas les radars, à refaire.
- **24.2** Préparer la compilation de VoltNav sur iPhone. Jamais lancée sur un vrai iPhone ; téléchargement et inscription pas essayés avec le vrai serveur.
- **24.6** Conserver les mêmes fonctionnalités énergétiques. Suivi d'une recharge, propositions en roulant, trajet retour et zones à éviter intégrés et testés (PR 250). Retour sur le trajet et import d'un pack de recherche intégrés et testés (PR 252, 453 tests sur 453), import jamais essayé avec un vrai fichier à l'écran. OBD2 et envoi de mesures pas commencés sur iPhone.
- **29.10** Optimiser les ressources du VPS. Pas de bilan de charge.
- **29.13** Surveiller la disponibilité des services. Aucune surveillance continue de disponibilité.
- **29.14** Surveiller les erreurs. Aucune alerte d'erreur automatique.
- **30.7** Présenter les captures de l'application. Captures de la 6.1 à mettre.
- **31.9** Préparer les captures d'écran. Captures à prendre sur la version finale.
- **32.1** Réunir tous les chantiers dans une branche cohérente. Dernières demandes du 27/12 (PR 271, 272).
- **32.2** Éviter les fonctionnalités développées mais jamais intégrées. À brancher ou à retirer.
- **32.17** Tester les itinéraires transfrontaliers. Un trajet Lille-Bruxelles sur émulateur, avec les cartes refaites de 14.13.
- **33.1** Planifier des pauses repas sur les longs trajets. Trajet sans recharge et voiture thermique à coder, iPhone non fait ; rien vu sur émulateur.
- **33.2** Détecter les horaires habituels de déjeuner et de dîner. Réglage à coder.
- **33.3** Demander si l'utilisateur souhaite prévoir une pause. Écran de la question, avec le chantier Navigation.
- **33.4** Choisir entre fast-food, restaurant ou commerce alimentaire. Rien vu sur émulateur.
- **33.5** Permettre de sélectionner une enseigne précise, comme Burger King. Le type de lieu se choisit (33.4), pas l'enseigne. Guillaume a validé le 27/12 une préférence d'enseigne, avec un autre lieu quand aucun ne convient. À coder.
- **33.6** Combiner une pause repas avec une recharge. Rien vu sur émulateur.
- **33.7** Optimiser les pauses selon le temps total de trajet. Rien vu sur émulateur.

<!-- /cahier:code -->

## 4. Ce qui dépend de l'extérieur

<!-- cahier:exterieur -->

- **2.6** Comparer le coût énergétique et les éventuels péages. Péages chiffrés seulement pour APRR et AREA, « prix inconnu » ailleurs.
- **3.1** Intégrer les données de trafic disponibles. Aucune vitesse de circulation dans la source ; éteint par défaut.
- **3.7** Adapter les itinéraires en fonction des conditions réelles. Aucune source libre de vitesses de circulation.
- **3.9** Ne pas proposer un détour inutile pour un gain insignifiant. Sans effet tant que le trafic n'agit pas sur la route.
- **7.15** Afficher les informations de disponibilité lorsque fiables. Aucune disponibilité en direct généralisée.
- **15.6** Améliorer le rendu des bâtiments. Hauteur réelle connue pour 0,2 à 2 % des bâtiments, estimée ailleurs.
- **21.16** Effectuer de véritables essais en voiture. Essai de la 6.1 par Guillaume.
- **21.17** Préparer la conformité nécessaire à une future distribution officielle Android Auto.
- **22.1** Remplacer ou améliorer la voix robotique habituelle des GPS. Éteinte et en pause ; la voix du système reste utilisée.
- **24.4** Préparer l'intégration CarPlay. Jamais vu sur un écran CarPlay ; autorisation Apple nécessaire.
- **24.7** Préparer la gestion des signatures Apple. Compte Apple payant, décision de Guillaume.
- **24.9** Préparer une future distribution TestFlight. Compte Apple nécessaire.
- **25.13** Gérer l'ouverture depuis un lien d'invitation. Depuis Google Play : attend l'empreinte de signature.
- **26.16** Informer les testeurs des nouvelles versions. Rien d'envoyé.
- **31.14** Publier l'Alpha 6.1 sur le canal de test interne Google Play. Dépôt par Guillaume.
- **31.15** Permettre aux testeurs d'installer et de mettre à jour VoltNav simplement. Dépôt par Guillaume.
- **32.27** Tester les performances graphiques. S26.
- **32.30** Tester sur ton Samsung Galaxy S26 Ultra. Guillaume.
- **32.31** Tester dans ta e-208. Guillaume.
- **32.32** Tester Android Auto en conditions réelles. Guillaume.

<!-- /cahier:exterieur -->

## 5. Reporté, avec la raison

Seules les idées que le texte d'origine place lui-même après la 6.1 sont reportées. Tout nouveau report sera écrit ici avec sa raison.

<!-- cahier:reports -->

- **33.8** Approfondir les itinéraires touristiques et panoramiques. Le texte d'origine la place après la 6.1 ; l'étude 2.9 reste à faire dans la 6.1.
- **33.9** Déployer les mises à jour différentielles des cartes. L'étude demandée est faite (14.22). Le chantier touche la fabrication, le serveur et l'app ; le texte d'origine demande de ne pas en faire un blocage.

<!-- /cahier:reports -->

## 6. Demandes redondantes

Elles restent dans la liste, mais un seul travail les règle.

<!-- cahier:redondant -->

- **2.11** Permettre d'éviter les petites routes. Redondante avec 1.6.
- **4.10** Prendre en compte le dénivelé. Redondante avec 1.11.
- **13.11** Gérer les fautes de frappe dans les enseignes. Redondante avec 12.19.
- **14.4** Héberger les index de recherche. Redondante avec 12.13.
- **14.5** Héberger les données BAN. Redondante avec 12.25.
- **19.2** Corriger le mauvais cadrage observé lors de la sélection d'une destination. Redondante avec 19.1.
- **20.12** Gérer une sortie de borne pendant une reprise. Redondante avec 7.19.
- **20.13** Gérer la fermeture de l'application lorsque le véhicule est immobile. Redondante avec 7.20.
- **21.6** Afficher le pourcentage estimé à l'arrivée. Redondante avec 21.5.
- **25.7** Étudier la configuration par immatriculation. Redondante avec 11.9.
- **26.5** Permettre la sélection de packs de cartes. Redondante avec 14.9.
- **26.9** Permettre de signaler un problème depuis l'application. Redondante avec 26.8.
- **26.11** Suivre les crashs. Redondante avec 27.13.
- **26.13** Suivre les problèmes de recherche. Redondante avec 27.8.
- **26.14** Suivre les problèmes de calcul d'itinéraire. Redondante avec 27.7.
- **26.15** Suivre les erreurs d'estimation énergétique. Redondante avec 27.12.
- **26.16** Informer les testeurs des nouvelles versions. Redondante avec 23.7.
- **26.19** Préparer l'ouverture du programme aux testeurs internes Google Play. Redondante avec 31.14.
- **27.16** Éviter la perte de données lors d'une coupure réseau. Redondante avec 27.14.
- **27.20** Mettre en place des mécanismes de suppression fiables. Redondante avec 26.18.
- **28.7** Permettre le retrait du consentement. Redondante avec 26.17.
- **28.8** Permettre la suppression des données. Redondante avec 26.18.
- **29.3** Héberger le service de télémétrie. Redondante avec 27.1.
- **29.4** Héberger le service de gestion des testeurs. Redondante avec 26.2.
- **29.5** Héberger le service de cartes. Redondante avec 14.3.
- **29.7** Héberger le service de trafic. Redondante avec 3.3.
- **29.16** Mettre en place une rotation des journaux. Redondante avec 29.15.
- **29.17** Appliquer la politique de conservation des données. Redondante avec 27.17.
- **30.9** Gérer les liens d'invitation. Redondante avec 26.3.
- **30.11** Présenter la politique de confidentialité. Redondante avec 28.1.
- **30.12** Présenter les conditions d'utilisation. Redondante avec 28.2.
- **31.11** Vérifier les exigences de confidentialité. Redondante avec 28.13.
- **31.16** Préserver les données et réglages lors d'une mise à jour. Redondante avec 25.16.
- **32.8** Vérifier les bundles Google Play. Redondante avec 31.7.
- **32.12** Tester les mises à jour depuis les anciennes Alpha. Redondante avec 31.16.
- **32.32** Tester Android Auto en conditions réelles. Redondante avec 21.16.
- **32.33** Vérifier la suppression des données. Redondante avec 26.18.
- **33.8** Approfondir les itinéraires touristiques et panoramiques. Prévue pour plus tard, redondante avec 2.9.

<!-- /cahier:redondant -->

## 7. Idées exploratoires

<!-- cahier:exploratoire -->

- **1.17** Exploiter les données serveur pour enrichir la navigation lorsque Internet est disponible.
- **2.9** Étudier un itinéraire privilégiant les belles routes et le confort de conduite.
- **3.8** Étudier la prévision du trafic selon l'heure de passage.
- **7.15** Afficher les informations de disponibilité lorsque fiables.
- **11.9** Étudier l'identification du véhicule par immatriculation.
- **14.22** Étudier les mises à jour différentielles, sans en faire un blocage immédiat.
- **22.4** Tester les moteurs vocaux plus naturels.

<!-- /cahier:exploratoire -->

## 8. Réellement intégré et vu fonctionner

Vu sur émulateur avec la 6.1, ou en service sur le serveur. Une case vide dans le cahier signale qu'une partie de la demande manque encore, même quand le reste a été vu.

<!-- cahier:integre -->

291 demandes.

### Validé en voiture (0)

Aucune.

### Validé sur téléphone (0)

Aucune.

### Validé sur émulateur (222)

- **1.1** Moderniser et optimiser l'algorithme de navigation hérité d'Organic Maps.
- **1.3** Accélérer le recalcul en cas de changement de route.
- **1.8** Respecter les restrictions de circulation et de changement de direction.
- **1.13** Prendre en compte la consommation énergétique.
- **1.15** Assurer la continuité des itinéraires entre départements et pays.
- **1.16** Conserver un moteur de navigation entièrement fonctionnel hors connexion.
- **2.1** Proposer jusqu'à trois itinéraires réellement différents.
- **2.2** Proposer deux itinéraires sans péage lorsque cela est pertinent.
- **2.5** Afficher la durée, la distance, la consommation et le pourcentage de batterie à l'arrivée pour chaque proposition.
- **2.8** Proposer un itinéraire rapide.
- **2.10** Permettre d'éviter Paris et les grandes agglomérations.
- **4.1** Améliorer le moteur de calcul énergétique.
- **4.2** Fiabiliser le pourcentage de batterie estimé à l'arrivée.
- **4.3** Corriger les estimations de consommation incohérentes.
- **4.4** Prendre en compte la capacité utile réelle de la batterie.
- **4.16** Détecter les situations dans lesquelles la destination ne sera plus atteignable.
- **5.1** Rendre VoltNav utilisable sans aucun adaptateur OBD2.
- **5.2** Permettre de renseigner manuellement le pourcentage de batterie au départ.
- **5.3** Permettre de renseigner la consommation moyenne du véhicule.
- **5.4** Permettre de renseigner la santé de la batterie.
- **5.5** Permettre de renseigner la capacité utile réelle.
- **5.6** Estimer automatiquement la consommation pendant le trajet.
- **5.7** Permettre de corriger manuellement le niveau de batterie.
- **5.8** Conserver les paramètres du véhicule entre les trajets.
- **5.10** Ne pas bloquer les fonctionnalités principales en l'absence d'adaptateur.
- **6.1** Unifier l'architecture de communication OBD2.
- **6.7** Gérer les pertes de connexion pendant un trajet.
- **6.9** Détecter les données invalides ou obsolètes.
- **6.15** Permettre l'export des diagnostics.
- **7.1** Planifier automatiquement les arrêts de recharge sur les longs trajets.
- **7.2** Optimiser le nombre d'arrêts.
- **7.3** Optimiser la durée totale du trajet, recharge comprise.
- **7.4** Prendre en compte la puissance réellement acceptée par le véhicule.
- **7.5** Prendre en compte les courbes de recharge.
- **7.6** Prendre en compte les connecteurs compatibles.
- **7.12** Améliorer le calcul de l'accès routier aux bornes.
- **7.16** Proposer des bornes alternatives.
- **7.17** Recalculer les arrêts en cours de trajet.
- **7.18** Permettre de modifier ou supprimer un arrêt.
- **7.19** Fiabiliser la reprise de navigation après une recharge.
- **7.20** Gérer la fermeture de l'application pendant une recharge.
- **7.22** Ne pas relancer plusieurs fois la même procédure de reprise.
- **8.1** Détecter lorsqu'une recharge devient nécessaire.
- **8.2** Afficher un bandeau simple proposant une recharge avec les choix Oui/Non.
- **8.6** Éviter de proposer une recharge intermédiaire inutile si la destination dispose d'une solution de recharge et reste atteignable.
- **9.1** Ajouter un véritable mode véhicule thermique.
- **9.2** Configurer le type de carburant.
- **9.3** Configurer la capacité du réservoir.
- **9.7** Estimer l'autonomie restante.
- **9.12** Intégrer les stations-service.
- **9.18** Proposer les stations les plus intéressantes selon le trajet.
- **9.19** Calculer le coût réel du détour jusqu'à une station.
- **10.4** Gérer simultanément le carburant et la batterie.
- **11.1** Permettre d'enregistrer plusieurs véhicules.
- **11.2** Passer facilement d'un véhicule à un autre.
- **11.3** Disposer de paramètres propres à chaque véhicule.
- **11.7** Simplifier l'ajout d'un véhicule.
- **11.8** Proposer une sélection par marque, modèle, année et motorisation.
- **11.10** Éviter de demander à l'utilisateur des caractéristiques techniques qu'il ne connaît pas.
- **12.1** Accélérer fortement la recherche.
- **12.2** Améliorer la recherche hors connexion.
- **12.5** Éviter le mélange désordonné des résultats Internet et hors ligne.
- **12.6** Éviter que les résultats changent brutalement pendant la saisie.
- **12.7** Stabiliser l'ordre des résultats.
- **12.8** Fusionner intelligemment les résultats des différentes sources.
- **12.9** Supprimer les doublons.
- **12.10** Annuler les anciennes requêtes lorsqu'une nouvelle recherche est lancée.
- **12.11** Améliorer la pertinence géographique.
- **12.12** Prioriser les résultats proches lorsque pertinent.
- **12.14** Permettre de trouver une commune dont la carte n'est pas encore téléchargée.
- **12.16** Améliorer la recherche par adresse complète.
- **12.22** Corriger les listes de résultats vides.
- **12.23** Corriger les crashs liés à la recherche.
- **12.24** Exploiter l'index national des communes.
- **12.26** Optimiser les index locaux.
- **12.28** Réduire la latence perçue par l'utilisateur.
- **13.2** Créer un index dédié aux points d'intérêt.
- **13.3** Améliorer la recherche des commerces.
- **13.4** Améliorer la recherche des restaurants.
- **13.7** Améliorer la recherche des stations-service.
- **13.8** Améliorer la recherche des bornes de recharge.
- **13.13** Dédupliquer les établissements.
- **13.15** Utiliser des niveaux de confiance pour les données incertaines.
- **13.16** Améliorer le classement des résultats.
- **13.17** Conserver une base de points d'intérêt utilisable hors connexion.
- **14.8** Gérer les packs de cartes.
- **14.9** Permettre le choix des packs lors de l'inscription ou de l'invitation des testeurs.
- **14.11** Proposer les cartes des départements voisins.
- **14.15** Télécharger conjointement les cartes et leurs données de recherche.
- **14.16** Éviter les incompatibilités entre versions de cartes et d'index.
- **14.17** Reprendre automatiquement un téléchargement interrompu.
- **14.18** Gérer les coupures Internet.
- **14.19** Vérifier l'intégrité des fichiers.
- **14.21** Gérer proprement le manque d'espace de stockage.
- **15.1** Créer une identité visuelle propre à VoltNav.
- **15.2** Moderniser profondément le rendu cartographique.
- **15.3** Améliorer les couleurs des routes.
- **15.4** Améliorer la hiérarchie visuelle des axes routiers.
- **15.5** Améliorer les contrastes.
- **15.6** Améliorer le rendu des bâtiments.
- **15.10** Améliorer le rendu des intersections.
- **15.11** Améliorer la représentation des espaces naturels.
- **15.12** Améliorer les noms de villes et de rues.
- **15.13** Réduire la surcharge visuelle.
- **15.14** Masquer les numéros de maisons inutiles.
- **15.16** Améliorer l'apparence des points d'intérêt.
- **15.17** Améliorer l'apparence des bornes de recharge.
- **15.19** Améliorer la lisibilité de l'itinéraire.
- **15.20** Améliorer l'apparence du véhicule sur la carte.
- **16.1** Carte claire, moderne, épurée et lisible en journée.
- **16.2** Carte sombre, premium, adaptée à la conduite nocturne.
- **16.3** Carte privilégiant les espaces naturels et les couleurs douces.
- **16.4** Les trois thèmes devaient rester accessibles dans les réglages, avec Clarté sélectionné par défaut et une gestion cohérente des modes jour et nuit.
- **17.1** Revoir l'ensemble des menus.
- **17.2** Supprimer progressivement l'apparence héritée d'Organic Maps.
- **17.3** Simplifier l'organisation des réglages.
- **17.4** Réduire le nombre de manipulations nécessaires.
- **17.5** Moderniser les boutons.
- **17.6** Moderniser les icônes.
- **17.7** Harmoniser les couleurs.
- **17.8** Harmoniser la typographie.
- **17.9** Harmoniser les espacements.
- **17.10** Moderniser les panneaux inférieurs.
- **17.11** Moderniser les fenêtres modales.
- **17.12** Revoir les écrans de sélection des véhicules.
- **17.13** Revoir les écrans de recherche.
- **17.14** Revoir les fiches de destinations.
- **17.15** Revoir les fiches de bornes de recharge.
- **17.16** Revoir les fiches de stations-service.
- **17.17** Revoir les écrans de téléchargement.
- **17.18** Revoir l'écran de préparation d'un itinéraire.
- **17.19** Revoir les écrans d'erreur.
- **17.20** Améliorer les animations et transitions.
- **17.21** Adapter l'interface aux différentes tailles d'écran.
- **17.22** Remplacer l'ancien splash screen Organic Maps.
- **18.1** Améliorer le panneau d'instructions.
- **18.2** Améliorer la lisibilité des prochaines manœuvres.
- **18.3** Afficher clairement l'heure d'arrivée.
- **18.4** Afficher clairement la distance restante.
- **18.5** Afficher clairement la durée restante.
- **18.6** Afficher le pourcentage de batterie estimé à l'arrivée.
- **18.8** Rendre les panneaux plus compacts.
- **18.9** Laisser davantage de place à la carte.
- **18.11** Améliorer les alertes.
- **18.12** Éviter les informations redondantes.
- **18.13** Améliorer l'affichage des prochains arrêts de recharge.
- **19.1** Afficher correctement l'ensemble de l'itinéraire après son calcul.
- **19.2** Corriger le mauvais cadrage observé lors de la sélection d'une destination.
- **19.3** Ne pas obliger l'utilisateur à déplacer manuellement la carte.
- **19.4** Améliorer le recentrage automatique.
- **19.5** Améliorer la vue d'ensemble du trajet.
- **19.10** Gérer l'absence de position GPS.
- **19.11** Gérer la rotation de l'écran.
- **19.12** Améliorer la transition entre exploration libre et navigation.
- **20.1** Restaurer correctement un trajet interrompu.
- **20.2** Restaurer correctement un trajet après fermeture de l'application.
- **20.3** Restaurer correctement un trajet après redémarrage du téléphone.
- **20.4** Associer chaque reprise au bon itinéraire.
- **20.6** Gérer un échec de calcul sans restaurer un ancien trajet incorrect.
- **20.10** Restaurer les étapes intermédiaires.
- **20.11** Restaurer les arrêts de recharge.
- **20.12** Gérer une sortie de borne pendant une reprise.
- **20.13** Gérer la fermeture de l'application lorsque le véhicule est immobile.
- **20.14** Éviter les doubles fenêtres de reprise.
- **20.15** Refaire graphiquement la modale de reprise, que tu trouvais particulièrement mauvaise.
- **20.16** Vérifier conjointement les corrections des PR 123 et 125.
- **22.2** Exploiter les moteurs TTS Android compatibles.
- **22.9** Éviter les annonces répétitives.
- **23.1** Moderniser les notifications de navigation.
- **23.2** Afficher les informations essentielles pendant un trajet.
- **23.3** Gérer correctement les notifications lorsque l'application est en arrière-plan.
- **23.6** Gérer les notifications de téléchargement.
- **25.1** Créer un véritable écran de bienvenue VoltNav.
- **25.2** Créer un parcours d'inscription simple et rapide.
- **25.4** Rendre l'adresse e-mail facultative.
- **25.5** Attribuer un identifiant unique à chaque testeur.
- **25.6** Simplifier la configuration du véhicule.
- **25.8** Proposer les cartes à télécharger.
- **25.9** Expliquer clairement le fonctionnement hors connexion.
- **25.10** Présenter les fonctionnalités principales.
- **25.11** Présenter la télémétrie et demander le consentement nécessaire.
- **25.12** Permettre de refuser la télémétrie sans bloquer inutilement l'application.
- **25.13** Gérer l'ouverture depuis un lien d'invitation.
- **25.14** Gérer les utilisateurs ayant déjà installé une ancienne version.
- **25.15** Corriger le problème de l'écran d'inscription qui ne s'était pas affiché sur ton téléphone.
- **25.16** Éviter de recommencer l'inscription à chaque mise à jour.
- **26.1** Permettre d'inviter facilement les amis et la famille.
- **26.2** Créer un système d'invitations.
- **26.3** Créer des liens d'inscription.
- **26.4** Associer chaque installation à un testeur.
- **26.5** Permettre la sélection de packs de cartes.
- **26.8** Faciliter les remontées de bugs.
- **26.9** Permettre de signaler un problème depuis l'application.
- **26.10** Associer les diagnostics techniques aux signalements.
- **26.17** Permettre de quitter le programme.
- **26.18** Permettre de supprimer ses données.
- **27.3** Respecter le consentement de l'utilisateur.
- **27.20** Mettre en place des mécanismes de suppression fiables.
- **28.7** Permettre le retrait du consentement.
- **28.8** Permettre la suppression des données.
- **29.23** Tester les comportements en cas d'indisponibilité du VPS.
- **31.16** Préserver les données et réglages lors d'une mise à jour.
- **32.4** Vérifier les régressions après fusion.
- **32.5** Compiler l'application Android complète.
- **32.6** Vérifier la compilation native C++.
- **32.10** Corriger les crashs.
- **32.11** Tester les installations neuves.
- **32.12** Tester les mises à jour depuis les anciennes Alpha.
- **32.13** Tester les inscriptions.
- **32.14** Tester les téléchargements interrompus.
- **32.15** Tester les recherches en ligne et hors ligne.
- **32.16** Tester les itinéraires courts et longs.
- **32.18** Tester les véhicules électriques.
- **32.19** Tester les véhicules thermiques.
- **32.21** Tester le fonctionnement avec et sans OBD2.
- **32.22** Tester les arrêts de recharge.
- **32.23** Tester les reprises de navigation.
- **32.24** Tester les changements d'orientation.
- **32.25** Tester les pertes de GPS.
- **32.26** Tester les pertes de connexion Internet.
- **32.29** Tester sur émulateur.
- **32.33** Vérifier la suppression des données.

### En service (69)

- **3.2** Exploiter les données publiques de Bison Futé.
- **3.3** Utiliser le VPS comme relais et cache des données.
- **9.14** Actualiser régulièrement les tarifs.
- **12.13** Rechercher dans toute la France.
- **12.25** Exploiter les données de la Base Adresse Nationale.
- **13.1** Disposer de points d'intérêt récents et régulièrement actualisés.
- **13.12** Croiser plusieurs sources de données lorsque possible.
- **13.18** Enrichir les résultats avec les données serveur.
- **13.19** Mettre en place une actualisation indépendante des cartes lorsque possible.
- **14.1** Générer les propres cartes de VoltNav.
- **14.2** Réduire la dépendance aux serveurs Organic Maps.
- **14.3** Héberger les cartes sur le VPS.
- **14.4** Héberger les index de recherche.
- **14.5** Héberger les données BAN.
- **14.7** Publier les cartes françaises actualisées.
- **26.6** Centraliser les versions utilisées.
- **26.7** Identifier les testeurs actifs.
- **26.11** Suivre les crashs.
- **26.12** Suivre les performances.
- **26.13** Suivre les problèmes de recherche.
- **26.14** Suivre les problèmes de calcul d'itinéraire.
- **26.15** Suivre les erreurs d'estimation énergétique.
- **27.1** Centraliser les données techniques sur le VPS.
- **27.5** Identifier la version exacte de l'application.
- **27.6** Identifier les caractéristiques techniques utiles du téléphone.
- **27.13** Identifier les crashs.
- **27.15** Éviter les doublons.
- **27.17** Limiter la conservation des données.
- **28.1** Finaliser la politique de confidentialité.
- **28.2** Finaliser les conditions d'utilisation.
- **28.3** Documenter les données collectées.
- **28.4** Documenter leur finalité.
- **28.5** Documenter leur durée de conservation.
- **28.6** Déterminer la base légale des signalements.
- **28.11** Fournir un moyen de contact.
- **28.12** Vérifier la conformité du site et de l'application.
- **28.15** Ne pas présenter comme anonyme une donnée simplement pseudonymisée.
- **29.1** Héberger les services VoltNav sur ton VPS IONOS.
- **29.2** Séparer les différents services Docker.
- **29.3** Héberger le service de télémétrie.
- **29.4** Héberger le service de gestion des testeurs.
- **29.5** Héberger le service de cartes.
- **29.6** Héberger le service de recherche et de données.
- **29.7** Héberger le service de trafic.
- **29.8** Héberger le service de mises à jour.
- **29.9** Héberger le site vitrine.
- **29.11** Mettre en cache les données externes.
- **29.12** Automatiser les actualisations.
- **29.17** Appliquer la politique de conservation des données.
- **29.18** Sécuriser les accès.
- **29.19** Ne pas perturber Hexoria et Brindille.
- **29.20** Mettre en place les sauvegardes Restic vers ton NAS.
- **29.21** Séparer les sauvegardes VoltNav des autres sauvegardes.
- **29.22** Vérifier la possibilité de restauration.
- **30.1** Disposer d'un véritable site de présentation.
- **30.2** Présenter l'identité de VoltNav.
- **30.3** Présenter les fonctionnalités électriques.
- **30.5** Présenter les avantages du fonctionnement hors connexion.
- **30.6** Présenter les fonctionnalités de navigation intelligente.
- **30.7** Présenter les captures de l'application.
- **30.8** Proposer l'accès au programme de testeurs.
- **30.9** Gérer les liens d'invitation.
- **30.10** Proposer les informations de téléchargement.
- **30.11** Présenter la politique de confidentialité.
- **30.12** Présenter les conditions d'utilisation.
- **30.13** Présenter les modalités de suppression des données.
- **30.14** Synchroniser l'ouverture du site et du programme de testeurs.
- **30.15** Ne pas présenter des fonctionnalités non validées comme pleinement opérationnelles.
- **32.34** Vérifier les services serveur.

<!-- /cahier:integre -->
