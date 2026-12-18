# Hyundai Kona électrique : vérification des paramètres physiques du moteur

18/12/2026. Lecture du moteur au commit `1a628482` (`android/libs/ev`), comparaison avec des sources publiques,
puis **expérience jetable** (jamais publiée) pour mesurer l'effet de valeurs sourcées sur des trajets du
démonstrateur. `libs/ev` n'a pas été modifiée : ceci est une recommandation pour le chantier du moteur.

## 1. Ce que l'application propose et ce que le moteur utilise

| Où | Kona proposé | Paramètres d'énergie |
|---|---|---|
| Catalogue VoltNav (`VehicleProfile.ALL`) | **un seul** : « Hyundai Kona Electric 48 kWh (2023+) » (`hyundai-kona-sx2-48`), 2e génération | profil : 48,4 kWh utiles, courbe DC 50 kW constants jusqu'à 80 %, puis 20 kW, 7 kW ; AC 11 kW ; 1 690 kg ; 141 Wh/km à 90 km/h (modèle historique seulement) |
| Modèle physique (`EnergyParamsCatalog.forProfile`) | aucune entrée Kona | **valeurs par défaut de classe** (`CLASS_DEFAULT`) : masse du profil (1 690 kg), Cd·A **0,72 m²**, Crr **0,010**, chauffage **résistif**, rendements 0,85/0,70, récupération 50 kW ; incertitude 18 % au lieu de 10 % |
| Profils OBD2 (`ObdVehicleProfile`) | 1re génération 39/64 kWh (lecture seulement) et 2e génération 48 kWh | pas de profil d'énergie pour la 1re génération (le garage retombe sur les valeurs génériques) |
| Catalogue ouvert (`vehicle_catalog.json`, OpenEV Data) | « Kona Electric » 2023, 2024, 2025, Standard Range et Long Range | 36,0 / 58,0 kWh utiles, 1 685 / 1 820 kg, 305 / 484 km WLTP, DC 100 kW : **ne correspond à aucune version européenne** (voir §3) |

Les e-208 ont des paramètres publiés (Cd·A 0,33 × 2,25 = 0,74 m², pompe à chaleur, sources ev-database et evkx).

## 2. Tableau de vérification (Kona 2e génération, 48 kWh, celui du catalogue)

| Paramètre | Moteur | Référence | Source | Écart et effet |
|---|---|---|---|---|
| Batterie utile | 48,4 kWh | 48,4 kWh (51,0 brut) | Hyundai (communiqué « All-new Kona », 2023) ; ev-database car 1829 | conforme |
| Masse | 1 690 kg | 1 690 kg (UE, conducteur compris) ; PTAC 2 110 kg | ev-database car 1829 | conforme |
| Cd | — (classe) | **0,27** | Hyundai, communiqué de lancement (« drag coefficient of just 0.27 ») | non utilisé |
| Surface frontale | — (classe) | ≈ 2,44 m² (estimée : largeur 1,825 m × hauteur 1,575 m × 0,85) | dimensions ev-database / Hyundai ; coefficient de remplissage usuel 0,85 | **estimation**, aucune valeur publiée trouvée |
| Cd·A | **0,72 m²** (classe) | ≈ **0,66 m²** | calcul ci-dessus | moteur **+9 %** sur la traînée |
| Résistance au roulement | **0,010** (classe) | pas de valeur publiée ; pneus 215/60 R17 (48 kWh) ; défaut moteur pour véhicules connus 0,009 | — | moteur +11 % sur le roulement, à confirmer (étiquette du pneu monté) |
| Chauffage | **résistif** (classe) | pompe à chaleur **selon pays et finition** | ev-database car 1829 (« varies by country ») | à demander au conducteur (garage) ; effet hiver ≈ 5 % de l'énergie (§4) |
| DC maximal | 50 kW constants à 80 % | **75 kW** crête (Hyundai annonce 74 kW) | ev-database car 1829 ; courbe evkx.net (Kona Standard Range MY24-26) : 75 kW de 6 à 12 %, 69 kW à 40 %, 60 kW à 80 %, 35 kW à 90 % | moteur prudent, **recharges ~30 à 40 % plus longues** que la courbe evkx |
| 10 → 80 % | ≈ 41 min (33,9 kWh à 50 kW) | Hyundai 41 min ; ev-database 43 min ; evkx 32 min | mêmes | le moteur est aligné sur l'annonce constructeur, pas sur la courbe mesurée |
| AC | 11 kW | 11 kW (7,2 kW selon pays) | ev-database car 1829 | conforme |
| Consommation | (physique) | WLTP 146 Wh/km au réseau, 128 Wh/km véhicule, 377 km ; autoroute 179 Wh/km doux, 236 Wh/km froid | ev-database car 1829 | sert de contrôle : voir §4 |

Variantes que l'application ne propose pas encore en profil (références pour un futur ajout) :

| Version | Utile | Masse UE | DC | WLTP | Autoroute doux / froid | Source |
|---|---|---|---|---|---|---|
| 2e gén. 65 kWh (2023-2025) | 65,4 kWh (68,5 brut) | 1 773 kg | 105 kW (Hyundai 101 kW), 10-80 % 37 min (Hyundai 41) | 514 km, 147 Wh/km | 184 / 238 Wh/km | ev-database car 1830 ; Hyundai |
| 1re gén. 39 kWh (2018-2023) | 39,2 kWh (42 brut) | 1 610 kg (Hyundai : 1 535 kg à vide) | 44 kW, 10-80 % 47 min | ≈ 289-305 km, ≈ 143-150 Wh/km | ≈ 174 / 232 Wh/km | ev-database car 1422 ; fiche technique Hyundai UK 04/2020 |
| 1re gén. 64 kWh (2018-2023) | 64,0 kWh (67,5 brut) | 1 760 kg (Hyundai : 1 685 kg à vide) | 77 kW, 10-80 % 44-46 min | 449-484 km, 147 Wh/km | ≈ 180 / 233 Wh/km | ev-database cars 1204, 1423 ; Hyundai UK 04/2020 |

1re génération : pneus 215/55 R17 (Hyundai UK), Cd souvent cité à 0,29 (pas retrouvé dans un document constructeur :
à confirmer avant usage).

## 3. Catalogue ouvert : entrées Kona suspectes

`vehicle_catalog.json` (OpenEV Data) donne pour « Kona Electric » 2023 à 2025 : 36 et 58 kWh utiles, 305 et 484 km
WLTP, 1 685 et 1 820 kg. Ces chiffres ne correspondent ni à la 2e génération européenne (48,4 / 65,4 kWh, 377 /
514 km) ni à la 1re (39,2 / 64 kWh) ; 305 et 484 km sont les autonomies de la 1re génération. Un conducteur qui choisit
ces entrées dans le garage obtient une capacité fausse de 12 à 25 %. Proposition : les retirer ou les corriger à la
génération du catalogue (`tools/volt/vehicle_catalog.py`), et renvoyer le Kona vers le profil VoltNav.

## 4. Effet mesuré (expérience jetable, non publiée)

`KonaExperiment.kt` (dossier de travail, hors dépôt) rejoue le pilote du démonstrateur (mêmes itinéraires, mêmes
bornes, mêmes préférences, autoroutes autorisées, départ d'Amiens) avec quatre jeux de paramètres :

- A : moteur actuel (classe) ;
- B : Cd·A 0,66, Crr 0,009, pompe à chaleur, origine « publiée » (incertitude 10 %) ;
- C : comme B mais chauffage résistif ;
- D : B + courbe de charge evkx (75 kW crête).

| Trajet, départ, saison | A (actuel) | B | C | D |
|---|---|---|---|---|
| Beauvais, 100 %, été | 12,9 kWh | 11,9 kWh (−8 %) | 11,9 | 11,9 |
| Beauvais, 100 %, hiver | 16,2 kWh | 14,1 kWh (−13 %) | 15,0 (−7 %) | 14,1 |
| Lille, 80 %, hiver | 35,3 kWh, **1 arrêt** (10 min) | 31,2 kWh, **0 arrêt**, arrivée 15 % | 32,5, 1 arrêt (8 min) | 31,2, 0 arrêt |
| Royan, 100 %, été | 134,2 kWh, 3 arrêts, 2 h 24 de recharge, 8 h 57 au total | 122,8 kWh (−9 %), 3 arrêts, 1 h 57, 8 h 22 | = B | 122,6, 3 arrêts, **1 h 27**, **7 h 59** |
| Royan, 100 %, hiver | 163,9 kWh, 4 arrêts, 3 h 01, 9 h 30 | 144,5 kWh (−12 %), 4 arrêts, 2 h 24, 8 h 50 | 150,6 (−8 %), 2 h 32 | 144,9, 4 arrêts, **1 h 52**, **8 h 18** |
| Annecy, 100 %, hiver | 181,9 kWh, 5 arrêts, 3 h 18, 10 h 22 | 162,4 kWh (−11 %), 4 arrêts, 2 h 50 | 168,1, 4 arrêts | 161,9, 4 arrêts, **2 h 09**, **9 h 09** |

Contrôle de vraisemblance : à 100 % l'été sur Royan (650 à 690 km selon les bornes), A donne environ 20 kWh/100 km et B environ 18,5 ; ev-database
annonce 17,9 kWh/100 km sur autoroute par temps doux (110 km/h). B est plus proche, A surestime.

Lecture : les valeurs de classe font **surestimer la consommation du Kona de 8 à 13 %** et la courbe à 50 kW
**allonge les recharges de 30 à 40 %** ; sur un long trajet, le temps total est surestimé d'environ une heure.
L'erreur est du côté prudent (jamais une arrivée optimiste), mais le Kona paraît moins bon qu'il n'est face à
l'e-208. Une combinaison (D, Annecy 80 % hiver) devient « indisponible » : à regarder avec le constat Annecy de
`ANOMALIES_HESDIN_ROYAN.md` §3.

## 5. Recommandations pour le chantier du moteur

1. Ajouter `EnergyParamsCatalog.HYUNDAI_KONA_SX2_48` : masse 1 690 kg, Cd·A 0,27 × surface frontale (à sourcer ;
   2,44 m² estimé en attendant, marqué comme tel), Crr par défaut 0,009, chauffage selon le choix du conducteur
   (pompe à chaleur : oui / non / je ne sais pas → résistif), sources : communiqué Hyundai 2023 (Cd 0,27) et
   ev-database car 1829. Garder l'incertitude « publiée » seulement si la surface frontale est sourcée.
2. Courbe DC : remplacer le plateau 50 kW par une courbe sourcée (evkx.net, ou Fastned / P3 si disponible), avec la
   référence dans le commentaire comme pour l'e-208 ; garder une version prudente tant qu'elle n'est pas validée sur
   la voiture (le Kona de Guillaume, phase C du protocole OBD2).
3. Corriger ou retirer les entrées Kona du catalogue ouvert (§3).
4. Plus tard : profils 65 kWh et 1re génération 39/64 kWh avec les valeurs du §2.

Sur le site, tant que le moteur n'a pas changé : chaque résultat du Kona porte la mention « paramètres physiques
génériques (valeurs par défaut de classe), pas ceux du modèle ; résultat moins précis, incertitude élargie »,
l'option du véhicule est libellée « paramètres génériques », et les hypothèses le répètent.

## Sources

- Hyundai, « All-new KONA upscaled multiplayer… » (communiqué, 2023) : Cd 0,27, batteries 48,4 et 65,4 kWh, 10-80 %
  en 41 min. https://www.hyundai.news/eu/articles/press-releases/all-new-kona-upscaled-multiplayer-accelerates-hyundais-electrification-vision.html
- ev-database.org, Hyundai Kona Electric 48 kWh (MY24-25), car 1829 : https://ev-database.org/car/1829/Hyundai-Kona-Electric-48-kWh
- ev-database.org, Hyundai Kona Electric 65 kWh (MY24-25), car 1830 : https://ev-database.org/car/1830/Hyundai-Kona-Electric-65-kWh
- ev-database.org, Hyundai Kona Electric 39 kWh, car 1422 : https://ev-database.org/uk/car/1422/Hyundai-Kona-Electric-39-kWh
- ev-database.org, Hyundai Kona Electric 64 kWh, cars 1204 et 1423 : https://ev-database.org/car/1204/Hyundai-Kona-Electric-64-kWh , https://ev-database.org/uk/car/1423/Hyundai-Kona-Electric-64-kWh
- evkx.net, courbe de charge Kona Standard Range : https://evkx.net/es/models/hyundai/kona/kona_standard_range/chargingcurve/
- Hyundai UK, fiche technique Kona Electric 04/2020 (1re génération : pneus, masses, WLTP) :
  https://www.hyundai.news/newsroom/dam/eu/uk/20200403_kona_electric/hyundai_kona_electric_technical_data_0420.pdf
