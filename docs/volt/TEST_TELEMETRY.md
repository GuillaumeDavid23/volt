# Télémétrie de test VoltNav

Serveur privé et collecte dans l'app pour analyser automatiquement les trajets d'essai : erreurs de prévision énergétique, crashs, performances, liaison OBD2, comparaison des versions. **Réservée aux tests, volontaire, désactivée par défaut, absente des versions publiques.** À ne pas confondre avec [TELEMETRY.md](TELEMETRY.md), qui décrit le contrat des données du véhicule à l'intérieur de l'app.

| Partie | Emplacement | Tests |
|---|---|---|
| Cœur Kotlin pur (file, lots, confidentialité, crash) | `android/libs/ev/.../ev/telemetry` | JVM : `TelemetryPolicyTest`, `PersistentQueueTest`, `TelemetryUploaderTest`, `VoltTelemetryTest`, `FrameStatsAndExitFilesTest` |
| Intégration Android (consentement, envoi, collecteurs) | `android/app/.../app/telemetry` | compilation, ktlint, detekt ; **pas encore essayée sur téléphone** |
| Serveur, analyses, rapports, dashboard | `tools/volt/telemetry` | `python3 -m unittest discover -s tools/volt/telemetry` (13 tests) |
| Déploiement | `tools/volt/telemetry/deploy` | image construite et démarrée en cloud le 17/12 ; **pas encore déployée sur le NAS** |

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
- **Accès** : serveur joignable seulement par le tailnet privé (HTTPS Tailscale), jetons individuels stockés hachés (SHA-256), révocables immédiatement, rôles séparés (appareil = écriture seule, lecteur = lecture seule, admin = lecture + suppression).
- Les sorties anormales antérieures au consentement restent sur le téléphone.
- Publique un jour : la télémétrie distante reste absente (drapeau `false`), sauf nouvelle décision explicite de Guillaume.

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
| `trip_start` / `trip_end` | moteur énergétique (Alpha 4) | `trip`, `engine_version`, `soc_start_pct`, `soh_pct`, `usable_kwh`, `soc_pred_end_pct` ; `soc_end_pct`, `distance_m`, `duration_ms`, `reason` |
| `energy_prediction` | Alpha 4 | `soc_arrival_pct`, `soc_arrival_prudent_pct`, `remaining_m`, `confidence`, `reason` (`initial` sert de référence pour l'erreur du trajet) |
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
- `trip_end` : `prediction_comparable` (vrai seulement pour un trajet arrivé sans changement d'arrêts VoltNav), `driven_observed_kwh`, `driven_predicted_kwh` (portion roulée, correction en trajet).

Chaque portion part du niveau `legN_depart_pct` de la borne précédente : comparer `legN_arrival_pct` au niveau réel à l'arrivée à la borne N, pas l'arrivée finale à un trajet où le conducteur a chargé autrement.

Le serveur intègre sans franchir un trou de plus de 45 s (même seuil que l'app, `MeasuredEnergyIntegrator.MAX_GAP_MS` : l'e-208 lit tension et courant toutes les 20 s).

## 4. Points d'accroche dans le code existant

`VoltAppStart` (`VoltTelemetryHost.init` avant `VoltDiagnostics.install`, `onCoreReady` pour l'écouteur de position), `VoltSettings` (intent `volt_test_telemetry`), `prefs_main.xml` (entrée après « Partager les rapports de plantage »), `AndroidManifest.xml` (`VoltTelemetryActivity`), `VoltDiagnostics.writeJavaCrash` (un appel `VoltTelemetry.crash`), `AndroidAutoSession.java` (`onCarSession` dans `onCreate`/`onDestroy`), `app/build.gradle` (`VOLT_TELEMETRY_ALLOWED`).

## 5. API

Base : `https://telemetrie.<tailnet>.ts.net`. Authentification : `Authorization: Bearer <jeton>`. Spécification : `GET /v1/openapi.json`.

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
| `GET /v1/trips`, `/v1/trips/{trip}` | lecteur | trajets avec `error_pts` (prévu − réel à l'arrivée, positif = trop optimiste), `error_rel`, `prudent_held` |
| `GET /v1/crashes` | lecteur | crashs et sorties anormales avec contexte et signature de regroupement |
| `GET /v1/analysis/prediction-errors?group=vehicle,engine_version` | lecteur | erreur moyenne, médiane, absolue, relative, part de trajets où la prévision prudente a tenu |
| `GET /v1/analysis/performance`, `/obd`, `/versions` | lecteur | performances par version, liaison OBD2, comparaison des versions |
| `GET /v1/report.md?since=` | lecteur | rapport global pour les agents |
| `DELETE /v1/sessions/{sid}`, `DELETE /v1/devices/{id}/data` | admin | suppressions |

`format=csv` est disponible sur toutes les listes.

## 6. Accès des agents (contre-expertises)

Lecture seule par un **jeton lecteur** dédié à chaque agent (`manage.py add-reader "agent contre-expertise"`), révocable à part. Depuis une session cloud du projet, le tailnet est déjà joignable (nœud `tag:voltnav-agent`, voir le canal du tableau de suivi) une fois la règle de la §7 ajoutée. Exemples :

```bash
H="Authorization: Bearer $VOLT_TELEMETRY_READ_TOKEN"; B=https://telemetrie.<tailnet>.ts.net
curl -s -H "$H" "$B/v1/report.md"                                      # synthèse
curl -s -H "$H" "$B/v1/analysis/prediction-errors?group=vehicle,engine_version"
curl -s -H "$H" "$B/v1/sessions?limit=20" | jq '.[0].sid'
curl -s -H "$H" "$B/v1/sessions/<sid>/report.md"                       # rapport d'un essai
curl -s -H "$H" "$B/v1/sessions/<sid>/events?type=energy_sample,obd_sample&format=csv" > essai.csv
```

Ne jamais copier de positions précises ni de jeton dans un rapport, une PR ou la mémoire du projet. Une donnée de la télémétrie reste une mesure d'essai : la qualifier (mesure OBD2 validée, estimation, saisie) comme le fait l'app.

## 7. Déploiement (NAS « Serveur-Maison », à faire par Guillaume ou via Remote Control sur son accord)

Même modèle que le tableau de suivi : conteneur Python sans dépendance + conteneur Tailscale, rien publié sur le réseau local.

1. Sur le NAS : `mkdir -p /volume1/docker/projets/telemetry && cd` dedans, y copier `tools/volt/telemetry` (`git archive FETCH_HEAD tools/volt/telemetry | tar -x --strip-components=3`).
2. `cd deploy && cp env.example .env` ; renseigner `TS_AUTHKEY` (clé Tailscale à usage unique **taguée `tag:voltnav-telemetry`**), `TEL_UID`/`TEL_GID` (`id -u`/`id -g`), `RETENTION_DAYS`. `mkdir telemetry-data tailscale-state`.
3. Politique Tailscale (console d'administration) : déclarer `tag:voltnav-telemetry` dans `tagOwners` ; garder `autogroup:member → *` (le téléphone de Guillaume, connecté à Tailscale, joint alors le serveur) ; ajouter `tag:voltnav-agent → tag:voltnav-telemetry tcp:443` pour les agents.
4. `docker compose up -d --build`. Vérifier : `curl https://telemetrie.<tailnet>.ts.net/healthz`.
5. Jetons : `docker compose exec telemetry python3 manage.py add-device "S26 Ultra Guillaume"`, `add-admin "Guillaume"` (dashboard), `add-reader "agents"`. Chaque jeton s'affiche **une seule fois** : le ranger dans un gestionnaire de mots de passe.
6. Téléphone : Tailscale installé et connecté ; dans VoltNav Debug, Télémétrie de test → adresse `https://telemetrie.<tailnet>.ts.net`, jeton de l'appareil, « Tester la connexion », puis activer.
7. Dashboard : ouvrir l'adresse dans un navigateur du tailnet, saisir le jeton admin ou lecteur.

Sauvegarde : `telemetry-data/telemetry.db` (SQLite, mode WAL ; copier à chaud avec `sqlite3 telemetry.db ".backup /chemin/sauvegarde.db"`). Révocation : `manage.py revoke <id>` ; coupure totale : `docker compose down`. Sans Tailscale : variables `TLS_CERT`/`TLS_KEY` (HTTPS direct) et `LISTEN_HOST=0.0.0.0`, à n'utiliser que derrière un pare-feu.

## 8. Choix techniques

- **SQLite (WAL) plutôt que TimescaleDB/InfluxDB** : un seul fichier, aucun service supplémentaire, sauvegarde par copie, largement suffisant pour quelques téléphones (un trajet d'une heure ≈ 10 000 enregistrements ; index par session et temps, par type, par trajet). Si le volume dépasse quelques dizaines de millions de lignes, passer à DuckDB pour l'analyse sans changer l'API.
- **Python standard sans dépendance** (comme le tableau de suivi) : pas de chaîne d'approvisionnement à surveiller, image de ~50 Mo, licence PSF compatible avec la future version payante.
- **Dashboard sans bibliothèque ni requête externe** : graphiques SVG dessinés à la main, traces sans fond de carte (aucune position envoyée à un serveur de tuiles). CSP stricte (`default-src 'self'`).
- **Une requête par minute au plus**, gzip, segments de 256 Ko : faible coût réseau et batterie. Les mesures réelles de ce coût restent à faire sur le téléphone.

## 9. État et limites (17/12/2026)

- Rien n'a encore tourné sur un téléphone, ni en voiture, ni dans Android Auto. Validé : tests JVM du cœur, tests du serveur, compilation et contrôles de l'app, chaîne bout en bout Kotlin → lot → serveur (lot rejoué sans doublon), image Docker démarrée, dashboard affiché (clair, sombre, mobile) sur **données synthétiques** (`demo_data.py`, jamais présentées comme un essai).
- Les types énergie et OBD2 sont émis depuis le 17/12 (§3, `VoltEnergyTelemetry`), vérifiés par des tests JVM seulement : **pas encore observés sur un téléphone**.
- Crashs natifs : la raison et l'état mémoire remontent, pas la pile (tombstone protobuf laissé sur le téléphone).
- Performances Android Auto : non mesurées (seuls connexion et déconnexion).
