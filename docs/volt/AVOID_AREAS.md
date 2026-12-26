# Zones à éviter : fichier partagé

Fichier `volt_avoid_areas.json` dans le répertoire inscriptible de l'application (`Framework.nativeGetWritableDir()` sur Android, `GetPlatform().WritableDir()` en C++). Écrit par l'application (Android : `fr.hexoria.volt.ev.routing.AvoidAreasFile`, via `fr.hexoria.volt.app.VoltAvoidAreas`), lu par le routeur C++ à chaque calcul voiture (`routing::volt::LoadAvoidAreasFile`). Un client iOS écrit le même fichier.

```json
{"version": 1, "areas": [
  {"id": "uuid", "name": "Centre d'Amiens", "enabled": true, "mode": "strict",
   "expiresAtMs": 1800000000000, "circle": {"lat": 49.894, "lon": 2.2957, "radiusM": 1500}},
  {"id": "p1", "mode": "prefer", "polygon": [[50.45, 2.78], [50.45, 2.88], [50.40, 2.88]]}
]}
```

- `mode` : `strict` (interdit : facteur 10 000 sur le coût de sélection) ou `prefer` (à éviter si possible : facteur 3). Absent = `strict`.
- `enabled` : absent = `true`. `expiresAtMs` : epoch en millisecondes ; absent = permanente.
- `skipWhenInside` : absent = `false`. `true` = zone ignorée (et non assouplie) quand le départ, une étape ou l'arrivée est dedans. Utilisé par les zones prêtes « Éviter Paris » et « Éviter les grandes villes » (`AvoidPreset`, ids `preset:paris:` et `preset:cities:`, rayons estimés, pas des limites mesurées) : elles servent aux trajets qui passent à côté, pas à ceux qui partent ou arrivent en ville.
- `circle` (rayon en mètres, 100 m à 50 km côté app) ou `polygon` (liste de `[lat, lon]`, au moins 3 points). L'app Android n'édite que les cercles et conserve tels quels les polygones écrits par un autre client.
- Clés inconnues ignorées ; fichier illisible = aucune zone (journalisé) ; zone désactivée, expirée ou invalide ignorée.
- Une zone qui contient le départ, une étape ou l'arrivée devient « à éviter si possible » pour ce calcul : un itinéraire existe toujours.
- Seul le coût de sélection (`Purpose::Weight`) change ; la durée affichée reste la vraie durée.
- Appliquées avec tous les profils, Rapide compris (le conducteur les a créées exprès) ; sans aucune zone, l'itinéraire est celui du profil. Le benchmark passe aussi ses zones directement (`IndexRouter::SetVoltAvoidAreas`).
- Limite connue : au-delà d'environ 300 km, le routeur passe en mode « leaps » aux poids précalculés et une zone peut être traversée (étape E2 du rapport, reportée).

Tests : `Volt_Avoid_ParseFile` (C++) et `AvoidAreasFileTest.writesTheFormatTheRouterReads` (Kotlin) partagent la même chaîne.
