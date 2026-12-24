# Alpha 6 : ce qui bloque Google Play, et conformité

Relevé du 22/12/2026, 21 h UTC. Bundle `googlePlaytest` arm64 compilé dans le cloud depuis `gm7j0x` 5d7076db + PR 89 (versionCode
30512448), adresses publiques lues sur `volt.hexoria.fr`. **Aucune version `googlePlaytest` n'a jamais été lancée, ni sur
émulateur ni sur téléphone.** Un essai automatique réussi ne valide pas une fonction.

## 1. Blocages réels, par étape

### Étape A : premier envoi, Guillaume seul testeur

| N° | Blocage | Constaté | Qui |
|---|---|---|---|
| A1 | Branche commune non compilable pour Android (`country_tree.cpp`, 1ad268d1) | **Levé** : corrigé en 8b5b3a82, fusionné avec la PR 89 | — |
| A2 | Jamais lancée : R8 peut casser une version qui se compile | Aucun essai | Application, dès l'accord écrit de Guillaume pour la clé jetable |
| A3 | Cartes inaccessibles : `/maps/` demande un mot de passe (401) et `261223` n'est pas publiée. L'application n'aurait que la carte du monde. **Levé le 23/12** : `261223` publiée, accès sans mot de passe limité à `/maps/261223/` et `/maps/LICENSE.txt` | Oui | Application, avec l'accord de Guillaume |
| A4 | Bundle définitif à refaire depuis la branche d'intégration figée. `30512389` est dépassé | Oui | Application |
| A5 | Clé d'envoi K2, signature, application créée dans la Console | Pas fait | Guillaume |

### Étape B : avant d'inviter un proche

| N° | Blocage | Constaté | Qui |
|---|---|---|---|
| B1 | **La politique en ligne ne décrit pas cette version** (§3) | Oui | Site, puis accord de Guillaume |
| B2 | Service des testeurs absent (`/testeurs/api/` : 404) : invitation, partage et suppression ne peuvent pas marcher Au 23/12 : service déployé (`dab0588d`) mais **fermé** au public, donc toujours bloquant pour une invitation ; ouverture = `switch.sh open` avec le site, accord de Guillaume | Oui | Application, avec l'accord de Guillaume |
| B3 | Pages ouvertes par l'application absentes : `/testeurs-confidentialite`, `/suppression-donnees` (404) | Oui | Site, en même temps que B2 |
| B4 | Essai de bout en bout : inscrire, partager, signaler, suspendre, effacer | Jamais fait | Testeurs + Application |
| B5 | Essai sur le S26, puis en voiture avec Android Auto, depuis Google Play | Jamais fait | Guillaume |
| B6 | `assetlinks.json` sans l'empreinte Google Play : le lien d'invitation n'ouvre pas l'application | Oui, attendu avant A5 | Guillaume la transmet, Site la publie |

### Étape C : avant un test fermé, ouvert ou la production

Formulaire Sécurité des données (interdit tant que la suppression n'est pas en service), déclaration et vidéos des services de premier
plan, capture réseau réelle, relevé des journaux et sauvegardes du serveur, CGU et politique définitives, examen Android Auto.

### Ce qui ne bloque pas

Relief affiché, trafic, corpus d'essais, écran de profil au premier démarrage, Belgique et Luxembourg, iPhone, bascule K1.

## 2. Fichiers et licences

| Point | Résultat |
|---|---|
| Fichiers binaires du bundle | Tous dans `release_content.tsv`, avec origine et licence ; aucun fichier produit par l'équipe Organic Maps |
| Mentions obligatoires | OpenStreetMap (ODbL), Organic Maps (code), IGN, Copernicus : présentes |
| Bibliothèques Android | Aucune GPL, aucune non commerciale. OkHttp, Okio, Guava, kotlinx et Material n'étaient pas crédités : **ajoutés** |
| Services Google Play (position) | Licence propriétaire de Google, admise sur Google Play |
| Voix VoltNav Natural | Hors du bundle, téléchargée sur demande. CC BY 4.0 et CC0, créditée |
| Trafic Bison Futé Action B et C | Droit de rediffuser par notre serveur dans une version publique : à confirmer dans la licence signée (PR 50) avant l'ouverture du relais |

Le contrôle porte sur les fichiers binaires. Les listes de bibliothèques Gradle ont été relues à la main ce jour.

## 3. Flux réseau et textes

Lu dans le bundle, **pas mesuré par une capture**. Toutes les adresses sont en HTTPS.

| Destination | Ce qui part | Politique en ligne (20/12) |
|---|---|---|
| `volt.hexoria.fr` : cartes, lieux | Région demandée, adresse IP | **Faux** : dit « serveurs d'Organic Maps » |
| `volt.hexoria.fr` : trafic, prix des carburants | Adresse IP | **Faux** : trafic dit éteint par défaut et pris chez Bison Futé ; carburants absents |
| `volt.hexoria.fr` : testeurs, télémétrie | Selon les choix, tout éteint au départ | **Faux** : dit « jamais dans la version Google Play » et « pas de compte » |
| `api.met.no` | Zones d'environ 10 km, désactivable | Juste |
| `transport.data.gouv.fr`, `proxy.transport.data.gouv.fr` | Adresse IP | Juste |
| `github.com`, `huggingface.co` | Adresse IP, si la voix est téléchargée | Juste |

- Aucune adresse de carte d'Organic Maps. Restent des liens inertes : `omaps.app` (lecture d'anciens liens), `api.openstreetmap.org`
  (éditeur retiré), `faq.html` (écran d'aide sans entrée).
- Le fichier du trafic n'existe pas encore sur le serveur (404) alors que le réglage est allumé : l'application doit dire « indisponible »,
  jamais « rien à signaler ». À voir à l'émulateur.
- Autorisations relues : ni micro, ni données de la voiture (retirées en 35628bfe, après ce bundle), ni position en arrière-plan, ni installation d'applications.
- Les brouillons Alpha 6 du site (PR 75) sont la base de la correction. Rien n'est publié avant que A3 et B2 soient en service.

## 4. État du chantier Testeurs et Google Play

Niveaux : C codé, I intégré dans `gm7j0x`, B compilé dans le bundle, S déployé sur le serveur, E émulateur, T téléphone.

| Fonction | C | I | B | S | E | T |
|---|---|---|---|---|---|---|
| Variante `googlePlaytest`, contrôle du bundle, cartes du monde | oui | oui | oui | sans objet | non | non |
| Invitations, partages, signalements, trois suppressions | oui | oui | oui | non | non | non |
| Profil : pseudo, code de récupération (serveur et client) | oui | oui | oui | non | non | non |
| Profil : écran Android (créer, code, retrouver, modifier, supprimer), essayé contre le vrai serveur en local | oui | oui | non | non | non | non |
| Espace de suivi des testeurs | oui | oui | sans objet | non | sans objet | sans objet |
| 15 ans, suspension contestable, corpus d'essais | oui | oui | oui | non | non | non |
| Déclaration Google Play (CSV) | oui | oui | sans objet | sans objet | sans objet | sans objet |
| Télémétrie : effacement complet, liste des suppressions | oui | oui | sans objet | non | non | non |

## 5. Ordre proposé

1. Figer la branche d'intégration.
2. Émulateur en `googlePlaytest` (A2), avec capture réseau dans la même séance.
3. Accord de Guillaume, puis publication de `261223` sans mot de passe (A3).
4. Bundle final, contrôle, signature, envoi, essai de Guillaume seul (A4, A5).
5. Service des testeurs, pages du site et politique corrigée mis en ligne ensemble (B1 à B3), puis essai de bout en bout (B4 à B6).
6. Deux ou trois proches.

## 6. Conditions fixées le 22/12 pour ouvrir testeurs, site et trafic

| Condition | Résultat | Preuve | Reste |
|---|---|---|---|
| Permissions du bundle | `CAR_FUEL` et micro absents (b8db8ddf, version 30512466) | manifeste du bundle lu ; `play_bundle.py` refuse désormais les deux | refaire sur le commit figé |
| Cinq partages éteints | Oui, application et serveur | `VoltTesterScreenshots` (écran réel, Robolectric) ; `rehearsal.py` : rien n'est accepté avant un choix | téléphone |
| Suppression de bout en bout | Oui, avec les deux services, une sauvegarde restaurée comprise. Défaut corrigé : les données effacées restaient lisibles dans le journal SQLite jusqu'à une heure | `rehearsal.py`, 47 contrôles | VPS, puis téléphone |
| Mise en service et retour arrière | Répétés depuis la télémétrie en service (e4ec4fa5), Caddy jamais redémarré. Relevé du VPS fait le 22/12 : trois journaux Docker sans limite. Aucun instantané ni pack de sauvegarde IONOS (Guillaume, 23/12) | `rehearsal.py`, `audit_retention.sh` | limites des journaux, purge du NAS (TESTERS §9) |
| Textes dans le site compilé | Dans la branche du site ; sa garde `check:release` refuse encore la mise en ligne | fil du site | passages à vérifier |

**Bison Futé, licences Action B (v9) et Action C (vdef 3-3)**, lues clause par clause dans
`reviews/traffic-licences-action-bc.md` (branche `claude/project-thread-ex02pm`) ; ce n'est pas un avis juridique.

- Rediffuser aux téléphones est permis (art. 5), les obligations suivent la donnée. Producteur et heure affichés, événements
  finis jamais gardés, aucun abonnement exigé : conforme dans le code.
- **Avant une ouverture publique** : montrer la sécurité avant les autres infos trafic (C, art. 6 ; la liste est triée par
  distance) ; tenir compte des déviations officielles géoréférencées (B, art. 6 ; l'itinéraire n'en tient pas compte) ; citer
  ces conditions dans les CGU (art. 5) ; réponse écrite du fournisseur sur un relais mutualisé et sur la gratuité de B.
- **Pendant les essais privés** : `/traffic/` derrière l'accès des testeurs, jamais ouvert comme `/maps/261223/`.
