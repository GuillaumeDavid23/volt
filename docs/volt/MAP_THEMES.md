# Thèmes de la carte

Définition commune à Android, Android Auto, iOS et CarPlay. Elle vit dans le moteur C++ : aucune plateforme ne recopie de
couleurs de carte ni de règle d'affichage.

## Principe

- Trois thèmes : **Clarté** (par défaut), **Graphite**, **Nature**. Le choix est indépendant du mode jour, nuit ou
  automatique.
- Une seule liste de règles : `drules_default.bin`, `drules_vehicle.bin` et `drules_outdoors.bin` contiennent chacun les
  règles une fois, puis six palettes (jour et nuit de chaque thème). L'outil refuse de produire le fichier si un thème
  change autre chose que des couleurs. Aucun nouveau fichier de données.
- Les icônes, le tracé et les signaux sont les mêmes dans les trois thèmes.

## Interface

| Niveau | Nom |
|---|---|
| Type C++ | `MapTheme { Clarte, Graphite, Nature }`, `libs/indexer/map_style.hpp` |
| Réglage enregistré par le moteur | clé `MapTheme`, valeurs `clarte`, `graphite`, `nature` |
| Moteur | `Framework::SetMapTheme`, `MarkMapTheme`, `GetMapTheme`, `libs/map/framework.hpp` |
| Android | `app.organicmaps.sdk.MapTheme.get()` et `set(theme, isRenderingActive)` |

`Set` recharge les couleurs tout de suite. `Mark` enregistre le choix pour la prochaine surface : à utiliser quand aucune
carte n'est dessinée, comme pour `MapStyle`. Le réglage est lu au démarrage du moteur ; l'interface n'a rien à enregistrer.
Changer de thème ne change pas `MapStyle` : un code qui ne fait rien quand `MapStyle` est inchangé doit appeler
`MapTheme.set` lui-même.

## Signaux

`tools/volt/map_style/signals.json` donne, pour le jour et la nuit, les couleurs qui ont un sens : itinéraire, manœuvre,
événement confirmé, non confirmé, prévu, périmé, ralentissement, réserve d'énergie. Les écrans hors carte (liste
d'événements, gabarits Android Auto et CarPlay) reprennent ces valeurs. L'état d'un événement se lit aussi à sa forme :
disque plein, anneau, anneau avec horloge, petit disque gris.

`python3 tools/volt/map_style/signals.py --check` vérifie que les styles suivent ce fichier, et qu'aucune route d'aucun
thème n'a une teinte proche du rouge ou du violet des événements.

## Modifier

1. Couleurs d'un thème : `tools/volt/map_style/palettes.py`, puis pour Clarté `palettes.py clarte`.
2. Signaux : `signals.json`, puis `signals.py` et `traffic_icons.py`.
3. Pictogrammes : `poi_icons.py`, qui redessine aussi les nouvelles icônes venues d'Organic Maps.
4. `tools/unix/generate_drules.sh` et `tools/unix/generate_symbols.sh`, dans un commit `[styles] Regenerated` séparé.
