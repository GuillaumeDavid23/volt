# Évitement des fermetures signalées (6.1)

Décision du 25/12/2026 (revue 6.1) : l'itinéraire évite seulement les fermetures **en tronçon**, **certaines**, **en cours** et **récentes**, placées sur les routes de la carte avec une association **sûre** (HIGH). Tout le reste (fermetures ponctuelles, probables, prévues, périmées, association moyenne ou faible) est seulement affiché.

## Chaîne

1. Le relais (`tools/volt/traffic/relay`) publie le fichier national `volt-traffic-1`. Pour un événement en tronçon, ses deux points vont du début (`from`) à la fin (`to`) : DATEX II écrit `to` avant `from`, le relais remet l'ordre (avant ce correctif, le sens d'un événement à sens unique contredisait sa direction et l'événement n'était jamais « sûr » : pas d'évitement, pas de faux évitement).
2. Le téléphone (`TrafficCenter`, à chaque nouveau fichier national et au démarrage) choisit les candidats (`ClosureAvoidance.isCandidate`), lit les routes de la carte autour de leurs deux points (`Framework.nativeVoltCarRoadsAround` → `routing::volt::ForEachCarRoadLine`, 1,5 km de marge), les place avec `TrafficMatcher` sur `PolylineRoadGraph` et garde les seules associations HIGH, avec la copie du même tronçon dans la carte voisine quand la route passe une limite de carte.
3. Il écrit `volt_closures.tsv` dans le dossier inscriptible (format ci-dessous), sa validité étant celle du fichier national.
4. Le routeur (`IndexRouter`, voiture) lit le fichier à chaque calcul. Une sous-route qui passe sur un tronçon fermé est recalculée avec les tronçons fermés au prix d'une zone à éviter stricte (×10 000, `kClosureFactor`) ; la route obtenue garde la liste des fermetures évitées (`RouteBase::GetVoltAvoidedClosures`, JNI `nativeGetVoltAvoidedClosures`) et l'app en tire la phrase `volt_traffic_route_avoids_closure` (« Itinéraire modifié pour éviter une fermeture signalée (N22, Bison Futé, 22:40). », `TrafficCenter.avoidedClosuresText`).

Conséquences voulues :
- sans fermeture sur le trajet, rien n'est recalculé : l'itinéraire est exactement celui d'avant ;
- fichier absent, illisible ou dépassé : calcul comme aujourd'hui ;
- arrivée ou étape sur une route fermée : le coût reste fini, la route y va quand même (et ne dit pas l'avoir évitée) ;
- une association faite sur une autre version d'une carte est ignorée (identifiants d'objets différents).

## Interrupteurs

- Réglage C++ `VoltAvoidClosures` (défaut `true`, `kAvoidClosuresByDefault`) : `false` = le routeur ignore le fichier.
- Trafic désactivé dans l'app : le fichier est supprimé.

## Format `volt_closures.tsv`

```
#volt-closures-1<TAB>produced_s=<s><TAB>valid_until_s=<s>
event_id<TAB>road<TAB>mwm<TAB>version<TAB>feature<TAB>segment<TAB>forward
<id de l'événement><TAB>N22<TAB>France_Midi-Pyrenees_Ariege<TAB>261223<TAB>1234<TAB>5<TAB>1
```

Un tronçon orienté par ligne : segment `i` d'un objet route = du point `i` au point `i+1`, `forward` = 1 dans ce sens. Lecture : `routing::volt::ParseClosures`, écriture : `ClosureAvoidance.format` (Kotlin) ou `routing::volt::FormatClosures`. Même fichier pour Android et iOS.

## Mesure (flux ouvert Bison Futé du 25/12 vers 20h20, cartes 261223)

- 2 fermetures candidates (A13 vers l'ouest depuis la porte d'Auteuil, N22 sous l'Andorre dans les deux sens), toutes deux associées HIGH par la chaîne du téléphone : 163 et 458 tronçons orientés.
- Banc `volt_routing_bench --closures` : un trajet qui empruntait la N22 fermée est recalculé autour (fermeture évitée signalée sur les trois propositions) ; une arrivée au milieu du tronçon fermé reste atteignable, même route qu'avant ; les trajets loin des fermetures (Lille-Brest, Calais-Rennes, avec et sans péage, sur les 63 cartes du banc) sont identiques à la seconde et au mètre près.
- A13 : nos cartes 261223 ne font déjà plus passer les trajets sur ce tronçon (la fermeture est probablement déjà dans OpenStreetMap), donc rien ne change.

Limites : la recherche par sauts entre cartes (longs trajets) ne voit pas le coût des tronçons fermés, seule la reconstruction dans chaque carte l'applique ; une fermeture qui oblige à changer de couloir sur des centaines de kilomètres peut donc donner un détour moins bon que l'optimum. Rien n'est encore vérifié sur téléphone ni en voiture.
