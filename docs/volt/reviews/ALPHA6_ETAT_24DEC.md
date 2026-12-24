# Alpha 6 : état au 24/12 matin (à lire en premier pour l'audit)

Ce document décrit la version livrée le 24/12 et ce qui a changé depuis la deuxième contre-expertise. Il dit ce qui a été vu,
ce qui ne l'a pas été et ce qui reste ouvert. Niveaux utilisés : **Codé**, **Tests auto** (JVM, Robolectric, C++, Python),
**Émul.** (émulateur Android), **Tél.** (S26 Ultra), **Voiture**, **AA** (Android Auto). Une fonction n'est jamais tenue pour
validée sur ses seuls tests automatiques.

## 1. Révisions

| Rôle | Commit | Branche |
|---|---|---|
| Version livrée le 24/12 (tête figée, CI verte) | `e4f7c0c1` | `claude/project-thread-gm7j0x` |
| Base de la deuxième contre-expertise | `7bc99b9e` | idem |
| Tête après la livraison : PR 129 intégrée, pas encore compilée en APK | `00ff816c` | idem |
| Alpha 6.1 (premium), brouillon, jamais fusionnée sauf deux correctifs | PR 109 | `claude/project-thread-*` |

Écart entre `7bc99b9e` et `e4f7c0c1` : 22 commits, 74 fichiers (`git diff --stat 7bc99b9e e4f7c0c1`). Rien n'est fusionné
dans `main`.

## 2. Fichiers livrés

| Fichier | Construit depuis | Empreinte SHA-256 | Contrôle |
|---|---|---|---|
| Bundle Google Play non signé, versionCode 30514048, variante `googlePlaytest`, identifiant `fr.hexoria.volt` | `e4f7c0c1` | `7bb60eca6973eec435b128e1c9d2583c81586aa0774629ae2976ededc9678ea1` | `tools/volt/play_bundle.py` (contenu, licences, aucun serveur Organic Maps, commit, symboles, R8) : aucun refus hors signature |
| APK privée arm64, variante debug « voltmaps », identifiant `fr.hexoria.volt.debug`, nom affiché « VoltNav » | `e4f7c0c1` | commence par `38196fc8` (liste complète gardée en privé avec le fichier) | `tools/volt/release_content.py` : conforme |

Les deux identifiants diffèrent, donc les deux versions s'installent côte à côte. La variante debug sans « voltmaps » contient
des fichiers d'Organic Maps : `release_content.py` la refuse et elle n'est jamais distribuée. La signature du bundle est faite
par Guillaume sur son PC avec sa clé d'envoi Google Play, que le dépôt ne contient pas.

## 3. Suite de la deuxième contre-expertise (base `7bc99b9e`)

| Point relevé | Changement | Commit | Tests auto | Émul. | Tél. / Voiture |
|---|---|---|---|---|---|
| P0-A : une variante B vers la même destination peut hériter du départ de A | L'autorisation couvre le trajet tel que repris (véhicule, étapes, destination) ; une autre route, une borne remplacée ou retirée la retirent pour de bon | `6bca6445` (PR 126) | oui | 6 cas de reprise sur 7 conformes (voir §4) | non |
| P0-B : voiture immobile en charge enregistrée comme roulant | La charge est réglée avant l'écriture du trajet, qui reste « en charge » tant que la session est ouverte | `61909dee` (PR 127) | oui | **non vu** | non |
| P0-C : « Réessayer » réarme le départ pendant une charge | Une charge retire l'autorisation, « Réessayer » compris ; la session est revérifiée juste avant le départ | `6bca6445` | oui | non vu | non |
| Échec pendant une rotation, dialogue perdu | L'échec est gardé et dit par l'écran suivant | `6bca6445` | oui | non vu | non |
| Deux chemins de restauration, trajet gardé sans point de départ | Le trajet sans point de départ attend la première position | `6bca6445` | oui | non vu | non |
| Double enregistrement d'une charge (confirmation manuelle et clôture automatique) | Un niveau confirmé après la clôture n'est plus enregistré une deuxième fois ; la dernière minute à la borne est sauvée | `61909dee` | oui | non vu | non |
| Positions sans vitesse | Le départ de la borne est aussi détecté | `61909dee` | oui | non vu | non |
| Pause contournée au redémarrage | Le contrôle des packs au démarrage respecte la pause | `a2eb0c72` (PR 128) | oui | non vu | non |
| Couverture partielle annoncée « prête » | Couverture calculée par région, message « Pas encore de recherche détaillée pour : Oise » | `a2eb0c72` | oui | **vu** | non |
| Hors ligne complet à froid | — | — | — | **vu** : recherche et itinéraire en mode avion après arrêt forcé | non |
| Demande d'effacement perdue à la réinscription | Gardée en rappel quand le téléphone rejoint de nouveau le programme | `a2eb0c72` | oui | non vu | non |
| Contrôle des frontières accepte leur absence | Liste des régions, frontières, `World.mwm` et `WorldCoasts.mwm` obligatoires ; chaque région doit avoir ses frontières | `53129159` | 10 tests | sans objet | sans objet |
| Alerte NAS notée sans envoi | Avertissement noté seulement après un envoi réussi | `338e434f` | 8 tests | sans objet | pas encore installée (§5) |
| Raccourci de reprise masqué quand les cartes sont prêtes et les packs en attente | Puce d'accueil tant qu'un téléchargement est incomplet ou attend le réseau, le Wi-Fi ou de la place | `95ec4754` (6.1) | oui | non vu | non |
| Cartes voisines proposées avant la première position | Recherche dès la première position | `166e10ec` (6.1) | oui | vu | non |
| Recherche détaillée jamais téléchargée par la version Play | La version Play lit le catalogue signé de son propre serveur, et rien d'autre | `4ee5cfbf` | oui | vu (version R8 proche de Play) | non |
| Points laissés ouverts | Seuil des cinq parkings nommés, geste avant le premier calcul, pertinence par type avec packs : inchangés | — | — | — | — |

## 4. Campagne émulateur du 23-24/12

Faite sur l'émulateur Android du PC, jamais en même temps qu'une compilation. Aucun de ces résultats ne vaut validation sur
téléphone, en voiture ou dans Android Auto.

**Vu, conforme**
- Version R8 proche de Play, sur le vrai serveur testeurs : démarrage sans plantage ; invitation, inscription, puis une seule
  ligne côté serveur ; cartes et packs en une seule action, en moins d'une minute ; recherche et itinéraire en mode avion
  après arrêt forcé ; borne la plus proche avec 3 choix ; suppression depuis l'app, puis plus rien côté serveur.
- Sur `e4f7c0c1` : noms de bornes lisibles, puissance plausible avec la puissance utile pour le véhicule.
- Version debug `3d5d3c84` : cas de reprise 1, 2, 3, 5, 6 et 7 conformes ; localisation rallumée pendant le guidage (PR 120).

**Vu, en échec**
- Cas de reprise 4, départ hors des cartes : ni « Réessayer » ni recalcul. Le trajet est gardé et rien ne part seul. La
  cause est un état « calcul en cours » jamais terminé dans le moteur. Corrigé par la PR 129 (`e9f0d6e3`, intégrée dans
  `00ff816c`), à revoir sur émulateur.

**Pas vu**
- Recharge après reprise avec l'app tuée deux fois (PR 127) : l'émulateur n'atteignait pas la borne de l'essai.
- PR 126 cas 3 et 4, PR 118, raccourci d'accueil, PR 124 hors ligne, choix des bornes selon le sens de la route.
- Installation depuis Google Play, S26, voiture, Android Auto.

## 5. Serveur testeurs (description sans détail d'exploitation)

- Service testeurs et télémétrie construits depuis les outils de `3d5d3c84`, déployés avec l'accord écrit de Guillaume.
- Inscription seulement sur invitation, un code par personne. Les codes ne sont dans aucun fichier du dépôt.
- Fichiers privés (packs de recherche, prix, trafic) réservés aux téléphones invités.
- Packs de recherche détaillée disponibles pour deux départements seulement : Somme (80) et Pas-de-Calais (62).
- Sauvegarde chiffrée des deux bases chaque nuit hors du VPS, restauration vérifiée et purge automatique à 12 jours.
- L'alerte de sauvegarde (`tools/volt/testers/deploy/nas_watch.py`) n'est pas encore installée.
- Site : pages testeurs, invitation, confidentialité et suppression en ligne.
- Contrôles externes conformes : API, administration et fichiers privés refusés sans accès, pages publiques servies. Les
  autres sites hébergés n'ont pas été touchés.

## 6. Défauts connus

| Défaut | Gravité | État |
|---|---|---|
| Départ hors des cartes : ni « Réessayer » ni recalcul | gênant à l'arrêt, bloquant en voiture | corrigé dans PR 129, à revoir |
| Trajet vers une zone sans carte (Belgique) : « System error » | gênant | message clair en cours (fil Carte) |
| Station essence : liste « Gas » au lieu de 3 choix, faux bandeau de carte manquante | gênant | correctif `nearest-0033` reçu, à intégrer |
| Nom Freshmile affiché brut ; « niveau peut-être insuffisant » même pour une borne très proche | mineur | même correctif |
| Classement « hopital » et « parking » à Amiens | mineur | ouvert (Places) |
| Cartes belges en attente perdues sans message après mise à jour depuis l'Alpha 5 | mineur | ouvert |
| Pack lancé depuis « Recherche hors ligne » qui ne reprend pas seul | mineur, versions de développement seulement | ouvert |
| Bouton « Ouvrir VoltNav » de la page d'invitation : cible l'une ou l'autre variante | mineur | ouvert |

## 7. Verdict d'usage tenu par l'équipe

| Usage | Avis | Motif |
|---|---|---|
| S26 à l'arrêt, Guillaume seul | oui | P0 corrigés dans le code, chaîne hors ligne vue sur émulateur |
| Proches invités, à l'arrêt, après l'essai de Guillaume | sur son accord | pas d'essai sur téléphone encore |
| Voiture | non | recharge après reprise pas encore vue, PR 129 pas encore dans une APK |
| Android Auto | non | ni DHU ni voiture sur l'Alpha 6 |

## 8. PR ouvertes et suite

- PR 129 (routage, fin de l'état « calcul en cours ») : intégrée dans `00ff816c`, compilation NDK et émulateur à faire.
- Message clair pour une zone sans carte : PR à venir du fil Carte.
- `nearest-0033` (3 stations essence sans prix, noms de bornes, avertissement de niveau selon l'arrivée) : patch à intégrer.
- PR 109 (Alpha 6.1) : à resynchroniser sur gm7j0x avant toute validation commune.
- Ensuite : APK et bundle suivants (versionCode supérieur, le bundle 30514048 reste tel quel), rejeu émulateur des points
  « pas vu » du §4, puis S26.
