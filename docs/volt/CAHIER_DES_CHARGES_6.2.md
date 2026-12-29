# VoltNav : cahier des charges 6.2

Dernière mise à jour : 29/12/2026, 18 h 30 (Paris). **À lire en premier pour connaître l'état du projet.** La 6.1 reste décrite dans [CAHIER_DES_CHARGES_6.1.md](CAHIER_DES_CHARGES_6.1.md).

**La 6.2 n'est pas livrée. Rien de la 6.2 n'a été validé sur un téléphone, en voiture ou sur le vrai Android Auto.** Les preuves citées viennent d'essais automatiques, de bancs sur ordinateur et de l'émulateur.

## 1. Où lire le code

| Quoi | Branche | Commit |
|---|---|---|
| Candidate 6.2, en cours de stabilisation | `claude/voltnav-62-candidate` | `bd20dc0b6`, avant l'entrée des PR 393 à 397, 399, 400 et 402 |
| Même code, copie de la campagne du 29/12 | `claude/voltnav-62-gel` | `bd20dc0b6` |
| Première 6.2, version personnelle d'essai de Guillaume (30521417) | `claude/voltnav-62-ref-30521417` | `a8d1ab1e0` |
| Version des testeurs, en test interne (30520596) | corrective de la 6.1.1 | `562bed20` |
| `main` | en retard sur la candidate : ne pas s'en servir pour juger la 6.2 | |

Une version n'est figée que lorsque la campagne entière a été jouée sur ce même code. Le gel de `bd20dc0b6` a été **rouvert** le 29/12, car la campagne a trouvé des défauts bloquants (§4).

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

Résultats obtenus sur `bd20dc0b6`, sauf mention contraire. Tout sera rejoué après la réouverture.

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

APK ARM64 personnelle et AAB pour les tests internes : **pas construits**. Ils le seront depuis le commit figé, avec le numéro de version, les empreintes, les essais, les défauts restants et les fonctions réellement actives.

## 4. Défauts bloquants ouverts

Ils entrent ensemble, en une seule réouverture, puis toute la campagne est rejouée.

| Défaut | Correction | État au 29/12, 18 h 30 |
|---|---|---|
| Après une recharge, une borne acceptée par le conducteur était remplacée par une autre sans l'expliquer. Cause principale : préchauffage de l'habitacle compté deux fois. La borne choisie était plus prudente | PR 394 | Contrôles GitHub verts. Le cas d'origine n'est **pas encore rejoué** sur émulateur. Un cas voisin (application tuée puis reprise, borne remplacée pour 0,21 point) est corrigé dans la PR 396, sur ordinateur |
| Le guidage s'interrompait pendant le changement d'arrêts au départ de la borne | PR 394 | Émulateur : guidage continu dans tous les essais ciblés |
| Ajouter une ville en roulant arrêtait le guidage et demandait l'heure de départ | PR 395 | Émulateur : ville ajoutée en roulant, puis réseau coupé ; guidage gardé |
| Niveau saisi avant le départ, puis application relancée : niveau perdu peu après le départ | PR 396 | Ordinateur |
| Question « avez-vous rechargé ? » sans réponse : plus de niveau jusqu'à l'arrivée | PR 396 | Ordinateur. Le niveau continue comme sans recharge, « à confirmer » |
| Application tuée en roulant, puis rouverte plus loin : les kilomètres faits entre-temps n'étaient pas retirés, donc niveau trop haut | PR 396 | Ordinateur. Kilomètres comptés sur l'itinéraire enregistré, sinon à vol d'oiseau × 1,3. « À confirmer » au-delà de 3 km ; « Niveau inconnu » au-delà d'environ 16 minutes fermée en roulant |
| Après environ 5 km lents, l'arrivée annoncée à 200 km passait de 11 à 34 % et l'alerte de recharge disparaissait. Cause : après un changement de route, la distance restante oscillait des kilomètres déjà faits, comptés comme roulés sans énergie | PR 396 | Ordinateur : essais « bouchon au départ » et « ville puis autoroute » |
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

- Après une fermeture forcée, une petite recharge peut être allongée sans explication (8 à 11 minutes, arrivée de 17 à 21, 22 ou 23 %).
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
