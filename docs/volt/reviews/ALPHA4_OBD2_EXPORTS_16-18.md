# Alpha 4 : analyse des exports OBD2 réels du 16 au 18/12/2026

Rédigé le 18/12/2026. Voiture : Peugeot e-208 2020. Boîtier : Vgate iCar Pro en Bluetooth classique (SPP « Android-Vlink », ELM327 v2.3). Téléphone : Samsung S26 (Android 37).

Cette note analyse des fichiers. Elle ne change ni code, ni PID, ni formule, ni niveau de confiance. Les heures sont en **heure de Paris** (UTC+1), comme celles du testeur ; les fichiers sont en UTC.

## 1. Fichiers et versions de l'app

| Fichier | Contenu | Version de l'app | Décodeur e-CMP |
|---|---|---|---|
| `voltnav-obd-diag-2026-12-16.tsv` | 6 événements : niveau saisi à la main (50 %), mises en pause. Aucune liaison OBD2. | non indiquée | sans objet |
| `voltnav-obd-diag-2026-12-17.tsv` | Journal complet : 684 échanges, 47 erreurs, 173 événements | non indiquée. **Ancienne version** d'après le contenu : `ATFCSM1` encore envoyé, D877 rejeté, Galaxy Buds choisis, aucune ligne `link loss kind=…` | **v1** (D877 mal décodé) |
| `voltnav-obd-2026-12-17.csv` | Relevés : 472 valeurs, 71 événements | même session que ci-dessus | v1 |
| `voltnav-obd-2026-12-18.csv` | 5 pertes « Bluetooth is off », 1 arrêt des tentatives | `2026.12.17-128` (voir l'export suivant) | v2, mais **aucun échange** |
| `voltnav-obd-1797571776.txt` | Export du laboratoire, 18/12 à 06 h 29 | `2026.12.17-128-Google-debug` | v2, **aucun échange** |

L'export de 15 h 35 déjà présent dans les tests (`e208-vgate-2026-12-17-1535.txt`) porte `2026.12.17-63` et correspond au début du journal du 17/12 : tout le journal du 17/12 vient vraisemblablement de cette version ou d'une version voisine antérieure aux correctifs.

**Conséquence importante :** le décodeur v2 (D877 sur un octet, initialisation sans `ATFCSM1`) n'a encore **jamais lu la voiture**. La seule session de la version 128 (18/12) a eu lieu Bluetooth coupé. Les valeurs v2 ci-dessous sont recalculées à partir des octets bruts du 17/12.

## 2. Comptages

### Par jour

| Jour | Échanges | Réponses valides | Invalides (rejetées) | NO DATA | CAN ERROR | Commande AT refusée « ? » | Délais dépassés | Erreurs Bluetooth |
|---|---|---|---|---|---|---|---|---|
| 16/12 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| 17/12 | **684** | 472 (+ 143 « OK » AT) | 41 (toutes D877) | 6 | 11 | 11 (`ATFCSM1`) | 0 | **47** |
| 18/12 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 5 (« Bluetooth is off ») |
| **Total** | **684** | **472** | **41** | **6** | **11** | **11** | **0** | **52** |

L'export du laboratoire du 18/12 compte 4 erreurs : ce sont les 4 premières des 5 du journal (exporté avant la cinquième), pas des erreurs en plus.

Détail des 684 échanges : 154 commandes AT (11 initialisations de 14 commandes) et 530 requêtes `22` (D410 215, D815 109, D816 109, D877 43, D865 43, D860 11). Les 472 réponses valides se retrouvent exactement dans le CSV : 206 niveaux, 107 tensions, 107 intensités, 41 énergies, 11 SOH. Aucune température dans le CSV : l'ancien décodeur rejetait les 41 réponses D877.

### Vérification des chiffres du testeur

- **684 échanges : confirmé.**
- **34 erreurs Bluetooth : exact à 19 h 22**, pas sur la journée. Le cumul des erreurs atteint 34 avec la dernière tentative de 19 h 22. Le journal complet du 17/12 en compte **47** (13 de plus le soir : 10 tentatives ratées entre 22 h 10 et 22 h 24, 3 « Bluetooth is off » à 22 h 56), et 5 de plus le 18/12, soit **52** au total.

Par message :

| Message | 17/12 | 18/12 |
|---|---|---|
| `read failed, socket might closed or timeout, read ret: -1` | 43 | 0 |
| `Broken pipe` | 1 | 0 |
| `Bluetooth is off` | 3 | 5 |

Une seule de ces 52 erreurs est la perte d'une liaison ouverte (`Broken pipe`, 18 h 20). Les 51 autres sont des **tentatives d'ouverture ratées** : l'ancienne version les écrivait toutes « link lost ».

Les échecs d'ouverture ont deux signatures nettes (délai entre `open` et l'erreur) :

- **lent, ≈ 6,4 s** (23 cas) : le boîtier ne répond pas du tout (endormi, voiture éteinte, hors de portée) ;
- **rapide, 0,1 à 2 s** (20 cas) : le boîtier est là mais refuse la connexion (il se réveille, ou une autre connexion le tient).

### Par session (17/12)

« Ouv. » = ouvertures de liaison ; « Éch. » = tentatives ratées.

| # | Heure | Contexte | Ouv. | Éch. | Échanges | Valides | Inval. | NO DATA / CAN | Fin |
|---|---|---|---|---|---|---|---|---|---|
| 1 | 15:35:13 | garée, contact mis | 1 | 0 | 20 | 5 | 1 | | changement d'appareil dans le labo |
| 2 | 15:35:16 | **Galaxy Buds3 Pro (BLE) choisis** | 1 | 0 | 0 | | | | arrêt après 0,6 s |
| 3 | 15:35:16 | garée ; approbation du niveau à 15:35:44 | 1 | 0 | 28 | 13 | 1 | | app en arrière-plan |
| 4 | 15:36:32 | garée | 1 | 0 | 20 | 5 | 1 | | arrière-plan |
| 5 | 15:36:52 | garée | 1 | 0 | 17 | 3 | 0 | | arrière-plan |
| 6 | 15:41:10 | voiture éteinte (12,6 V) | 1 | 0 | 20 | 0 | 0 | 6 CAN | voiture muette |
| 7 | 15:44:23 | voiture éteinte (12,4 V) | 2 | 1 | 19 | 0 | 0 | 5 CAN | voiture muette |
| 8 | 16:20:43 | voiture éteinte | 3 | 3 | 0 | | | | arrière-plan |
| 9 | 16:29:11 | voiture éteinte | 1 | 1 | 0 | | | | erreur notée après l'arrêt |
| 10 | 16:36:45 | voiture éteinte | 1 | 1 | 0 | | | | sondes arrêtées (`LINK_UNAVAILABLE`, 5 échecs) |
| 11 | 16:38:22 | en sommeil | 0 | 0 | 0 | | | | rien envoyé (correct) |
| 12 | 16:39:00 | voiture mise en marche (13,6 V) | 5 | 4 | 21 | 6 | 1 | | liaison à 16:39:55 ; recherche lancée par le conducteur |
| 13 | 16:40:12 | voiture allumée, à l'arrêt (3 à 16 A) | 1 | 0 | 82 | 59 | 6 | 3 NO DATA | voiture éteinte 16:44:03, `VEHICLE_ASLEEP` 16:45:04 |
| 14 | 18:02:35 | **reprise « navigation ou roulage »** | 5 | 5 | 0 | | | | recherche relancée par le conducteur |
| 15 | 18:03:10 | idem | 4 | 4 | 0 | | | | recherche relancée par le conducteur |
| 16 | 18:03:31 | trajet 1 | 4 | 3 | 123 | 101 | 8 | | liaison à 18:03:52 ; **journal muet à 18:11:25** (§4) |
| 17 | 18:13:03 | trajet 2, arrêt, trajet 3 | 8 | 7 | 334 | 280 | 23 | 3 NO DATA | voiture éteinte 19:01:47 |
| 18 | 19:21:34 | voiture éteinte | 4 | 4 | 0 | | | | arrière-plan |
| 19 | 19:22:16 | voiture éteinte | 1 | 1 | 0 | | | | `LINK_UNAVAILABLE` |
| 20 | 22:10:28 | soir, sans navigation | 5 | 5 | 0 | | | | `LINK_UNAVAILABLE` |
| 21 | 22:11 à 22:16 | 5 démarrages en sommeil | 0 | 0 | 0 | | | | rien envoyé (correct) |
| 22 | 22:22:10 | sans navigation | 4 | 4 | 0 | | | | arrière-plan |
| 23 | 22:24:13 | sans navigation | 1 | 1 | 0 | | | | `LINK_UNAVAILABLE` |
| 24 | 22:56:24 | Bluetooth coupé par le conducteur à 22:30 | 3 | 3 | 0 | | | | fin du journal |
| | | **Total** | | **47** | **684** | **472** | **41** | **6 + 11** | |

18/12 : deux démarrages à 06:29 Bluetooth coupé (4 + 1 échecs « Bluetooth is off », puis `LINK_UNAVAILABLE` après 5), un troisième à 06:30 sans aucune ouverture (correct).

## 3. Erreurs Bluetooth : normales ou anormales

| Groupe | Heure | Erreurs | Situation | Verdict |
|---|---|---|---|---|
| A | 15:44 | 1 lente | voiture éteinte, boîtier qui se réveille | normal |
| B | 16:20 à 16:36 | 5 lentes | voiture éteinte, app ouverte sans navigation | normal |
| C | 16:39 | 3 lentes + 1 rapide | voiture qu'on allume, boîtier qui se réveille | normal |
| D | 18:02:37 à 18:03:38 | **12 rapides** | juste après « navigation ou roulage démarré » | **anormal au sens de l'app** (voir ci-dessous) |
| E | 18:20:44 à 18:23:24 | 1 `Broken pipe` + 6 lentes | 61 s après l'arrêt de la voiture (muette depuis 18:19:43), sans navigation : le boîtier s'est endormi | normal |
| F | 19:21 à 19:22 | 5 lentes | voiture éteinte | normal |
| G | 22:10 à 22:24 | 7 rapides + 3 lentes | soir, sans navigation ni roulage ; état de la voiture inconnu | normal (cause des refus rapides non identifiée) |
| H | 22:56 et 18/12 06:29 | 3 + 5 « Bluetooth is off » | Bluetooth du téléphone coupé (journal : `bluetooth state 13` puis `10` à 22:30) | normal |

Bilan : **40 normales** sur les 52 ; **12 anormales au sens de l'app** (groupe D, `active` vrai) ; **aucune en roulage**.

Groupe D en détail : la voiture ne roulait probablement pas encore. À la connexion (18:03:52) le courant est de 3 à 5 A et le niveau stable ; le premier appel de puissance (68 A) arrive à 18:04:43. Ces 12 erreurs n'ont donc pas coupé de données en roulage, mais elles ont **retardé la première mesure de 77 s** au départ. Le conducteur a relancé deux fois la recherche, ce qui a remis à zéro l'attente entre tentatives. Avec les règles actuelles (`LinkQuality`), ce seraient 12 tentatives ratées, pas des pertes.

Pendant les trois trajets (18:03:52 à 18:19:43, puis 18:47:32 à 19:01:47), **la liaison Bluetooth n'a jamais lâché**. Une interruption de 98 s sans erreur s'est toutefois produite en roulage (§4).

### Reconnexion automatique

| Cas | Délai jusqu'à la première réponse | Remarque |
|---|---|---|
| 15:44:23, voiture éteinte | 15,3 s (1 échec) | |
| 16:39:00, voiture qu'on allume | 55 s (4 échecs) | attentes de 2, 4, 8 s puis succès |
| 18:02:35, reprise pour la navigation | 77 s (12 échecs, 2 relances manuelles) | refus rapides du boîtier |
| 18:47:30, reprise au départ du trajet 3 | **1,8 s** | après les sondes arrêtées depuis 18:23 |
| Après la seule vraie perte (18:20:44, voiture éteinte) | pas de reconnexion avant la reprise de 18:47 | voulu : 7 essais puis arrêt sans navigation (`LINK_UNAVAILABLE`) |

La reconnexion automatique fonctionne. Les arrêts prévus fonctionnent aussi : voiture muette pendant 60 s, puis plus rien (16:45) ; 5 échecs sans navigation, puis plus aucune ouverture tant que rien ne réveille la source (sessions 11, 21, et 06:30 le 18/12).

## 4. Anomalies vues dans le journal (hors Bluetooth)

1. **Arrêt silencieux en roulage, 18:11:25 à 18:13:03 (98 s).** La dernière requête part à 18:11:25. Ensuite plus rien : ni requête, ni erreur, ni « stop ». À 18:13:03 la source redémarre (nouvelle session CSV, nouvelle initialisation). Le niveau a baissé de 0,73 point pendant le trou. C'est le seul trou de données en roulage. Hypothèse : mort du processus ou blocage du fil d'interrogation. À croiser avec la liste des plantages du 17/12 vers 18 h 11.
2. **Même signature à 19:01:47.** Une seule sonde NO DATA, puis rien jusqu'à 19:21:34 : ni les deux sondes suivantes (toutes les 30 s), ni l'arrêt `VEHICLE_ASLEEP` attendu à 19:02:47. Même hypothèse.
3. **Galaxy Buds3 Pro sélectionnés à 15:35:16** (labo) : déjà corrigé (`DeviceFilter`), à revérifier sur le téléphone.
4. **`ATFCSM1` refusé 11 fois sur 11** : déjà retiré de l'initialisation v2. Sans effet sur les lectures : toutes les réponses tiennent en une trame.
5. **Nouvelle version (18/12) :** le journal écrit encore `ERROR link lost: …` à chaque tentative ratée, et `ObdStats.reconnections=4` compte en réalité des échecs (le résumé `LinkQuality` du même export dit `reconnections 0`, `link reopen attempts failed 4`). C'est ce genre de libellé qui a produit le chiffre de 34.
6. **Bluetooth coupé :** l'app tente 4 ou 5 ouvertures à 2, 4 puis 8 s alors que le Bluetooth est éteint. C'est sans conséquence, mais inutile.

## 5. Décodeurs : vérification valeur par valeur

Toutes les valeurs ci-dessous sont des mesures de la voiture, décodées avec les formules du profil. Les puissances et énergies intégrées sont **calculées** par cette analyse.

| PID | Formule | Plage observée | Cohérence | Verdict |
|---|---|---|---|---|
| D410 niveau | /512 % | 22,98 à 37,57 % | Baisse en roulage, remonte en récupération (exemple : 30,90 → 31,07 % à −42 A). 37,6 % confirmé au tableau de bord à 15:35. | **Formule cohérente**, un seul point comparé au tableau de bord |
| D815 tension | /16 V | 359,5 à 394,6 V (repos 381 à 391 V) | Au repos, la tension baisse avec le niveau (390,9 V à 37,6 % ; 381 V à 23 %). Elle chute sous forte décharge et monte en récupération : V ≈ 384,2 − 0,109 × I (résistance interne ≈ 0,11 Ω, plausible à 8–10 °C). | **Cohérente** |
| D816 courant | 32 bits /64 − 1200 A | −80,5 à +136,3 A | 0,5 à 0,9 A contact mis, 3 à 16 A voiture allumée à l'arrêt (chauffage probable), jusqu'à 136 A × 368 V ≈ 50 kW en accélération, jusqu'à −80 A ≈ −32 kW en récupération. Échelle confirmée par l'énergie (§7). | **Échelle et zéro cohérents ; signe établi (§6)** |
| D877 température | v2 : A − 40 °C | octets `30`, `31`, `32` → **8, 9, 10 °C** | Monte de 8 à 10 °C sur environ 1 h de roulage en décembre : plausible. L'app du 17/12 (v1) les a **toutes rejetées** (41 réponses « INVALID »). | **v2 cohérente avec les octets réels** ; jamais lue en direct par la v2 |
| D865 énergie | /64 kWh | 7,39 à 13,52 kWh | Baisse en roulage, remonte en récupération (7,56 → 7,91 kWh à 18:56–18:57). Variation égale à ∫U·I à 3 % près (§7). | **Unité kWh confirmée** ; sens « énergie restante », mais pas proportionnelle au niveau (§7) |
| D860 SOH | (B·256+C)/16 % | 90,5625 % (11 fois `05 A9`) | Identique sur 3 h 30, plausible pour une batterie de 2020 | **Stable** ; aucune référence pour le vérifier |

NO DATA et CAN ERROR n'apparaissent que voiture éteinte (adaptateur à 12,4–12,6 V, contre 13,4–13,7 V voiture allumée) : la détection « voiture muette » est correcte. Aucune réponse négative (`7F`) de la BMS.

## 6. Signe du courant D816

**Conclusion : un courant positif est une décharge (`DISCHARGE_POSITIVE`).** Les données le prouvent par trois indices indépendants :

1. **Niveau et intégrale.** Trajet 3 (18:47:32 à 18:59:34, 722 s) : le niveau baisse de 6,58 points pendant que +6,03 Ah s'intègrent. Trajet 1 (453 s) : −3,56 points pour +4,91 Ah. C'est le critère même de `CurrentSignDetector` (au moins 2 points, 1 Ah et 5 min), rempli deux fois.
2. **Énergie D865.** Sur 3 fenêtres, ∫U·I (courant positif compté positivement) est égal à la baisse de D865 à 3 % près (§7). Avec l'autre convention, l'énergie monterait pendant qu'on la consomme.
3. **Physique de la tension.** Les 9 mesures à moins de −5 A ont toutes une tension au-dessus du repos (jusqu'à 394,6 V à −51 A). Les 26 mesures au-dessus de +50 A sont en moyenne à 376,4 V. Une batterie qui reçoit du courant monte en tension ; une batterie qui en fournit chute. Le niveau remonte aussi pendant les courants négatifs.

Cette conclusion ne dépend pas de la version du décodeur : D816 n'a pas changé entre v1 et v2.

## 7. Énergie D865

### Comparaison avec l'énergie intégrée U × I

Calcul : tension et intensité appariées à 2 s près, trapèzes, convention de signe du §6. Ce sont des valeurs **calculées**.

| Fenêtre | Durée | ∫U·I (calculé) | Baisse de D865 | Écart | Baisse du niveau | Charge intégrée |
|---|---|---|---|---|---|---|
| 16:39:56 à 16:43:54, voiture allumée à l'arrêt | 238 s | 0,235 kWh | 0,234 kWh | 0 % | 0,30 point | 0,60 Ah |
| 18:03:53 à 18:11:26, trajet 1 | 453 s | 1,845 kWh | 1,890 kWh | −2 % | 3,56 points | 4,91 Ah |
| 18:13:05 à 18:19:34, trajet 2 (circulation hachée) | 389 s | 0,485 kWh | 0,641 kWh | −24 % | 1,92 point | 1,30 Ah |
| 18:47:32 à 18:59:34, trajet 3 | 722 s | 2,260 kWh | 2,328 kWh | −3 % | 6,58 points | 6,03 Ah |

Trois fenêtres sur quatre concordent à 3 % près. L'écart du trajet 2 s'explique vraisemblablement par l'échantillonnage : une intensité toutes les 20 s rate les pics courts d'une circulation hachée. **D865 est donc bien en kWh, à la bonne échelle, et suit l'énergie réellement tirée du pack.**

### D865 à plusieurs niveaux

Points voiture à l'arrêt ou presque, courant faible :

| Heure | Niveau D410 | D865 | D865 ÷ niveau × 100 |
|---|---|---|---|
| 15:35 | 37,57 % | 13,516 kWh | 35,98 kWh |
| 16:43 | 37,24 % | 13,250 kWh | 35,58 kWh |
| 18:03 | 36,94 % | 12,906 kWh | 34,94 kWh |
| 18:19 | 30,75 % | 10,047 kWh | 32,67 kWh |
| 18:47 | 30,34 % | 9,891 kWh | 32,60 kWh |
| 19:01 | 23,01 % | 7,391 kWh | 32,12 kWh |

- **Le rapport n'est pas constant** : il baisse de 36,0 à 32,1 kWh (−11 %) quand le niveau passe de 37,6 à 23,0 %. C'est bien au-delà de la résolution (1/64 kWh). L'hypothèse 2 de `ALPHA4_OBD2_MEASURE.md` (énergie proportionnelle au niveau, batterie pleine à 36 kWh) est **écartée**.
- Entre les deux extrêmes au repos, la droite vaut **42,1 kWh pour 100 points**, avec une énergie nulle vers **5,4 %** affichés. C'est presque exactement l'hypothèse 1 (« réserve basse exclue » : 41,9 kWh pour 100 points, zéro vers 5,3 %), et la pente vaut la capacité utile × SOH (46,3 × 0,9056 = 41,9 kWh).
- **Mais** les points intermédiaires s'écartent de cette droite (18:19 : 0,6 kWh sous la droite). Les pentes locales vont de 33 à 53 kWh pour 100 points selon la fenêtre. Comme D865 suit fidèlement ∫U·I, c'est le niveau D410 qui bouge de façon non linéaire sur les courtes fenêtres (corrections dynamiques du BMS ou filtrage de l'affichage).
- La plage couverte (14,6 points, de 23 à 37,6 %) et la température (8 à 10 °C) sont trop étroites pour trancher. Le protocole demandait trois niveaux espacés d'au moins 20 points.

**Conclusion D865 :** c'est une énergie restante en kWh, cohérente avec l'énergie mesurée. Elle n'est pas proportionnelle au niveau. L'hypothèse « énergie au-dessus d'une réserve d'environ 5 % » est la favorite, mais elle **n'est pas prouvée**. Prédictions vérifiables si elle est juste : environ 20,8 kWh à 55 % et 31,4 kWh à 80 %. Avec l'ancienne hypothèse proportionnelle, on aurait 19,8 et 28,8 kWh.

## 8. Lecture seule

Commandes envoyées sur les trois jours, toutes vues dans les journaux :

| Commande | Nombre | Nature | Passe `Elm327.isAllowed` |
|---|---|---|---|
| `ATWS ATE0 ATL0 ATS0 ATH1 ATCAF1 ATSP6 ATAT1 ATRV` | 11 chacune | configuration du boîtier | oui |
| `ATFCSD300000`, `ATFCSM1` | 11 chacune | contrôle de flux du boîtier (`ATFCSM1` refusé « ? ») | oui |
| `ATSH6B4 ATFCSH6B4 ATCRA694` | 11 chacune | choix de l'ECU, dans le boîtier | oui |
| `22D4101 22D8151 22D8161 22D8771 22D8651 22D8601` | 215, 109, 109, 43, 43, 11 | service `0x22`, lecture par identifiant (le dernier chiffre est le nombre de trames attendues, propre à l'ELM327 : il ne part pas sur le bus) | oui |

**Aucune** commande hors AT et service 22. Aucun service 01 ou 09, aucun 10, 11, 14, 27, 2E, 2F, 31 ni 3E, aucune lecture de VIN, aucun balayage. Aucune réponse négative de la voiture. Verdict : **lecture seule respectée.**

## 9. Ce que les données valident, et ce qu'elles ne valident pas

| Point | Validé par ces données ? |
|---|---|
| Liaison SPP avec le Vgate iCar Pro « Android-Vlink » | **Oui** : 11 initialisations réussies, 684 échanges, aucun délai dépassé, réponses en 20 à 50 ms |
| Liaison stable en roulage | **Oui** pour le Bluetooth (0 erreur en roulage sur trois trajets) ; **non** pour la boucle d'interrogation (98 s muettes à 18:11, §4) |
| Reconnexion automatique et arrêts prévus | **Oui** (§3) ; 77 s de retard au départ de 18:02 |
| Filtre des écouteurs | **Non vérifiable** : les journaux viennent d'avant le correctif |
| D410 | Formule cohérente, 1 point comparé au tableau de bord (37,6 %) |
| D815, D816 (échelle) | Cohérence physique démontrée, sans référence extérieure |
| Signe de D816 | **Oui : positif = décharge** (§6) |
| D877 v2 | Cohérente avec les octets réels (8–10 °C) ; jamais lue en direct par une app v2 |
| D865 unité kWh | **Oui** (∫U·I à 3 % près) |
| D865 sens exact et capacité pleine | **Non** : hypothèse « réserve basse » favorite, plage trop étroite |
| D860 | Stable ; aucune référence |
| Lecture seule | **Oui** |
| Comptages du testeur | 684 : **oui** ; 34 : **oui à 19 h 22**, 47 sur toute la journée du 17/12, 52 en tout |

## 10. Recommandations

Ce sont des recommandations seulement : rien n'a été modifié. Tout changement de formule demande d'augmenter `decoderVersion`, et aucune confiance ne monte sans donnée physique.

1. **Signe du courant.** Écrire dans `OBD2.md` que D816 positif = décharge sur l'e-208 2020, avec les preuves du §6. Ensuite, avec l'accord de Guillaume, fixer `DISCHARGE_POSITIVE` pour ce profil. Ce n'est pas une formule, mais si le signe entre dans le profil, il doit entrer dans l'empreinte. Confirmation souhaitable : une recharge AC voiture allumée, où l'on attend un courant négatif stable (environ −18 A à 7 kW). Le courant reste hors navigation.
2. **D410 vers `VEHICLE_VALIDATED`.** Pas encore. Il n'y a qu'un point comparé au tableau de bord. Relever OBD2 et tableau de bord à deux autres niveaux (par exemple vers 80 % et 55 %) ; si les écarts sont inférieurs à 1 point, la montée est justifiée.
3. **D865.** Garder `SINGLE_SOURCE` et le contrôle `EnergyCheck`. Relever D865 voiture au repos vers 55 % et 80 %, et si possible à 100 %. Comparer aux prédictions du §7 : 20,8 et 31,4 kWh si la réserve est d'environ 5 %. Pour les consommations sur un court trajet, D865 (ou ∫U·I) est plus fiable que les écarts de D410.
4. **D877.** Première session avec la version 128 ou plus récente : vérifier que `BATTERY_TEMP_AVG` apparaît dans le CSV (8 à 10 °C attendus par ce temps) et le comparer à la température extérieure.
5. **Approbation du niveau.** L'approbation de 15:35:44 a été donnée sous le décodeur v1 ; 202 niveaux ont ensuite servi à la navigation (la formule de D410 est inchangée, donc ces valeurs étaient justes). Avec la v2, l'empreinte change : refaire l'approbation une fois.
6. **Arrêts silencieux (18:11 et 19:01).** Vérifier dans la liste des plantages s'il y a eu une mort du processus à ces heures. Envisager d'écrire dans le journal le démarrage du processus et le remplacement de la source, pour que le prochain export le dise.
7. **Libellés du journal.** Écrire « open failed » (et non « link lost ») pour une tentative ratée. Renommer ou corriger `ObdStats.reconnections`, qui compte des échecs. Sans cela, le chiffre de 34 se reproduira.
8. **Bluetooth coupé.** Ne pas tenter d'ouverture tant que le Bluetooth est éteint ; attendre l'événement « Bluetooth allumé », déjà reçu par l'app.
9. **Départ de trajet.** Au prochain trajet avec la version 128, lire le temps de reconnexion mesuré par `LinkQuality`. Si les refus rapides des 77 s de 18:02 se répètent, étudier une attente plus courte au réveil de la voiture.
10. **Tests.** Ajouter le journal `.tsv` du 17/12 aux ressources de `ObdRealJournalTest`, après avoir **anonymisé le nom des écouteurs** (« Buds3 Pro de … ») comme pour l'export de 15 h 35.
11. **Filtre des écouteurs.** À revérifier sur le téléphone avec la version 128 (protocole §9.5 de `ALPHA4_OBD2_MEASURE.md`).
