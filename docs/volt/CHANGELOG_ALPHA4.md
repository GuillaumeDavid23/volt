# Alpha 4 : changements (candidate du 17/12/2026)

Base : Alpha 3 finale (`integration/alpha-3`, PR 63 incluse). Branche `claude/project-thread-0rzviz`, PR 59.
Détails : `RANGE_AUDIT.md`, `reviews/ALPHA4_PLANNER.md`, `reviews/ALPHA4_NAVIGATION.md`, `reviews/ALPHA4_UI.md`.

## Corrections fonctionnelles
- **Autonomie** : énergie lue par l'OBD2 une fois contrôlée sur 3 niveaux, sinon niveau × capacité × SOH (SOH jamais
  compté deux fois), sans consommation hivernale fixe, fourchette affichée, apprentissage sur les trajets réels,
  capacité prudente pour planifier. Essai du 17/12 : 123 km → ≈ 96 km (voiture : 80 km).
- **OBD2 (export réel e-208 + Vgate)** : température batterie D877 sur un octet (8 °C au lieu d'un rejet), contrôle de
  flux retiré (`ATFCSM1` refusé par le Vgate, inutile en lecture une trame), réponses réelles en tests. Validation du
  niveau à refaire une fois (décodeur v2).
- **Planification (Amiens)** : un arrêt automatique qui n'apporte pas d'énergie utile est retiré et le trajet
  replanifié ; les arrêts ajoutés par le conducteur restent. Même profil (capacité prudente) pour le plan et le contrôle.
- **Itinéraires** : un seul modèle (`TripOption`) pour le résumé, le comparateur, le coût, la navigation ; résultats
  obsolètes ignorés ; écarts calculés recharges comprises.
- **Durées (Royan)** : heure d'arrivée et temps restant en navigation incluent les recharges restantes ; arrivée à la
  prochaine borne séparée de l'arrivée à destination.
- **Retour Android en navigation** : ferme d'abord les panneaux, puis demande « Continuer / Arrêter et conserver
  l'itinéraire / Arrêter ».

## Corrections visuelles
- Volet de préparation : résumé lisible sans glisser (durée totale, distance, arrivée, recharges, % à l'arrivée,
  coût, péage), cartes d'itinéraires comparables, frise unique des étapes et recharges, détails repliés, « Remplacer »
  une borne, noms de bornes en casse normale.
- Panneau de navigation : arrivée, temps et distance restants, batterie actuelle et prévue avec sa provenance,
  prochaine recharge concrète ; boutons de carte au-dessus du panneau ; paysage.
- Notification : instruction, arrivée (recharges comprises), batterie, prochaine recharge.
- Écran Véhicule électrique en tableau de bord ; assistant de connexion OBD2 en 3 étapes ; adaptateur par véhicule.
- Design system : styles de feuille communs, dialogues Material, boutons Volt partout, chaînes inutiles supprimées.

## Tests
- Unitaires `libs/ev` (dont Amiens, Royan, relevé réel e-208), Robolectric app (dont liaisons volet/modèle), ktlint,
  detekt : verts. Captures multi-tailles (petit, grand, paysage, tablette, police 130 %, sombre).

## À valider sur le terrain (non bloquant pour l'essai)
- OBD2 réel : assistant, reconnexion, contrôle d'énergie sur 3 niveaux, apprentissage sur 40 km.
- Notification sur One UI (Now Bar, écran verrouillé), navigation longue écran éteint, Android Auto.
- Amiens et Royan avec le vrai routeur sur le S26.
