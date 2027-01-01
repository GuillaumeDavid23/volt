# VoltNav : documentation technique

Présentation publique du projet : [README.md](../../README.md) (anglais) et [README.fr.md](../../README.fr.md). Identité graphique : [docs/branding](../branding/BRAND_GUIDELINES.md). « Volt » reste le nom de travail dans le code et dans ces documents.

GPS pour véhicules électriques, construit sur [Organic Maps](https://github.com/organicmaps/organicmaps). Volt lit la batterie de la voiture par un adaptateur OBD2 Bluetooth, estime la consommation et prépare les arrêts de recharge. Tout reste sur le téléphone : pas de compte, pas d'abonnement, pas de serveur.

Premier véhicule visé : Peugeot e-208 2020, avec Android Auto filaire.

## État

**État à jour (29/12/2026) : [CAHIER_DES_CHARGES_6.2.md](CAHIER_DES_CHARGES_6.2.md).** La 6.2 est en cours de stabilisation, vue sur émulateur seulement. Une version antérieure est entre les mains de testeurs, en test interne Google Play.

Premier état du projet, gardé pour l'historique : prototype. Batterie lue en OBD2 et affichée dans les réglages et dans Android Auto, avec un simulateur pour tester sans voiture. La planification des recharges est testée unitairement et branchée sur le calcul d'itinéraire voiture (arrêts ajoutés comme étapes), sans essai sur un vrai trajet. Pack de bornes IRVE hors ligne embarqué. Rien n'a encore été essayé dans la voiture. Détail : [ROADMAP.md](ROADMAP.md).

## Documents

- **[FAIT_ET_RESTE_A_FAIRE.md](FAIT_ET_RESTE_A_FAIRE.md) : la liste simple de la 6.3, à lire en premier**
- [CAHIER_DES_CHARGES_6.3.md](CAHIER_DES_CHARGES_6.3.md) : planification intelligente, demandes et état ; [PLANIFICATEUR_INTELLIGENT.md](PLANIFICATEUR_INTELLIGENT.md) : règles et architecture ; [BENCHMARK_PLANIFICATEUR.md](BENCHMARK_PLANIFICATEUR.md) : mesures ; [VALIDATION_6.3.md](VALIDATION_6.3.md) : preuves et essais à faire
- [SETTINGS.md](SETTINGS.md) : arbre des réglages et règles pour en ajouter un
- [AGENDA.md](AGENDA.md) : rendez-vous de l'agenda du téléphone proposés comme destinations
- [MOTORWAY_AREAS.md](MOTORWAY_AREAS.md) : aires d'autoroute annoncées pendant un long trajet
- [CAHIER_DES_CHARGES_6.2.md](CAHIER_DES_CHARGES_6.2.md) : demandes, preuves, défauts ouverts et limites de la 6.2, **à lire en premier**
- [CAHIER_DES_CHARGES_6.1.md](CAHIER_DES_CHARGES_6.1.md) : liste unique des demandes Alpha 6 et 6.1 et des audits, avec l'état et la preuve de chaque point ; [CONVERGENCE_6.1.md](CONVERGENCE_6.1.md) : vue par chantier, défauts restants, reports ; [ESSAI_PHYSIQUE_6.1.md](ESSAI_PHYSIQUE_6.1.md) : essai regroupé sur téléphone et en voiture
- [METHODE.md](METHODE.md) : modifier VoltNav sans rouvrir les acquis (impacts, tests, interrupteurs, version de référence)
- [SOCLE_6.1.md](SOCLE_6.1.md) : état de l'architecture, plan de consolidation, ce qui manque pour dire « stable »
- [ARCHITECTURE.md](ARCHITECTURE.md) : organisation du code, composants, planificateur
- [OBD2.md](OBD2.md) : profils e-208 et Kona, boîtier BLE, sources, licences, sécurité, validation à faire
- [ENERGY_CAMPAIGN.md](ENERGY_CAMPAIGN.md) : trajets simulés contre des mesures publiées, règles que l’affichage de la batterie doit tenir
- [OBD2_FIRST_TEST.md](OBD2_FIRST_TEST.md) : procédure du premier essai à l'arrêt
- [OBD2_REVIEW_REPORT.md](OBD2_REVIEW_REPORT.md) : rapport de contre-expertise du chantier OBD2
- [CHARGING_DATA.md](CHARGING_DATA.md) : sources de bornes, licences
- [ANDROID_AUTO.md](ANDROID_AUTO.md) : limites des templates, tests DHU, installation
- [VOICE.md](VOICE.md) : VoltNav Voice, étude des voix hors ligne (Piper, Kokoro, moteurs Android installés à part, ML Kit), licences, architecture ; [VOICE_REVIEW_REPORT.md](VOICE_REVIEW_REPORT.md) : réponse à la contre-expertise
- [BUILD.md](BUILD.md) : compilation, tests, fusion upstream
- [CHECKS.md](CHECKS.md) : vérifier une modification en une commande (`quick`, `feature`, `release`), mesures avant et après
- [CI.md](CI.md) : CI GitHub Actions, contrôles exigés avant fusion, mesures
- [NOTIFICATIONS.md](NOTIFICATIONS.md) : notification de navigation, Live Updates, futures alertes électriques
- [DECISIONS.md](DECISIONS.md) : décisions et limites connues
- [ROADMAP.md](ROADMAP.md)
- [REMOTE_UPDATES.md](REMOTE_UPDATES.md) : ce qui se met à jour sans Google Play, publication, retour arrière, mises à jour Google Play dans l'app
- [USER_FEEDBACK.md](USER_FEEDBACK.md) : registre des retours utilisateurs (identifiants, chantiers, critères d'acceptation, non-régression)
- [VISION_PRODUCT.md](VISION_PRODUCT.md) : vision produit, principes exigés, benchmark, différenciation
- [ALPHA3_PLAN.md](ALPHA3_PLAN.md) : plan de l'Alpha 3 (inventaire, périmètre, dépendances, sources et licences, scénarios de référence)
- [ALPHA2_PLAN.md](ALPHA2_PLAN.md) : plan de l'Alpha 2 (chantiers, dépendances, vagues, critères)
- [ALPHA2_TEST_PROTOCOL.md](ALPHA2_TEST_PROTOCOL.md) : protocole d'essais unique de l'Alpha 2 (téléphone, Android Auto, OBD2) ; livraison : [reviews/GLOBAL_ALPHA_2_REVIEW.md](reviews/GLOBAL_ALPHA_2_REVIEW.md)

## Licences et attributions

- Code : Apache 2.0, comme Organic Maps (`LICENSE`, `NOTICE`). Les mentions d'Organic Maps restent dans l'app (À propos).
- Cartes : © contributeurs OpenStreetMap, ODbL (`DATA_LICENSE.txt`).
- Bornes (à venir) : transport.data.gouv.fr, Licence Ouverte 2.0.
- Volt n'est ni affilié ni soutenu par Organic Maps, Stellantis ou Peugeot.
- [TELEMETRY.md](TELEMETRY.md) : contrat commun des données véhicule (OBD2, saisie manuelle, simulateur, Android Auto).
- [UPDATES.md](UPDATES.md) : audit et architecture proposée des mises à jour automatiques (canal privé signé, Google Play).
- [UPDATES_KEYS.md](UPDATES_KEYS.md) : clés (création sur le PC, rotation K0→K1, signature locale, sauvegarde, secours des données).
