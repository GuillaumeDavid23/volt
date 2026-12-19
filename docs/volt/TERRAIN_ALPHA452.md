# Essai terrain unique : Alpha 4.5.2 consolidée

Un seul protocole pour la journée d'essai : Bluetooth OBD2, Android Auto, navigation, précision énergétique et télémétrie. Il remplace, pour cette version, `ROAD_TEST_CHECKLIST.md` et `OBD2_RECONNECT_TEST_S26.md` (dont il reprend les étapes).

- **APK** : `VoltNav-ALPHA452-4510f5c6-arm64.apk` (versionCode 30507978, SHA-256 `3f936e34894db9a48a3c9c200d47688c6f5a113f644dfacd2af843dfad26a249`), dossier projet `alpha45/integration/apk/`. Elle contient le routage corrigé du fil Maps, les deux correctifs de la campagne émulateur et deux correctifs d'énergie tirés du trajet du 19/12 : le relief est maintenant pris en compte dans la prévision des trajets en voiture, et la capacité lue par l'OBD2 n'est plus validée sans recoupement avec l'énergie mesurée. **À mesurer en priorité** : temps de calcul d'Amiens → La Flèche (le chargement des altitudes peut l'allonger) et écart prévision/mesure sur un trajet vallonné avec l'OBD2 branché.
- **Matériel** : S26 Ultra, e-208 (2020), boîtier Vgate « Android-Vlink » (Bluetooth classique), câble Android Auto.
- **Durée** : ~45 min à l'arrêt (bloc B) + un trajet d'au moins 30 min avec Android Auto (blocs C à E), idéalement un second trajet avec une recharge prévue.
- **Ce qui est déjà acquis avant l'essai** : tout est **développé** et couvert par 1 413 tests unitaires ; rien de cette version n'est encore **validé en voiture** ni **dans Android Auto**. Les colonnes « Niveau » disent ce que l'essai doit faire passer à V (voiture) ou AA (Android Auto).

Pour chaque ligne : cocher OK / KO, noter l'heure, et faire une capture d'écran (bouton latéral + volume bas) de tout KO. Ne jamais désappairer le boîtier sauf en B9.

## A. Avant de partir (maison, 10 min)

| # | Action | Attendu | Niveau visé |
|---|---|---|---|
| A1 | Installer l'APK **par-dessus** la version actuelle (ne pas désinstaller) | Mise à jour acceptée ; véhicule, boîtier, Domicile/Travail, favoris et réglages conservés | V |
| A2 | Ouvrir l'application | Écran de démarrage « Votre GPS électrique », pas de texte anglais ; accueil avec la recherche en haut | V |
| A3 | Labo OBD2 (outils de développement) → journal de diagnostic **allumé** ; noter l'heure de début | Journal actif | — |
| A4 | Réglages → Confidentialité et diagnostic → Télémétrie de test | Télémétrie active, jeton présent, « Rapports de plantage » cochés ; dernier envoi récent ou file vide | V |
| A5 | Sur l'ordinateur ou le téléphone : ouvrir `https://volt.hexoria.fr/telemetrie/` avec le jeton lecteur | Le tableau s'affiche ; la session du jour apparaît après quelques minutes | V |
| A6 | Fermer Car Scanner, Torque et autres applications OBD2 | — | — |

## B. Bluetooth OBD2, voiture à l'arrêt (~45 min)

Pour chaque étape : ligne d'état de l'écran Véhicule, temps jusqu'à « Connecté : valeurs en direct » au chronomètre, toute fenêtre ou notification inattendue.

| # | Action | Attendu | Niveau visé |
|---|---|---|---|
| B1 | Contact mis, application ouverte | Boîtier toujours enregistré ; « Connecté » sans manipulation ; délai < 5 s au premier plan | V |
| B2 | Couper le contact, application ouverte, attendre 2 min | « Boîtier connecté, la voiture ne répond pas », puis « Voiture éteinte : lecture en pause » après ~1 min | V |
| B3 | Remettre le contact, ouvrir l'écran Véhicule | Reprise à l'ouverture de l'écran Véhicule ; sinon toucher **Reconnecter le boîtier** et le noter | V |
| B4 | Contact coupé 10 min, application fermée par balayage, puis contact et ouverture | Reconnexion automatique à l'ouverture ; délai noté | V |
| B5 | 5 fois : application en arrière-plan 30 s puis au premier plan, contact mis | Jamais de blocage, jamais besoin de désappairer | V |
| B6 | Bluetooth du téléphone éteint 20 s puis rallumé | « Bluetooth désactivé », puis reconnexion seule ; délai noté | V |
| B7 | Débrancher le boîtier 30 s puis le rebrancher (contact mis) | « Boîtier injoignable, nouvel essai dans N s », puis reconnexion seule | V |
| B8 | Relever le niveau affiché par VoltNav et celui du tableau de bord | Écart ≤ 1 point ; niveau marqué mesuré (OBD2) | V |

Si le problème réapparaît : ne pas désappairer, toucher d'abord **Reconnecter le boîtier**, noter le résultat, puis exporter le journal du labo (bloc F).

## C. Android Auto et navigation (trajet 1, ≥ 30 min, sans recharge)

Choisir une destination à 30-60 km dont l'arrivée prévue est au-dessus de la réserve.

| # | Action | Attendu | Niveau visé |
|---|---|---|---|
| C1 | Avant de brancher : préparer le trajet sur le téléphone | Bande de trajet, carte d'itinéraire (durée, distance, batterie à l'arrivée) ; aucune donnée fictive | V |
| C2 | Noter l'**arrivée prévue** (%) et la fourchette affichées au départ | Valeurs relevées sur la feuille | — |
| C3 | Brancher Android Auto, lancer le guidage | VoltNav dans le lanceur ; ligne d'étape (manœuvre, distance, rue) ; heure d'arrivée cohérente avec le téléphone | AA |
| C4 | Écran AA : Domicile/Travail, recherche, arrêt du guidage | Domicile/Travail seulement s'ils sont enregistrés ; aucun plantage | AA |
| C5 | Téléphone pendant le guidage (portrait puis paysage) | Bandeau lisible, vitesse et commandes sans chevauchement ; batterie à l'arrivée visible ; volet déplié sous le bandeau | V |
| C5b | Si le trajet passe par un terre-plein ou une brèche (type Abbeville D928) | Pas de demi-tour improbable proposé ; détour raisonnable par un giratoire | V |
| C6 | Sortir volontairement de l'itinéraire une fois | Recalcul rapide, guidage jamais interrompu, arrivée prévue mise à jour | V, AA |
| C7 | Arrêt contact coupé 2 min en cours de trajet (= ex-étape 8 OBD2) | Guidage conservé ; niveau marqué « estimé » pendant la coupure ; lecture OBD2 reprise dès qu'on roule | V, AA |
| C8 | Écouter la voix sur 2-3 manœuvres | Annonces à temps, pas de doublon | V |
| C9 | Arrivée | Message d'arrivée ; le trajet apparaît dans le labo énergie (bloc E) | V |

## D. Trajet avec recharge (trajet 2, si possible)

Seulement si un trajet réel le justifie. Sinon, faire D1-D3 **à l'arrêt** (préparation sans partir) et le noter.

| # | Action | Attendu | Niveau visé |
|---|---|---|---|
| D1 | Préparer un trajet qui impose un arrêt | Arrêt proposé, temps et niveau à la borne ; comparaison des options lisible | V |
| D2 | Cas « petit appoint près de l'arrivée » (type Hesdin) | Deux boutons : garder l'appoint / arriver sans recharger ; le choix est respecté | V |
| D3 | Réglages de réserve : réserve perso puis stricte | La réserve stricte impose l'arrêt, la perso laisse le choix | V |
| D4 | En roulant, laisser un recalcul se produire (ou en provoquer un) | Les arrêts restent cohérents ; pas d'arrêt ajouté pour un écart d'arrondi (≤ 0,5 point) ; détours vérifiés sur la route | V |
| D5 | À la borne : écran recharge | Temps restant si fiable, sinon estimation marquée et saisie du niveau ; « Repartir sans recharger » dans la carte | V |

## E. Précision énergétique (à chaque arrivée)

| # | Action | Attendu | Niveau visé |
|---|---|---|---|
| E1 | Dans les 2 min après l'arrivée, boîtier connecté : laisser OBD2 lire le niveau | Le trajet passe « OBD2 mesuré » dans Labo énergie → « Prévision au départ et arrivée réelle » | V |
| E2 | Sans OBD2 : **Saisir le niveau à l’arrivée** lu au tableau de bord | Trajet marqué « saisi à destination » | V |
| E3 | Relever pour chaque trajet : prévu au départ, mesuré à l'arrivée, erreur, « dans / hors fourchette » | Erreur notée ; cible indicative ≤ 3 points sur 30-60 km (à confirmer par l'essai, rien n'est garanti) | V |
| E4 | Noter température extérieure, chauffage/clim, vitesse dominante (ville, route, autoroute) | Contexte pour analyser l'écart | — |

Un trajet avec des arrêts modifiés en route n'est pas compté (« les arrêts de recharge ont changé en route ») : c'est voulu.

## F. Télémétrie et exports (le soir)

| # | Action | Attendu | Niveau visé |
|---|---|---|---|
| F1 | `https://volt.hexoria.fr/telemetrie/` : sessions du jour | Une session par lancement, trajets avec `trip_start` / `trip_end`, prédictions, échantillons OBD2, liaisons `obd_link` (pertes et reprises du bloc B) | V |
| F2 | Rubrique plantages | Aucun plantage, ou ceux survenus (avec l'heure) | V |
| F3 | Labo OBD2 → « Exporter le journal de diagnostic complet » | Fichier déposé dans le projet (dossier `terrain-4.5.2/`) | — |
| F4 | Réglages → Diagnostic → « Partager les rapports de plantage » | Déposé au même endroit | — |
| F5 | Captures des KO + feuille de relevés (photo ou texte) | Déposées au même endroit | — |

## Ce que l'essai ne couvre pas

- Mise à jour automatique et changement de clé de signature : testés à part sur émulateur avec des clés de test, jamais sur le S26 (ils désinstalleraient l'application).
- Cartes générées par VoltNav : essai isolé séparé.
- Kona 48 kWh : paramètres présents mais sans voiture à l'essai, rien à valider ici.

## Lecture des résultats

- Bloc B : la ligne `connection attempt #n failed after X ms cause=…` du journal explique chaque échec ; `open … N link(s) open` doit valoir 0 avant une ouverture.
- Bloc E : l'erreur moyenne et la part « dans la fourchette » du labo énergie servent de première mesure de précision ; une seule journée ne suffit pas à conclure, elle oriente.
- Tout OK passe la ligne correspondante de `PROJECT_STATUS.md` au niveau V ou AA ; tout KO devient un bug numéroté.
