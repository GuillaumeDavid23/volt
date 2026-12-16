# Correctif de conformité radars de l'Alpha 1

Rédigé le 16/12/2026. Guillaume a choisi « Corriger l'alpha maintenant ». Branche `claude/radars-alpha-1`, partie de `release/alpha-1` (ad48bc9f, APK livré le 17/12). Rien ne va dans `main`. Le tag de l'Alpha 1 reste sur ad48bc9f.

## Ce que l'Alpha 1 faisait (vérifié dans le code, pas sur téléphone)

| Comportement hérité d'Organic Maps | Réglage | Problème |
|---|---|---|
| Icône du radar à son emplacement exact sur la carte de conduite (style véhicule, zoom 13+) | Toujours | Emplacement exact : interdit en France (décret 2012-3, R413-15) et en Allemagne (StVO §23) |
| Marque du prochain radar sur l'itinéraire, avec sa limite, dans les 2 km | Mode « Auto » par défaut | Idem |
| Bip puis voix « radar » à l'approche si l'on roule trop vite (Auto), ou à chaque radar (Toujours) | Auto / Toujours | Idem |
| Panneau de vitesse forcé en alerte à l'approche d'un radar si l'on roule trop vite | Même en « Jamais » | Trahit la présence du radar |

Tout cela vaut aussi dans Android Auto (même moteur, même style de carte). La liste France/Allemagne « partiellement interdites » d'Organic Maps n'est utilisée nulle part.

## Correctif

1. `VoltSetup.disableCoreCameraWarnings` force le mode radars à « Jamais » à chaque démarrage et le remet aussitôt si l'ancien réglage change. `VoiceInstructionsSettingsFragment` masque ce réglage.

   Initialisation : ce réglage passe par le moteur natif, qui n'existe qu'après le splash (`initOrganicMaps`). Il est donc appliqué par `VoltAppStart.onCoreReady`, appelé une fois les cartes prêtes (`MapsReadiness`), jamais dans `Application.onCreate`. Une première version l'appelait depuis `VoltSetup.start`, dans `Application.onCreate` : le moteur s'arrêtait sur `CHECK(p)` (`checked_ptr.cpp`) et l'appli se fermait à chaque démarrage, comme l'Alpha 2 (bc0ad2c6, PR #39). `MwmApplication` n'appelle plus que `VoltAppStart.beforeCore` (aucun appel natif) et `VoltAppStart.onCoreReady`. Le test `VoltAppStartTest` exécute `beforeCore` sans la bibliothèque native : il échoue sur tout appel natif (il échouait avant le correctif 36a8c1bb). Les radars restent coupés avant tout calcul d'itinéraire, puisque le routage attend lui aussi le moteur.
2. `RoutingJni.cpp` : l'alerte « vitesse radar » du panneau ne remonte que si le mode radars n'est pas « Jamais ».
3. Style véhicule : règle `highway=speed_camera` retirée d'`Icons.mapcss` et de `priorities_4_overlays.prio.txt`. Les styles sont régénérés dans un commit séparé, et `visibility.txt` marque désormais ce type invisible.

Le correctif s'applique dans tous les pays : la réglementation des autres pays n'est pas vérifiée. L'alerte ordinaire de dépassement de la limite de la route reste. Les zones de danger conformes arrivent avec l'Alpha 2 (PR #27).

## État

| Niveau | État |
|---|---|
| Compilé (app, ktlint, detekt), test de démarrage `VoltAppStartTest` | Oui, en cloud |
| Code natif et APK | Par la CI (déclenchée à la main sur cette branche) |
| Démarrage réel sur émulateur | À faire (PC de Guillaume) |
| Essayé sur téléphone ou Android Auto | **Non** |

À vérifier sur téléphone : aucune icône radar sur la carte en navigation près d'un radar connu, ni bip, ni voix « radar », ni panneau de vitesse rouge sans dépassement de la limite de la route ; le réglage « Radars » n'apparaît plus dans les réglages de la voix.
