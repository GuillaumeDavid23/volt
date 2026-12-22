# Alpha 3 : fiabilisation de la planification des trajets électriques

Rapport de contre-expertise du chantier ouvert le 17/12/2026 après l'essai S26 « ma position → Royan » (681 km,
e-208 2020, batterie 96 %). Branche `claude/project-thread-ib40yx` (PR #43, vers `integration/alpha-3`).
Commits : `decf8fc6` (planificateur, noyau de préparation), `d1c04b77` (cycle unique, volet, reprise),
`b8111fb0` (téléchargement des cartes).

**Statut honnête** : tout ce qui suit est vérifié par tests JVM/Robolectric, compilation et CI. Rien n'est encore
vérifié sur émulateur avec navigation réelle dans les écrans, ni sur téléphone, ni dans Android Auto. Les chiffres
de performance « avant/après » sur appareil restent à mesurer (§6).

## 1. Causes trouvées dans le code (avant correction)

| Symptôme de l'essai | Cause établie |
|---|---|
| Itinéraire affiché puis remplacé, plusieurs calculs | La préparation construisait un premier itinéraire, puis le reconstruisait avec les recharges : deux constructions natives, la première publiée comme résultat et « Démarrer » actif dès la première. |
| Batterie demandée après coup, calcul fait à 100 % | Sans niveau connu, aucune planification n'était lancée ; le sélecteur ne faisait que rafraîchir l'affichage, sans relancer le calcul. |
| Plan d'un autre trajet réutilisé | `plannedFor` ne comparait que la destination (ni départ, ni véhicule, ni batterie, ni préférences). |
| Recharges dupliquées ou perdues | Les arrêts automatiques étaient reconnus par leur titre. |
| « Il manque 161 % » en rouge pendant le calcul | Le message d'autonomie insuffisante s'affichait sur l'itinéraire intermédiaire, avant que les recharges soient ajoutées. |
| Arrêts superflus | Dans `EVRoutePlanner`, un `break` arrêtait l'exploration dès qu'une borne était hors de portée, masquant les bornes suivantes atteignables ; une borne pouvait devenir un arrêt sans recharge. Test `anOutOfReachChargerDoesNotHideALaterOne` : échoue avec l'ancien code, passe avec le nouveau. |
| Noms illisibles (« LFR3108EVCP02 », « Tohmo/83989879-… ») | Le nom IRVE brut était affiché ; ce sont des identifiants de point de charge. |

## 2. Corrections

- **Planificateur** (`libs/ev/.../EVRoutePlanner.kt`) : borne inférieure d'énergie par suffixe au lieu du `break` ;
  une borne n'est un arrêt que si la voiture y recharge ; pénalité perçue de 20 min par arrêt supplémentaire (dans le
  coût de recherche seulement, jamais dans le temps affiché) ; élagage à 3 bornes par fenêtre de 2 km (réseau
  préféré, puissance utile, détour) ; mémoire des durées de charge ; `PlannerMetrics` à chaque calcul.
- **Cycle unique** (`trip/TripPreparation.kt`, `app/VoltTripPrep.kt`) : états Calcul → Batterie demandée → Planification
  → Vérification → Prêt / Impossible. Chaque demande a une génération ; une réponse d'une génération périmée est
  ignorée. La clé `TripKey` couvre départ, destination, étapes, véhicule, capacité utile, niveau et sa provenance,
  profil, variante, préférences et version des bornes. « Démarrer » n'est actif qu'à l'état Prêt.
- **Batterie avant calcul** : OBD2 frais validé, sinon dernière estimation, sinon question avec un sélecteur prérempli.
  100 % seulement sur « Simuler une batterie pleine », jamais enregistré comme mesure. Changer le niveau relance la
  planification sans recréer l'itinéraire.
- **Vérification routière** (`trip/PlanCheck.kt`) : le plan est revérifié portion par portion sur l'itinéraire final
  réellement construit (arrêts replacés par position) ; si une portion passe sous 5 %, nouvelle planification avec
  marge relevée, au plus 2 fois, puis état « Impossible » avec un message simple. Un itinéraire n'est jamais déclaré
  faisable parce qu'il porte des symboles de recharge.
- **Arrêts automatiques** (`app/VoltAutoStops.kt`) : registre par position et identifiant de borne, plus de
  reconnaissance par titre ; les étapes de l'utilisateur sont conservées ; « Retirer » exclut la borne et relance la
  vérification.
- **Volet de trajet en 3 niveaux** (`app/ui/VoltTripPanel.kt`) : compact (temps total recharges comprises, distance,
  coût, batterie à l'arrivée, arrêts), intermédiaire (conduite/recharge, alternatives), détaillé (chronologie :
  nom lisible ou réseau, km, puissance borne et voiture, niveaux, durée, coût, « disponibilité inconnue », barre).
- **Plan par alternative** (`app/VoltRouteAlternatives.kt`, JNI `nativeGetRouteVariantEnergyProfile`) : chaque
  itinéraire proposé reçoit son propre plan de recharge ; la comparaison se fait sur le temps total recharges comprises.
- **Messages** : plus de pourcentage manquant ; aucune alerte rouge tant que la planification peut résoudre.
- **Téléchargement des cartes** (`app/maps/VoltMapsDownload.kt`, `libs/ev/maps/DownloadEta.kt`) : une seule fenêtre,
  octets faits et restants, régions prêtes, durée restante seulement quand le débit est stable (fenêtre 30 s, au
  moins 10 s, écart ≤ 50 %), arrêt et reprise sans perdre les régions finies.
- **Reprise de trajet** (`trip/TripResume.kt`, `app/VoltTripResume.kt`) : instantané local écrit toutes les 60 s en
  navigation (destination, étapes, recharges faites et restantes, véhicule, position, batterie et provenance, session
  de recharge). Au lancement : rien pour un trajet terminé, annulé ou trop ancien (24 h, 36 h si recharge en cours) ou
  si l'on s'est éloigné ; sinon « Reprendre votre trajet vers … ? ». La reprise réutilise la restauration d'Organic Maps
  (points déjà passés conservés). Recharge interrompue : niveau repris à l'estimation prudente, sans supposer que la
  charge a continué.
- **Reprise après recharge** : en navigation, la fin de recharge revérifie la suite (`VoltChargeReplan`) et modifie
  les arrêts sans quitter le guidage ; la préparation n'est pas rejouée (le cycle ne s'applique qu'en planification).
  Si l'app a été fermée pendant la recharge, la carte de reprise rouvre l'écran de recharge.

## 3. Trajet Royan : tableau des recharges

Corridor autoroutier synthétique de 681 km à 118 km/h passant par les points de l'essai, bornes réelles du pack IRVE
embarqué, e-208 2020 (`RoyanScenarioTest`, sortie via `VOLT_SCENARIO_OUT`). Ce n'est **pas** l'itinéraire routier
réel : il sert à juger le planificateur seul.

Départ 96 % : 4 arrêts, conduite 363 min, recharge 136 min, total 499 min, arrivée 15 %.

| Portion | km | kWh/100 | Niveau départ → arrivée | Recharge jusqu'à | Durée | Borne (nom IRVE brut) | kW | Détour |
|---|---|---|---|---|---|---|---|---|
| 1 | 0 → 133 | 20.9 | 96 → 36 % | 73 % | 24 min | LFR3108EVCP02 | 120 | 1.3 km |
| 2 | 133 → 262 | 22.3 | 73 → 11 % | 75 % | 34 min | Tohmo/83989879-… | 150 | 1.2 km |
| 3 | 262 → 396 | 22.3 | 75 → 10 % | 86 % | 46 min | NORAUTO – Tours St-Cyr-sur-Loire | 150 | 0.3 km |
| 4 | 396 → 553 | 22.3 | 86 → 10 % | 73 % | 32 min | IZIVIA FAST – Saint-Maixent | 150 | 2.5 km |
| 5 | 553 → 681 | 20.8 | 73 → 15 % | — | — | destination | — | — |

Justification : à ~22,3 kWh/100 km, une charge 10 → 90 % couvre ~166 km ; 681 km depuis 96 % imposent au moins
4 arrêts. L'essai du 17/12 en proposait 5. Sans pénalité d'arrêt le planificateur en propose 5 à 6 (489 min) ;
avec 20 min de pénalité perçue, 4 arrêts (500 min, +11 min). Choix retenu : moins d'arrêts pour ~2 % de temps.

Autres départs : 20 % → 5 arrêts, 535 min ; 50 % → 5 arrêts, 520 min (deux arrêts proches à 77 et 133 km, faute de
borne rapide entre 133 et 262 km sur ce corridor) ; 100 % → 4 arrêts, 497 min.

Critique : la recharge à 86 % de l'arrêt 3 (46 min) vient d'un trou de 157 km dans le corridor ; sur la route réelle,
le résultat dépend des bornes effectivement accessibles dans le sens de circulation (§5).

Métriques : 940 bornes candidates, 329 utilisables, 163 gardées, ~165 états explorés, 3 à 25 ms de recherche. Le
planificateur n'est pas la source de lenteur ; la double construction native de l'itinéraire l'était (§6).

## 4. Points ajoutés le 17/12 10h19

| Point | État |
|---|---|
| Reprise naturelle après recharge | Fait (§2), à vérifier sur émulateur puis route. |
| Vrai plan énergétique par itinéraire | Fait (§2). |
| Intelligent vs standard | Protocole §7 ; aucun changement de défaut avant les mesures. |
| Gares de péage OSM ↔ grilles | Non mesuré : Overpass inaccessible depuis le cloud le 17/12 (serveurs en erreur). Mesure prévue sur émulateur via le journal `VoltToll` (`booths … unmatched …`), §8. |
| Matrice OBD2 | Inchangée : `docs/volt/OBD2_COMPATIBILITY.md` (aucune donnée nouvelle). |
| APK = artefact CI | Procédure §9, appliquée à l'APK livré. |

## 5. Limites connues

- Accessibilité réelle (sens de circulation, aire de l'autre côté, demi-tour) : vérifiée sur l'itinéraire reconstruit.
  `RoadDetours` mesure le détour réel de chaque arrêt et écarte une borne qui coûte bien plus que prévu (une fois par
  préparation) ; `PlanCheck` vérifie l'énergie portion par portion.
- Disponibilité des bornes : état QualiCharge téléchargé sur demande, utilisé seulement s'il a moins de 15 min et
  pour une arrivée dans les 30 min ; sinon inconnue (affichée comme telle).
- Péages : seules les grilles APRR et AREA sont embarquées ; ailleurs le prix reste « inconnu ».
- Après une reprise de trajet, « Démarrer » reste manuel.
- Android Auto : non essayé.
- Les niveaux et durées de charge sont des estimations (courbe du profil véhicule), jamais des mesures.

## 6. Performances et rejeux sur émulateur

Émulateur x86_64 (Android 17, rendu swiftshader) sur le PC de Guillaume, 17/12. Un téléphone réel sera plus rapide ;
ces durées servent à comparer, pas de cible absolue.

| Royan à 96 % (948d7d72) | Sans carte au départ | Orne déjà installée |
|---|---|---|
| Premier itinéraire (sans recharges) | 736 km, 7 h 19, 58,6 s | 713 km, 6 h 44, 56 s |
| Stations le long + plan de recharge | 0,2-0,4 s + ~1,4 s | idem |
| Détours routiers réels des arrêts | [2, **40**, 4, 1] km → borne écartée, nouveau plan | [3, 1, 4, 1] km |
| Itinéraire par les bornes | 98 s puis 102 s (3 constructions) | 68 s (2 constructions) |
| Résultat | 743 km, 9 h 48, 4 arrêts, 15 % | 721 km, 4 arrêts, 15 % |

Constats :
- « Démarrer » reste gris jusqu'au résultat final ; aucun « il manque X % » ; plus de texte tronqué.
- Le temps est dans les constructions natives (≈ 1 min sans arrêts, ≈ 1,5 min avec 4 arrêts sur émulateur), pas dans
  le planificateur.
- Rejeux sur 40c399fb : **plantage natif** à la fin du téléchargement des cartes (désabonnement pendant la
  notification du stockage), corrigé dans 178c30a7 et vérifié sur 948d7d72 ; deuxième fenêtre de cartes pour l'Orne,
  remplacée par un téléchargement silencieux pour le même trajet (≤ 200 Mo).
- Les 782 km de 40c399fb venaient d'un premier itinéraire calculé sans l'Orne (+23 km) et d'une borne à 40 km de
  détour réel : la validation routière (`RoadDetours`, 948d7d72) l'écarte désormais.
- Limite restante : partant sans carte, le couloir initial est celui qu'Organic Maps trouve avec les cartes
  disponibles ; 743 km au lieu de 721 km quand l'Orne est déjà là.
- Mesures avant/après sur l'APK 06759a5b et sur téléphone : à faire.

Rejeux à 20 % et 50 % sur 948d7d72 : quatre anomalies, corrigées en 3842bd7c et a383f3a0 (rejeu demandé) :

| Constat | Cause | Correction |
|---|---|---|
| 20 → 50 % : calcul bloqué, « Démarrer » gris, arrêts numérotés 1, 3, 4, 5, 6 | Le cœur annule (`Cancelled`) un calcul passant deux fois au même endroit ; aucun écouteur Volt ne voyait les échecs, rien ne relançait | `RouteBuiltListener.onRouteFailed` ; arrêts reconnus à 30 m près et jamais posés sur un autre point ; un second essai propre, puis réponse finale « trajet par les bornes non calculé » |
| 96 → 20 % : la fiche garde l'ancien plan (4 arrêts, 743 km) | Un plan infaisable ne retirait pas les arrêts du plan précédent | Les arrêts VoltNav sont retirés et l'itinéraire recalculé une fois |
| 20 % à froid : aucun plan, aucun guidage possible | Marge de 10 % à la première borne, hors de portée depuis 20 % | Si aucun plan n'existe, première borne atteinte avec une marge réduite (6 %, au-dessus du plancher de 5 %), signalée dans la fiche ; `PlanCheck` juge ce premier tronçon avec cette marge |
| Toute réponse « infaisable » bloque « Démarrer » | Choix de conception | Le guidage reste possible, averti, sans recharge prévue : une application de navigation ne doit pas refuser de guider |

Rejeu 3842bd7c : 50 %, 96 → 20 % et 100 % corrects (5 arrêts sans trou, 744 km ; plus de restes d'ancien plan). À 20 %
à froid, aucun plan même avec la marge réduite : l'itinéraire réel passe par Amiens et Chartres, sans borne rapide
atteignable sur le couloir. D'où, en 44ed4b43, « Recharger d'abord à … » : la borne rapide DC proche du départ,
atteignable avec ≥ 6 %, qui rapproche le plus de la destination (`FirstCharger`), ajoutée comme étape du conducteur.
Rejeu 44ed4b43 : bouton correct (Ville-le-Marclet, A16), mais l'arrêt planifié au même endroit était écarté puis exclu,
et le plan retombait à 0 arrêt. Corrigé en 1925867b : un arrêt planifié sur une étape du conducteur s'y fait. Même
commit : « Reprendre » relance le guidage dès que le trajet est prêt (il rouvrait la préparation). Rejeu en attente.

Péages sur départ rural → Royan : 11 gares lues (Roumois, Maresché, Tours, Chambray, Saintes), toutes non reconnues. C'est
attendu : l'A28 et l'A10 sont exploitées par ALIS, Cofiroute et ASF, dont les grilles ne sont pas embarquées (seules
APRR et AREA le sont). La fiche le dit désormais. Les gares en double (deux nœuds de carte pour une gare) étaient lues
comme une entrée et une sortie : dédoublonnées, et « Péage du », « Péage d' » reconnus comme préfixes.

## 7. Protocole Intelligent vs standard

Mêmes 10 trajets (dont Royan, 128 km, urbain, péri-urbain, montagne), chaque profil, même véhicule et niveau : temps
total recharges comprises, distance, part de petites routes, énergie, nombre d'arrêts. Le profil Intelligent ne
devient défaut que s'il ne dégrade pas le temps total de plus de 3 % ni n'augmente la part de petites routes.

## 8. Contrôle des péages

20 trajets sur APRR/AREA ; pour chacun, noter les gares lues et `unmatched`. Taux attendu : ≥ 90 % des gares
reconnues ; toute gare non reconnue laisse le prix « inconnu » (jamais d'approximation).

## 9. Vérification de l'APK livré

L'APK livré est l'artefact du run CI de la tête testée : téléchargement par `gh api …/actions/artifacts/<id>/zip`,
`sha256sum` complet comparé à la copie livrée, `aapt2 dump badging` pour vérifier que le versionCode dépasse celui de
l'Alpha 2 stabilisée (26121703).
