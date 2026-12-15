# Feuille de route Volt

✅ fait et vérifié · 🟡 fait, non vérifié en conditions réelles · ⬜ à faire

## Phase 1 : fondations

- ✅ Clone, sous-modules, compilation d'Organic Maps sans modification (googleDebug arm64)
- ✅ Audit des points d'accroche (Android Auto, routage, recherche, réglages)
- ✅ Identité Volt, id `fr.hexoria.volt`
- ✅ APK compilé
- 🟡 CI GitHub Actions (`volt-android.yaml`) écrite, jamais exécutée (fork pas encore poussé)
- ⬜ Fork GitHub `GuillaumeDavid23/volt` et push
- ⬜ Installation sur le S26 Ultra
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
- ⬜ Import IRVE statique en fichier compact embarqué / mis à jour à la demande
- ⬜ Géométrie de la route côté Java (points + altitude) et projection des bornes
- ⬜ Insertion automatique des arrêts comme points intermédiaires
- ⬜ TripEnergyMonitor : comparer prévu et mesuré, recalculer si l'écart dépasse un seuil
- ⬜ Persistance de l'apprentissage

## Phase 4 : interface

- ⬜ Pastille batterie et autonomie sur la carte du téléphone
- ⬜ Panneau de navigation : batterie à l'arrivée, prochain arrêt, durée de recharge
- 🟡 Android Auto : batterie dans les barres d'actions
- ⬜ Android Auto : arrêts de recharge dans le trajet, icônes de bornes sur la carte
- ⬜ Direction visuelle Volt (palette, thème sombre)

## Phase 5 : améliorations

- ⬜ Disponibilité temps réel (IRVE dynamique, indicative)
- ⬜ Météo, tarifs, multi-véhicules
