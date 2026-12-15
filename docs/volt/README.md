# Volt

GPS pour véhicules électriques, construit sur [Organic Maps](https://github.com/organicmaps/organicmaps). Volt lit la batterie de la voiture par un adaptateur OBD2 Bluetooth, estime la consommation et prépare les arrêts de recharge. Tout reste sur le téléphone : pas de compte, pas d'abonnement, pas de serveur.

Premier véhicule visé : Peugeot e-208 2020, avec Android Auto filaire.

## État

Prototype. Batterie lue en OBD2 et affichée dans les réglages et dans Android Auto, avec un simulateur pour tester sans voiture. La planification des recharges existe comme algorithme testé mais n'est pas encore reliée aux itinéraires. Rien n'a encore été essayé dans la voiture. Détail : [ROADMAP.md](ROADMAP.md).

## Documents

- [ARCHITECTURE.md](ARCHITECTURE.md) : organisation du code, composants, planificateur
- [OBD2.md](OBD2.md) : PID de l'e-208, sources, sécurité, validation à faire
- [CHARGING_DATA.md](CHARGING_DATA.md) : sources de bornes, licences
- [ANDROID_AUTO.md](ANDROID_AUTO.md) : limites des templates, tests DHU, installation
- [BUILD.md](BUILD.md) : compilation, tests, fusion upstream
- [DECISIONS.md](DECISIONS.md) : décisions et limites connues
- [ROADMAP.md](ROADMAP.md)

## Licences et attributions

- Code : Apache 2.0, comme Organic Maps (`LICENSE`, `NOTICE`). Les mentions d'Organic Maps restent dans l'app (À propos).
- Cartes : © contributeurs OpenStreetMap, ODbL (`DATA_LICENSE.txt`).
- Bornes (à venir) : transport.data.gouv.fr, Licence Ouverte 2.0.
- Volt n'est ni affilié ni soutenu par Organic Maps, Stellantis ou Peugeot.
