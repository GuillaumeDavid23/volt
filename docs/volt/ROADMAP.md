# Feuille de route Volt

✅ fait et vérifié · 🟡 fait, non vérifié en conditions réelles · ⬜ à faire

## Phase 1 : fondations

- ✅ Clone, sous-modules, compilation d'Organic Maps sans modification (googleDebug arm64)
- ✅ Audit des points d'accroche (Android Auto, routage, recherche, réglages)
- ✅ Identité Volt, id `fr.hexoria.volt`
- ✅ APK compilé
- ✅ CI GitHub Actions (`volt-android.yaml`) : tests, lint, APK debug arm64
- ✅ Fork GitHub `GuillaumeDavid23/volt` et push
- ✅ Installation sur le S26 Ultra (APK debug de la CI, commit `33905b18`, 15/12/2026)
- ⬜ Vérification Android Auto (DHU puis voiture)

## Phase 2 : données du véhicule

- ✅ Garde-fou lecture seule, parseur ELM327, PID e-CMP sourcés
- ✅ Simulateur étiqueté « SIM »
- 🟡 Transport Bluetooth SPP, reconnexion, détection de veille
- 🟡 Écran Réglages > Véhicule électrique
- ⬜ Choix et achat de l'adaptateur (OBDLink MX+ ou vLinker MC+ conseillés)
- ⬜ Validation sur la e-208 : SoC, tension, puis PID à source unique (voir `OBD2.md`)
- ⬜ Option 11 kW AC de la voiture à vérifier

## Phase 3 : planification électrique

- ✅ Courbe de charge, modèle énergétique, planificateur (tests unitaires)
- ✅ Pack IRVE compact embarqué (`tools/volt/irve_pack.py`, 44 484 stations, 1,1 Mo), lecture et index testés
- ✅ Mise à jour du pack à la demande depuis l'app (Réglages > Véhicule électrique) : sortie identique au script sur le fichier national complet ; 9 tests fonctionnels réussis sur le S26 Ultra le 15/12/2026 (voir `IRVE_REVIEW_REPORT.md`)
- 🟡 Profil de route côté Java (`nativeGetRouteEnergyProfile` : points, distance, temps, altitude) et projection des bornes
- 🟡 Insertion automatique des arrêts comme points intermédiaires (au calcul d'itinéraire, une fois par destination)
- 🟡 TripEnergyMonitor : apprend la consommation réelle par tronçon entre deux recharges, facteur persistant
- ⬜ Recalcul des arrêts pendant la navigation si la batterie baisse plus vite que prévu

## Phase 4 : interface

- ⬜ Pastille batterie et autonomie sur la carte du téléphone
- ⬜ Panneau de navigation : batterie à l'arrivée, prochain arrêt, durée de recharge
- 🟡 Android Auto : batterie dans les barres d'actions
- ⬜ Android Auto : arrêts de recharge dans le trajet, icônes de bornes sur la carte
- ⬜ Direction visuelle Volt (palette, thème sombre)

## Phase 5 : améliorations

- ⬜ Disponibilité temps réel (IRVE dynamique, indicative)
- ⬜ Météo, tarifs, multi-véhicules

## Notifications

- 🟡 Notification de navigation VoltNav : icône, manœuvre + distance + rue, arrivée / durée / distance restantes, actions voix, ouvrir, arrêter, rafraîchissement limité (compilé et testé en JVM, non essayé sur téléphone)
- 🟡 Live Update Android 16 (puce de barre d'état, Now Bar Samsung) avec barre de progression (non vérifié sur One UI)
- ⬜ Arrêts de recharge sur la barre de progression, alertes batterie (contrat `EvNotificationPolicy` prêt, rien de branché)
- ⬜ Nom « VoltNav » dans l'en-tête (chantier branding Android)
