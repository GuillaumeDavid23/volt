<p align="center">
  <a href="#readme"><img src="docs/branding/assets/voltnav-banner.svg" alt="VoltNav - Built for electric journeys." width="100%"></a>
</p>

<p align="center">
  <a href="https://github.com/GuillaumeDavid23/volt/actions/workflows/volt-android.yaml"><img src="https://img.shields.io/github/actions/workflow/status/GuillaumeDavid23/volt/volt-android.yaml?branch=main&label=CI&logo=githubactions&logoColor=white" alt="État de la CI"></a>
  <a href="https://github.com/GuillaumeDavid23/volt/releases"><img src="https://img.shields.io/github/v/release/GuillaumeDavid23/volt?include_prereleases&label=pre-release&color=00C8FF" alt="Dernière préversion"></a>
  <img src="https://img.shields.io/badge/status-prototype-F59E0B" alt="État : prototype">
  <img src="https://img.shields.io/badge/platform-Android-53D8A1?logo=android&logoColor=white" alt="Plateforme : Android">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-0079A3" alt="Licence : Apache 2.0"></a>
  <a href="https://github.com/organicmaps/organicmaps"><img src="https://img.shields.io/badge/based%20on-Organic%20Maps-006C35" alt="Basé sur Organic Maps"></a>
</p>

<p align="center">
  <a href="README.md">English</a> · <b>Français</b>
</p>

**VoltNav** est une application de navigation libre et hors ligne pour véhicules électriques, sous Android. Elle lit la batterie de la voiture par un adaptateur OBD2 Bluetooth, estime la consommation le long du trajet et prépare les arrêts de recharge, le tout sur le téléphone : pas de compte, pas d'abonnement, pas de serveur.

VoltNav est un fork d'[Organic Maps](https://organicmaps.app). Le moteur de carte, les cartes hors ligne, la recherche et le guidage viennent du projet Organic Maps ; VoltNav y ajoute une couche « véhicule électrique » et touche le moins possible au code d'origine.

> [!WARNING]
> **VoltNav est un prototype.** Rien n'a encore été essayé dans une voiture : la liaison OBD2, le planificateur de recharges et l'affichage Android Auto ne sont vérifiés que par des tests unitaires et la compilation en CI. Ne comptez pas sur l'application pour atteindre une borne. Premier véhicule visé : Peugeot e-208 de 2020.

## Sommaire

- [Aperçu](#aperçu)
- [Fonctionnalités](#fonctionnalités)
- [Feuille de route](#feuille-de-route)
- [Téléchargement et installation](#téléchargement-et-installation)
- [Compiler](#compiler)
- [Architecture](#architecture)
- [Contribuer](#contribuer)
- [Sources de données](#sources-de-données)
- [Crédits et licences](#crédits-et-licences)

## Aperçu

> [!NOTE]
> Ce sont des **maquettes**, pas des captures d'écran. Elles fixent la direction visuelle de l'application ([docs/design](https://github.com/GuillaumeDavid23/volt/pull/2), en revue) et ont été produites avec un outil de génération d'images. L'application actuelle ne ressemble pas encore à cela.

<p align="center">
  <img src="docs/branding/previews/mockup-navigation-dark.jpg" width="300" alt="Maquette : navigation de nuit avec batterie à l'arrivée">
  &nbsp;&nbsp;
  <img src="docs/branding/previews/mockup-vehicle-customization.jpg" width="300" alt="Maquette : personnalisation du marqueur du véhicule">
</p>
<p align="center"><sub>Maquette : navigation de nuit · Maquette : apparence de navigation</sub></p>

## Fonctionnalités

<!-- Mainteneurs : les PR #1, #2 et #4 sont fusionnées. Passer une ligne 🧪 en ✅ seulement une fois validée, remplacer les maquettes par de vraies captures et mettre README.md à jour de la même façon. -->

Légende : ✅ repris sans modification d'Organic Maps, couvert par des tests unitaires, ou validé sur téléphone quand c'est précisé · 🧪 implémenté, **pas encore validé sur téléphone, jamais essayé dans une voiture ni avec un vrai adaptateur** · 🔍 en revue (pull request ouverte, non fusionnée)

### Hérité d'Organic Maps

| | Fonctionnalité |
|---|---|
| ✅ | Cartes hors ligne issues d'OpenStreetMap, recherche hors ligne |
| ✅ | Guidage voiture étape par étape avec instructions vocales |
| ✅ | Ni publicité, ni pistage, ni compte |
| 🧪 | Android Auto : l'implémentation d'Organic Maps, avec deux petits points d'accroche VoltNav ; pas encore lancée avec la version VoltNav |

Une version de débogage de VoltNav (CI, commit `33905b18`) tourne sur le téléphone du mainteneur (Samsung Galaxy S26 Ultra), où la mise à jour du pack de bornes depuis l'application a réussi 9 tests fonctionnels. Les autres fonctionnalités électriques et la nouvelle interface restent à valider séparément sur le téléphone, puis dans la voiture.

### Couche véhicule électrique (VoltNav)

| | Fonctionnalité | Remarques |
|---|---|---|
| ✅ | Garde-fou OBD2 en lecture seule | Seuls les services de lecture (`01`, `09`, `22`) et les commandes `AT` locales peuvent partir ; tout le reste est refusé avant l'envoi. Testé unitairement. |
| ✅ | Simulateur de batterie | Pour essayer l'application sans voiture. Les valeurs simulées portent toujours la mention `SIM`. |
| ✅ | Pack de bornes hors ligne | 44 484 stations françaises du jeu de données ouvert IRVE (extraction du 15/12/2026), embarquées dans l'APK. La disponibilité des bornes **n'est pas connue**. |
| 🧪 | Batterie lue en OBD2 Bluetooth | État de charge et tension pour la Peugeot e-208 (2020), avec reconnexion et détection de veille. Jamais essayé avec un vrai adaptateur. |
| 🧪 | Planificateur d'arrêts de recharge | Minimise la durée totale du trajet le long de l'itinéraire avec la courbe de charge du véhicule. Testé unitairement ; branché sur le calcul d'itinéraire voiture mais jamais essayé sur un vrai trajet. |
| 🧪 | Arrêts de recharge automatiques | Quand un itinéraire voiture part de votre position avec une lecture batterie récente, les arrêts sont ajoutés comme étapes, une fois par destination. Vos propres étapes ne sont jamais modifiées. |
| 🧪 | Apprentissage de la consommation | Compare l'énergie mesurée et prévue pendant la navigation et ajuste un facteur de correction. N'apprend que sur des mesures, jamais sur des données simulées. |
| 🧪 | Batterie dans Android Auto | Batterie actuelle et estimée à l'arrivée dans la barre d'actions. Pas encore lancé sur la Desktop Head Unit ni dans une voiture. |
| ✅ | Mise à jour du pack de bornes depuis l'application | *Réglages › Véhicule électrique*, en Wi‑Fi. Sortie identique au script de génération sur le fichier national complet ; 9 tests fonctionnels réussis sur un Samsung Galaxy S26 Ultra ([rapport](docs/volt/IRVE_REVIEW_REPORT.md)). Cela valide la mise à jour des bornes seulement, pas la planification énergétique sur un vrai trajet. |
| 🧪 | Refonte visuelle VoltNav | Marqueur véhicule 3D, palette de nuit, panneaux de navigation ([#2](https://github.com/GuillaumeDavid23/volt/pull/2), [notes de conception](docs/design/README.md)). Démarrage confirmé sur un Samsung Galaxy S26 Ultra ; le reste n'est pas testé |
| 🧪 | Notification de navigation | Manœuvre, heure d'arrivée, actions Ouvrir / Voix / Arrêter, demande de Live Update Android 16 ([#4](https://github.com/GuillaumeDavid23/volt/pull/4), [notes](docs/volt/NOTIFICATIONS.md)) |

Une donnée de plus de 2 minutes s'affiche avec un `?` et les estimations qui en dépendent disparaissent. VoltNav ne présente jamais une donnée simulée, périmée ou estimée comme une mesure.

## Feuille de route

L'état détaillé se trouve dans [docs/volt/ROADMAP.md](docs/volt/ROADMAP.md). En résumé :

- [x] Fork, module VoltNav, CI et APK de débogage
- [x] Pile OBD2 en lecture seule, paramètres e-208 sourcés, simulateur
- [x] Modèle énergétique, courbe de charge, planificateur d'arrêts, pack de bornes hors ligne
- [x] Première installation d'une version de débogage sur téléphone (Samsung Galaxy S26 Ultra)
- [x] Mise à jour du pack de bornes depuis l'application, validée sur le téléphone
- [ ] Validation des fonctionnalités électriques et de la nouvelle interface sur le téléphone, puis dans la voiture (adaptateur OBD2 à choisir : OBDLink MX+ ou vLinker MC+)
- [ ] Validation des paramètres e-208 sur le véhicule réel
- [ ] Validation Android Auto sur la Desktop Head Unit, puis dans la voiture
- [ ] Batterie et autonomie sur la carte du téléphone, batterie à l'arrivée et prochain arrêt dans le panneau de navigation
- [ ] Arrêts de recharge et icônes de bornes dans Android Auto
- [ ] Recalcul des arrêts en navigation si la batterie baisse plus vite que prévu
- [ ] Disponibilité en temps réel indicative (IRVE dynamique), toujours affichée avec son âge
- [ ] Météo, tarifs, plusieurs véhicules

## Téléchargement et installation

> [!CAUTION]
> Seules des versions de débogage existent. Elles sont signées avec une clé de débogage et ne sont sur aucun magasin d'applications. Pour l'instant, une version n'a été installée que sur un téléphone (Samsung Galaxy S26 Ultra), où seule la mise à jour du pack de bornes a été validée.

- **APK de préversion** (arm64) : [Releases](https://github.com/GuillaumeDavid23/volt/releases). Les notes de version indiquent le commit d'origine et l'empreinte SHA-256 de l'APK.
- **Dernière compilation CI** : l'artefact `volt-google-debug-arm64` du [workflow Volt Android](https://github.com/GuillaumeDavid23/volt/actions/workflows/volt-android.yaml) (connexion GitHub nécessaire, conservé 30 jours).

Ces versions servent uniquement aux essais : voir la note sur les serveurs de cartes dans [Sources de données](#sources-de-données) avant de diffuser un APK publiquement.

L'application s'installe à côté d'Organic Maps (identifiant `fr.hexoria.volt.debug`) et s'appelle « VoltNav Debug » sur l'écran d'accueil, avec l'icône VoltNav. La version minimale d'Android est celle d'Organic Maps (API 21).

## Compiler

Prérequis : JDK 21, SDK Android, NDK 29.0.14206865, CMake 3.31.6, Python 3.11+. Détails et dépannage : [docs/volt/BUILD.md](docs/volt/BUILD.md).

```bash
git clone https://github.com/GuillaumeDavid23/volt.git && cd volt
git submodule update --init --recursive

cd android
./gradlew assembleGoogleDebug -Parm64          # APK de débogage
./gradlew :libs:ev:testDebugUnitTest \
          :libs:ev:ktlintCheck :libs:ev:detektCheck \
          :app:ktlintCheck :app:detektCheck     # vérifications VoltNav (comme la CI)
```

La logique VoltNav de `android/libs/ev` est en Kotlin pur : ses tests tournent sur la JVM, sans NDK.

## Architecture

```mermaid
flowchart LR
  OBD["Adaptateur OBD2<br/>(Bluetooth SPP)"] --> Guard["Garde-fou lecture seule<br/>Elm327.isAllowed"]
  Guard --> Provider["Fournisseur de données véhicule"]
  Sim["Simulateur (SIM)"] --> Provider
  Provider --> State["VoltVehicle<br/>état partagé"]
  IRVE["Pack IRVE hors ligne"] --> Planner
  Route["Routeur Organic Maps<br/>(cœur C++)"] --> Corridor["Corridor de route<br/>et profil énergétique"]
  Corridor --> Planner["Planificateur d'arrêts"]
  State --> Planner
  Planner --> Stops["Étapes"] --> Route
  State --> UI["Interface téléphone et Android Auto"]
```

| Emplacement | Rôle |
|---|---|
| `android/libs/ev/` | Logique VoltNav en Kotlin pur (OBD2, modèle énergétique, planificateur, bornes), tests JVM |
| `android/app/src/main/java/fr/hexoria/volt/` | Intégration Android : Bluetooth, écran de réglages, accroches au routage |
| `docs/volt/` | Documentation technique VoltNav |
| `docs/branding/` | Charte graphique, sources du logo et de la bannière |
| tout le reste | Organic Maps, gardé au plus près d'upstream |

Les fichiers upstream modifiés par VoltNav sont de petits points d'accroche, listés dans [docs/volt/ARCHITECTURE.md](docs/volt/ARCHITECTURE.md). La branche `master` suit Organic Maps ; `main` porte VoltNav et fusionne régulièrement upstream.

## Contribuer

Les contributions sont bienvenues, en particulier les journaux OBD2 de vrais véhicules et les comptes rendus d'essai. Lisez d'abord [CONTRIBUTING.md](CONTRIBUTING.md) : modèle de branches, règles de sécurité OBD2 et façon de rendre compte de ce qui a réellement été testé.

Deux règles priment :

1. **L'OBD2 reste en lecture seule.** Jamais de service d'écriture, d'actionneur, de routine, de session ou de réinitialisation. Chaque nouveau paramètre doit avoir une source citée dans [docs/volt/OBD2.md](docs/volt/OBD2.md).
2. **Être honnête sur l'état.** Une fonctionnalité ne « marche » qu'après un essai là où elle tourne (téléphone, voiture, Android Auto).

Les erreurs de carte se corrigent sur [OpenStreetMap](https://www.openstreetmap.org/fixthemap). Les bogues du moteur de carte hérité qui existent aussi dans Organic Maps se signalent de préférence [chez Organic Maps](https://github.com/organicmaps/organicmaps/issues).

## Sources de données

| Donnée | Source | Licence |
|---|---|---|
| Cartes | © [contributeurs OpenStreetMap](https://www.openstreetmap.org/copyright), compilées et hébergées par Organic Maps | [ODbL 1.0](https://opendatacommons.org/licenses/odbl/) · voir [DATA_LICENSE.txt](DATA_LICENSE.txt) |
| Bornes de recharge | [Fichier consolidé IRVE](https://transport.data.gouv.fr/datasets/fichier-consolide-des-bornes-de-recharge-pour-vehicules-electriques), transport.data.gouv.fr | [Licence Ouverte 2.0 (Etalab)](https://www.data.gouv.fr/pages/legal/licences/etalab-2-0) |
| Relief, Wikipédia et autres données | Voir [DATA_LICENSE.txt](DATA_LICENSE.txt) | Diverses |
| Paramètres OBD2 (e-208) | Recherches communautaires publiques, chaque source citée dans [docs/volt/OBD2.md](docs/volt/OBD2.md) | — |

> [!IMPORTANT]
> Les fichiers de carte sont aujourd'hui téléchargés depuis les serveurs d'Organic Maps, comme dans l'application d'origine. **Ce point doit être réglé avant toute diffusion publique de VoltNav** : soit un accord avec Organic Maps (qui demande à être contacté à `legal@organicmaps.app` avant toute utilisation de ses serveurs par un autre produit), soit des serveurs de cartes propres à VoltNav.

L'application affiche la source, la licence et la date des données de bornes dans *Réglages › Véhicule électrique*, à côté des mentions OpenStreetMap et Organic Maps. Couverture : France (et quelques stations belges) ; disponibilité inconnue.

## Crédits et licences

<img src="docs/branding/assets/voltnav-mark.svg" width="56" align="right" alt="Symbole VoltNav">

VoltNav repose sur le **[projet Organic Maps](https://organicmaps.app)** et n'existerait pas sans le travail de ses contributeurs et de la communauté OpenStreetMap. Si les cartes vous plaisent, pensez à [soutenir Organic Maps](https://organicmaps.app/donate/).

- Code source : [licence Apache 2.0](LICENSE). Les mentions de droits d'Organic Maps et des auteurs précédents sont conservées dans [NOTICE](NOTICE), [data/copyright.html](data/copyright.html) et [.reuse/dep5](.reuse/dep5). Les bibliothèques tierces de `3party/` gardent leurs propres licences ([LICENSES/](LICENSES)).
- Cartes et autres données binaires : voir [DATA_LICENSE.txt](DATA_LICENSE.txt).
- Logo et bannière VoltNav : création originale pour ce projet, voir [docs/branding](docs/branding/BRAND_GUIDELINES.md). Le logotype est dessiné à partir d'Inter Display (SIL Open Font License 1.1).
- Contributeurs : [CONTRIBUTORS](CONTRIBUTORS) (Organic Maps) et l'[historique des commits](https://github.com/GuillaumeDavid23/volt/commits/main).

VoltNav est un projet indépendant, ni affilié ni soutenu par Organic Maps, OpenStreetMap, Stellantis, Peugeot ou Google. Android et Android Auto sont des marques de Google LLC.
