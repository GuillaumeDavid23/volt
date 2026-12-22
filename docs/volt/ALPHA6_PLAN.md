# Alpha 6 : état des lieux et plan (22/12/2026 soir)

Cahier de Guillaume du 22/12 (programme testeurs, énergie, Android Auto, carte, iPhone). Ce document répond à la
section 2 (audit, référence Alpha 5, dépendances) ; le suivi au jour le jour est dans [`PROJECT_STATUS.md`](PROJECT_STATUS.md).
Rien n'y est présenté comme validé sur matériel réel sans essai de Guillaume.

## 1. Alpha 5 de référence (figée)

| | |
|---|---|
| Commit | `b458f0dd` sur `claude/project-thread-gm7j0x`, tag annoté `alpha-5-ref` créé sur le PC, poussé sur GitHub après accord écrit de Guillaume |
| APK S26 | `VoltNav-ALPHA5-b458f0dd-arm64-voltmaps.apk`, versionCode 30512151, SHA-256 `24d0738e87ceb750457c984a13f05e384396c899ad3165fe815998d483f93d35` |
| APK émulateur | x86_64, même versionCode, SHA-256 `8e25cdb476634b78cc41f75d47c012dd64a94ee3bea3a6c70ce8b32e56bac576` |
| Signature | clé debug publique héritée (empreinte certificat `96d62881…59f4`), identique depuis `2f03315d` : installation par-dessus possible |
| Variante | debug `fr.hexoria.volt.debug`, `-Pvolt.mapsBaseUrl=https://volt.hexoria.fr/` (cartes et packs VoltNav privés, identifiant testeur) |
| Cartes | France VoltNav 261220 sur le VPS (89 régions) ; le reste du monde redirigé vers le CDN Organic Maps 261110 |
| Places | q3g (q3f gelée = retour arrière) |
| Archive | `~/voltnav-nuit/alpha5-reference/` (APK, `.so` non strippés, SHA256SUMS, LISEZMOI) et `Documents\VoltNav\alpha5-reference\` sur le PC, empreintes revérifiées le 22/12 |
| Verdict 22/12 midi | GO installation diagnostic S26 ; GO sous conditions pour un essai personnel France + Belgique ; NO GO pour les proches tant que la distribution testeurs n'existe pas |

Tout correctif Alpha 5 ultérieur part de ce tag et se retrouve aussi dans l'Alpha 6. L'Alpha 6 continue sur la même
branche après le tag : la référence reste reconstructible à l'identique.

## 2. Audit (lu le 22/12, pas repris des anciens documents)

**Dépôt.** `main` = `89c4d363` (inchangée depuis l'Alpha 2). `upstream/master` entièrement contenu. 54 branches
distantes. La candidate a 703 commits d'avance sur `main` et empile 4 PR brouillon : 69 (`gm7j0x`) → 59 (`0rzviz`,
Alpha 4) → `integration/alpha-3` → `main`. Aucune fusion dans `main` sans accord de Guillaume.

| PR | Branche | Cible | État au 22/12 soir |
|---|---|---|---|
| 69 | `claude/project-thread-gm7j0x` | 59 | Candidate Alpha 5 (`b458f0dd`), puis Alpha 6 |
| 77 | `claude/project-thread-6xsel4` | 69 | Testeurs privés 5.1, prototype non déployé, base `f399f2ac` (4 commits de la candidate à reprendre) |
| 76 | `claude/project-thread-o5i3ww` | 69 | Places : pipeline et packs ; q3g déjà lue par l'app |
| 75 | `claude/project-thread-iq9uzf` | 69 | Site V4 (en ligne) |
| 71 | `claude/project-thread-q35t5s` | main | Site, première version |
| 70 | `claude/project-thread-ewlifn` | alpha-3 | Cartes et routage ; correctifs repris par lots dans la candidate (dernier : `40ede7ec`, `ea9b7ea7`) |
| 68 | `claude/project-thread-9kuf8b` | 59 | Image télémétrie, déployée |
| 59 | `claude/project-thread-0rzviz` | alpha-3 | Alpha 4, base de la 69 |
| 50 | `claude/project-thread-ex02pm` | alpha-3 | Trafic Bison Futé : licences signées et accès reçus le 22/12, branchement après l'Alpha 5 |

**Cartes.** 89 mwm France 261220 générés et validés au PC (17 zones + zone 18), publiés le 22/12 sur le VPS
(`countries.json` `b4e9299a…`), appliqués dans l'app uniquement via le catalogue signé (`d67b1a62`). Absentes : Guyane,
Nouvelle-Calédonie, Terres australes. `validate_france` : 107/108 trajets et un trajet de régression hors bornes (à
clore par Maps). Frontières : Belgique 12/12 identique à tout-OM ; Luxembourg, Allemagne, Suisse, Italie, Espagne non
mesurés. Retour arrière vers 261110 = publier une version plus récente (261223) ; jamais fait pour de vrai.

**Fonctionne (émulateur, cartes réelles, APK b458f0dd ou parents directs)** : téléchargement des cartes VoltNav avec
identifiant, reprise, fichier abîmé, suppression, redirection CDN sans fuite d'identifiant ; recherche (la ligne touchée
ouvre son lieu) ; import de packs (même date refusée, abîmé refusé) ; accès réel des bornes (Lille 24/24, Paris 13/13,
A16 3/3, A1 15/21, Royan avec « Accès à confirmer ») ; plantages Annecy et Royan corrigés.
**Sur téléphone/voiture** : trajets du 22/12 Boufflers → Abbeville et Abbeville → Le Ponchel (S26, e-208, OBD2, AA) ;
routage naturel apprécié par Guillaume ; énergie : arrivée réelle 40,8 % pour 40,9 % prévus, mais estimation montée à
44,1 % en route (voir §4).

**Régressions / défauts ouverts** : estimation d'arrivée qui varie en route (P0 énergie) ; sauts du véhicule et
saccades de caméra (P0 carte) ; recherche vocale Android Auto (P0 AA) ; première vérification d'accès 3,0-3,5 s ;
« 1 regions » ; fiche d'un lieu pack seul sans adresse ; message d'import « Not a VoltNav pack » imprécis ; mot de
passe faux et stockage plein non testés ; 44 s entre itinéraire et demande d'accès sur Lille (cause inconnue).

**Dette** : APK de test signées avec la clé debug publique (aucune distribution Play possible ainsi) ; identifiant
testeur unique partagé ; identifiants stockés en préférences simples (Keystore à faire) ; 4 commits Maestro locaux en
attente d'accord ; scénarios Maestro 9/11 à libellés périmés ; PROJECT_STATUS.md resté à la 4.5.3 jusqu'au 22/12 soir.

## 3. Chantiers Alpha 6 et dépendances

| Chantier (fil) | Sections | Priorité | Dépend de | Fournit à |
|---|---|---|---|---|
| Application (fil principal) | 2, intégration | P0 | tous | une seule APK par étape, file émulateur, PC, VPS |
| Testeurs privés | 3, 4 | P0 | Alpha 5 de référence ; **Guillaume** : clé d'envoi Play, console, invitations | inscription, mises à jour, télémétrie multi-utilisateur |
| Batterie et recharges | 5-8 | P0 (5), P1 (6-8) | télémétrie des essais (transmise le 22/12) | `libs/ev` : moteur énergie commun Android/iOS |
| Voix Android Auto | 9 | P0 | Alpha 5 de référence ; essai voiture de Guillaume | correctif `libs/car` |
| Carte | 10, 11 | P0 (saccades), P1 (refonte) | Alpha 5 de référence | correctifs `drape`/`app`, maquettes avant intégration |
| iPhone | 12, 13 | P0 (1re compilation) | `libs/ev` sans `android.*` ; **Guillaume** : compte Apple, Mac distant (dépense) | décision d'architecture, Alpha iPhone |
| Maps | cartes, routage | continu | — | correctifs moteur éprouvés, frontières, retour 261223 |
| Places | POI | continu | — | q3h après mesure, jamais activée sans comparaison |

Points de couplage à surveiller :

1. **Testeurs ↔ signature.** Google Play exige une clé d'envoi et Play App Signing ; un changement de clé ou de nom de
   paquet empêche l'installation par-dessus l'APK debug actuelle. Le fil testeurs prépare, Guillaume crée la clé en sa
   présence ; aucune rotation sans son accord.
2. **Batterie ↔ iPhone.** Le moteur d'énergie reste dans `libs/ev` (Kotlin pur) : un correctif n'est fait qu'une fois.
3. **Carte ↔ Android Auto.** Le rendu de la carte AA passe par le même `drape` : toute modification de la caméra se
   rejoue aussi sur AA (émulateur DHU) avant livraison.
4. **Batterie ↔ télémétrie.** Les nouveaux champs de télémétrie s'ajoutent sans modifier ni interrompre les existants.

## 4. Télémétrie des essais du 22/12 (transmise au chantier batterie)

Exports privés `/mnt/project-files/alpha6/telemetrie-essais-22dec/` (traces GPS : jamais dans le dépôt). Boufflers →
Abbeville : 52,3 → 40,8 % mesurés OBD2, 25,9 km, 36 min, prévu au départ 40,9 %. L'arrivée affichée monte à 44,1 % à
5,8 min (rapport en trajet 0,75 : 0,30 kWh observés contre 0,58 prévus, 23,2 km restants), revient à 41-42 % vers 9 min.
Le rapport en trajet est appliqué tôt, sur peu de kilomètres : cela va dans le sens de l'hypothèse de Guillaume (début
sur routes à 80 km/h extrapolé), à confirmer par le chantier batterie avant tout correctif.

## 5. File commune des essais émulateur (PC de Guillaume)

Les fils ne lancent pas l'émulateur eux-mêmes : ils m'envoient un commit et un protocole court. Je regroupe, compile
une APK x86_64 unique et passe la campagne en une fois.

| Ordre | Contenu | Condition |
|---|---|---|
| 1 | Alpha 5 : mot de passe faux, stockage plein | sur `alpha-5-ref`, avant toute remise aux testeurs |
| 2 | Premier lot Alpha 6 (énergie, caméra, AA) | quand au moins deux chantiers ont un correctif testé en JVM/C++ |
| 3 | Testeurs : inscription et mise à jour | après accord de Guillaume sur la clé et la console |

Règles : pas de compilation et d'émulateur en même temps sur le PC ; une campagne = un compte rendu horodaté dans
`~/voltnav-nuit/campagne-alpha6/` ; une compilation ou un essai émulateur n'est jamais présenté comme un essai réel.

## 6. Ce que Guillaume doit faire (rien d'urgent ce soir)

- Google Play : créer la clé d'envoi en sa présence et ouvrir le test interne (fil testeurs prépare les étapes).
- iPhone : compte Apple Developer et Mac distant = dépense, à décider (fil iPhone chiffrera).
- Tag `alpha-5-ref` : écrire « oui, pousse le tag alpha-5-ref » (dépôt public).
- Maestro : écrire « oui, pousse les scénarios » pour publier les 4 commits locaux.
- VPS : commande de dimensionnement en lecture seule (root) demandée par le fil testeurs.
