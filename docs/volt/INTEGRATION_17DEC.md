# APK de test unifié du 17/12/2026

Branche d'intégration `claude/project-thread-cy78aw` : `main` (`3dff4b98`, tag `v0.1.0-alpha.1`) + les PR validées pour l'alpha privée. Refaite à chaque push d'une PR jusqu'au GO. Sur autorisation de Guillaume (16/12, 9h15), elle est fusionnée dans `main` par une PR unique, après CI verte de chaque PR et de la version consolidée : les conflits entre PR ne se résolvent qu'une fois, et `main` reçoit exactement le commit testé. L'APK sort de la CI `volt-android` (artifact `volt-google-debug-arm64-<commit>`).

Hors alpha, non intégrées : #11 (Traffic Engine, NO GO pour les fermetures de routes) et #13 (Routing Engine 2.0, brouillon). Expérimentales, à évaluer après les essais.

## Ce qui est intégré

| PR | Branche | Commit intégré | Contenu |
|---|---|---|---|
| #8 UI 2.0 (lots 1 et 2) | `claude/project-thread-h9b4u4` | `e35ea994` | Lot 1 + lot 2 (favoris en cartes, recherche, encart bornes IRVE des fiches, batterie dans la préparation d'itinéraire, cartes hors ligne, états vides), cap avec hystérésis. Thème global, réglages en 10 catégories, écrans Véhicule / Adaptateur OBD2 / Recharge / À propos, splash, HeadingPolicy |
| #6 Voix | `claude/project-thread-tj67lt` | `9036339e` (code `6c990800`) | Écran « Voix de navigation » (installation du moteur via F-Droid puis détection au retour), Laboratoire vocal, hook `TtsPlayer.Delegate`, file d'annonces commune (`VoltNavVoice.announce`). Voix expérimentale **éteinte par défaut** : le guidage garde alors le chemin Organic Maps inchangé |
| #7 Android Auto | `claude/project-thread-8pigaj` | `0ee0c07c` | Texte VE près de l'heure d'arrivée, catégorie bornes, couleurs VoltNav, diagnostic « Données fournies par la voiture » |
| #9 OBD2 | `claude/project-thread-4wz4z6` | `7759f752` (code `20910f3c`) | Transport BLE (Vgate iCar Pro), profils e-208 / Kona avec niveaux de confiance, Laboratoire OBD2, simulateur, journal exportable, relevés CSV horodatés, saisie manuelle du SoC (périmée après 30 min), approbation du conducteur avant tout usage OBD2 par la navigation, reconnexion au retour du Bluetooth, instantané commun `VoltVehicle.snapshot()`, estimation continue du niveau (≈, expérimentale) |
| #10 Alertes de conduite | `claude/project-thread-r8zzzo` | `391991a5` (code `538f4cc5`) | Alertes batterie, recharge, arrivée : **désactivées par défaut**, entrée dans Réglages › Notifications ; parole par la file de #6, batterie lue par l'instantané de #9 |
| #12 Car App Library 1.8.0-rc01, minSdk 23 | `claude/car-app-security-minsdk23` | `53cb911a` | Correctif de sécurité de la bibliothèque Android Auto ; Android 5 et 5.1 ne sont plus pris en charge (aucun effet sur le S26 Ultra). Principe validé par Guillaume le 16/12, CI de la PR verte |

Ordre de fusion : #8, puis #6, #7, #9, #10, #12 (l'UI sert de référence commune). Rapports par chantier et SHA audités : `GLOBAL_REVIEW_REPORT.md` partie B.

## Résolution des conflits

- **Voix** : l'entrée « Voix de navigation » (`volt_nav_voice`) est dans la catégorie **Voix** de l'UI 2.0 (`volt_cat_voice`), au-dessus des réglages de voix existants ; son ouverture passe par `VoltSettings.bind`. Plus d'entrées Volt en vrac en haut des réglages.
- **OBD2** : le Laboratoire OBD2 s'ouvre depuis **Réglages › Connectivité › Adaptateur OBD2** (carte « Laboratoire OBD2 » en tête d'écran). Le bouton que #9 ajoutait à l'ancien écran Véhicule n'existe plus. Le message « aucun appareil appairé » renvoie les boîtiers BLE (Vgate) vers la recherche du laboratoire, car ils ne s'appairent pas dans Android.
- **Écran Véhicule électrique (#8) avec les données de #9** : la ligne sous le pourcentage reprend le texte commun du laboratoire (`VoltBatteryUi.provenanceLines` : source, âge, usage par la navigation, attente d'approbation), en orange dès que la valeur n'est pas mesurée (simulée ou saisie). Bouton « Saisir le niveau du tableau de bord ». L'état de liaison vient de la source OBD2 seule, pas du combinateur. Source « saisie manuelle » ajoutée.
- **`VoltSetup.start`** : version de #9 (BLE, profils, pause en arrière-plan) + installation du filtre de cap de #8.
- **Manifeste** : `VoltAboutActivity` (#8) et `ObdLabActivity` (#9) toutes les deux déclarées.
- **Docs** : `ARCHITECTURE.md`, `ROADMAP.md`, `DECISIONS.md` gardent les lignes de toutes les PR.

## Ce qui n'est pas testé

Rien de ce qui suit n'a été vu sur téléphone, en voiture ni dans Android Auto. La CI vérifie compilation, tests JVM/Robolectric, ktlint et detekt.

- Parcours des réglages 2.0 avec la nouvelle entrée Voix et la carte Laboratoire OBD2 (aucune capture de l'écran Adaptateur OBD2 après intégration).
- Connexion BLE au Vgate iCar Pro, reconnexion, veille de la voiture, export du journal.
- Profils e-208 et Kona : aucun PID validé sur voiture ; la navigation n'utilise le SoC OBD2 qu'après approbation du conducteur dans le laboratoire (ou profil `VEHICLE_VALIDATED`, aucun aujourd'hui).
- Voix neuronale en navigation (interrupteur éteint par défaut) et cohabitation avec la voix système.
- Android Auto avec OBD2 actif et voix activée en même temps.
- Retour arrière depuis le laboratoire OBD2 : le parent déclaré est l'écran Véhicule électrique, pas Adaptateur OBD2.

## Limites connues de l'intégration

- `volt_obd_lab_open` (libellé du bouton de #9) n'est plus utilisé dans l'intégration ; il reste dans #9.
- Les données de batterie fournies par Android Auto (#7) restent un diagnostic, hors calculs (source `CAR_HOST` exclue).
