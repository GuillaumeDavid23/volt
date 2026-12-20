# VoltNav Places : API complémentaire

**Statut : écrite et testée en local, non déployée.** Le déploiement sur le VPS passe par le fil Application et
la chaîne commune, après relevé des ressources ; rien n'est mis en ligne sans l'accord de Guillaume.

L'application cherche **d'abord dans les packs locaux** et n'attend jamais le réseau pour afficher des résultats
(contrat de recherche hybride). L'API sert à : chercher hors des zones téléchargées, chercher le long d'un long
trajet qui sort des packs, consulter une fiche plus récente que le pack. Elle lit exactement les mêmes packs que
le téléphone (`tools/volt/places/server/api.py` sur `voltplaces.search.Engine`) : mêmes ids, mêmes résultats,
donc dédoublonnage trivial côté application (clé `id`).

Base prévue : `https://volt.hexoria.fr/places-api/` (Caddy `handle_path /places-api/*`).

## 1. Confidentialité

- Aucun journal d'accès dans le service ; le bloc Caddy supprime `q`, `lat`, `lon` de ses journaux.
- Positions arrondies à 3 décimales (~100 m) dès la réception, avant tout traitement.
- Aucun compte, aucun cookie, aucun identifiant d'appareil. Limitation de débit en mémoire par adresse IP
  (120 requêtes/min par défaut), jamais écrite.
- `Cache-Control: no-store` sur toutes les réponses.

## 2. Points d'entrée

### `GET /v1/health`

```json
{"ok": true, "packs": [{"file": "places-FR-80.sqlite", "kind": "places", "zone": "FR-80",
  "version": "2026-12-20", "source_date": "2026-12-16", "places": 16938}]}
```

### `POST /v1/search` (et `GET /v1/search?q=…&lat=…&lon=…` pour le débogage)

Requête :

```json
{"q": "mcdo ouvert à mon arrivée", "lat": 50.37, "lon": 2.03, "limit": 20,
 "arrival": "2026-12-21T12:30:00+01:00"}
```

| Champ | Type | Rôle |
|---|---|---|
| `q` | texte, ≤ 200 caractères | requête libre, interprétée de façon déterministe (`nlq.py`, aucune IA payante) |
| `lat`, `lon` | nombres | position de l'utilisateur (ou du centre de la carte) |
| `limit` | 1-50 | défaut 20 |
| `arrival` | ISO 8601 | heure d'arrivée, pour « ouvert à mon arrivée » |
| `route` | liste de `[lat, lon]`, ≤ 5000 points | polyligne de l'itinéraire, pour « sur mon trajet » |

Réponse :

```json
{"results": [{"id": "vn:FR-62:0004211", "name": "McDonald's", "category": "food.fast_food",
  "label": "Restauration rapide", "lat": 50.374, "lon": 2.041, "address": "…", "city": "Hesdin-la-Forêt",
  "sources": "Overture + Sirene", "flags": 2, "status": "open", "confidence": 0.93, "score": 0.91,
  "brand": "mcdonalds", "distance_m": 812, "open": true, "opening_hours": "Mo-Su 10:00-23:00",
  "access": [{"kind": "parking_entrance", "lat": 50.3741, "lon": 2.0405, "conf": 0.9, "note": null}]}],
 "took_ms": 14.2, "attribution": ["© Overture Maps Foundation …", "© les contributeurs d'OpenStreetMap, ODbL 1.0"]}
```

- `open` : `true`, `false` ou `null` (horaires inconnus). Jamais deviné.
- `route_km`, `detour_min`, `detour_estimated` : présents pour une recherche sur trajet. `detour_estimated =
  true` signifie que le détour est une estimation à vol d'oiseau. Le détour routier réel est calculé par
  l'application avec son moteur (rappel `detour_fn` du moteur de référence), pas par le serveur.
- `access` : points d'accès voiture candidats, du plus sûr au moins sûr (fichier ODbL). À utiliser comme
  destination de navigation à la place de la position du lieu.
- `flags`, `status` : voir [PACK_FORMAT.md](PACK_FORMAT.md) §5.

### `POST /v1/route-search`

Même corps et même réponse que `/v1/search`, `route` obligatoire en pratique.

### `GET /v1/place/<id>`

Fiche complète : champs du lieu, `facts` (chaque fait avec sa source), `access`. Un id fusionné renvoie
`301` avec `{"replaced_by": "vn:…"}` ; un id inconnu `404`.

## 3. Codes d'erreur

`400` paramètres invalides, `404` inconnu, `413` corps > 256 Kio, `429` débit dépassé.

## 4. Exploitation

- Image `python:3.12-slim`, utilisateur non root 990, packs montés en lecture seule depuis
  `/srv/voltnav/packs/current/FR/places` (le même dossier que la distribution des packs : aucun doublon).
- Limites Docker : 1 CPU, 512 Mo. Mémoire mesurée : voir [BENCHMARKS.md](BENCHMARKS.md).
- Port non publié : seul Caddy l'atteint par le réseau Docker commun.
- Rechargement d'une nouvelle version : bascule du lien `current` par la chaîne de publication puis
  redémarrage du conteneur.
