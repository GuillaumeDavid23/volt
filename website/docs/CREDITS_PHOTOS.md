# Photos — landing VoltNav (sélection du 18/12/2026)

Toutes les photos viennent de Wikimedia Commons (Unsplash, Pexels et Flickr étaient bloqués ou inaccessibles depuis l'environnement de travail).
Les photos marquées CC0 sont d'anciens imports Unsplash/Pexels publiés sous CC0 à l'époque. Aucune photo n'est générée par IA.
Sorties : `<rôle>-2400.webp` (q78), `<rôle>-1200.webp` (q78), `<rôle>-800.jpg` (q80). Métadonnées EXIF/GPS supprimées (vérifié).

Pour CC BY / CC BY-SA : il faut afficher la mention ci-dessous (par exemple dans une page « Crédits photo » ou en légende) avec un lien vers la licence.
Pour CC BY-SA : nos versions recadrées ou redimensionnées sont des adaptations. Elles doivent rester sous CC BY-SA 4.0 et la mention doit indiquer « recadrée/redimensionnée ».
Cela ne concerne que l'image, pas le reste du site.

| Rôle | Fichiers | Auteur | Source | Licence | Mention à afficher |
|---|---|---|---|---|---|
| hero-route | hero-route-2400.webp / -1200.webp / -800.jpg | Michael Lechner (Unsplash : mlechner) | https://commons.wikimedia.org/wiki/File:Car_countryside_road_Edinburgh_(Unsplash).jpg | CC0 | Aucune obligatoire. Mention de courtoisie : « Photo : Michael Lechner / Unsplash » |
| recharge | recharge-2400.webp / -1200.webp / -800.jpg | Pamsimhaho | https://commons.wikimedia.org/wiki/File:EV_Type2_Charging_Cable1.jpg | CC0 | Aucune obligatoire |
| hiver | hiver-1920.webp / -1200.webp / -800.jpg | Tomasz Zagórski (Unsplash : tomaszzagorski) | https://commons.wikimedia.org/wiki/File:Driving_through_mist_(Unsplash).jpg | CC0 | Aucune obligatoire. Mention de courtoisie : « Photo : Tomasz Zagórski / Unsplash » |
| ete-cote | ete-cote-2400.webp / -1200.webp / -800.jpg | ThierryCollard | https://commons.wikimedia.org/wiki/File:Plage_du_Chay_et_carrelet.jpg | CC BY-SA 4.0 | « Plage du Chay et carrelet, Royan » — ThierryCollard, CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/), via Wikimedia Commons, redimensionnée |
| interieur | interieur-2400.webp / -1200.webp / -800.jpg | Arkady Lifshits (Unsplash : overdriv3) | https://commons.wikimedia.org/wiki/File:Car_dashboard_on_highway_(Unsplash).jpg | CC0 | Aucune obligatoire. Mention de courtoisie : « Photo : Arkady Lifshits / Unsplash » |
| telephone | telephone-2400.webp / -1200.webp / -800.jpg | Shixart1985 | https://commons.wikimedia.org/wiki/File:Smartphone_mounted_on_car_dashboard_during_a_drive_in_a_modern_vehicle_with_a_focus_on_navigation_use.jpg | CC BY 2.0 | « Smartphone mounted on car dashboard » — Shixart1985, CC BY 2.0 (https://creativecommons.org/licenses/by/2.0/), via Wikimedia Commons, redimensionnée |
| somme | somme-2400.webp / -1200.webp / -800.jpg | JackyM59 | https://commons.wikimedia.org/wiki/File:Baie_de_Somme_vue_de_Saint-Valery-sur-Somme_(04).jpg | CC BY-SA 4.0 | « Baie de Somme vue de Saint-Valery-sur-Somme » — JackyM59, CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/), via Wikimedia Commons, redimensionnée |
| millau (hero V3.1) | src/assets/landing/photo-millau.jpg (1920 px, vignette Commons standard) | Stefan Krause | https://commons.wikimedia.org/wiki/File:Creissels_et_Viaduct_de_Millau.jpg | CC BY-SA 3.0 | « Creissels et Viaduct de Millau » — Stefan Krause, CC BY-SA 3.0 (https://creativecommons.org/licenses/by-sa/3.0/), via Wikimedia Commons, recadrée |
| android-auto (V3.1) | src/assets/landing/photo-aa.webp (1920 px) | Mavila2 | https://commons.wikimedia.org/wiki/File:Android_Auto_in_usage.jpg | CC BY-SA 4.0 | « Android Auto in usage » — Mavila2, CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/), via Wikimedia Commons, écran flouté et redimensionnée |

## Ce qu'on voit, et les points d'attention

- **hero-route**, 3:2, vue aérienne : route sinueuse dans des collines vertes (Holyrood Park, Édimbourg), avec une petite voiture sombre et un piéton minuscule. Ni plaque ni visage identifiable. Beaucoup d'espace libre à gauche pour du texte. Points d'attention : ce n'est ni la France ni une voiture électrique identifiable, et le WebP 2400 pèse 1,1 Mo à cause du détail de l'herbe. Pour le hero, prévoir un recadrage ou un `srcset` qui privilégie la version 1200.
- **recharge**, 16:9 : gros plan sur une prise de recharge Type 2 branchée sur une voiture grise. Aucun logo ni plaque. Points d'attention : la photo a été prise dans un showroom (éclairage intérieur, sans borne visible) et ne montre pas une aire d'autoroute. C'est une recharge AC (Type 2), pas un connecteur rapide CCS.
- **hiver**, 4:3 : autoroute dans un brouillard épais, vue de la place du conducteur, avec un arbre nu et deux ou trois voitures au loin. **Retouches** : trois plaques et le logo d'une calandre floutés, cadre carré recadré en 4:3. Points d'attention : la source ne fait que 2448 px, donc la plus grande version est **1920 px** (pas d'agrandissement artificiel). Les couleurs sont un peu « filtre Instagram » (bleu-cyan), ce qui colle d'ailleurs à la palette du site.
- **ete-cote**, 3:2 : plage du Chay à Royan, carrelet blanc sur pilotis au premier plan, océan et immeubles blancs. Lumière d'automne ou de printemps, ciel voilé. Points d'attention : un petit panneau rouge « Propriété privée » est lisible de près sur le carrelet, et on voit un chien sur la plage. Il n'y a pas de route ni de voiture : c'est une photo d'arrivée à destination.
- **interieur**, 3:2 : tableau de bord au crépuscule, compteur orange flou à gauche, désodorisant neutre accroché au rétroviseur, feux de voitures en bokeh. Aucun écran ni interface. Point d'attention : il n'y a **pas d'écran central** visible (zone sombre et floue). L'écran Android Auto devra être incrusté par-dessus, ou il faudra une autre photo plus tard.
- **telephone**, 3:2 : smartphone fixé sur un support aimanté de grille d'aération, vu par la tranche, avec une très faible profondeur de champ. Points d'attention : **l'écran du téléphone n'est pas visible**, donc impossible d'y incruster l'interface. Le petit écran d'autoradio en bas est flou et illisible. CC BY 2.0 : mention obligatoire.
- **somme**, 3:2 : baie de Somme depuis Saint-Valery-sur-Somme, chenal, bancs de sable, petit phare rouge et blanc, grand ciel nuageux. Ni personne ni voiture. CC BY-SA 4.0 : mention obligatoire.

## Pistes écartées

- Les nombreuses photos de BMW i3 et Mini de Dietmar Rabich : plaques lisibles et livrées publicitaires.
- « Charging electric car 20180128 » (Santeri Viinamäki) : très belle ambiance d'hiver, mais la marque « MENNEKES » est lisible sur la poignée et le feu arrière de Tesla est reconnaissable.
- « Paisai elurtua » (route enneigée, CC0) : badge GMC visible sur le hayon.
- « Countryside road » (Aaron Burden, CC0) : route vide dans la brume, mais le marquage central jaune est typiquement nord-américain. Gardée en réserve dans raw/hero-alt.jpg.

## Ajouts V3.1 (19/12/2026)

- **millau** : viaduc de Millau depuis Creissels, village et prairies au premier plan, ciel bleu. Vignette Commons 1920 px (l'original 3431 px n'est pas téléchargeable depuis le cloud). Pas de plaque ni de visage identifiable.
- **android-auto** : planche de bord d'une Peugeot 308 (aucun logo visible), écran central et téléphone sur support. L'écran affichait une autre application (Google Maps) : il est **flouté** pour ne pas laisser croire que c'est VoltNav, et le site y pose l'étiquette « Capture de VoltNav dans Android Auto à venir ». À remplacer par une vraie capture de VoltNav dans Android Auto.
- Les photos **interieur** (Lifshits) et **hiver** (Zagórski) ne sont plus utilisées par l'accueil et ont été retirées du dossier src/assets/landing (originaux dans l'historique git).
