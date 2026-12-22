# Alpha 5 : dossier final (pour revue indépendante)

Préparé dans la nuit du 20 au 21/12/2026 par le fil Application, pour relecture par ChatGPT et par Guillaume.
Branche `claude/project-thread-gm7j0x` (PR 69, brouillon, rien dans `main`). L'APK Alpha 5 **n'existe pas
encore** : elle sera construite sur le PC après la fin de la génération des cartes France (21/12), puis passée par
une seule campagne émulateur.

## Comment lire ce dossier

Chaque affirmation porte son niveau de preuve. Les six niveaux, du plus faible au plus fort :

| Niveau | Sens | Ce que ça ne prouve pas |
|---|---|---|
| **Développé** | Code écrit, compilé | Que ça marche |
| **Testé auto** | Tests JVM / Robolectric / C++ verts, ou banc sur cartes réelles dans le cloud | Le rendu réel, le téléphone |
| **Intégré** | Dans la branche de l'APK candidate, assemblé avec le reste | Qu'une APK l'a contenu |
| **Validé visuellement** | Vu à l'émulateur ou en capture Robolectric (vrais layouts, données d'exemple) | Le S26, la voiture |
| **Validé sur téléphone** | Essayé sur le S26 Ultra de Guillaume | La voiture, Android Auto |
| **Validé en voiture** | Essayé en roulant (e-208, Android Auto si indiqué) | — |

Rien de l'Alpha 5 n'est encore validé sur téléphone ni en voiture.

## Sommaire

| Fichier | Contenu |
|---|---|
| [BILAN_21DEC.md](BILAN_21DEC.md) | **Contre-expertise du 21/12** : PR, commits, avant/après, frappe réelle, Places q3g, chemin critique, GO/NO GO |
| [LICENCES_APP.md](LICENCES_APP.md) | Séparation ODbL et attributions côté application |
| [SIGNATURE.md](SIGNATURE.md) | Transition vers une signature APK privée (état, sans changement de clé) |
| [CONTRE_EXPERTISE.md](CONTRE_EXPERTISE.md) | **Mise à jour du 20/12 au soir** après la revue indépendante : vitesse et pertinence de la recherche avant/après, P4, branche candidate |
| [FONCTIONNALITES.md](FONCTIONNALITES.md) | Ce que l'Alpha 5 apporte, avec le niveau de preuve de chaque point |
| [CORRECTIFS.md](CORRECTIFS.md) | Liste des correctifs, avec leur commit |
| [ARCHITECTURE.md](ARCHITECTURE.md) | Architecture finale : données hors ligne, recherche unifiée, planificateur, énergie |
| [BANCS.md](BANCS.md) | Bancs avant/après : recherche (3/12/26 départements), adresses, lieux, planificateur |
| [ENERGIE.md](ENERGIE.md) | Moteur d'énergie facteur par facteur, réexamen Hesdin et Abbeville |
| [VERIFICATIONS.md](VERIFICATIONS.md) | OBD2, reprise de trajet, arrêt du guidage, destination, recharge, téléphone vs Android Auto |
| [ECRANS.md](ECRANS.md) | Revue des écrans et campagne visuelle 320/360/390/412 dp |
| [TESTS.md](TESTS.md) | Résultats des tests automatiques |
| [PROBLEMES_CONNUS.md](PROBLEMES_CONNUS.md) | Problèmes connus et éléments non vérifiés |
| [PROTOCOLE_S26_E208.md](PROTOCOLE_S26_E208.md) | Protocole d'essai sur le S26 Ultra et la e-208 |
| [DEMAIN.md](DEMAIN.md) | Ce qui reste après la génération des cartes : scripts, ordre, conditions de l'APK |
| [VERSIONS.md](VERSIONS.md) | Commits, versions, données embarquées |

Les trois chantiers (Application, Maps, Places) sont suivis ensemble dans
[`docs/volt/PROJECT_STATUS.md`](../../PROJECT_STATUS.md) §0.
