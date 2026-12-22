# Banc privé des trajets réels

Le dépôt est public : aucun trajet réel n'y entre. Ce banc rejoue des trajets réels avec le moteur de la version en cours, sans les publier, et ne rend que des chiffres de groupe.

```
tools/volt/energy_bench/bench.py --dir DOSSIER                      # ses propres trajets
VOLT_CORPUS_READ_TOKEN=… tools/volt/energy_bench/bench.py --api URL # ceux que les testeurs ont prêtés
    --baseline REF         rejoue les mêmes trajets avec cette version, échoue si la nouvelle est moins bonne
    --report fichier.json  garde les chiffres de groupe
```

## Ce qui protège les trajets

- Les trajets des testeurs sont relus sur le serveur à chaque passage (`GET /v1/corpus`), jamais recopiés : un accord retiré disparaît du passage suivant.
- Ils n'existent que dans un dossier temporaire, effacé à la fin, même après un échec. La sortie de Gradle est coupée.
- Aucun chiffre pour un groupe de moins de 5 trajets ou 3 voitures. Le pire dixième n'est donné qu'à partir de 20 trajets.
- À lancer hors de GitHub Actions, dont les journaux sont publics. Le jeton ne lit que ces extraits.

## Ce qui est mesuré

| Motorisation | Mesures |
|---|---|
| Électrique, hybride rechargeable (batterie) | les quatre du [corpus public](../../../android/libs/ev/src/test/resources/energy-replay/README.md), pour trois finesses de jauge |
| Essence, diesel, hybride, hybride rechargeable (carburant) | écart entre litres annoncés au départ et litres brûlés, par le modèle seul puis avec ce que les trajets précédents de la même voiture ont appris |

Un niveau estimé par VoltNav, une donnée absente, un plein en route ou moins de 3 litres brûlés écartent le trajet : une donnée inconnue n'est jamais comptée comme zéro. Un hybride rechargeable n'apprend pas : sa part électrique passerait pour un moteur sobre.

## Limites

- Le service qui prête les trajets (`tools/volt/telemetry/corpus.py`) n'est pas déployé : la voie `--api` n'est vérifiée que par des tests.
- Côté carburant, aucun trajet réel n'a encore été rejoué.
