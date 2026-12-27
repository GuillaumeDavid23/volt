# Prix des bornes

État : codé et testé automatiquement (JVM). Non essayé sur téléphone ni en voiture.

## Dans quel ordre

`ChargePricing` (`libs/ev`) prend le premier prix trouvé :

1. l'abonnement que le conducteur a saisi pour ce réseau ;
2. le tarif publié par QualiCharge pour cette station (`charge_tariffs.tsv.gz`) ;
3. le prix écrit par l'opérateur dans le fichier national IRVE, s'il se lit sans doute possible (`DeclaredPrice`) ;
4. le prix public saisi à la main par le conducteur ;
5. le prix habituel du réseau pour cette puissance ;
6. l'estimation générale, selon la puissance.

Seuls les deux premiers sont présentés comme le prix. Les suivants portent « prix indicatif » ou « prix estimé », et la fiche de la borne dit d'où ils viennent. Un prix absent n'est jamais compté comme nul.

## Prix habituel d'un réseau

`tools/volt/charge_tariffs.py` écrit les lignes « = » du fichier :

- la médiane des tarifs publiés par l'opérateur, par classe de puissance (jusqu'à 43 kW, jusqu'à 150 kW, au-dessus), seulement avec au moins 5 stations et un écart interquartile d'au plus 0,10 €/kWh ;
- à défaut, le prix lu sur la page officielle de l'opérateur (`tools/volt/operator_prices.tsv`, avec l'adresse et la date). Jamais un comparateur, jamais une source payante.

Un réseau dont les prix varient trop (collectivités, stations de partenaires) n'en a pas : l'estimation générale reste, dite comme telle.

## Couverture au 27/12/2026

11 626 stations de plus de 43 kW :

| Prix retenu | Stations |
|---|---|
| publié pour la station | 4 583 |
| écrit dans le fichier national | 1 033 |
| habituel du réseau | 1 109 |
| estimation générale | 4 901 |

Là où le texte du fichier national et QualiCharge existent tous les deux, ils concordent dans 96 % des cas (2 328 sur 2 432). Les textes « par kwh de charge » sont hors taxes : la TVA est ajoutée.

Sans prix public trouvé : Atlante, Izivia (fourchette seulement), Freshmile, EVzen.

## Mise à jour

```bash
python3 -I tools/volt/charge_tariffs.py statique.csv tarifs.csv \
  android/app/src/main/assets/volt/charge_tariffs.tsv.gz android/app/src/main/assets/volt/charge_points.tsv.gz
```

Relire en même temps les pages de `operator_prices.tsv` et changer leur date.
