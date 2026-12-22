# Itinéraire économique sur six trajets types (Alpha 6, 22/12/2026)

Itinéraires réels du moteur (cartes du 18/12, sans trafic), passés dans `EconomyChoice` avec quatre véhicules : e-208, essence 6,5 L/100, diesel 5,2 L/100, hybride 4,7 L/100. 15 °C, carburant 1,70 à 1,75 €/L, électricité 0,20 €/kWh. Calcul sur ordinateur, rien n'est mesuré sur route.

**Résultat : le mode économique garde l'itinéraire recommandé dans les six cas, pour les quatre véhicules.**

| Trajet | Meilleure alternative (essence) | Pourquoi elle est refusée |
|---|---|---|
| A1 Paris-Lille, péage autorisé | −0,5 €, +18 min | trop long, économie sous 5 % |
| A1 Paris-Lille, sans péage | −4,0 €, +30 min | 9 km de petites routes en plus, trop long |
| A16 Abbeville-Boulogne, péage autorisé | −0,7 €, +16 min | trop long |
| A16 Abbeville-Boulogne, sans péage | −0,1 €, +6 min | 9 km de petites routes en plus |
| A13 Paris-Rouen, sans péage | −0,4 €, +10 min | 8 km de petites routes en plus |
| Amiens-Saint-Quentin, sans péage | −0,3 €, même durée | économie sous 5 % |
| Périphérique La Chapelle-Bercy | quelques centimes | économie sous 0,50 € |
| **A86 Créteil-Nanterre** | **−1,2 € (−30 %), +7 min, 14 km de moins** | durée : +19 % pour 10 % permis |

Sept refus sont ceux que l'on veut : pas de petites routes ni de détour pour quelques centimes. Le huitième, l'A86, se discute. La limite n'est pas relevée pour autant : ce serait la régler sur un seul trajet, et cette alternative passe par la ville, où une durée calculée sans trafic est trop optimiste. À revoir avec des durées réelles.

Le péage évité n'est pas compté comme une économie d'énergie. Avec péage autorisé, A13 et Amiens-Saint-Quentin n'ont pas d'alternative.
