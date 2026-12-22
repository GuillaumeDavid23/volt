# Programme de testeurs privés (Alpha 5.1)

Demandé par Guillaume le 22/12/2026. **État : prototype complet sur branche, rien de déployé, rien d'essayé sur un
téléphone, en voiture ou dans Android Auto, aucune invitation envoyée.** L'APK Alpha 5 en cours d'essai n'est pas
modifiée.

## 1. En bref

Un testeur reçoit un lien, un QR code ou un code de 12 caractères. Il installe l'APK, donne un prénom ou un pseudonyme,
choisit ce qu'il partage (rien par défaut), puis conduit. Aucun mot de passe. Chaque téléphone a son propre accès, que
l'on peut couper seul.

| Brique | Choix | Pourquoi |
|---|---|---|
| Service `voltnav-testers` | Python standard + SQLite, conteneur séparé (`tools/volt/testers`) | Mêmes outils que la télémétrie, aucune dépendance, aucun abonnement |
| Télémétrie | Service existant, base séparée, niveaux imposés aussi par le serveur | Le service des testeurs connaît les personnes, jamais les trajets ; la télémétrie connaît des mesures, jamais un nom |
| Mises à jour | Manifeste signé existant ([UPDATES.md](UPDATES.md)) | Le serveur peut seulement **retenir** une version ; seule la signature faite sur le PC l'autorise |
| Accès aux fichiers | `forward_auth` de Caddy à la place du mot de passe commun | L'application envoie déjà le même en-tête, rien à changer pour elle |
| Application | Écran « Programme de testeurs », builds debug seulement | Les variantes publiques n'en contiennent aucun composant (contrôle `volt-public-apk-check.gradle`) |
| Site | `/testeurs` (publique), `/invitation`, `/testeurs-confidentialite` | Pages statiques du site existant |

```
Invitation#CODE ──► page /invitation ──► APK (billet valable 1 h)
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
- Le code est après le `#` du lien : le navigateur ne l'envoie pas en ouvrant la page, il n'est dans aucun journal.
- Réglables : durée (1 à 365 jours, 30 par défaut), nombre d'utilisations (2 par défaut : installation, puis
  réinstallation), groupe, canal. Une invitation se révoque sans couper les téléphones déjà inscrits.
- **Lien perdu pendant l'installation de l'APK** : c'est le cas normal, Android ne transmet rien à une APK installée à la
  main. La page garde donc trois chemins : le bouton « Ouvrir VoltNav », rouvrir le lien, ou recopier le code.
- Réinstallation : le même code tant qu'il lui reste une utilisation. Changement de téléphone : l'ancien affiche un code
  valable 15 minutes, et son accès est coupé quand le nouveau s'en sert. Téléphone perdu : « Nouveau téléphone » dans le
  back-office, puis révocation de l'ancien.
- Trois téléphones au plus par testeur. Une inscription envoyée deux fois donne un seul accès.

## 3. Ce qui est partagé

Quatre choix indépendants, tous éteints au départ, modifiables à tout moment. La table unique est
`tools/volt/telemetry/consent_levels.json` ; un test vérifie que l'application applique la même.

| Niveau | Contenu | Jamais |
|---|---|---|
| Stabilité de l'application | plantages, blocages, fluidité, échecs de téléchargement, version, modèle | position |
| Qualité de la navigation | temps de calcul, recalculs, durée des recherches, rang du résultat choisi | mots tapés, destination |
| Énergie et batterie | batterie prévue et réelle, consommation, véhicule, altitude, vitesse, OBD2 en lecture seule | latitude, longitude |
| Traces détaillées (accord séparé) | positions pendant le guidage seulement | 500 premiers et derniers mètres, alentours de Domicile et Travail |

- L'autorisation de localisation d'Android sert à guider. Elle ne vaut jamais accord d'envoi, et l'écran le dit.
- Le masquage est fait **sur le téléphone** : la fin d'un trajet attend d'être sortie de la zone avant de partir.
- File locale bornée à 32 Mo, compressée, reprise au retour du réseau, sans doublon, « Wi-Fi seulement » en option.
- Retrait d'un niveau : l'envoi s'arrête, ce qui attendait dans la file est effacé, et le testeur peut demander
  d'effacer aussi ce qui était déjà parti.
- Le serveur refuse lui-même ce qu'un appareil n'a pas choisi, même si une application défectueuse l'envoyait.
- Conservation : mesures 30 jours ; signalements 12 mois, captures 90 jours après clôture ; compte jusqu'au départ.
- « Obtenir mes données » produit un fichier ; « Quitter le test et tout effacer » efface les deux services.

## 4. Signalements

- En conduisant : un bouton « Marquer » dans les commandes du guidage, sans texte ni question. Au-dessus de 5 km/h, le
  formulaire est remplacé par ce seul bouton.
- À l'arrêt : neuf sujets et « Autre », un commentaire facultatif, une capture choisie par le testeur.
- « Ce qui sera envoyé » affiche exactement le contexte transmis. L'endroit et la destination sont à part, éteints.
- Après un trajet, la question « Comment s'est passé votre trajet ? » reste espacée (`TripPromptPolicy`) : jamais
  systématique, et refusable définitivement.
- Le testeur voit l'état de ses signalements et la version qui corrige.

Études : une **capture automatique** montrerait la carte et donc la position : seule la capture choisie est proposée.
Un **commentaire vocal** demanderait le micro, une transcription locale et une conservation d'enregistrements de voix :
non retenu pour cette version ; le clavier vocal du téléphone rend déjà le service, à l'arrêt.

## 5. Versions

Canaux `dev` (développement), `alpha` (alpha privée), `beta`. Une version enregistrée arrive **suspendue**. Le back-office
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

Fait à ce jour : la reprise des secrets en clair est testée en JVM. Le reste ne l'est pas.

## 6. Back-office

`https://volt.hexoria.fr/testeurs/admin/` : vue d'ensemble, testeurs et invitations, signalements, versions, anomalies,
énergie par véhicule, missions, journal des actions. Il n'y a **aucune carte** ni aucun suivi d'une personne : les chiffres
de télémétrie n'arrivent que cumulés. Une comparaison de versions ne s'affiche qu'à partir d'un nombre minimal de
sessions ; en dessous, la page le dit. L'export technique ne contient ni nom, ni commentaire, ni position.

Connexion : mot de passe de 14 caractères au moins (scrypt), code à usage unique, session limitée, blocage après échecs.

## 7. Sécurité

### Audit de la distribution actuelle

| Constat | Gravité | Réponse |
|---|---|---|
| Toutes les APK livrées sont signées par K0, une clé publique : n'importe qui peut fabriquer une fausse mise à jour acceptée par Android | **Bloquant** avant tout proche | Bascule K1 ([UPDATES_KEYS.md](UPDATES_KEYS.md)) |
| `/updates`, `/maps`, `/packs` partagent un mot de passe : le retirer à un testeur le retire à tous | Forte | Un accès par téléphone (`forward_auth`) |
| Le lien `inscription-mises-a-jour` contient un mot de passe réutilisable sans fin | Forte | Remplacé par l'invitation ; à ne plus utiliser |
| Accès et jeton de télémétrie en clair dans les préférences | Moyenne | Chiffrés par une clé du Keystore Android (`SecretBox`) |
| L'APK distribuée est une variante debug : avec le téléphone déverrouillé et le débogage USB actif, ses données sont lisibles | Moyenne | À trancher : variante privée non débogable, proposée pour la suite |
| `phone_model` et `phone_battery_pct` refusés en silence par le filtre | Faible | Renommés |

### Principes

- Aucun secret dans l'APK, le dépôt ou les journaux. Les secrets du serveur sont générés sur le VPS.
- Séparation : le service des testeurs peut créer et effacer un accès de télémétrie, pas lire les mesures ; un second
  jeton lit des chiffres cumulés seulement.
- Limites : 60 requêtes par minute et par adresse, blocage de 15 minutes après 10 échecs, tailles bornées,
  40 signalements par jour et par téléphone.
- `/testeurs/internal/` n'est jamais joignable de l'extérieur.

### Limites connues

- Le masquage des traces ne connaît que Domicile, Travail, le départ et l'arrivée. Un autre lieu privé où l'on passe sans
  s'arrêter n'est pas masqué.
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

1. **Clé K1** : secrets recopiés hors du PC, version pont installée sur le S26, contrôle du §5.
2. **Android 2027** : la [vérification des développeurs](https://developer.android.com/blog/posts/android-developer-verification-2027)
   s'étend au monde entier à partir de janvier 2027, progressivement. Le compte gratuit
   [à diffusion limitée](https://support.google.com/android-developer-console/answer/16561738) couvre 50 appareils ;
   au-delà, compte complet (25 $ une fois). Enregistrer `fr.hexoria.volt.debug` avec le certificat K1.
3. **Textes** : §10, puis publication des trois pages du site.
4. **Serveur, étape 1** : sauvegarder la base de télémétrie et les fichiers Caddy ; mettre à jour la télémétrie ;
   ```
   # dans le conteneur de télémétrie ; chaque jeton va dans deploy/secrets/ (chmod 600)
   python3 manage.py add-provisioner testers
   python3 manage.py add-reader "back office"
   # dans tools/volt/testers/deploy, .env rempli depuis env.example
   docker compose up -d --build
   docker exec -it voltnav-testers python3 manage.py set-admin <identifiant>
   docker exec -it voltnav-testers python3 manage.py import-access <identifiant actuel> <nom>
   ```
   puis importer `voltnav-testers.inc`, `caddy validate`, `caddy reload`. Le mot de passe commun marche toujours.
5. **Essai avec un seul téléphone** : invitation, inscription, partage, signalement, révocation, effacement.
6. **Serveur, étape 2** : `voltnav-private-files.inc` à la place de `basic_auth`. Contrôler `/updates`, `/maps`, `/packs`.
7. **Publication** : manifeste signé sur le PC, `manage.py release`, ouverture au groupe `famille`, puis aux autres.
8. **Premières invitations** : 2 ou 3 personnes pendant une semaine, puis 10.

**Retour arrière** : remettre le bloc `basic_auth` et recharger Caddy (étape 6) ; retirer l'import et arrêter
`voltnav-testers` (étape 4). Les cartes et la navigation déjà sur les téléphones continuent sans serveur. La base de
télémétrie n'a que des colonnes et tables ajoutées : l'ancienne image la lit.

**Sauvegarde** : `deploy/backup.sh` chaque nuit, copie vérifiée, 14 jours. La restauration est testée automatiquement
(`test_backup_restores_a_working_service`), pas encore sur le VPS. Les copies restent sur le VPS : une copie chiffrée
sur le NAS est conseillée.

## 10. À faire valider juridiquement

1. Responsable, adresse de contact et exercice des droits.
2. Base légale de chaque traitement : consentement pour les quatre partages, exécution du programme pour le compte.
3. Durées : 30 jours, 12 mois, 90 jours, sauvegardes 14 jours.
4. Hébergeur, lieu des serveurs, contrat de sous-traitance IONOS.
5. Âge minimum (18 ans proposé) et cas d'un véhicule conduit par plusieurs personnes.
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
