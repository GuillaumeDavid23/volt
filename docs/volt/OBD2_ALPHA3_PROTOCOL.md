# Protocole d'essai OBD2 de l'Alpha 3

Pour l'APK Alpha 3 consolidé (2026.12.17-10 ou plus récent) sur le S26 Ultra, avec le Vgate iCar Pro BLE. La Peugeot e-208 de 2020 sert de véhicule de référence ; le protocole est le même pour toute voiture listée dans [`OBD2_COMPATIBILITY.md`](OBD2_COMPATIBILITY.md). La procédure détaillée du premier branchement reste [`OBD2_FIRST_TEST.md`](OBD2_FIRST_TEST.md).

Sécurité : voiture à l'arrêt pour toutes les manipulations. VoltNav n'envoie que des lectures (services 01, 09, 22 et commandes de l'adaptateur) ; aucune écriture, aucun effacement de code défaut.

## A. Sans OBD2 (non-régression, 5 min)

1. Réglages > Adaptateur OBD2 : interrupteur « Utiliser l'OBD2 » éteint.
2. Mes véhicules : la e-208 (ou ta voiture) est le véhicule actif.
3. Préparer un trajet en voiture : la ligne véhicule, « Niveau de batterie au départ ? », la ligne coût et les arrêts de recharge apparaissent comme avant.
4. Attendu : tout fonctionne avec le niveau saisi et l'estimation, marqués « ✎ » ou « estimé », jamais « mesuré ».

## B. Association véhicule, profil, adaptateur (10 min)

1. Mes véhicules : ajouter la voiture depuis le catalogue (taper « e-208 2020 ») si ce n'est pas déjà fait, la rendre active.
2. Réglages > Adaptateur OBD2 : rallumer l'OBD2, choisir le Vgate, puis le profil « Peugeot e-208 50 kWh 136 ch (2019-2023) ».
3. Attendu dans le laboratoire, sous le profil : « Profil prévu pour … » et « Compatibilité : sources publiques, simulée seulement ».
4. Contre-épreuve : ajouter un second véhicule électrique (par exemple « Kona 2024 ») et le rendre actif. Attendu : l’adaptateur n’est plus interrogé (le laboratoire n’affiche plus de valeur nouvelle). Revenir à la e-208 : les lectures reprennent.
5. Si tu installes par-dessus l'Alpha 2 avec un profil déjà choisi : vérifier que la e-208 du garage est associée d'elle-même (une seule voiture couverte par ce profil), sans rien refaire.

## C. Lecture et validation (voiture en READY, 15 min)

1. « Lire maintenant ». Relever la valeur de batterie du laboratoire et celle du tableau de bord, à trois niveaux si possible (par exemple au départ, après un trajet, après une recharge).
2. Noter les lignes « Non fourni par ce véhicule » ou « Réponses hors plage » si elles apparaissent.
3. Si les niveaux concordent (écart ≤ 1 point), « Valider » : la navigation utilise alors la mesure.
4. Couper le contact : attendu, les interrogations s'arrêtent en moins de deux minutes (état « véhicule endormi »), sans réveiller la voiture.

## D. Recharge et recalcul (lors d'un vrai arrêt recharge)

1. Écran véhicule > Recharger : démarrer, choisir la puissance de la borne.
2. En repartant : « Je repars ». Attendu : le curseur est préréglé sur la mesure OBD2 si elle a moins de quelques minutes (« … lu par l'adaptateur OBD2 »), sinon sur l'estimation.
3. Pendant un guidage avec arrêts de recharge prévus : la fenêtre « Suite du trajet » dit si les arrêts suivants restent nécessaires. « Garder mon itinéraire » ne change rien ; une mise à jour ramène à l'aperçu, appuyer sur Démarrer.
4. Refaire l'étape 2 avec l'OBD2 éteint : même fenêtre, curseur préréglé sur l'estimation.

## Relevés à renvoyer

- Export du journal du laboratoire et export des relevés (boutons du laboratoire).
- Les trois paires de niveaux (laboratoire / tableau de bord) avec l'heure.
- Captures de la fenêtre « Suite du trajet » et de la ligne de profil du laboratoire.

Après l'essai seulement, les niveaux de confiance du profil e-208 et la matrice de compatibilité seront mis à jour d'après ces relevés. Rien ne sera marqué « testé physiquement » sans eux.
