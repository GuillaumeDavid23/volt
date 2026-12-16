# Aide à la conduite : zones de danger et dépassement de vitesse

Rédigé le 16/12/2026 à la demande de Guillaume : une aide comparable à Waze, conforme à la loi de chaque pays, désactivée là où la réglementation est incertaine. Étude préalable : [pr11-infos-routieres.md](pr11-infos-routieres.md) §2.

## 1. État réel

| Niveau | État |
|---|---|
| Implémenté | Oui : `ev/radar` (règles, zones, moteur), `app/radar/SpeedAssistCenter`, bandeau dans le panneau de navigation, réglages, 2 fonctions JNI |
| Testé automatiquement | 10 tests JVM (`SpeedAssistTest`) ; compilation de l'app, ktlint et detekt verts |
| Testé sur téléphone | **Non** |
| Testé en voiture ou dans Android Auto | **Non** |

## 2. Règles appliquées

| Pays | Règle VoltNav | Raison |
|---|---|---|
| France (métropole, Corse, outre-mer : Guadeloupe, Martinique, Guyane, Saint-Martin, Saint-Barthélemy, îles du Sud) | **Zones de danger** seulement | L'annonce de l'emplacement exact est interdite (décret n° 2012-3, art. R413-15 du Code de la route) ; les « assistants d'aide à la conduite » sont permis |
| Allemagne, Suisse | Rien | Toute alerte interdite |
| Tous les autres pays | Rien | Réglementation non vérifiée : consigne de Guillaume « en cas d'incertitude, désactiver » |
| Partout | Dépassement de vitesse permis | Il ne dit rien des contrôles, seulement la vitesse du véhicule et la limite affichée |

Le pays est celui de la carte sous le véhicule, relu toutes les 20 s : la règle change d'elle-même à la frontière. Les alertes radars d'Organic Maps (point exact, bip, marque du radar sur la route) sont **coupées partout** et leur réglage est masqué. Contrôles de police et radars mobiles : jamais.

## 3. Zones de danger françaises

- Longueur fixe selon la route, comme les assistants du marché depuis l'accord de 2011-2012 avec l'État : 500 m en ville (limite ≤ 50 km/h), 2 km sur route, 4 km sur autoroute.
- Le radar n'est **pas** au milieu de sa zone : elle commence entre 25 % et 75 % de sa longueur avant lui, fraction tirée des coordonnées du radar. Le même radar donne toujours la même zone, donc des passages répétés ne révèlent rien de plus.
- Les zones qui se chevauchent ou presque (moins de 250 m d'écart) sont fusionnées : on ne peut pas compter les radars.
- Annonce une seule fois à l'entrée : « Zone de danger sur 2 kilomètres ». Jamais le mot « radar ». Bandeau orange « Zone de danger · encore 1,2 km » dans le panneau de navigation pendant la traversée.

## 4. Dépassement de vitesse

- Le panneau de vitesse d'Organic Maps passe déjà au rouge au-dessus de la limite (inchangé).
- En plus, en option (éteinte par défaut) : « Vitesse limitée à 80 », si la vitesse reste au-dessus de la limite + marge (0, 3, 5 ou 10 km/h ; 3 par défaut) pendant 3 s. Une seule fois par épisode et par limite.

## 5. Voix, doublons, Android Auto, hors ligne

- Voix : uniquement par `DriverAnnouncements` (l'API commune de la voix VoltNav, déjà utilisée par les alertes de conduite). Le moteur vocal arbitre entre ces annonces et les instructions de manœuvre, et ignore un sujet déjà en file. L'ancienne voix radar d'Organic Maps est coupée : **aucun doublon**. Voix VoltNav expérimentale éteinte : `VoltNavVoice.announce` passe alors par la voix système (le même moteur que le guidage Organic Maps), dans la même file que les manœuvres, donc toujours sans doublon. Rien n'est dit seulement si le guidage vocal lui-même est coupé dans les réglages.
- Android Auto : la voix fonctionne pareil, puisqu'elle passe par le téléphone. Sur l'écran de la voiture, `VoltCarSpeedAssist` (libs/car) affiche à l'entrée de chaque zone une alerte de 8 s (« Zone de danger », longueur de la zone, icône jaune) via `AppManager.showAlert`, puis remplace le texte de trajet (batterie) par « ⚠ Zone de danger · encore X » tant que la zone est traversée. L'état passe par `SpeedAssistBoard` (libs/ev, ignoré au-delà de 5 s), publié par `SpeedAssistCenter`. Compilé, **jamais vu sur un écran Android Auto réel ni sur le DHU**.
- Hors ligne : tout vient de la carte téléchargée. Aucune requête réseau.

## 6. Sources de données

| Source | Contenu | Fraîcheur | Licence | Utilisée |
|---|---|---|---|---|
| OpenStreetMap dans les cartes hors ligne (`highway=speed_camera`, `maxspeed`) | Radars fixes et limitations | Celle de la carte installée (Organic Maps 261110 = 10/11/2026) | ODbL (déjà mentionnée par l'app) | **Oui** |
| Carte officielle radars.securite-routiere.gouv.fr (JSON public) | 3 664 dispositifs le 16/12 : 2 000 fixes, 536 discriminants, 513 feux rouges, 458 « itinéraires », 69 passages à niveau, 68 vitesse moyenne, 20 urbains | À jour | **Non indiquée** sur le site | Non : licence à clarifier avant tout usage. Utile pour mesurer la complétude d'OpenStreetMap |
| data.gouv.fr « Radars automatiques » | Copie communautaire | Données de 2018 | Licence Ouverte 2.0 | Non : périmée |

Point à mesurer : combien des radars officiels de la Somme et du Pas-de-Calais sont présents dans OpenStreetMap. Un radar absent de la carte ne donne pas de zone : l'écran des réglages le dit (« peuvent manquer ou être périmés »).

## 7. Critères d'acceptation et tests

| Critère | Vérifié par |
|---|---|
| France : aucune annonce ne contient « radar » ni ne situe le radar ; zone entre 25 % et 75 % ; fusion des zones proches | `SpeedAssistTest` (zones, offset stable, fusion, début ≥ 0) |
| Allemagne, Suisse, Belgique, Royaume-Uni, Monaco : rien | `onlyFranceHasDangerZonesEverythingElseIsOff` |
| Désactivable : zones, voix des zones, voix du dépassement | `forbiddenCountryOrSwitchOffShowsNothing`, réglages |
| Dépassement : soutenu 3 s, une fois par épisode et par limite, muet par défaut | 2 tests dédiés |
| Le panneau de vitesse existant ne change pas | Pas de modification de son code |
| Sur téléphone et en voiture : annonce à l'entrée de zone, bandeau, passage de frontière, pas de double voix | **À faire** (protocole d'essai de l'Alpha 2) |

## 8. Modifications de fichiers Organic Maps (petits crochets)

- `Framework.cpp` / `Framework.java` : `nativeGetRouteSpeedCameras` et `nativeGetRouteDistanceFromBeginM` (une compilation native).
- `NavMenu.java` + `layout_nav_bottom.xml` : bandeau de zone, sur le modèle de la ligne batterie.
- `VoiceInstructionsSettingsFragment.java` : réglage radars d'Organic Maps masqué.
