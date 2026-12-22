# VoltNav Places : passer à la France entière

État au 20/12/2026, soir. **Rien n'est lancé.** Mise à jour du 21/12 : les § 2-3 sont remplacés par des mesures sur 13
départements dans [NATIONAL_COVERAGE.md](NATIONAL_COVERAGE.md) (France estimée à 2,26 M lieux, 1,27 Go gzip, ~6 h en série). Chaque chiffre est marqué *mesuré* (pilote Somme + Pas-de-Calais,
conteneur 4 vCPU, Python mono-cœur) ou *estimé* (mesure × facteur d'échelle, hypothèse écrite).

## 1. Ce qui est prêt

| Élément | État |
|---|---|
| Récupération des sources (`fetch_sources.sh`) et préparation (`prepare.py`) | fait, France entière possible (SIRENE est déjà lu au national) |
| Génération par zone (`build.py --zones FR-xx`) | fait |
| **Registre d'identifiants par zone** (`--registry-dir`) | fait (20/12) : un fichier `registry-FR-xx.sqlite` par département, lots lançables en parallèle ; un lieu qui change de zone reçoit un id de sa nouvelle zone et l'ancien devient un alias ; migration du registre unique : `voltplaces.registry.split()` |
| Garde-fou de publication (`validate.py`) | fait, par zone ; refus si un contrôle échoue |
| Couche ODbL séparée (OSM + horaires La Poste) | fait ; cœur vérifié identique avec ou sans OSM |
| Lancement par lots avec reprise, publication « tout ou rien » | à écrire (script `pc/places_france.sh`, même modèle que la chaîne des cartes) |

## 2. Volumes

| Grandeur | Pilote 80 + 62 (mesuré) | France (estimé, facteur 34 à 49*) |
|---|---|---|
| Lieux du cœur | 59 210 | 2,0 à 2,9 millions |
| Packs cœur gzip | 21,0 Mo | 0,7 à 1,0 Go |
| Couche ODbL gzip | 11,8 Mo | 0,4 à 0,6 Go |
| Registres d'ids | 64 Mo | 2,2 à 3,1 Go (jamais distribués, sauvegardés) |
| Pack moyen d'un département (cœur + ODbL) | 16 Mo | ~10 à 15 Mo (Paris et Nord : 30 à 50 Mo) |

\* facteurs mesurés le 20/12 : population ×34, Overture Places ×48,6, SIRENE (actifs diffusibles nommés) ×45,7.

## 3. Durée et mémoire

| Étape | Pilote (mesuré) | France (estimé) |
|---|---|---|
| Préparation SIRENE (stock national déjà converti) | 35 s pour 6 départements | 5 à 10 min |
| Préparation Overture | non chronométrée séparément | 10 à 20 min |
| Préparation OSM (pyosmium) | non chronométrée séparément | 20 à 40 min |
| Génération (rapprochement, packs, accès voiture, La Poste) | 356 s, pic 2,2 Go | 3 h 30 à 5 h séquentiel ; **1 h à 1 h 30 en 4 lots parallèles** |
| Mémoire par lot | 2,2 Go | 2 à 5 Go (Paris, Nord) ; 4 lots ≈ 12 Go |
| Disque de travail | ~6 Go | ~15 Go (SIRENE 3 Go, Overture 1,5 Go, OSM France 4,6 Go, La Poste 0,2 Go, sorties 3 Go) |

Machine : le PC de Guillaume (16 threads, 20 Go WSL, VHDX de 118 Go), **après** la génération des cartes,
jamais en même temps qu'une compilation ou un émulateur, jamais sur le VPS.

## 4. Serveur (rien de déployé)

- Fichiers statiques seulement (packs `.sqlite.gz`, manifeste signé par la clé « données »), servis comme les
  cartes, avec reprise HTTP Range ; aucune base ni calcul côté serveur pour la recherche hors ligne.
- Disque : version courante + précédente (retour arrière) ≈ 2,3 à 3,2 Go ; avec une archive de 3 mois ≈ 6 à 8 Go.
- Trafic : un utilisateur qui installe sa région (5 départements) télécharge ~60 à 80 Mo, puis des mises à jour
  mensuelles du même ordre (pas encore de diff entre versions).
- L'API complémentaire (`server/`, non déployée) tiendrait dans 512 Mo de RAM et 1 CPU ; elle n'est pas
  nécessaire au fonctionnement hors ligne.

## 5. Performances de recherche

- Moteur de référence Python (pilote, 59 k lieux) : p50 25-45 ms, p95 150-220 ms (recherche floue). Le moteur
  de l'application (C++) est mesuré par le fil Application sur les mêmes packs.
- La recherche ne lit que les packs des zones installées : le coût par requête dépend du nombre de zones
  chargées, pas de la France entière. À mesurer sur téléphone avec 5 et 13 zones (région) avant diffusion.

## 6. Ordre proposé

1. Écrire `pc/places_france.sh` (lots par département, reprise, `validate` par zone, publication tout ou rien).
2. Générer une région de test complète (Hauts-de-France, 5 départements) pour remplacer les estimations du § 3
   par des mesures, dont Nord (le plus dense hors Paris).
3. France entière, puis mesure native du fil Application sur 5 et 13 zones.
4. Diff entre versions si le trafic mensuel le justifie.
