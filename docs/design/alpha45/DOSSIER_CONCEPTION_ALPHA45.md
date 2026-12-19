# VoltNav Alpha 4.5 : dossier de conception (phase 1, audit et maquettes)

18/12/2026. Rien n'a été codé ni compilé. Le code produit a été lu sans modification, la PR 59 et la candidate Alpha 4 sont intactes. Les maquettes sont des pages HTML rendues en PNG sur des fonds de carte tirés des captures émulateur : **ce ne sont pas des rendus de l'application**. Chaque élément dessiné correspond à un composant Android Views existant ou à une extension listée au §5.

Environnements cités dans ce dossier : **JVM/Robolectric** (captures `VoltPrepScreenshots` de l'Alpha 4), **émulateur** (campagnes 3 et 4, API 37, locale anglaise), **téléphone** (aucune preuve Alpha 4), **voiture** (photo Android Auto du 17/12 18 h 52), **Google Play** (rien).

## 1. Version examinée

| Élément | Valeur |
|---|---|
| Branche, PR | `claude/project-thread-0rzviz`, PR 59 brouillon vers `integration/alpha-3` |
| SHA | `b81e5a20` (« Merge campaign 3 fixes », 18/12 02 h 51 UTC), inchangé à 05 h 55 UTC |
| versionCode, versionName | 30505611, 2026.12.18-12 (`tools/unix/version.sh` sur ce SHA) |
| APK réellement observé | googleDebug x86_64, émulateur `voltnav-api37`, campagne 4 (04 h 20-06 h 30) ; l'APK arm64 du même SHA n'a été installé nulle part |
| Autres PR ouvertes | 68 (télémétrie, vers la branche Alpha 4), 50 (Bison Futé, brouillon) |
| Preuves | `alpha4/campagne3/`, `alpha4/campagne4/` (rapports, captures, journaux), `alpha4/captures/corrections-campagne1/` (Robolectric, français), `alpha4/retours/aa-1852-avant-crash.webp` |

Composants actifs repérés : accueil `VoltHomeBar`/`VoltHomeSheet`/`VoltMenuGrid` ; préparation `VoltTripPanel` + `VoltTripSheetView` (modèle `TripSheet`, `TripOptions`, `TripComparison` dans `libs/ev`) sous le `RoutingPlanFragment` amont, qui garde son sélecteur de modes et sa liste de points `Ma position… Ajouter une destination` ; guidage `VoltNavPanelView` + `layout_nav_bottom` + bandeau rue et carte de manœuvre amont ; `VoltNavBack` (3 choix) ; écran de recharge ; Android Auto `NavigationScreen`/`VoltCarTrip`/`CarTripText`/`VoltCarPlaces`.

## 2. Les dix problèmes démontrés les plus gênants pour un proche

Classés par gêne pour la personne qui reçoit le lien Play. Les n° 1, 2 et 7 sont des défauts de fonctionnement déjà signalés par la campagne 4 : ils relèvent du fil Alpha 4, pas de ce chantier, mais ils bloquent le test des proches.

| # | Problème | Preuve | Gravité | Cause probable | Test à écrire | Après |
|---|---|---|---|---|---|---|
| 1 | Après « Reprendre » sur une recharge, un 2ᵉ arrêt système efface le trajet (3/3) | campagne 4 N2, captures 26-33 | Critique (arrêt perdu) | état « recharge » restauré sans réécrire le trajet conservé | reprise ×2 en JVM | fil Alpha 4, non vérifié |
| 2 | Préparation bloquée 10 min sur « La liste des bornes n'est pas encore chargée » si l'itinéraire précède le paquet (120 ms) | campagne 4 N1, capture 43 | Critique (« pas de recharge » pendant un chargement) | pas de nouveau plan à l'arrivée du paquet | ordre route → paquet | fil Alpha 4, non vérifié |
| 3 | Amiens 30 % : la carte « Fastest » (sans recharge, 13 %) se touche sans effet ; elle est refusée car sous la réserve de 15 % | campagne 4 B1, captures 03-05 | Critique (choix de route sans effet, libellé trompeur) | variante proposée avant contrôle de réserve | variante sous la réserve = non sélectionnable, motif visible | maquette 6 |
| 4 | Déplié : deux listes des mêmes arrêts (frise Volt + liste amont avec ✕ et poignées toujours visibles) | captures 14, 15 | Majeure (confusion, suppression accidentelle) | liste de points du `RoutingPlanFragment` laissée visible | pas de ✕ hors mode édition | maquette 10 |
| 5 | Carte manquante : bandeau tronqué « …Upper Nor… », volet vide, carte cadrée sur le monde | captures 06, 07 | Majeure (texte critique tronqué) | Snackbar 2 lignes + caméra non ajustée | texte de 6 régions à 130 % de police | à dessiner (lot A) |
| 6 | Guidage : deux « 16 % » côte à côte (destination et borne), « à l'arrivée » pour les deux | campagne 3 capture 29 | Majeure (on confond borne et destination) | même tournure pour deux objets | libellés « à la borne » / « à destination » | maquettes 13, 18 |
| 7 | Écran de recharge : « About 1 min to 80 % » à 89 % ; session orpheline qui prend le pas sur « Arrêter et conserver » | campagne 4 N3, captures 34-35 | Majeure | session jamais close, cible dépassée | cible atteinte = texte « Cible atteinte » | fil Alpha 4 + maquette 15 |
| 8 | Permission de localisation demandée d'emblée sur un écran gris, avant toute action | campagne 4 capture 01 | Majeure pour un premier lancement | flux amont au démarrage | refus → recherche toujours possible | lot A |
| 9 | Départ « 95 % » suivi d'un paragraphe de 4 lignes sur l'estimation ; « Typed battery level (less than 30 min old)… » | captures 16, 19, 03 | Moyenne (aide sur le chemin principal) | texte d'explication dans la frise | texte ≤ 1 ligne, détail au toucher | maquettes 8, 10 |
| 10 | Paysage en guidage : panneau collé au bord bas, colonne de boutons qui chevauche la manœuvre | campagne 3 capture 29 (paysage) | Moyenne | deux responsables des marges | captures 915 × 412 | maquette 18 |

Vus mais hors des dix : volet de calcul initial différent du résultat (`01b` : 54 min, 2,41 €, « 8 min plus rapide » puis 2,13 €) ; dialogue « Remplacer » en paragraphes denses (20) ; puce « Mes lieux » coupée sur l'accueil (22) ; carte de reprise qui annonce « 80 % (48 s) » puis redemande le niveau (B5) ; nom de borne non nettoyé en guidage (« BLANGY SUR BR… », campagne 3) ; voiture très basse en guidage urbain, route devant peu visible (capture S1, à confirmer sur téléphone). La campagne 4 a tourné en anglais : la lecture française n'est prouvée qu'en Robolectric.

## 3. Références : ce qu'on emprunte, ce qu'on écarte

Sources consultées le 18/12 (liens du cahier). Aucun composant, marque ni ressource copiés.

| Référence | Problème résolu | Ce qui le rend efficace | Ce qu'on écarte |
|---|---|---|---|
| Google Maps (navigation immersive) | lire la prochaine décision, voir la route à venir | une seule manœuvre dominante, vue élargie avant une manœuvre délicate, compromis entre itinéraires dits en mots | la 3D et les bâtiments transparents (rendu C++, hors chantier) |
| Waze | aller vite à la recherche | champ de recherche toujours en bas, une main | tout ce qui détourne de la route (signalements, animations) |
| Tesla | relier destination, énergie et arrêts | énergie à destination dans la liste, arrêts avec énergie à l'arrivée, alerte « recharge nécessaire » en tête | le niveau constructeur : VoltNav n'en dispose pas, le niveau doit rester « estimé » ou « mesuré OBD2 » |
| ABRP 8 | voir le prochain arrêt, comprendre un changement | prochain arrêt toujours visible en conduite ; écran de décision qui montre le gain, centre la carte, s'efface seul | densité de réglages sur le chemin principal |
| Chargemap | choisir une station | coût par itinéraire, bornes alternatives filtrées par compatibilité, « Recharger à cette borne » | la page ne détaille ni fraîcheur ni accès : nous les ajoutons |
| Material 3 / qualité Android Auto | comportement natif | 48 dp, contraste, retour, clavier ; NF-2 (texte de guidage dans le modèle, pas sur la carte), NF-3/4/5/7, AC-1 (≤ 5 écrans), MR-1 | toute migration Compose |

## 4. Direction retenue : A, carte dominante et résumé progressif

Mesures sur les maquettes (412 × 915 dp, barre d'état 24 dp déduite) :

| Écran | A (retenue) | B | Alpha 4 actuelle |
|---|---|---|---|
| Amiens 30 %, carte utile | 499 dp (55 %) | 379 dp (41 %) | quasi nulle, volet ouvert en grand (capture 03) |
| Royan replié, carte utile | 529 dp (58 %) | 306 dp (33 %) | ≈ 532 dp, sans prochain arrêt |
| Gestes pour choisir une variante | 1 (tracé ou bulle sur la carte) ou 2 (Comparer → ligne) | 1 | 1, mais sans effet pour Amiens 30 % |
| Arrivée lisible sans geste | oui (heure, %) | oui | oui |
| Erreurs possibles | variante oubliée si on ne lit pas « 2 itinéraires » | choix fait sans voir la carte ; 3ᵉ carte hors écran à 412 dp | carte sans effet, double liste |

Choix : **A**. La décision tient en 4 lignes (durée, arrivée, batterie à destination, prochain objectif) et la carte reste lisible ; la comparaison est à un geste et ne cache jamais une variante derrière un glissement horizontal. B coûte 150 à 220 dp de carte pour une information que la carte montre déjà (bulles de durée sur les tracés).

**Où je dépasse le cahier**
1. **Le véhicule et le niveau de départ vont dans la barre de Démarrer** (« e-208 · départ 95 % ») : une seule commande, toujours accessible, 48 dp gagnés sur le résumé.
2. **Les modes de déplacement passent dans une pastille** (voiture ▾) à côté de la destination : 56 dp gagnés, les modes non automobiles restent à un geste.
3. **La comparaison se fait d'abord sur la carte** : les bulles de durée existent déjà ; on les rend touchables et on les fait porter l'écart (« +8 min · sans péage »).
4. **La ligne d'étape est un objet unique** (nom, rôle, heure, niveau, libellé « à la borne » ou « à destination ») produit en Kotlin pur et lu par le volet, le panneau de guidage, la notification et Android Auto. Le cahier la limite à l'écran ; la cohérence téléphone/voiture en dépend.
5. **Une variante sous la réserve n'est jamais une carte cliquable** : elle devient une ligne de motif (« Sans recharge : 13 % à l'arrivée, sous votre réserve (15 %) »). Le seuil ne change pas.
6. **Les ✕ et poignées n'existent qu'en mode édition** (crayon du déplié), et la liste amont disparaît.
7. **Pour Play, un identifiant définitif sans suffixe** (§8) : le cahier laisse la question ouverte, mais un `.beta` sur le test interne deviendrait une seconde application à vie.

Ce que je n'ai pas dessiné : la fiche « carte manquante », l'arrivée près de la destination (drapeau conservé), la priorité des alertes simultanées (règle au §6), l'écran Android Auto (contraint par l'hôte, §7).

## 5. Système visuel

Je garde les jetons existants (`volt_colors.xml`, nuit comprise) : ils passent déjà les seuils. Contrastes calculés : texte secondaire jour #586579 sur blanc 5,9:1, nuit #9AA8BB sur #131C2A 7,1:1, bleu d'action #0A72E8 sur blanc 4,6:1 (texte de bouton en 17 sp gras), ambre #B45309 5,0:1, rouge #DC2626 4,8:1.

- **Couleurs** : bleu = action et tracé ; ambre = attention (réserve, donnée ancienne) ; rouge = problème réel ; le vert énergie ne sert qu'au niveau de batterie, **jamais** à la disponibilité d'une borne (affichée en texte avec source et ancienneté).
- **Typographie** (police système, 3 graisses) : manœuvre 36 sp gras, durée totale 30 sp gras, destination 18 sp semi-gras, nom de voie 20 sp, corps 16 sp, secondaire 14 sp, étiquette 12 sp. Chiffres tabulaires, unités en espace insécable.
- **Repères partagés carte / résumé / chronologie** : départ = anneau bleu, recharge proposée = carré bleu plein avec éclair, recharge du conducteur = carré bleu au contour, destination = carré sombre avec drapeau.
- **Surfaces** : une surface principale par volet, séparateurs 1 dp pleine largeur, ombre réservée au volet et aux boutons flottants ; pas de carte dans une carte.
- **Cibles** : 48 × 48 dp mini (boutons d'en-tête, pastilles, lignes de variante 64 dp).
- **Mouvement** : 200 ms entre états du volet, hauteur du résumé réservée pendant le calcul, désactivé si l'animation système l'est ; rien d'animé en guidage.

Composants (Android Views, aucune dépendance nouvelle) :

| Composant | Fichiers | Nature |
|---|---|---|
| `VoltStepLine` (ligne d'étape) | nouveau, `app/.../ui/trip/` + modèle `StepLine` dans `libs/ev` | View + modèle pur partagé |
| `VoltTripSummary` (en-tête replié) | refonte de la partie haute de `VoltTripSheetView` | View existante |
| `VoltRouteChoice` (ligne de variante pleine largeur) | remplace les cartes horizontales | View |
| `VoltStartBar` (véhicule/niveau + Démarrer) | extension de la barre fixe existante | layout |
| Chronologie + mode édition | `VoltTripSheetView` ; liste amont masquée par un crochet dans `RoutingPlanFragment` (à lister dans ARCHITECTURE.md) | View + crochet amont |
| `VoltManeuverCard` | remplace bandeau rue + carte de manœuvre dans `layout_nav_top` (crochet amont) | layout |
| Panneau de guidage | `VoltNavPanelView` réordonné (ETA, prochain objectif, destination) | View existante |
| Styles | `volt_sheet_styles.xml` (+ `Volt.TextAppearance.Maneuver`, `.StepName`, `.StepSoc`), `volt_dimens.xml` | ressources |

## 6. Changements par écran, textes supprimés ou déplacés

- **Accueil** : recherche + Domicile, Travail, Mes lieux en entier + une seule entrée « Plus » ; ligne véhicule « Peugeot e-208 · 80 % estimé, il y a 3 min · Modifier » ; mention « © OpenStreetMap · Organic Maps » visible au-dessus du volet (exigence de licence, §8). Supprimé : puce « Bornes autour » de la rangée (passe dans Plus).
- **Premier lancement** : pas de permission au démarrage ; la carte et la recherche marchent sans position ; la permission est demandée au premier « Itinéraire » ou « Me localiser ». Sans profil : « Ajouter ma voiture » / « Utiliser le GPS seul » (ce second choix n'affiche aucune autonomie).
- **Recherche** : plein écran avec clavier ; Entrée garde la liste ; Retour ferme le clavier puis la liste sans perdre texte ni défilement ; chaque résultat porte type, commune, code postal, distance.
- **Préparation replié** : destination + pastille de mode + inverser/réglages/fermer ; durée totale ; « Arrivée 15:15 · 5 recharges (2 h 42) » ; « 16 % à destination » ; « Énergie ≈ 70 € · Péages inconnus » ; ligne d'étape du prochain objectif ; barre véhicule/niveau + Démarrer. Supprimés : « Vers », le sélecteur de modes pleine largeur, la ligne véhicule séparée, la ligne « Itinéraires, recharges comprises » en replié.
- **Intermédiaire** : lignes de variantes pleine largeur avec écart (« Sans péage · +24 min · +1 recharge · −3,20 € ») ; sélection par contour, pastille et « Affiché » (annoncé par TalkBack).
- **Déplié** : une chronologie, départ → recharges → destination, heures d'arrivée et de départ par borne, niveaux « 15 → 90 % » ; « Coûts et détails » replié ; crayon pour éditer (✕, déplacer, ajouter). Supprimés : liste amont des points, paragraphe d'estimation du départ (remplacé par « estimé ±5 points », détail au toucher).
- **Borne** : nom, opérateur, rôle (« proposé par VoltNav » ou « choisi par vous »), « 14 % → 42 % · 15 min », puis puissance borne / voiture, disponibilité avec source et ancienneté, prix « estimé, non mesuré », connecteur ; « Remplacer » et « Éviter cette borne ».
- **États de calcul** : « Recherche des bornes… » (sans aucun chiffre de recharge), « Aucun arrêt nécessaire », « Recharge nécessaire, aucune station trouvée », « Données de recharge indisponibles » ; Démarrer reste possible avec l'avertissement existant.
- **Guidage** : une seule carte de manœuvre (flèche, distance 36 sp, cartouche + nom de voie) ; vitesse sous la carte ; muet et vue d'ensemble à droite ; panneau : heure d'arrivée finale, durée et distance (« recharges comprises »), puis ligne « Prochaine recharge · nom · dans 52 km · 26 % à la borne », puis « Royan · 16 % à destination ». Supprimés : « Recharge prévue sur le trajet », « manual → … planned » remplacé par la provenance au toucher.
- **Priorités en guidage** : 1 manœuvre, 2 alerte de réserve ou d'arrêt inatteignable (remplace la ligne de prochain objectif, jamais un bandeau en plus), 3 perte GPS (sur la carte de manœuvre), 4 recalcul (texte discret dans le panneau). Perte réseau seule : aucun message en roulant. Perte OBD2 : « Dernière lecture 72 % il y a 4 min » puis « estimé ».
- **À la borne** : niveau estimé ou mesuré avec sa marge, cible du plan, prochaine étape, « Reprendre le trajet », « Saisir le niveau affiché ». Aucun minuteur.
- **Arrivée** : « Terminer » principal, avis facultatif, comparaison prévu/mesuré seulement si une mesure existe.
- **Textes** : « OBD2 validé par vous (provisoire) » ne s'affiche plus sur la carte, seulement dans le détail du niveau ; « Voix naturelle recommandée… (choix provisoire) » retiré de la variante des proches.

## 7. Android Auto

Rien n'est copié du téléphone. Modèles de l'hôte uniquement : `NavigationTemplate` (manœuvre, distance, `TravelEstimate` = heure finale recharges comprises), texte de trajet court : « Recharge · Lidl · 15 % » tant qu'un arrêt reste, sinon « Arrivée ≈ 16 % ». La photo du 17/12 montre déjà « Arrivée ≈ 24 % » à la bonne place. À vérifier sur DHU puis S26 Ultra et e-208 : jour/nuit, petit et grand écran, guidage en arrière-plan, arrêt par une autre app (correctif `updateTrip`), Domicile/Travail, aucune saisie en roulant. Une apparition dans le lanceur ne valide pas le guidage.

## 8. Préparation du test interne Google Play (audit, rien d'envoyé)

Exigences relues le 18/12 : test interne ≤ 100 testeurs, invitations par liste d'e-mails, disponible en quelques minutes, pas de revue Android Auto en interne ; compte personnel récent : test fermé 12 testeurs × 14 jours avant la production (le test interne n'y compte pas) ; une personne inscrite au test interne ne reçoit pas en même temps le fermé ; 16 Ko obligatoire pour les mises à jour à partir du 1ᵉʳ février 2027.

| Point | Constat (b81e5a20) | À faire |
|---|---|---|
| Identifiant | `fr.hexoria.volt` ; debug `.debug`, beta `.beta` (signée release) | publier `fr.hexoria.volt` (buildType release), jamais `.beta` sur Play |
| Signature | `secure.properties` absent dans le dépôt (normal) ; clé debug seulement | clé d'importation chez Guillaume, Play App Signing ; aucune clé dans le dépôt |
| Variante des proches | `release` : R8 + shrinkResources, `VOLT_TELEMETRY_ALLOWED=false` | masquer laboratoire OBD2, laboratoire énergétique, simulateur, données de démonstration (aujourd'hui accessibles dans toutes les variantes : un seul `BuildConfig.DEBUG` dans le code Volt) |
| Bundle | `play` plugin présent, AAB jamais produit | `./gradlew :app:bundleGoogleRelease` sur le PC, mapping R8 + symboles natifs + BuildId conservés avec le SHA |
| SDK | min 23, target 36, compile 37, NDK r29 | conforme à la date du jour |
| 16 Ko | ELF arm64 de la candidate 3 : `liborganicmaps`, `libonnxruntime`, `libonnxruntime4j_jni` alignés 16384 | vérifier l'alignement zip de l'AAB (`bundletool dump config`) |
| Taille | APK arm64 189 Mo (World.mwm 65 Mo, liborganicmaps 44 Mo, ONNX 29 Mo) | AAB découpé par ABI ; décider si VoltNav Natural (ONNX) part chez les proches |
| Firebase | `google-services.json` absent : pas de Firebase | garder ainsi |
| Réseau réel | cartes `meta.omaps.app` et `cdn*.organicmaps.app`, MET Norway, transport.data.gouv.fr, Bison Futé, Hugging Face (modèles voix) | notice de confidentialité exacte ; vérifier la variante compilée au proxy avant envoi |
| **Licence des données** | `.mwm/.bin` sous la licence binaire Organic Maps : rebranding = **accord écrit**, mention « © OpenStreetMap and Organic Maps » avec liens sur la carte, dans À propos et le menu | **bloquant**, même pour 5 proches : brouillon de courriel à legal@organicmaps.app (non envoyé, à valider), ou voie de données indépendante (étude PR #36) |
| Clés OSM | `private.h` contient les identifiants OAuth OSM d'Organic Maps | créer l'application OSM de VoltNav ou désactiver l'édition dans la variante des proches |
| Android Auto | catégorie NAVIGATION, `automotive_app_desc` présents ; opt-in automatique au premier envoi | test sur le vrai canal Play une fois publié ; l'absence de revue en interne n'est pas une validation |

## 9. Bilan des tests de cette phase

| Niveau | Fait ici | Résultat |
|---|---|---|
| JVM / Robolectric | rien de nouveau ; lecture des captures existantes | — |
| Émulateur | rien de lancé (PC réservé à l'Alpha 4) ; preuves des campagnes 3 et 4 | voir §2 |
| DHU | rien | — |
| Téléphone | rien | — |
| Voiture | photo du 17/12 seulement | — |
| Google Play | rien ; ELF 16 Ko vérifié sur l'APK candidate 3 | conforme |

Blocages à la distribution : licence des données Organic Maps, défauts 1-2-3 (fil Alpha 4), outils de développement visibles, identifiants OSM, absence de bundle signé et de compte Play prêt.

## 10. Lots proposés après validation (branche dédiée issue du SHA validé)

A première minute et recherche → B préparation (priorité) → C guidage, recharge, arrivée → D cohérence et textes → AA → Play. Chaque lot : commits séparés réversibles, tests JVM de présentation (`StepLine`, priorités, états de calcul, révision de route), captures Robolectric 360×640, 412×915, 915×412, sw600dp, jour/nuit, police 100/130/200 %, puis **une seule** campagne émulateur en fin d'intégration et un rejeu ciblé des échecs.

## 11. Verdicts

- **Prêt pour essai par Guillaume** : non pour l'Alpha 4.5 (rien n'est intégré). La direction graphique est prête à être examinée.
- **Prêt pour test interne auprès des proches** : non. Licence des données, défauts 1-3, outils de développement, bundle et compte Play manquent.

## 12. Ce qui manque pour qu'un proche choisisse VoltNav spontanément

Franchement : la confiance plus que l'apparence. Aujourd'hui un proche verrait un premier lancement qui demande la position sur un écran gris, un volet qui propose un trajet que l'app refuse ensuite, et un trajet qui peut disparaître après une recharge. Tant que ces trois moments ne sont pas fiables, aucune finition ne le fera revenir. Ensuite viendra l'avantage que Google Maps n'a pas : savoir, d'un coup d'œil et sans OBD2, où recharger et avec combien on arrive, avec des chiffres qui restent les mêmes sur le téléphone, dans la notification et dans la voiture. C'est l'objet de la ligne d'étape. La recherche (lieux absents d'OSM) et l'absence de trafic en temps réel resteront les deux raisons de rouvrir son GPS habituel.

## Fichiers

- Planches : `planches/planche-avant-apres.png`, `planche-A-contre-B.png`, `planche-jour-nuit.png`, `planche-parcours.png`, `planche-paysage.png`
- 18 maquettes : `maquettes/s01.png` à `s18.png`, sources `maquettes/index.html`, `gen.py`, `render.js`, `boards.py`
- Fiche de test des proches : `FICHE_TEST_PROCHES.md` ; procédure Play : `PLAY_TEST_INTERNE.md`
