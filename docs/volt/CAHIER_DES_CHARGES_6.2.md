# VoltNav : cahier des charges 6.2

Dernière mise à jour : 30/12/2026, 5 h 20 (Paris). **À lire en premier pour connaître l'état du projet.** La 6.1 reste décrite dans [CAHIER_DES_CHARGES_6.1.md](CAHIER_DES_CHARGES_6.1.md).

**La candidate finale 30522612 est construite, et n'est pas publiée sur Google Play. Rien de la 6.2 n'a été validé sur un téléphone, en voiture ou sur le vrai Android Auto.** Les preuves citées viennent d'essais automatiques, de bancs sur ordinateur et de l'émulateur.

## 1. Où lire le code

| Quoi | Branche | Commit |
|---|---|---|
| Candidate finale 6.2 (30522612) | `claude/voltnav-62-lot`, puis `claude/voltnav-62-candidate` | `36d887f2c`, arbre `fad57093` |
| Candidate précédente, campagne du 29/12 après-midi | `claude/voltnav-62-gel` | `bd20dc0b6` |
| Première 6.2, version personnelle d'essai de Guillaume (30521417) | `claude/voltnav-62-ref-30521417` | `a8d1ab1e0` |
| Version des testeurs, en test interne (30520596) | corrective de la 6.1.1 | `562bed20` |
| `main` | en retard sur la candidate : ne pas s'en servir pour juger la 6.2 | |

Le gel de `bd20dc0b6` a été **rouvert** le 29/12, car la campagne a trouvé des défauts bloquants (§4). La campagne n'a pas été rejouée en entier sur le seul commit final : le §3.6 donne le commit de chaque essai.

## 2. Mots employés

« Ordinateur » : tests automatiques ou banc de mesure. « Voiture simulée » : l'hôte Android Auto de Google sur émulateur, pas une vraie voiture. « Émulateur » : vu dans l'application, sans carte graphique. « Intégré » : présent dans la candidate, ce qui n'est pas une preuve.

## 3. Demandes du 29 décembre : la candidate complète

Demande de Guillaume : une 6.2 complète et stabilisée, sans reporter à la 6.3 une correction de fiabilité. Aucune publication Google Play, dépense ou prise de contact extérieure sans son accord.

### 3.1 Corrections obligatoires

| Demande | État | Preuve la plus forte | Ce qui manque |
|---|---|---|---|
| PR 377, 378, 379, 380 | Intégré | Émulateur | Campagne sur la version finale |
| Rejouer les deux trajets en erreur de 2 à 4 points | Fait avant le dernier assemblage | Émulateur, vitesse réelle : 15 % prévus, 16 % annoncés en quittant la borne, 16 % à la fin ; second trajet 41, 43 puis 41 % | Rejeu sur la version finale |
| Contrôle de l'erreur absolue, 2 points au plus en conditions normales | Intégré (PR 385) | Ordinateur : −1,8 à +0,9 point contre l'ensemble des essais routiers publiés | Voir §5 : la limite n'est **pas** tenue partout |
| Chauffage à l'arrêt | Intégré (PR 385) | Ordinateur, compté 5 minutes au plus | Mesure réelle |
| Anciens apprentissages conservés | Intégré (PR 385) | Émulateur : mise à jour depuis 30521417, valeurs gardées | Une consommation apprise plus basse que le modèle n'est plus appliquée ; la voiture réapprend en 2 fenêtres et 40 km |
| Voiture jamais figée après une modification du trajet | Intégré (PR 377, 381) | Émulateur au dessin ralenti : place juste en 10 à 20 s, jamais figée plus de 3 s | Fluidité sur téléphone |
| Délai maximal global pour l'état des bornes | Intégré (PR 366, 378) | Ordinateur : 45 s au plus, dont 10 s pour notre serveur ; émulateur : serveur muet ou au goutte à goutte | Téléphone |

### 3.2 Services connectés

| Demande | État | Preuve la plus forte | Ce qui manque |
|---|---|---|---|
| Ouvrir `/bornes/` et publier la page Confidentialité | En service depuis le 29/12 | Relevé extérieur : 34 490 stations, fichier de moins d'une minute | |
| Bornes en direct (PR 366) | Intégré | Émulateur : serveur en erreur, muet, illisible, coupé, états contradictoires ou figés depuis 3 jours, retour du réseau | Serveur qui répond avec un fichier périmé : ordinateur seulement |
| Borne en panne : proposer une autre borne, avec accord (PR 373) | Intégré | Émulateur : « Remplacer » et « Garder » | Téléphone |
| Recherche en ligne (PR 285) | Codée, **fermée** | Émulateur, avec un faux serveur | Accord de Guillaume pour ouvrir la route |
| Surveillance du serveur avec alerte (PR 384) | Codée, **pas active** | Alerte prouvée par une fausse panne | Aucun passage programmé par GitHub n'a encore eu lieu |

Règles : « dernier changement » et « réseau actualisé » sont deux informations distinctes. Un état libre ou occupé inchangé depuis 48 heures devient inconnu.

### 3.3 Heure d'arrivée et trafic

| Demande | État | Preuve la plus forte | Ce qui manque |
|---|---|---|---|
| Temps perdu aux péages (PR 386) | Intégré | 25 s ajoutées par gare, d'après 57 passages mesurés sur 10 gares (traces publiques) | Vrai trajet |
| Feux, ronds-points, communes | Étudié, rien d'ajouté | Aucun retard significatif mesuré ([ETA.md](ETA.md)) | Peu de traces pour les feux et les communes |
| Trafic partiel (PR 359) | Intégré, **éteint par défaut**, expérimental | Banc : 28,3 % des kilomètres mesurés sur 28 trajets | Émulateur, puis route |

### 3.4 Validation fonctionnelle

Le commit de chaque essai est au §3.6.

| Demande | Résultat |
|---|---|
| Notification +5 et +10 minutes | Réussi sur émulateur : 75, 83 puis 90 % annoncés, trajet mené jusqu'à l'arrivée |
| Batterie augmentée et diminuée en guidage | Réussi sur émulateur |
| GPS, réseau perdus, application fermée de force | Réussi sur émulateur, avec une limite (§6) |
| Reprise après recharge | Réussi sur émulateur |
| Itinéraire choisi gardé après ajout ou retrait d'un arrêt (PR 387) | Ordinateur et émulateur, voiture simulée : 99 à 100 % de l'itinéraire retrouvé après une fermeture forcée, contre 27 % avant |
| Android Auto, coupures et reconnexions | Réussi en **voiture simulée** sur trois écrans. Le simulateur officiel DHU n'a **pas** été joué : il demande un branchement du téléphone |
| Essais GitHub en échec | Causes relevées une par une ; plusieurs venaient des scripts d'essai. À clore sur le commit final |

### 3.5 Livraison

| | |
|---|---|
| Version | 30522612, construite par GitHub (run 52625038589), tous les contrôles verts |
| AAB pour les tests internes | non signé, SHA-256 `c2353e2b78c13ff85bb0a2e21db6ba67e3cda4b55cee7fc210d7e06a76c96d28` |
| APK ARM64 personnelle | clé de debug publique, SHA-256 `a779fa87aefe20152a6aeafa0859df37974668e31b873883c200e0ca33af7189` |
| Actif | bornes en direct, tables nationales, fermetures de routes, météo en ligne (réglable) |
| Éteint ou fermé | trafic partiel, recherche en ligne, surveillance automatique du serveur |

### 3.6 Sur quel commit chaque essai a été joué

Une correction de la reprise après fermeture a été ajoutée quatre fois dans la soirée. Les différences ont été relues : le calcul de batterie en roulage normal n'a pas changé depuis `c891eee10`. Les essais qui ne ferment pas l'application n'ont donc pas tous été rejoués.

| Commit | Joué sur émulateur |
|---|---|
| `c891eee10` | Deux longs trajets à vitesse réelle : 15 % calculés, 16 % annoncés, 16 % à la fin ; 41, 41 puis 42 %. Rejoués sur `36d887f2c`, ligne ci-dessous. Borne acceptée gardée après une recharge (56, 26 et 15 % à chaque étape) |
| `044de4bb8` | Reste de la campagne : trajets de référence, recharges, villes ajoutées |
| `6519411f4` | États des bornes, arrêt ajouté près de la fin, recharge inutile |
| `36d887f2c` | Fermetures en roulant de 15 km, puis 5, 15 et 20 km à la suite ; niveau saisi pendant le calcul ; voiture changée puis reprise ; niveau saisi 20 minutes avant ; ville ajoutée puis application tuée ; mises à jour ; écrans ; voiture simulée sur trois écrans ; niveau saisi avant la première position ; recharge entière avec 5 puis 10 minutes de plus ; serveur des bornes en panne, périmé ou contradictoire ; position, réseau et recherche en ligne perdus ; essence, hybrides, nuit et redémarrage. Longs trajets à vitesse réelle : 40 % prévus, 41 annoncés, 42 à la fin ; 30 prévus, 31 annoncés, 31 à la fin |

Tout ce qui restait ouvert à la remise a été joué dans la nuit, et aucune faute de l'application n'a été trouvée. Runs : 52625230340, 52625302904, 52640884050, 52640948850, 52640787262, 52637141751, 52657951650. Quelques essais ont d'abord échoué par erreur du script, puis réussi une fois réparés. Un essai reste **rouge** : la limite connue après une fermeture forcée (§6). Deux anciens rouges, vus une fois sur d'autres versions, n'ont pas de cause prouvée : une voiture non suivie au départ et une fiche de borne non affichée. La voiture simulée consomme selon notre propre calcul : ces essais prouvent la cohérence, pas l'exactitude.

## 4. Défauts bloquants trouvés le 29/12, corrigés dans la candidate finale

Aucun défaut bloquant connu ne reste ouvert au 30/12, 5 h 20.

| Défaut | Correction | Preuve |
|---|---|---|
| Après une recharge, une borne acceptée par le conducteur était remplacée par une autre sans l'expliquer. Cause principale : préchauffage de l'habitacle compté deux fois. La borne choisie était plus prudente | PR 394 | Émulateur : borne gardée au départ, après l'arrêt du guidage et après l'application tuée |
| Le guidage s'interrompait pendant le changement d'arrêts au départ de la borne | PR 394 | Émulateur : guidage continu dans tous les essais ciblés |
| Ajouter une ville en roulant arrêtait le guidage et demandait l'heure de départ | PR 395 | Émulateur : ville ajoutée en roulant, puis réseau coupé ; guidage gardé |
| Niveau saisi avant le départ, puis application relancée : niveau perdu peu après le départ | PR 396 | Émulateur : niveau saisi 20 minutes avant, gardé en route |
| Question « avez-vous rechargé ? » sans réponse : plus de niveau jusqu'à l'arrivée | PR 396 | Émulateur : le niveau continue comme sans recharge, « à confirmer » |
| Application tuée en roulant, puis rouverte plus loin : kilomètres pas retirés, donc niveau trop haut ; puis, dans les premières corrections, niveau redemandé et « Démarrer » bloqué. Cause finale : à la réouverture, le téléphone donne d'abord son ancienne position | PR 396, 403, 404, 405 | Émulateur : 15 km, puis 5, 15 et 20 km de suite, niveau baissé et jamais redemandé. L'ancienne position a été vue dans le journal. « Niveau inconnu » après une longue fermeture (30 minutes, ou environ 12 sur un trajet lent) |
| Niveau saisi juste après la réouverture, puis modifié par l'itinéraire de l'ancien trajet (contre-expertise, PR 407) | PR 407, complétée par la 408 | Quatre tests rouges avant, verts après. Deux cas voisins trouvés et corrigés. Émulateur : 70 % saisis, 70 % gardés |
| Le contrôle « retour en électrique » des essais de voiture pouvait accepter une voiture à essence (contre-expertise, PR 406) | PR 406 | Défaut reproduit, puis réponses électrique, essence, électrique lues en voiture simulée. Aucun changement de l'application |
| Après environ 5 km lents, l'arrivée annoncée à 200 km passait de 11 à 34 % et l'alerte de recharge disparaissait. Cause : après un changement de route, la distance restante oscillait des kilomètres déjà faits, comptés comme roulés sans énergie | PR 396 | Ordinateur : essais « bouchon au départ » et « ville puis autoroute ». Émulateur : arrivée stable en roulant lentement |
| L'incertitude du niveau n'était pas comptée dans le plancher de 5 % : 6 % prévus à 2 points près peuvent donner 4 % (signalé par la contre-expertise, PR 398) | PR 396 | Ordinateur. Même règle à la préparation, à la recherche en route et au contrôle, jusqu'à la première recharge. Coût sur 1 782 trajets simulés : 28 gagnent un arrêt, 146 une recharge plus longue de plus de 2 minutes, 346 une autre borne |
| Chauffage oublié après une longue pause | PR 396, puis 402 pour ne le compter qu'une fois | Ordinateur |
| Sans OBD2, une allure tenue longtemps comptait trop peu dans l'arrivée annoncée, donc trop basse | PR 402 | Ordinateur, trajet simulé prévu à 130 km/h et roulé à 110 : 13 % annoncés à mi-chemin au lieu de 9, pour 15 % à la fin. L'arrivée prudente, qui déclenche les alertes, garde tout son doute |
| Après un arrêt ajouté, « Retirer » pouvait enlever un autre arrêt ou quitter le guidage | PR 400 | Ordinateur |
| Itinéraire choisi perdu à la reprise si la carte du départ n'est plus là | PR 400 | Ordinateur, avec le vrai moteur. Pas d'avertissement si une carte est remplacée en roulant |
| Sans notre serveur, une prise libre ancienne passait pour récente quand une autre venait de changer | PR 399 | Ordinateur |

Corrigés pendant la campagne :

| Défaut | Correction | Preuve |
|---|---|---|
| Application fermée après 68 minutes de guidage, quand le dessin est très lent et que les messages s'accumulent | PR 381 | Émulateur : 2 h 10 de guidage, mémoire stable. **30521417 garde ce défaut** ; aucune mesure sur téléphone |
| Recharge de 0 minute après une fermeture forcée | PR 389 | Émulateur |
| Carte vide au passage jour/nuit | PR 392 | Émulateur, avec une limite (§6) |
| « Position perdue » dite après 60 s au lieu de 30 | PR 390 | Ordinateur |
| Forte pluie comptée environ cinq fois trop bas | PR 385 | Ordinateur |

## 5. Batterie : ce qui est prouvé, ce qui ne l'est pas

- **Conditions normales** (définies avant la mesure dans [ENERGY_CAMPAIGN.md](ENERGY_CAMPAIGN.md)) : −1,8 à +0,9 point contre l'ensemble des essais publiés. Un signe + veut dire trop optimiste.
- **Non tenu, côté prudent** : Kona à 90 km/h, jusqu'à −2,7 points.
- **Non tenu contre chaque essai pris seul** : −4,7 à +5,2 points. Deux essais publiés de la même voiture diffèrent de 10 % et plus.
- **Non tenu dans le froid** : jusqu'à +2,9 points vers −2 °C, d'après un seul essai.
- Dans ces cas, l'arrivée prudente, qui déclenche les alertes et les recharges, reste au niveau de la réalité ou dessous.
- La référence a été changée après un premier résultat. Les deux tableaux sont publiés dans `ENERGY_CAMPAIGN.md`.
- **Limite des essais sur émulateur** : la voiture simulée consomme selon le calcul de VoltNav. Ces trajets prouvent que les annonces sont cohérentes, pas qu'elles sont exactes dans une vraie voiture.

### Trajets réels

Les données de trajets réels ne sont jamais écrites dans ce dépôt public ; ils sont rejoués en privé (`tools/volt/energy_bench/`). Leur analyse a conduit aux deux corrections de niveau perdu du §4. Il y a trop peu de trajets pour conclure sur l'exactitude de la batterie.

Un plantage à l'ouverture d'une liste des réglages est corrigé dans la 6.2 (`ea6d7a87`), mais **reste dans 30520596**, la version des testeurs.

## 6. Limites connues

- Après une fermeture forcée, une petite recharge peut changer sans explication : l'arrivée annoncée passe par exemple de 17 à 22 %, de 20 à 16 % ou de 24 à 15 %, au-dessus de la réserve.
- « Actualiser l'état des bornes » recalcule tout le trajet même sans changement, et « Démarrer » reste grisé pendant ce temps. Corrigé dans la PR 414, réussie sur émulateur, pas dans la 30522612.
- En quittant une borne sous 30 km/h, l'arrivée disparaît quelques secondes si une autre recharge est prévue. Aucun chiffre faux.
- Retirer une ville depuis sa fiche n'a pas été joué.
- Les autres itinéraires proposés, seulement estimés, paraissent 2 à 5 % trop rapides face à l'itinéraire affiché. L'écart disparaît quand on les choisit.
- « Position perdue » peut encore être dite après 67 secondes au lieu de 36, vu sur un écran simulé sur trois : Android rend une ancienne position que VoltNav croit neuve. Le guidage n'est pas touché, l'alerte vient plus tard. Corrigé dans la PR 415, cas exact prouvé sur ordinateur seulement, pas dans la 30522612.
- Niveau saisi puis plus de 3 minutes sans position : il peut être baissé par prudence.
- Au passage jour/nuit, les rues peuvent manquer jusqu'à 17 secondes sur l'émulateur. L'itinéraire, la voiture et les consignes restent. À vérifier sur téléphone.
- Le niveau devient « Niveau inconnu », dit à l'écran, après plus de 12 minutes de route sans GPS, avec des positions sans vitesse ou après une longue pause sans GPS.
- Recherche : 95 % des recherches sous 420 ms sur ordinateur, pour un objectif de 300 ms. Jamais mesurée sur téléphone. Luxembourg et Bruxelles restent introuvables.
- Étranger : la recharge n'est pas couverte en Belgique ni au Luxembourg. L'application doit l'écrire et ne jamais présenter ces trajets comme garantis.
- Péages : aucun prix comparé à un vrai ticket. Un tarif inconnu n'est jamais affiché à 0 €.

## 7. Autres fonctions de la 6.2

Toutes intégrées, aucune vue sur téléphone.

| Fonction | PR | Preuve la plus forte |
|---|---|---|
| Même niveau dans la fenêtre et en guidage | 355 | Émulateur |
| Recharge devenue inutile, proposée au retrait | 361, 370 | Émulateur |
| Pertes de recharge et borne de secours | 361, 374 | Ordinateur |
| Repas compté dans l'arrivée | 369 | Ordinateur |
| « Quand repartir ? », suivi de la recharge | 362, 374, 375, 380 | Émulateur |
| Bornes réservées écartées (86 stations) | 356 | Ordinateur |
| Bornes dessinées par VoltNav, seuil de 22 kW | 338 | Émulateur |
| Sortie manquée vue plus tôt, 18 s au lieu de 41 | 364 | Émulateur |
| Fin du trajet dans un grand parking | 357 | Émulateur |
| Consignes de rond-point en une phrase | 368 | Trajets rejoués sur ordinateur |
| Arrêt qui demande un péage après un choix sans péage | 383 | Ordinateur |
| Trajet entier en voiture pendant la préparation | 360 | Voiture simulée |
| Jauges rondes de batterie en voiture | 340 | Voiture simulée. Choix réversible, avis de Guillaume attendu |
| Voiture 3D, caméra adoucie, noms hors de la flèche, éclairage de nuit | 376, 371, 367, 382 | Émulateur ou images du moteur |
| Réglages et formulaires plus courts | 358 | Émulateur : 45 lignes ouvertes sans plantage |
| Recherche plus rapide | 365 | Ordinateur |
| Données mises à jour sans nouvelle version | 286 | Contrôles automatiques, dossier du serveur pas ouvert |
| Voix naturelle | 363 | Ordinateur, éteinte par défaut |

## 8. Hors de la 6.2

- PR 372, bornes du Luxembourg : trajet transfrontalier jamais joué, carte non publiée.
- Bornes de Belgique : une clé d'accès gratuite est à demander, avec l'accord de Guillaume.
- Contournement automatique du trafic : la couverture est trop partielle.
- Belles routes, question sur la bonne entrée à l'arrivée, signalements entre conducteurs.
- iPhone et CarPlay : compilés, jamais essayés sur un appareil.

## 9. Ce qui attend Guillaume

- Ouvrir la recherche en ligne, quand elle sera prête.
- Brancher une fois le S26 pour la séance DHU, après le gel. Étapes : [CAR_TESTS.md](CAR_TESTS.md).
- Donner son avis sur les jauges rondes.
- Essayer la version sur téléphone et en voiture.
- Décider de publier ou non la 30522612 en test interne.
- Autoriser toute publication Google Play et toute fusion vers `main`.

## 10. Règles qui ne changent pas

- Ne jamais présenter comme faisable un trajet électrique dont la recharge n'est pas couverte.
- Une estimation perdue ne revient jamais en silence à une valeur plus optimiste. Un défaut de batterie bloque la livraison.
- Une donnée simulée, ancienne ou estimée n'est jamais présentée comme mesurée. Une borne n'est jamais annoncée libre à l'arrivée.
- L'itinéraire et les arrêts choisis par le conducteur ne changent pas sans son accord.
- OBD2 en lecture seule. Pas de code GPL ni de licence non commerciale dans l'application.
- Une fusion ou une compilation n'est pas une preuve.

## 11. Points utiles à contre-expertiser

Suite donnée à la PR 398 (contre-expertise, gardée en brouillon) : ses constats sont repris dans les PR 396, 399 et 400, sauf deux. Le rapport de consommation bloqué à 1,0 pour un niveau estimé n'est pas repris : la cause de la remontée était la distance restante, et rouler moins vite doit pouvoir remonter l'arrivée. La règle « toutes les pannes de moins de 2 h » non plus : l'heure publiée est celle du dernier changement, une vieille panne est donc une panne longue.

1. PR 396 : la distance restante est-elle juste après chaque changement de route, y compris une déviation ou une reprise ?
2. PR 394 : le même habitacle est pris pour la proposition et le contrôle, 10 minutes au plus après l'accord. Peut-on obtenir un niveau trop optimiste ?
3. PR 394 : le contrôle de la nouvelle route utilise un plancher de 5 %, toutes incertitudes comptées. Est-ce suffisant ?
4. PR 396 : le niveau « à confirmer » peut-il repartir sans rester prudent ?
5. PR 381 : la limite des messages en attente peut-elle perdre une position ou un tracé ?
6. PR 366 : un état ancien peut-il encore passer pour actuel ?
7. PR 387 et 395 : reste-t-il un cas où un arrêt modifié change l'itinéraire choisi ou coupe le guidage ?
8. §5 : la référence d'énergie et ses conditions « normales » sont-elles honnêtes ?
