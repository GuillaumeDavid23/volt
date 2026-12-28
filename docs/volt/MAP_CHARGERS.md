# Bornes de la carte tirées des données de l'app

Depuis la 6.1.x, la carte (téléphone et Android Auto) ne dessine plus les bornes d'OpenStreetMap : elle dessine celles
de l'app, avec leur puissance. Les pictogrammes d'OpenStreetMap n'avaient presque jamais de puissance, et une borne
absente du terrain y restait sans moyen de la retirer sans refaire les cartes.

## Ce qui est dessiné

1. Les stations du pack IRVE (`assets/volt/irve_stations.pack`, `tools/volt/irve_pack.py`, ou le pack téléchargé
   depuis les réglages, converti par `IrveCsv.kt`).
2. Les bornes voiture d'OpenStreetMap que le fichier IRVE ne connaît pas à moins de 150 m
   (`assets/volt/osm_chargers.pack`, `tools/volt/osm_chargers_pack.py`), toutes « à confirmer ». Une borne
   d'OpenStreetMap connue du fichier IRVE seulement par des fiches écartées du pack (« Accès réservé », sans puissance)
   n'est pas gardée : le fichier officiel la dit fermée au public.
3. Moins les bornes signalées absentes par les testeurs (`assets/volt/charger_reports.tsv`, par identifiant IRVE ou
   OpenStreetMap). Les données ouvertes ne sont pas modifiées : retirer la ligne annule le signalement. La liste
   publiée à distance (tables XV, PR 286) prendra le relais pour retirer une borne sans nouvelle version.
4. Quand le conducteur masque les bornes de moins de 22 kW (`ChargeChoicePrefs.hideSlow`, `SlowChargers`), elles
   quittent la carte, sauf en cas d'urgence (`ChargerChoice.needsSlow`, revu chaque minute). Une puissance inconnue
   reste toujours visible.

Mesures du 28/12/2026 (fichier IRVE du jour, OpenStreetMap par Overpass) : 45 421 stations dans le pack, 20 428 bornes
voiture publiques dans OpenStreetMap, dont 16 496 retrouvées dans le pack, 982 connues seulement par des fiches
écartées (elles disparaissent de la carte) et 2 950 gardées « à confirmer ».

## Bornes « à confirmer » (`ChargerDoubt`)

| Lettre | Doute | Stations (28/12) |
|---|---|---|
| I | identifiant IRVE réduit au préfixe de l'opérateur (fiche tronquée par son producteur) | 5 |
| O | fiche non mise à jour depuis 3 ans (`date_maj`) | 2 191 |
| S | fichier du producteur non republié depuis 2 ans (`datagouv_last_modified`) | 1 813 |
| M | connue d'OpenStreetMap seulement | 2 950 |

Les dates sont comptées depuis la date la plus récente du fichier, pas depuis le jour de la conversion : le même
fichier donne le même pack. 2 826 stations IRVE sur 45 421 ont au moins un doute. Aucune n'est retirée pour un doute :
elle est dessinée en pointillés, son volet dit « à confirmer », et le planificateur comme « la plus proche » ne la
prennent qu'après les bornes confirmées :

- `EVRoutePlanner` cherche d'abord un plan sans elles ; il ne les reprend que si le trajet devient impossible, ou si
  le conducteur a choisi l'une d'elles.
- `ChargerChoice.around` les écarte quand trois bornes confirmées sont à portée, sauf une borne rapide quand aucune
  confirmée ne l'est ; sur un même site, une confirmée passe avant.
- Les bornes d'OpenStreetMap seules ne sont jamais planifiées : elles ne sont que sur la carte.

## Moteur

- `libs/map/volt_charger_mark.*` : `VoltChargerMark` (`UserMark::Type::VOLT_CHARGER`), pictogramme selon la puissance
  (`volt-charger-fast|medium|slow|unknown`, `-doubt`), zoom minimal 12 (50 kW et plus), 13 (22 kW et plus), 14 sinon,
  un de plus pour une borne à confirmer. Icônes : `tools/volt/map_style/charger_icons.py`, puis
  `tools/unix/generate_symbols.sh`.
- `Framework::SetVoltChargers` (JNI `nativeSetVoltChargers`, tableaux simples) remplace les bornes et règle
  `df::MapContext::m_appDrawsChargers`, qui masque pictogramme et nom des bornes de la carte (`IsLabelHidden`, toutes
  sauf vélo). Une liste vide rend les bornes de la carte : si le pack ne se lit pas, la carte n'est jamais sans bornes.
- Toucher une borne ouvre le volet de la borne d'OpenStreetMap au même point s'il y en a une, sinon son nom et sa
  puissance ; la fiche de borne de l'app suit (`VoltChargerCard`).
- App : `VoltMapChargers` (chargement des packs, choix, envoi au moteur hors du fil principal pour la préparation).
