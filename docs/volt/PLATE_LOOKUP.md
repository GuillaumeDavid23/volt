# Identifying a vehicle by its plate (France): study of 22/12/2026

**Conclusion: not for Alpha 6.** No free or open source exists, every private offer is paid, and the ones read do not say
under which licence they hold the registration data. The local catalogue ([VEHICLE_CATALOG.md](VEHICLE_CATALOG.md)) is the
way in. Nothing was subscribed and no trial was opened: accuracy below is what is published, not something we measured.

## Official access

The registration system (SIV) belongs to the Ministry of the Interior. Its
[reuse guide](https://interieur.gouv.fr/content/download/131721/1046651/file/Guide-reutilisation-donnees-siv-MAJ-30.05-2022.pdf)
(May 2022) says:

- any reuse of its personal **or technical** data needs a licence from the ministry, possibly after an inquiry (p. 5);
- the « technical » licence gives make, commercial name, first registration, body, fuel, power and CO2, without the owner
  (p. 6, 22). It exists in two levels: direct from the ministry, or from a reseller who holds one (p. 6-7);
- passing data on to someone without a licence is forbidden (p. 7);
- yearly technical fees go from 250 EUR (one update a year) to 25 000 EUR (daily), plus a price per line (p. 12, 24).

The guide does not deal with an application for the general public: whether each driver's lookup would need VoltNav to hold
a level 2 licence is a question for the ministry, not one to settle ourselves. The State's own API
([API Particulier](https://www.data.gouv.fr/dataservices/extrait-dimmatriculation-vehicule-bouquet-api-particulier)) is
reserved for administrations.

## Private offers

| Offer | Price published | Data | What is missing |
|---|---|---|---|
| [ImmatriculationAPI](https://www.immatriculationapi.com/) | 0.20 EUR a lookup, at least 100; 10 % off above 1 000 | « 40 fields »: make, model, engine size, VIN | licence, accuracy |
| [apiplaqueimmatriculation.com](https://apiplaqueimmatriculation.com/prix-api-plaque-immatriculation/) | 39 to 1 299 EUR a month for 400 to 100 000 lookups (about 0.10 to 0.01 EUR each) | not listed on the price page | licence, fields, accuracy |
| [api-plaque-immatriculation.com](https://www.api-plaque-immatriculation.com/blog/meilleures-api-plaque-immatriculation-comparatif) | free up to 10 a month, then from 59 USD a month | « 100+ fields », some « unknown » on old or imported cars | licence, accuracy |
| [Auto-Ways](https://auto-ways.net/nos-apis/api-plaque-immatriculation/) | on request | « 100+ fields »: energy, power, mass, dimensions | price, licence, accuracy |

None publishes a success rate. None of the pages read mentions the **usable battery capacity**: for an electric car the
driver would still have to choose the version, which is what the catalogue asks already.

## If it is taken up later

1. The provider shows its SIV licence and says in writing that a consumer application may use it.
2. Guillaume approves the spending; a free quota is enough to measure the success rate on some thirty known plates.
3. The call goes through our server (no key in the application), behind an explicit gesture of the driver.
4. The plate is used for that one call: never stored, logged or sent to telemetry, also when it fails. The provider receives
   it, so the privacy notice says so first.
5. The answer only preselects a car of the local catalogue; the driver confirms it.
