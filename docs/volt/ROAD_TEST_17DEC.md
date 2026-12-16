# Campagne d'essais du 17/12/2026 : APK unifié

Un seul APK pour toute la journée : UI 2.0 (#8), voix (#6), Android Auto (#7) et OBD2 (#9) réunis. Pas de réinstallation entre les essais.

Téléphone : Samsung Galaxy S26 Ultra. Voiture : Peugeot e-208 (2020), Android Auto filaire. Boîtier : Vgate iCar Pro BLE 4.0.

Règles :
- Cocher seulement ce qui a été vu. Noter l'heure de chaque anomalie, faire une capture **à l'arrêt**.
- Aucune manipulation du téléphone en roulant : tout se règle à l'arrêt ou par un passager.
- Une valeur simulée (SIM), saisie (✎) ou périmée (?) n'est jamais une mesure. Si l'app en présente une comme mesurée, c'est un défaut à noter.

## 0. Identifier l'APK (à la maison)

- [ ] Fichier `VoltNav-<versionCode>-google-debug-<commit>.apk`, artefact CI `volt-google-debug-arm64-<commit>`.
- [ ] Installer par-dessus la version actuelle (King Installer ou fichier APK) : réglages et cartes conservés.
- [ ] Réglages › À propos : noter la ligne « Version … · <commit> ». Elle doit correspondre au nom du fichier. C'est cette ligne qu'on cite dans chaque retour d'anomalie.
- [ ] Carte du secteur téléchargée (pas de réseau garanti en route).

## 1. Démarrage et interface (à l'arrêt, 10 min)

- [ ] Démarrage à froid (app fermée depuis la liste des apps récentes) : splash VoltNav, pas de logo Organic Maps, pas de plantage.
- [ ] Démarrage à chaud (retour à l'app après l'écran d'accueil) : pas de splash qui reste bloqué.
- [ ] Réglages : 10 catégories, chacune s'ouvre. Pivoter le téléphone dans un sous-écran : on reste dans ce sous-écran.
- [ ] Réglages › **Voix** : contient « Voix de navigation » (VoltNav Voice) **et** les réglages de voix existants. Pas de deuxième entrée voix ailleurs.
- [ ] Réglages › **Connectivité › Adaptateur OBD2** : carte « Laboratoire OBD2 » en haut, bouton « Ouvrir le laboratoire OBD2 ».
- [ ] Réglages › **Véhicule électrique** : grand pourcentage, ligne de provenance dessous, bouton « Saisir le niveau affiché au tableau de bord ».
- [ ] Mode sombre puis clair (Réglages › Affichage) : écrans lisibles dans les deux.
- [ ] Recherche « borne » : résultats, fiche d'une borne avec encart IRVE ; disponibilité affichée comme **inconnue**.

## 2. OBD2 à l'arrêt (20 à 30 min, voiture garée sur P)

Procédure détaillée, pas à pas, avec les relevés à renvoyer : `OBD2_FIRST_TEST.md`. Résumé :

- [ ] Simulateur d'abord (Laboratoire OBD2 › Boîtier et voiture simulés) : valeurs marquées SIM, scénario « veille » puis « allumée ». **Désactiver le simulateur.**
- [ ] Voiture en READY, Vgate branché, **pas d'appairage Android** : recherche depuis le laboratoire, le Vgate apparaît, connexion en 5 à 20 s.
- [ ] Profil « Peugeot e-208 50 kWh (2019-2023) ». Noter SoC lu et SoC du tableau de bord.
- [ ] Écart ≤ 1 point : « Utiliser ce niveau de batterie pour la navigation ». Sinon ne pas approuver.
- [ ] Écran Véhicule électrique : source « OBD2 », âge en secondes, couleur normale (pas orange).
- [ ] Voiture hors READY 1 min : état « véhicule en veille », dernière valeur avec son âge. Retour READY : relecture en moins de 30 s.
- [ ] Bluetooth du téléphone coupé 10 s puis rallumé : reconnexion seule en moins de 60 s.
- [ ] Saisie manuelle : retirer l'approbation, « Saisir le niveau », valeur affichée « ✎ NN % » en orange. Puis réapprouver.
- [ ] Exporter le journal et le CSV horodaté.
- [ ] Aucune alerte au tableau de bord pendant tout l'essai (sinon : débrancher, noter, exporter).

## 3. Voix (à l'arrêt puis sur un trajet court)

L'interrupteur « Voix naturelle » est **éteint par défaut** : premier trajet avec la voix système, second avec la voix naturelle si un moteur est installé.

- [ ] Réglages › Voix › Voix de navigation : « Installer » ouvre F-Droid ; au retour, le moteur installé est détecté (ou un message dit qu'il n'a pas de voix française hors ligne).
- [ ] Laboratoire vocal : une phrase de test se lit.
- [ ] Trajet 1 (voix système) : annonces audibles, bouton Voix de la notification coupe et rétablit.
- [ ] Trajet 2 (voix naturelle activée) : annonces audibles, pas de double annonce (voix système + voix naturelle), la musique baisse puis remonte.
- [ ] Noter tout chiffre de batterie annoncé et la source affichée au même moment (OBD2, ✎, SIM).

## 4. Android Auto (voiture)

Installation : voir `ANDROID_AUTO.md` (King Installer actuellement).

- [ ] VoltNav dans le lanceur Android Auto, icône VoltNav.
- [ ] Catégorie « Bornes de recharge » à la place du carburant.
- [ ] Recherche d'une destination et guidage depuis l'écran de la voiture.
- [ ] Bandeau de manœuvre marine, bouton Démarrer bleu, texte VE près de l'heure d'arrivée. Noter ce texte et la valeur au tableau de bord.
- [ ] Carte stable à l'arrêt (feu rouge) : elle ne tourne pas sur elle-même.
- [ ] Aide › « Données fournies par la voiture » : noter ce qui s'affiche (ces données ne servent pas aux calculs).
- [ ] Débrancher puis rebrancher le câble en guidage : pas de plantage, la navigation reprend.

## 5. Tout ensemble (trajet de 10 à 20 km)

C'est le cas qui n'a jamais été vu : OBD2 connecté et approuvé, Android Auto branché, voix naturelle activée, guidage lancé.

- [ ] Départ : % OBD2 sur le téléphone, % dans Android Auto et % du tableau de bord. Noter les trois.
- [ ] Pendant le trajet : la liaison OBD2 tient (état dans l'écran Véhicule électrique, vérifié à un arrêt).
- [ ] Téléphone écran éteint en poche pendant le guidage : au premier arrêt, l'OBD2 a continué (âge de la dernière valeur en secondes, pas en minutes).
- [ ] Arrivée : % estimé par VoltNav au départ, % réel à l'arrivée.
- [ ] Après l'arrivée, fin de navigation et app en arrière-plan : l'OBD2 se met en pause (journal : « paused »).

## Relevés à renvoyer

| Élément | Valeur |
|---|---|
| Ligne « Version · commit » de À propos | |
| Splash froid / chaud OK | / |
| OBD2 : tableau des relevés de `OBD2_FIRST_TEST.md` | joint |
| Voix : moteur testé, double annonce oui/non | |
| Android Auto : texte VE affiché, carte stable à l'arrêt | / |
| Trajet combiné : % départ (OBD2 / AA / tableau de bord) | / / |
| Trajet combiné : % estimé à l'arrivée / % réel | / |
| Plantages (heure, écran) | |
| Journal OBD2 et CSV | joints |

Après l'essai, `ROADMAP.md` et les rapports de chaque PR sont mis à jour avec ce qui a été vu, et seulement cela.
