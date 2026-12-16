# Alpha consolidée du 17/12/2026 (APK de test unifié)

> Build de test **debug**, privé, non publié. Construit depuis `main` après fusion des PR validées (autorisation de Guillaume du 16/12, 9h15) ; `main` d'avant reste au tag `v0.1.0-alpha.1` (`3dff4b98`). Rien n'y est validé sur téléphone, dans Android Auto ni sur la voiture tant que les essais du 17/12 ne l'ont pas montré.

## Identité de l'APK

| Élément | Valeur |
|---|---|
| Branche | `main` (fusion de `claude/project-thread-cy78aw`) |
| Commit | commit de `main` qui a produit l'APK, affiché dans Réglages › À propos à côté de la version et dans le nom du fichier |
| Version | `AAAA.MM.JJ-N` / versionCode `AAMMJJNN` (nombre de commits du jour plafonné à 99) |
| Fichier | `VoltNav-<versionCode>-google-debug-<commit>.apk` (arm64-v8a) |
| SHA-256, run CI | dans le message de livraison (valeurs calculées sur l'artefact téléchargé, pas recopiées à la main dans ce dépôt pour ne pas créer un commit de plus) |
| CI | tests ev, ktlint, detekt, APK, vérification des permissions, tests Robolectric app et Android Auto, sur le commit exact |
| Identifiant d'application | `fr.hexoria.volt.debug` (inchangé depuis v0.1.0-alpha.1) |
| Signature | clé debug du dépôt (`android/app/debug.keystore`, SHA-256 du certificat `96:D6:28:81:…:59:F4`), la même que v0.1.0-alpha.1 |

PR incluses : #8 (UI 2.0), #6 (voix, `9036339e`), #7 (Android Auto), #9 (OBD2), #10 (alertes de conduite), #12 (Car App Library rc01, minSdk 23). Têtes exactes : `../INTEGRATION_17DEC.md`.

## Activé, désactivé, isolé

| Fonction | Par défaut |
|---|---|
| Interface 2.0, réglages en catégories, splash | Actif |
| Voix naturelle VoltNav Voice | **Éteinte** (interrupteur dans Réglages › Voix) ; voix système comme avant |
| OBD2 | **Éteint** tant qu'aucun boîtier n'est choisi ; la mesure ne va à la navigation qu'après approbation dans le Laboratoire OBD2 |
| Données batterie d'Android Auto | Diagnostic seulement (Aide), jamais dans les calculs |
| Simulateur OBD2 | Éteint ; valeurs marquées SIM quand il est actif |
| Saisie manuelle du niveau | Sur demande ; marquée ✎, jamais annoncée par la voix |
| Estimation continue du niveau (#9, `SocEstimator`) | Active seulement après un relevé fiable (OBD2 approuvé, saisie, simulateur) ; marquée ≈ et ESTIMÉE, confiance qui baisse avec le temps, **expérimentale** |
| Alertes de conduite (#10) | **Éteintes** (Réglages › Notifications › Alertes de conduite) |
| Car App Library 1.8.0-rc01 (#12) | Active : correctif de sécurité, minSdk 23 (Android 6+) |

## Mise à jour sans perte de données

1. Avant : Réglages › Confidentialité › « Sauvegarde des signets et des parcours » (ou exporter les listes en KMZ).
2. Installer le nouvel APK **par-dessus** l'actuel (King Installer, gestionnaire de fichiers ou `adb install -r`). Ne pas désinstaller : désinstaller efface cartes, favoris et réglages.
3. Même identifiant d'application, même signature, versionCode plus grand que celui de v0.1.0-alpha.1 (`26121569`) : Android accepte la mise à jour et garde les données.
4. Les nouveaux réglages (boîtier BLE, profil, approbation OBD2, saisie manuelle, voix) n'existent pas encore sur le téléphone : valeurs par défaut, rien n'est migré ni effacé. Un boîtier Bluetooth classique enregistré avant reste en mode classique.

## Retour à la version précédente

- **Avec un PC (garde les données)** : `adb install -r -d VoltNav-26121569-google-debug.apk` (APK de v0.1.0-alpha.1, page Releases). `-d` autorise le retour arrière car l'app est debug. Les réglages ajoutés par l'alpha consolidée restent dans les préférences mais l'ancienne version les ignore.
- **Sans PC** : Android refuse d'installer un versionCode plus petit par-dessus. Il faut désinstaller puis installer l'ancien APK : **cartes, favoris et réglages sont perdus** (restaurer les favoris depuis la sauvegarde de l'étape 1, retélécharger les cartes).

## Checklists

- Téléphone, Android Auto et trajet combiné : `../ROAD_TEST_17DEC.md`.
- OBD2 à l'arrêt, pas à pas : `../OBD2_FIRST_TEST.md`.

## Limitations et anomalies connues

Backlog des contre-expertises (non bloquant pour l'alpha) :
- Interface (#8) : espacement « Aucune donnée » / « Aucune » sur l'écran Véhicule électrique ; textes anglais résiduels sur certaines captures françaises (fixtures ou ressources, à vérifier) ; texte secondaire coupé sur la recherche sans résultat ; écran Alertes de conduite pas encore à l'habillage 2.0 ; paysage qui centre au lieu d'exploiter la largeur.
- Voix (#6) : identifiants uniques pour les annonces système au lieu du texte ; priorité des manœuvres voix expérimentale éteinte ; chevauchements audio malgré la temporisation de 200 ms à vérifier physiquement. File complète seulement avec la voix expérimentale allumée ; éteinte, guidage Organic Maps inchangé.
- Android Auto (#7) : distance native jusqu'aux étapes de recharge, recherche IRVE commune avec le téléphone, affichage des alertes de conduite dans la voiture.

- Rien n'a été vu sur téléphone, dans Android Auto ou sur la voiture avec cet APK.
- Captures de l'interface faites par Robolectric : elles ne montrent pas le rendu réel de la carte (OpenGL/Vulkan).
- Liaison BLE avec le Vgate jamais essayée ; UUID connus par un seul témoignage, repli générique prévu.
- Profils e-208 51 kWh et Kona 2e génération : supposés (aucune source), affichés dans le laboratoire uniquement.
- Voix naturelle × Android Auto : double annonce ou focus audio non vérifiés.
- Après sa sortie du laboratoire OBD2, le retour arrière mène à l'écran Véhicule électrique.
- Textes Android Auto « car_used_on_the_phone_screen », demande de localisation et erreur de stockage : nomment encore Organic Maps.
- Cartes téléchargées depuis les serveurs Organic Maps ; liens d'aide encore Organic Maps.
