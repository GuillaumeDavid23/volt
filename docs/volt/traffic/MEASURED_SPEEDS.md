# Measured speeds on the route (6.2)

What VoltNav does with the speeds measured by the state's counting stations, and what it does not.

Experimental, off by default: setting « Vitesses mesurées par l'État (expérimental) » under the traffic setting. Off, nothing is downloaded for it, nothing is shown and the arrival time is the router's. To stay so until it is seen on an emulator and then on the road (counter-review of 28/12/2026).

## Source

- Open DIR feed of Bison Futé (`QTV-DIR/qtvDir.xml`, renewed every 6 minutes, and the station table `QTV-DIR/refDir.csv`), Licence Ouverte 2.0. Also on transport.data.gouv.fr / data.gouv.fr (« État de circulation en temps réel sur le réseau national routier non concédé »).
- The phone downloads the whole national file, without sending any position. A build with a VoltNav server still takes the speeds from this open feed: the server's national file only has events.
- Coverage: national roads and motorways run by the state (DIR) only. No concession motorway (Sanef, APRR, Vinci…). On 28/12/2026, 1 132 stations, 720 with the coordinates of their section; DIR Nord, Nord-Ouest, Est and Ouest give none, so their speeds cannot be placed yet.

## Direction of a station

The table gives both carriageways of a section the same two points, in the order of the reference posts (PR). The carriageway is the PR side (`D` with the posts, `G` against them), confirmed by the compass direction (`NORD_SUD`, `SUD_NORD`, `EST_OUEST`, `OUEST_EST`). On 28/12/2026, 709 of the 720 located stations get a direction; the 11 others (side and compass disagree, or nothing to tell) are attributed to no carriageway (`DirSiteTable.withTraffic`).

## On the route (`MeasuredTraffic`, libs/ev)

- A station counts only if both ends of its section are within 40 m of the route, in the route's direction, with a length along the route at most 1.6 times the straight one. A crossing road, the other carriageway or a station measured at one point are left out.
- A measurement older than 20 minutes is ignored, also while driving.
- Slowdown = slower than 60 % of the speed the route expects there, and by 20 km/h at least. A station a little slower than the route is not traffic: the average counts trucks, and the route model has its own errors (`docs/volt/ETA.md`).
- The delay counts the measured length only, nothing before or after the station. It is added to the arrival time (`VoltNavTrip.summary`, so the phone, the notification and Android Auto show the same time) only for slowdowns reached within 30 minutes: a jam measured now says little of the traffic an hour later.
- The navigation panel shows the next slowdown within 30 km, with the station's speed and the time of the measurement, after the official events.
- The rest of the route is unknown, never « fluid ». No route is changed by a measured speed.

## Not proven

- Not tried on a phone, an emulator or Android Auto at the time of writing.
- Bench of 28/12/2026 (28 routes along state roads, maps 261223): 235 stations placed, 437 km measured out of 1 545 km of route. Whether a slowdown is caught in daytime traffic is not measured yet.
- The threshold 60 % / 20 km/h is a choice, not a measurement: it keeps out the gap between the model and the night speeds seen on the bench.
