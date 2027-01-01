# Aires d'autoroute annoncées

Demande de Guillaume du 31/12/2026, d'après un retour de testeur : annoncer les aires sur autoroute, seulement sur un long trajet, en disant si on peut y recharger, manger, etc.

**État : codé, tests automatiques sur ordinateur et contrôle du bon côté sur de vraies cartes, entendu et vu sur émulateur le 31/12 ([VALIDATION_6.3.md](VALIDATION_6.3.md)). Jamais essayé sur téléphone, Android Auto ou voiture.**

## Ce que voit et entend le conducteur

- Une ligne dans le panneau du bas : « Aire du Lac · 9 km », puis « Recharge · restauration · toilettes ».
- Une phrase, une seule fois par aire : « Aire du Lac dans 10 kilomètres, avec recharge, restauration et toilettes ».
- Réglages, alertes de conduite, « Annoncer les aires d'autoroute » : allumé par défaut.

| Aire | À l'écran | À la voix |
|---|---|---|
| Aire de services, ou aire où l'on peut recharger, manger ou faire le plein | à partir de 10 km | une fois, entre 10 et 2 km |
| Simple aire de repos | à partir de 5 km | jamais : il y en a souvent une toutes les dix minutes |

Rien n'est dit sur un trajet court, à moins de 20 km de l'arrivée, ni pour une aire où un arrêt est déjà prévu. Un long trajet est celui de `TripQuestions` : 2 h de conduite, 1 h avec une recharge ; il le reste jusqu'au bout, même repris après un arrêt. À l'écran, c'est la première ligne à disparaître quand la place manque ; les consignes de conduite passent avant à la voix.

## D'où viennent les informations

- Aires (`highway=services`, `highway=rest_area`), restauration, carburant et toilettes : la carte hors ligne. Ce qu'elle ne connaît pas n'est pas dit, sans affirmer que cela manque.
- Recharge : la liste des bornes de VoltNav, si la prise convient à la voiture, à 22 kW au moins, et si la borne n'est pas « à confirmer ». Cela ne dit pas qu'une prise est libre.
- Le carburant n'est pas dit à une voiture électrique.

## La bonne aire, du bon côté

Deux aires se font souvent face. La carte donne les deux ; le calculateur d'itinéraires fait le détour vers chacune depuis la chaussée suivie (`routing/volt_access`, déjà utilisé pour les bornes). Au-delà d'environ 5 minutes de détour, l'aire est écartée. Sans réponse, rien n'est annoncé et la question est reposée 30 s plus tard.

Contrôle sur les cartes 261218, dans les deux sens, sur l'A84, l'A1 avec l'A26, et l'A16 (187 à 311 km) :

- aire du bon côté : 0 à 267 s de détour, les plus longues étant derrière un échangeur ;
- aire d'en face : 493 s et plus en général, mais 309 s pour l'une d'elles, près d'un échangeur.

La limite est donc de 290 s. La marge est mince : une aire d'en face avec un échangeur tout proche peut encore passer, une aire du bon côté mal reliée peut manquer. Trouver les aires d'un trajet entier prend 1 à 3 s et les vérifier 2 à 18 s, sur ordinateur, en version de développement ; l'app le fait par tronçons de 40 km. Pas mesuré sur téléphone.

## Limites

- La distance est celle du milieu de l'aire : la bretelle est quelques centaines de mètres avant.
- La phrase est en kilomètres, même avec les unités impériales.
- Android Auto : la voix vient du téléphone, aucune ligne sur l'écran de la voiture. Rien sur iPhone ; les règles sont dans `libs/ev`, sans dépendance Android.
