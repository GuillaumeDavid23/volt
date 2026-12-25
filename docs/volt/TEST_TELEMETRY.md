# Télémétrie de test VoltNav

Serveur privé et collecte dans l'app pour analyser automatiquement les trajets d'essai : erreurs de prévision énergétique, crashs, performances, liaison OBD2, comparaison des versions. **Réservée aux tests, volontaire, désactivée par défaut, absente des versions publiques.** À ne pas confondre avec [TELEMETRY.md](TELEMETRY.md), qui décrit le contrat des données du véhicule à l'intérieur de l'app.

| Partie | Emplacement | Tests |
|---|---|---|
| Cœur Kotlin pur (file, lots, confidentialité, crash, rapports de plantage, journal) | `android/libs/ev/.../ev/telemetry` | JVM : `TelemetryPolicyTest`, `PersistentQueueTest`, `TelemetryUploaderTest`, `VoltTelemetryTest`, `FrameStatsAndExitFilesTest`, `CrashReportsAndJournalTest` (34 tests) ; `TesterFailuresServerTest` : du téléphone au vrai code du serveur, avec coupure et réponse perdue |
| Intégration Android (consentement, envoi, collecteurs, état) | `android/app/.../app/telemetry` | compilation, ktlint, detekt ; **pas encore essayée sur téléphone ni sur émulateur** |
| Serveur, analyses, tombstones, rapports, dashboard | `tools/volt/telemetry` | `python3 -m unittest discover -s tools/volt/telemetry` (24 tests) ; dashboard vérifié par captures sur données synthétiques |
| Déploiement | `tools/volt/telemetry/deploy` | **en ligne** sur le VPS depuis le 17/12 21h07 (`https://volt.hexoria.fr/telemetrie/`, code de la PR 66) ; rapports de plantage et analyses du §7 à redéployer |

## 1. Principes

- **Non bloquant** : `VoltTelemetry.emit` teste un drapeau, applique l'échantillonnage, dépose l'enregistrement dans un tampon borné (4 096) et rend la main. Encodage, filtrage et écriture disque sur un fil de fond de basse priorité ; envoi sur un autre fil, une requête par minute au plus. Tampon plein : l'enregistrement est perdu et compté (`overflowed`), jamais d'attente.
- **Hors ligne d'abord** : enregistrements écrits dans `files/telemetry/queue/seg-N.jsonl` (32 Mo max, les plus anciens supprimés et comptés), envoyés plus tard. Survit aux redémarrages ; une ligne coupée par un crash est ignorée.
- **Sans doublon** : chaque enregistrement a un `id` unique (`<session>:<seq>`) ; le serveur ignore un `id` déjà reçu. Un lot renvoyé après une réponse perdue ne crée rien.
- **Rien ne revient vers l'app** : la télémétrie ne modifie aucun paramètre énergétique, aucune décision de navigation. La calibration reste locale (fil Alpha 4) ; le serveur ne fait qu'observer.
- **La navigation ne dépend jamais du serveur** : serveur absent, injoignable ou jeton refusé = les données attendent sur le téléphone (backoff 30 s → 30 min).

## 2. Confidentialité

- Proposée seulement si `BuildConfig.VOLT_TELEMETRY_ALLOWED` (builds **debug** uniquement ; `false` en release et beta). Désactivée par défaut, activation après un dialogue de consentement (version de consentement 1 : un changement de la liste des données redemande l'accord).
- Écran : Réglages › Confidentialité et diagnostic › Télémétrie de test (`VoltTelemetryActivity`).
- **Positions** : arrondies à 0,01° (≈ 1 km) par défaut, « aucune » possible, **précises seulement après une autorisation spécifique** (second dialogue). Le serveur arrondit à nouveau si la session n'a pas déclaré `PRECISE`.
- **Jamais collecté** : nom, lieux enregistrés (Domicile, Travail, favoris), recherches, adresses, identifiants Bluetooth (MAC, nom d'appareil), VIN, plaque, IMEI, jetons, mots de passe. Double filtre par mots de clé (`TelemetryPolicy.DENIED_WORDS` dans l'app, même liste dans `store.py`) : `token`, `name`, `address`, `home`, `work`, `search`, `mac`, `vin`… Le jeton de l'appareil ne sert qu'à l'en-tête HTTP.
- **Pseudonymes** : `Pseudonym.of(sel, valeur)` = SHA-256 tronqué avec un sel aléatoire propre à l'installation. « Nouvel identifiant pseudonyme » change le sel : les données suivantes ne sont plus reliables aux précédentes.
- **Conservation** : purge horaire de tout ce qui a été reçu il y a plus de `RETENTION_DAYS` jours (30 par défaut, 1 à 365). **Suppression** : « Supprimer mes données sur le serveur » dans l'app (`DELETE /v1/me/data`), ou administrateur (`DELETE /v1/sessions/{sid}`, `DELETE /v1/devices/{id}/data`, `manage.py delete-*`). Désactiver la télémétrie efface aussi la file locale non envoyée.
- **Corpus d'essais** (niveau `corpus`, accord séparé, pas déployé) : `corpus.py` garde 365 jours un extrait d'énergie par trajet terminé, sans lieu ni date. `GET /v1/corpus` (jeton `tests` ou admin) répond `{"schema":1,"trips":[…]}` : un champ absent est inconnu, jamais 0 ; `group` distingue les téléphones dans une seule réponse. Un essai ne doit afficher que des chiffres d'ensemble.
- **Accès** : HTTPS public `https://volt.hexoria.fr/telemetrie/` derrière Caddy (certificat Let's Encrypt, HSTS), limitation de débit, bannissement après 10 jetons faux ; aucune donnée lisible sans jeton. Jetons individuels stockés hachés (SHA-256), révocables immédiatement, rôles séparés (appareil = écriture seule, lecteur = lecture seule, admin = lecture + suppression).
- **Adresse préconfigurée** dans les APK de test (`VOLT_TELEMETRY_DEFAULT_URL`, debug seulement) : l'adresse seule, **jamais de jeton** ; le jeton de l'appareil est collé par l'utilisateur dans l'écran et reste dans les préférences privées de l'app.
- **Rapports de plantage** (consentement à part, case décochée par défaut, interrupteur « Envoyer les rapports de plantage » révocable) : texte de la sortie anormale ou du crash Java, tombstone natif `.pb` (compressé, 2 Mo au plus avant compression, côté serveur 4 Mo décompressé), et les 10 dernières minutes du journal d'événements VoltNav avant la sortie. Le tombstone contient des journaux système (logcat de l'app) : il est stocké tel quel sur le serveur, lisible seulement avec un jeton lecteur, purgé à 30 jours. Le texte rendu par le serveur ne garde ni registres, ni dump mémoire, ni table des bibliothèques chargées.
- **Plantages antérieurs au consentement** : jamais envoyés automatiquement. Bouton « Envoyer les plantages déjà enregistrés » (avec confirmation) : envoie une fois ceux encore présents dans `files/diagnostics/`. Ensuite, seuls les plantages postérieurs à l'accord partent tout seuls.
- **Révocation** : désactiver arrête l'envoi avant le segment ou le rapport suivant (une requête déjà partie peut aboutir), efface la file locale et le journal ; retirer l'accord « plantages » arrête leur envoi au rapport suivant.
- Publique un jour : la télémétrie distante reste absente (drapeau `false`), sauf nouvelle décision explicite de Guillaume.

### Dépôt public

Le dépôt est public et un fichier publié ne peut plus être repris. On n'y écrit donc jamais le lieu, le jour, l'heure ni l'identifiant d'un vrai trajet, ni dans un document, ni dans un essai, ni dans un message de commit ou de PR. On dit « un trajet réel », « départ rural ». Aucune donnée d'un testeur n'y entre, même transformée.

- `tools/volt/trip_privacy_check.py` le vérifie à chaque PR. `VOLT_PRIVATE_WORDS` lui donne un fichier local de mots à refuser en plus, qui reste hors du dépôt. Une ligne sans rapport avec un trajet porte la marque `trip-privacy: ok`.
- Les trajets réels sont rejoués par [`tools/volt/energy_bench`](../../tools/volt/energy_bench/README.md), sur une machine privée. Seuls des chiffres de groupe en sortent.

## 3. Interface pour les producteurs (fil Alpha 4 et autres)

Un seul appel, n'importe quel fil :

```kotlin
VoltTelemetry.emit(TelemetryTypes.ENERGY_PREDICTION, mapOf(
    "trip" to tripId, "engine_version" to "energy-2.0",
    "soc_arrival_pct" to 34.0, "soc_arrival_prudent_pct" to 31.0, "reason" to "initial",
))
if (VoltTelemetry.active) VoltTelemetry.emit(TelemetryTypes.ENERGY_CONTRIB, mapOf("trip" to tripId, "contrib" to contribMap()))
```

Règles : clés en `snake_case`, unité en suffixe (`_pct`, `_kwh`, `_wh`, `_wh_km`, `_kw`, `_v`, `_a`, `_c`, `_m`, `_mps`, `_ms`), valeurs nombres, booléens, énumérations ou chaînes courtes (160 caractères), au plus 3 niveaux d'imbrication ; `lat`/`lon` seulement au premier niveau. Un nouveau type n'exige aucun changement serveur (motif `^[a-z][a-z0-9_.]{0,47}$`), seulement une ligne dans `tools/volt/telemetry/event_schema.json`. Une valeur estimée est nommée comme telle (`est_…`, `soc_source`, `trust`) : jamais présentée comme mesurée.

Échantillonnage appliqué dans `emit` (`TelemetryTypes.MIN_INTERVAL_MS`) : `gps` 1 s (5 s hors navigation, côté hôte), `vehicle` 10 s, `energy_sample` 5 s, `energy_prediction` 15 s, `energy_contrib` 60 s, `obd_sample` 1 s, `weather` 5 min, `perf` 10 s, `memory` 60 s, `gfx_error` 5 s, `error` 1 s ; les autres à chaque événement. Un enregistrement qui porte un champ `signal` est échantillonné par type **et** par signal (`obd_sample` : un cycle e-CMP lit tension et courant à quelques ms d'écart, les deux sont gardés). Les compteurs de pertes repartent de zéro à chaque session.

| Type | Producteur | Champs principaux |
|---|---|---|
| `session_start` / `session_end` | hôte | version, commit, build, profil véhicule, capacité utile, pseudonymes, modèle de téléphone, SDK, précision des positions ; compteurs de pertes |
| `trip_start` / `trip_end` | moteur énergétique (Alpha 4) | `trip`, `engine_version`, `soc_start_pct`, `soh_pct`, `usable_kwh`, `soc_pred_end_pct` ; `soc_end_pct`, `distance_m`, `duration_ms`, `reason`. Voiture à carburant : `powertrain`, `fuel`, `fuel_start_l`, `fuel_pred_l`, `fuel_end_l`, `fuel_source`, et `fuel_used_l` seulement entre deux niveaux lus ou saisis, sans plein entre les deux ; aucune valeur de batterie, et un inconnu reste vide, jamais 0 |
| `energy_prediction` | Alpha 4 | `soc_arrival_pct`, `soc_arrival_prudent_pct`, `remaining_m`, `confidence`, `reason` (`initial` sert de référence pour l'erreur du trajet), `remaining_kwh` et `kwh_per_point` (rejeu du trajet), `shown_arrival_pct` et `shown_prudent_pct` (valeurs réellement affichées, après stabilisation, relevées au moment de l'affichage), `shown_raw_pct` et `shown_raw_prudent_pct` (le moteur au même instant), `shown_soc_pct`, `shown_age_ms`, `effective_kwh`, `battery_temp_c`, `charge_need`, `traffic_events`, `traffic_km`, `traffic_no_length` (trafic signalé sur la route, sans effet sur le calcul ; absent = inconnu) |
| `energy_sample` | Alpha 4 (énergie, OBD2) | `soc_pct`, `soc_source`, `soc_trust`, `power_kw`, `voltage_v`, `current_a`, `kwh_used`, `kwh_regen`, `available_kwh`, `battery_temp_c`, `consumption_wh_km`, `est_consumption_wh_km`, `road_class` |
| `energy_contrib` | Alpha 4 | `contrib` : `speed_wh`, `elevation_wh`, `regen_wh`, `weather_wh`, `wind_wh`, `aux_wh`, `temp_wh`, `urban_wh` |
| `calibration`, `weather` | Alpha 4 | état de calibration en lecture ; `temp_c`, `wind_mps`, `wind_dir_deg`, `rain_mm_h`, `source`, `age_ms`, `fallback` |
| `obd_sample`, `obd_link` | Alpha 4 (OBD2) | `signal`, `pid`, `value`, `unit`, `trust`, `valid` ; `state`, `reason`, `moving`, `adapter_kind` |
| `route_recalc`, `charge_plan` | Alpha 4 | `reason`, `from_charge_plan` ; `stops`, `arrival_pct`, `margin_pct` |
| `gps` | hôte | `lat`, `lon`, `alt_m`, `speed_mps`, `accel_mps2`, `bearing_deg`, `accuracy_m`, `nav` |
| `vehicle` | hôte (`VoltVehicle.snapshot()`) | `soc_pct`, `status`, `source`, `trust`, `confidence`, `age_ms`, `uncertainty_pts`, `range_km`, `soh_pct`, températures |
| `aa_connect` / `aa_disconnect` | hôte (`AndroidAutoSession`) | `nav` ; `duration_ms` |
| `perf`, `memory` | hôte | images, saccadées (> 16,7 ms), p50/p95/max ; PSS, tas Java et natif, batterie et température du téléphone, file en attente ; `memory` porte aussi `nav` (guidage), `car` (Android Auto ouvert) et `natural_voice` (modèle VoltNav Natural chargé), pour la recherche de fuites (`reviews/ALPHA4_GLOBAL_REVIEW.md` §8) |
| `crash` | `VoltDiagnostics` → `VoltTelemetry.crash` | exception, message, pile, 100 derniers événements |
| `app_exit` | hôte (fichiers `files/diagnostics/exit-*.txt` de `VoltDiagnostics`) | `reason` (ANR, CRASH_NATIVE, LOW_MEMORY…), `crash`, `description`, `importance`, `pss_kb`, `trace` (ANR) |

Ajouts du 17/12 soir (fil télémétrie) : `session_start` porte `emulator` (vrai sur émulateur) et `crash_reports` ; un enregistrement `queue` toutes les 10 min mesure le **coût de la télémétrie** (`bytes_sent`, `requests`, `cpu_ms` du fil d'écriture, `pending_kb`, `period_s`, pertes). Une session est classée **réelle**, **émulateur** (`emulator`) ou **synthétique** (`synthetic`, données de démonstration) ; toutes les analyses ne prennent que les essais réels sauf paramètre `data=emulator|synthetic|all`.

Liste complète et à jour : `GET /v1/schema` (fichier `event_schema.json`).

Répartition (17/12, convenue avec le fil Alpha 4) : la puissance V×I, l'énergie consommée et récupérée intégrée sans extrapoler les trous et la classification des pertes de liaison OBD2 (arrêt / roulage) sont calculées **dans l'app** par le fil Alpha 4 et émises en `energy_sample` / `obd_link`. Le serveur recalcule l'intégration de son côté (`analysis.integrate_power`, trous > 45 s exclus, couplage tension/courant à moins de 2 s) uniquement pour contre-vérifier.

Producteurs branchés (17/12, intégration des trois chantiers) : `fr.hexoria.volt.app.VoltEnergyTelemetry` (règles pures et testées dans `fr.hexoria.volt.ev.telemetry.EnergyTripTelemetry` / `EnergyTelemetryFields`) :

- **trajet guidé** : `trip_start` dès qu'un niveau de batterie utilisable existe (60 s d'attente au plus), avec `soc_start_pct`, `soc_source`, `vehicle` (même pseudonyme que `session_start`), `engine_version` ; puis `energy_prediction` `reason=initial` (`soc_arrival_pct` = arrivée centrale affichée, `soc_arrival_prudent_pct` = celle des alertes), `periodic` toutes les 15 s, `recalc` après un recalcul (`route_recalc`, `from_charge_plan` quand les arrêts de recharge VoltNav ont changé) ; `trip_end` à l'arrêt du guidage avec `soc_end_pct`, distance parcourue (GPS), `reason` `arrived` à moins de 1 km de la destination. Un niveau **estimé** par le modèle s'écrit `est_soc_start_pct` / `est_soc_end_pct` : il donnerait sinon une erreur nulle par construction ; il n'entre donc pas dans la ligne d'erreur du serveur. Avec des arrêts de recharge devant, l'écran n'affiche pas d'arrivée : `soc_arrival_pct` est vide et `soc_arrival_prudent_pct` reprend l'arrivée du plan (calculée sur l'énergie prudente) ;
- `energy_contrib` (route restante, Wh par cause) au départ et après chaque recalcul ; `weather` au point de la voiture, toutes les 5 min (`source` = `MEASURED`, `FORECAST`, `CACHED_FORECAST` ou `SEASONAL_DEFAULT`, `fallback` vrai pour ce dernier) ; `calibration` à chaque fenêtre d'apprentissage enregistrée ;
- OBD2 (`ObdVehicleDataProvider.measurementListener`) : `obd_sample` par valeur décodée, `energy_sample` à chaque puissance U × I (énergie **dérivée**, `trust=derived`), `obd_link` (`lost` classée, `up` avec le temps de reconnexion). Tant que le signe du courant est inconnu, `energy_sample` ne porte ni `power_kw`, ni `current_a`, ni `kwh_used` / `kwh_regen`, mais `raw_power_kw`, `raw_current_a`, `kwh_positive` / `kwh_negative` ; le serveur n'intègre alors rien (`analysis.power_samples`).

### Trajets avec recharges

Producteur : `VoltEnergyTelemetry` (règles dans `EnergyTelemetryFields.chargePlan`, modèle `PlanArrivals` du contrôle de route). Niveaux en points de SoC, centraux sauf mention.

- `charge_plan` (une fois par trajet guidé dès que le plan contrôlé existe, `reason=initial` ; puis `reason=recalc` quand les arrêts VoltNav changent) : `trip`, `reason`, `stops`, `legs`, `arrival_pct` (arrivée finale centrale), `arrival_prudent_pct`, `margin_pct` (centrale − prudente), et pour chaque portion N = 1… (8 au plus, `legs_truncated` sinon) : `legN_end_m` (distance depuis le départ sur la route finale), `legN_kwh`, `legN_start_pct`, `legN_arrival_pct`, `legN_arrival_prudent_pct`, `legN_depart_pct` (niveau visé à la borne, vide pour la destination), `legN_to_stop`.
- `energy_prediction` avec des arrêts devant : `soc_arrival_pct` reste vide (l'écran n'affiche rien), `plan_arrival_pct` = arrivée finale centrale du plan, `soc_arrival_prudent_pct` = arrivée finale prudente du plan.
- `trip_start` : `effective_kwh`, `capacity_source` (`measured`, `validated_soh`, `catalogue`), `applied_soh_pct` (vide sauf `validated_soh`).
- `trip_end` : `ended_by` (`navigation`, ou `parked` quand la voiture est restée 5 min à moins de 1 km de l'arrivée, guidage ouvert, 4.5.3), `prediction_comparable` (vrai seulement pour un trajet arrivé sans changement d'arrêts VoltNav), `driven_observed_kwh`, `driven_predicted_kwh` (portion roulée, correction en trajet).

Chaque portion part du niveau `legN_depart_pct` de la borne précédente : comparer `legN_arrival_pct` au niveau réel à l'arrivée à la borne N, pas l'arrivée finale à un trajet où le conducteur a chargé autrement.

Le serveur intègre sans franchir un trou de plus de 45 s (même seuil que l'app, `MeasuredEnergyIntegrator.MAX_GAP_MS` : l'e-208 lit tension et courant toutes les 20 s).

## 4. Points d'accroche dans le code existant

`VoltAppStart` (`VoltTelemetryHost.init` avant `VoltDiagnostics.install`, `onCoreReady` pour l'écouteur de position), `VoltSettings` (intent `volt_test_telemetry`), `prefs_main.xml` (entrée après « Partager les rapports de plantage »), `app/src/debug/AndroidManifest.xml` (`VoltTelemetryActivity`, déclarée seulement dans les APK debug depuis l'audit Play P5 ; contrôle `checkXxxPublicApkManifest`), `VoltDiagnostics.writeJavaCrash` (un appel `VoltTelemetry.crash`), `AndroidAutoSession.java` (`onCarSession` dans `onCreate`/`onDestroy`), `app/build.gradle` (`VOLT_TELEMETRY_ALLOWED`, `VOLT_TELEMETRY_DEFAULT_URL` = `https://volt.hexoria.fr/telemetrie` en debug, vide ailleurs).

Rapports de plantage : lus dans les fichiers de `VoltDiagnostics` (`exit-*.txt`, `exit-*.tombstone.pb`, `exit-*.native.log` = dernières lignes natives WARNING+ avant l'abandon, `exit-*.breadcrumbs.log` = API graphique, surfaces téléphone/AA, cycle de vie, trims mémoire, `java-crash-*.txt` ; les deux journaux envoyés en `native_log` / `app_breadcrumbs`, 64 Ko de fin chacun). Le relevé est écrit au démarrage suivant (`recorded by:`), peut-être par un APK plus récent : la version qui a planté se lit dans les BuildId des bibliothèques de l'app (`app_build_ids`, à comparer au `BUILD_ID.txt` de l'artefact CI `VoltNav-native-symbols-arm64-…`) par `CrashReportFiles` (libs/ev), envoyés par `VoltTelemetryHost.sendCrashReports` vers `POST /v1/crash-reports` après chaque envoi de lots. Journal circulaire persistant : `files/telemetry/breadcrumbs.txt` (100 derniers événements, réécrit au plus une fois par lot, supprimé à l'arrêt propre) ; relu au démarrage suivant et joint aux sorties anormales.

## 5. API

Base : `https://volt.hexoria.fr/telemetrie` (variante privée : `https://telemetrie.<tailnet>.ts.net`). Toutes les lectures acceptent `data=real` (défaut) `|emulator|synthetic|all`. Authentification : `Authorization: Bearer <jeton>`. Spécification : `GET /v1/openapi.json`.

| Méthode et chemin | Rôle | Rôle de l'appel |
|---|---|---|
| `GET /healthz` | aucun | vivant |
| `POST /v1/ingest` | appareil | lot `{"schema":1,"batch":"…","events":[…]}`, gzip accepté, 5 000 enregistrements et 4 Mo max ; réponse `{"accepted","duplicates","rejected"}` ; 400/413 = lot refusé définitivement (l'app le supprime), 401/403 = jeton à corriger |
| `GET /v1/me`, `DELETE /v1/me/data` | tout rôle / appareil | identité ; suppression de tout ce que l'appareil a envoyé |
| `GET /v1/stats`, `/v1/schema`, `/v1/openapi.json` | lecteur | comptes, conservation, schéma |
| `GET /v1/sessions?device=&vehicle=&version=&since=&limit=&format=` | lecteur | sessions |
| `GET /v1/sessions/{sid}` | lecteur | résumé, types, trajets |
| `GET /v1/sessions/{sid}/events?type=a,b&trip=&since=&until=&limit=&format=json\|csv\|ndjson` | lecteur | enregistrements bruts |
| `GET /v1/sessions/{sid}/track`, `/energy`, `/obd`, `/report.md` | lecteur | GeoJSON, séries prévu/réel + intégration, OBD2, rapport Markdown |
| `GET /v1/trips`, `/v1/trips/{trip}` | lecteur | trajets avec `error_pts` (prévu − réel à l'arrivée, positif = trop optimiste ; trajets directs terminés seulement), `error_energy_pts` (énergie prévue − énergie réellement utilisée, recharges comprises, **aussi pour les trajets avec recharges**), recharges détectées (hausse mesurée ≥ 2 points), `prudent_held`, fin (`arrived` ou interrompu : pas d'erreur) |
| `GET /v1/crashes` | lecteur | crashs et sorties anormales avec contexte et signature de regroupement |
| `POST /v1/crash-reports` | appareil | rapports `{"reports":[{id, sid, exit_ms, kind, app_version, version_code, commit, exit_text, tombstone_gz_b64, breadcrumbs}]}` ; `id` = nom du fichier sans extension, idempotent |
| `GET /v1/crash-reports`, `/v1/crash-reports/{device}/{id}`, `…/text`, `…/tombstone.pb` | lecteur | liste, détail décodé (signal, cause, message d'abandon, pile du fil fautif avec BuildId, journaux), texte complet, tombstone brut pour `tombstone.py --symbols` |
| `GET /v1/analysis/crash-groups` | lecteur | plantages groupés par signature (crashs Java, sorties anormales, tombstones), versions touchées |
| `GET /v1/analysis/error-trend`, `/conditions`, `/trip-types` | lecteur | évolution de l'erreur par version et par jour ; erreur selon froid, vent, vitesse, dénivelé ; consommation par type de trajet (ville, route, voie rapide) |
| `GET /v1/analysis/memory`, `/android-auto`, `/telemetry-cost`, `GET /v1/sessions/{sid}/memory` | lecteur | mémoire par version et par session ; stabilité Android Auto ; coût mesuré de la télémétrie |
| `GET /v1/analysis/prediction-errors?group=vehicle,engine_version` | lecteur | erreur moyenne, médiane, absolue, relative, part de trajets où la prévision prudente a tenu |
| `GET /v1/analysis/performance`, `/obd`, `/versions` | lecteur | performances par version, liaison OBD2, comparaison des versions |
| `GET /v1/report.md?since=` | lecteur | rapport global pour les agents |
| `DELETE /v1/sessions/{sid}`, `DELETE /v1/devices/{id}/data` | admin | suppressions |

`format=csv` est disponible sur toutes les listes.

## 6. Accès des agents (contre-expertises)

Lecture seule par un **jeton lecteur** dédié à chaque agent (`manage.py add-reader "agent contre-expertise"`), révocable à part. Depuis une session cloud du projet, le tailnet est déjà joignable (nœud `tag:voltnav-agent`, voir le canal du tableau de suivi) une fois la règle de la §7 ajoutée. Exemples :

```bash
H="Authorization: Bearer $VOLT_TELEMETRY_READ_TOKEN"; B=https://volt.hexoria.fr/telemetrie   # ou https://telemetrie.<tailnet>.ts.net (§7.2)
curl -s -H "$H" "$B/v1/report.md"                                      # synthèse
curl -s -H "$H" "$B/v1/analysis/prediction-errors?group=vehicle,engine_version"
curl -s -H "$H" "$B/v1/sessions?limit=20" | jq '.[0].sid'
curl -s -H "$H" "$B/v1/sessions/<sid>/report.md"                       # rapport d'un essai
curl -s -H "$H" "$B/v1/sessions/<sid>/events?type=energy_sample,obd_sample&format=csv" > essai.csv
```

Ne jamais copier de positions précises ni de jeton dans un rapport, une PR ou la mémoire du projet. Une donnée de la télémétrie reste une mesure d'essai : la qualifier (mesure OBD2 validée, estimation, saisie) comme le fait l'app.

## 7. Déploiement

### 7.1 Serveur officiel : VPS, HTTPS public (choix de Guillaume, 17/12/2026)

Adresse : `https://volt.hexoria.fr/telemetrie/`. `volt.hexoria.fr` est le domaine unique de VoltNav (décision du 18/12) : la racine sert le site officiel, `/l/` et `/.well-known/assetlinks.json` les liens d'application, `/cartes/` et `/packs/` restent réservés ; le bloc Caddy `/telemetrie` passe avant celui du site et ne change pas. Le conteneur ne publie aucun port : le Caddy déjà en place sur le VPS le joint par son réseau Docker et gère le certificat Let's Encrypt. Protections : jeton obligatoire sur toute l'API, 120 requêtes par minute et par adresse, adresse refusée 15 min après 10 jetons faux, suppressions d'administration refusées en HTTP (Caddy et serveur ; seulement `manage.py` sur le VPS), corps limité à 4 Mo, conteneur en lecture seule sans privilèges (256 Mo, 64 processus). Le dashboard n'affiche rien sans jeton.

1. Fichiers dans `/opt/voltnav/telemetry` (`git archive FETCH_HEAD tools/volt/telemetry | ssh vps 'tar -x -C /opt/voltnav/telemetry --strip-components=3'`), utilisateur système `voltnav` propriétaire de `deploy/telemetry-data`.
2. `deploy/.env` (chmod 600, modèle `env.example`) : `TEL_UID`/`TEL_GID` de `voltnav`, `RETENTION_DAYS=30`, `CADDY_NETWORK` = réseau Docker du conteneur Caddy (`docker inspect <conteneur caddy> --format '{{json .NetworkSettings.Networks}}'`).
3. DNS : enregistrement A `volt.hexoria.fr` → IP du VPS (et AAAA si IPv6).
4. `docker compose -p voltnav-telemetry -f compose.public.yaml up -d --build`.
5. `cp deploy/voltnav-telemetry.caddy /opt/caddy-sites/`, `caddy validate` puis `caddy reload` dans le conteneur Caddy (rechargement à chaud, sans couper les autres sites).
6. Pare-feu : `ufw allow 22/tcp`, `80/tcp`, `443/tcp`, `443/udp`, puis `ufw enable` (Docker contourne ufw pour les ports qu'il publie : n'en publier aucun autre).
7. Jetons : `docker exec voltnav-telemetry python3 manage.py add-device "S26 Ultra Guillaume"`, `add-admin "Guillaume"`, `add-reader "agents"`. Affichés **une seule fois**.
8. Téléphone : Télémétrie de test → adresse `https://volt.hexoria.fr/telemetrie`, jeton de l'appareil, « Tester la connexion », puis activer. Pas besoin de Tailscale.

Agents : `B=https://volt.hexoria.fr/telemetrie` dans les exemples de la §6, jeton lecteur dans le secret `VOLT_TELEMETRY_READ_TOKEN`.

Mise à jour (par Guillaume, sur le VPS) : `git archive` comme en 1 depuis la branche voulue, puis `cd /opt/voltnav/telemetry/deploy && docker compose -p voltnav-telemetry -f compose.public.yaml up -d --build`. La base se met à jour seule (colonnes ajoutées au démarrage, rien de supprimé).

Symboles natifs : `python3 tombstone.py rapport.pb --symbols <dossier des .so non strippés>` résout les adresses par BuildId (`llvm-symbolizer` ou `addr2line`). Bibliothèques non strippées de chaque APK de test : artefact CI `VoltNav-native-symbols-arm64-<versionCode>-<sha>` (60 jours).

### 7.2 Variante privée Tailscale (NAS ou VPS)

Conteneur Python + conteneur Tailscale (`compose.yaml`, `serve.json`), rien publié sur le réseau local.

1. Copier `tools/volt/telemetry` dans un dossier du serveur, `cd deploy && cp env.example .env` ; renseigner `TS_AUTHKEY` (clé à usage unique **taguée `tag:voltnav-telemetry`**), `TEL_UID`/`TEL_GID`, `RETENTION_DAYS`. `mkdir telemetry-data tailscale-state`.
2. Politique Tailscale : `tag:voltnav-telemetry` dans `tagOwners` ; `autogroup:member → *` ; `tag:voltnav-agent → tag:voltnav-telemetry tcp:443` pour les agents.
3. `docker compose up -d --build`, puis `curl https://telemetrie.<tailnet>.ts.net/healthz`, jetons comme en 7.1, Tailscale sur le téléphone.

Sauvegarde : `telemetry-data/telemetry.db` (SQLite, mode WAL ; copier à chaud avec `sqlite3 telemetry.db ".backup /chemin/sauvegarde.db"`). Révocation : `manage.py revoke <id>` ; coupure totale : `docker compose down`.

## 8. Choix techniques

- **SQLite (WAL) plutôt que TimescaleDB/InfluxDB** : un seul fichier, aucun service supplémentaire, sauvegarde par copie, largement suffisant pour quelques téléphones (un trajet d'une heure ≈ 10 000 enregistrements ; index par session et temps, par type, par trajet). Si le volume dépasse quelques dizaines de millions de lignes, passer à DuckDB pour l'analyse sans changer l'API.
- **Python standard sans dépendance** (comme le tableau de suivi) : pas de chaîne d'approvisionnement à surveiller, image de ~50 Mo, licence PSF compatible avec la future version payante.
- **Dashboard sans bibliothèque ni requête externe** : graphiques SVG dessinés à la main, traces sans fond de carte (aucune position envoyée à un serveur de tuiles). CSP stricte (`default-src 'self'`).
- **Une requête par minute au plus**, gzip, segments de 256 Ko : faible coût réseau et batterie. Les mesures réelles de ce coût restent à faire sur le téléphone.

## 9. État et limites (17/12/2026)

- Rien n'a encore tourné sur un téléphone, ni en voiture, ni dans Android Auto. Validé : tests JVM du cœur, tests du serveur, compilation et contrôles de l'app, chaîne bout en bout Kotlin → lot → serveur (lot rejoué sans doublon), image Docker démarrée, dashboard affiché (clair, sombre, mobile) sur **données synthétiques** (`demo_data.py`, jamais présentées comme un essai).
- Les types énergie et OBD2 sont émis depuis le 17/12 (§3, `VoltEnergyTelemetry`), vérifiés par des tests JVM seulement : **pas encore observés sur un téléphone**.
- Crashs natifs : tombstone complet envoyé et décodé côté serveur (tests avec tombstones fabriqués seulement, **aucun vrai tombstone reçu à ce jour**). Tombstone gardé jusqu'à 2 Mo (`ExitRecords.MAX_TOMBSTONE_BYTES`) ; au-delà, le décodeur signale la coupure (`truncated`). Symbolisation : outil prêt, symboles par APK pas encore archivés.
- Coût batterie / processeur / réseau : mesuré par l'enregistrement `queue` et affiché dans le dashboard (Performances), **aucune mesure réelle encore** ; la batterie n'est pas isolée (Android ne donne pas la part d'un fil).
- Implémenté et testé automatiquement : tout ce qui précède. Validé sur émulateur, téléphone, voiture : **rien** à ce jour pour les ajouts du 17/12 soir.
- Performances Android Auto : non mesurées (seuls connexion et déconnexion).

## 10. Niveaux de partage des testeurs (Alpha 5.1, non déployé)
Un appareil créé par le programme de testeurs ([TESTERS.md](TESTERS.md)) commence sans aucun niveau : le serveur refuse
tout tant que le testeur n'a pas choisi, puis ne garde que ce que permet `consent_levels.json` (`tech`, `nav`, `energy`,
`trace`). Chaque choix est conservé avec sa date et la version du texte (`GET /v1/me/consents`). Les appareils ajoutés
avec `add-device` ne changent pas. `manage.py add-provisioner` crée le jeton du service des testeurs : il ouvre et ferme
des accès, ne lit rien, et est refusé si la demande est passée par le proxy public.

`phone_model` n'arrivait jamais au serveur : « phone » fait partie des mots refusés par le filtre des champs.
L'application envoie désormais `device_model` et `device_battery_pct`.

### Alpha 6 (22/12, développé et testé automatiquement, non déployé)
- `trip_start` porte la version des cartes (`map_version`), l'affichage sur l'écran de la voiture (`car_screen`) et la
  présence d'un boîtier OBD2 (`obd_paired`, niveau énergie).
- Chaque trajet a une nature de preuve : `measured` (OBD2), `confirmed` (batterie saisie par le conducteur), `estimated`,
  `simulated` ou `unknown`. Seuls les trajets mesurés entrent dans la précision de la batterie ; une batterie saisie n'est
  plus comptée comme mesurée, ni prise pour une recharge.
- `/v1/analysis/health?group=version_code|phone_model|vehicle_profile` : plantages, blocages, fluidité, anomalies
  graphiques, pertes OBD2, par version, téléphone ou véhicule. `prediction-errors` se regroupe aussi par `evidence`.
- La télémétrie existe dans la version de test Google Play, éteinte tant que le testeur n'a rien choisi.
