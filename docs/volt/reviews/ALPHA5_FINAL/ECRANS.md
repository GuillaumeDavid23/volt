# Revue des écrans et campagne visuelle

## 1. Ce qui a été vu cette nuit (captures Robolectric)

Les captures Robolectric gonflent les **vrais layouts** de l'app avec des données d'exemple ; la carte n'est pas
dessinée et rien ne passe par le S26. Elles valent « validé visuellement » au sens faible (mise en page, textes,
thèmes), pas plus. Toutes les classes de captures ont tourné (1 387 PNG). Sélection avant/après :
`/mnt/project-files/alpha5/captures-robolectric/` (`avant/`, `apres/`).

| Écran | Tailles et variantes vues | Constat | Suite |
|---|---|---|---|
| Recherche | clair, sombre, fr, 130 %, paysage, tablette | **Plantait à l'ouverture** avant c0d14e08 (barre « carte manquante ») ; après : liste, catégorie, distance, « Ouvert » lisibles | Corrigé, test ajouté |
| Menu Plus | 320/360/390/412 dp, police 100 et 200 %, jour/nuit | En 2 colonnes dès 300 dp, les libellés se coupaient au milieu des mots (« Téléchar ger des », « Paramètr es ») ; les captures montraient d'anciens items | f87557b0 : 2 colonnes dès 400 dp, une liste en dessous ; captures avec les items réels de l'app |
| Accueil (barre réduite) | 320 dp à 200 %, 412 dp | Domicile/Travail compacts seulement s'ils existent ; pas de débordement | RAS |
| Réglages (6 entrées) | fr, sombre, 130 %, paysage, tablette | Lisible, 6 entrées | RAS |
| Confidentialité, télémétrie courte | sombre, clair | Texte court, détails sous Avancé | RAS |
| Recherche hors ligne | fr, en | Le texte disait « jamais d'OpenStreetMap », faux depuis la couche horaires OSM | 2537ec38 |
| Ancienne scène « 32-plus-grid » (UI 2.1) | — | Garde 3 colonnes : scène de test périmée, pas l'écran réel | Sans effet sur l'APK |
| Ancienne scène « 31-home-sheet-fr » | — | Carte véhicule vide : scène de test, pas vérifiée comme réelle | À regarder à l'émulateur (§3, étape 3) |

## 2. Ce qui n'a pas été vu

Carte dessinée (échelle, attributions OSM et La Poste, marqueur), préparation et comparaison de trajet sur carte
réelle, guidage, bandeau « carte pas encore téléchargée » en situation, gestionnaire de téléchargements, Android
Auto. Ils passent dans la campagne ci-dessous.

## 3. Campagne émulateur unique (après le build PC)

Une seule campagne, x86_64, APK de l'étape 4 de [DEMAIN.md](DEMAIN.md). Pas de relance complète après les
corrections : seuls les écrans corrigés sont repassés.

Matrice : largeurs **320, 360, 390, 412 dp** (`wm size` / `wm density`), police 100 % et 200 % sur 320 et 412,
jour et nuit, un passage paysage à 412. Pour chaque étape : capture, puis `logcat` filtré (VoltNav, AndroidRuntime,
libc) gardé avec le rapport.

| # | Parcours | À vérifier |
|---|---|---|
| 1 | Premier lancement, écran de démarrage | Aucun plantage ; index national installé (journal) |
| 2 | Recherche : « Eu », « BK », « Carrefour Roye », une adresse BAN, « WC », une commune sans sa carte | Ordre conforme à [BANCS.md](BANCS.md) §3 ; bandeau de téléchargement ; temps affichés dans le journal |
| 3 | Accueil, menu Plus, Mes lieux, Réglages (6 entrées), Véhicule | Pas de mot coupé ; carte véhicule renseignée ou absente, jamais vide |
| 4 | Recherche hors ligne → Importer packs BAN et Places q3f, « Mises à jour des données » (debug) | Dates par type ; attributions OSM et La Poste visibles |
| 5 | Préparation d'un trajet Amiens → Lille puis Amiens → Royan, comparaison des itinéraires | Arrêts proposés, niveau d'arrivée, journal « VoltNav access » (durée du calcul d'accès) |
| 6 | Guidage simulé, bouton Arrêter | Trois choix (Continuer / Arrêter et garder la destination / Terminer) |
| 7 | Carte | Échelle, attributions, aucun écran NaN (le garde-fou caméra écrit un LWARNING s'il refuse) |

Critères : 0 plantage, 0 ANR ; tout écart noté avec sa capture. Le S26 et la voiture restent à faire
([PROTOCOLE_S26_E208.md](PROTOCOLE_S26_E208.md)).
