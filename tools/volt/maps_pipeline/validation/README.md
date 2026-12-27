# Jeux de validation (distincts des bancs de réglage)

Tirés le 20/12/2026 pour vérifier les correctifs de routage sur des trajets qui n'ont servi à aucun réglage
(les réglages ont été faits sur les 244 longs, les 120 urbains Amiens/Abbeville/Arras/Lille graine 7 et les cas
permanents de `../regression/`).

- `val_abbeville.tsv` : 24 trajets nommés autour d'Abbeville (Auxi-le-Château, centre, gare, Auberge Fleurie sur la
  côte de la Justice, Saint-Riquier, Le Crotoy, Amiens, Hesdin...), giratoires de la D1001/A28/D928 compris.
- `val_random.tsv` : 100 trajets urbains aléatoires (graine 2026) : Abbeville élargi (40, 2-12 km), Beauvais,
  Béthune, Saint-Quentin (20 chacun) ; produit par `val_sample.py <extrait .osm.pbf>`.
- `ban_200.tsv` : 200 adresses de la Base Adresse Nationale (Somme, Pas-de-Calais, graine 2026) pour
  `volt_search_bench` (vérité terrain indépendante d'OpenStreetMap).

Toujours lancer les bancs sous `faketime '2026-12-18 22:00:00'` (accès conditionnels dépendants de l'heure).
Analyse : `../regression/route_quality.py` (demi-tours, boucles, petites rues).
