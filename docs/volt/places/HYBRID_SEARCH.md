# VoltNav Places : recherche hybride et mises à jour indépendantes

État au 21/12/2026, nuit. **Rien n'est déployé, aucun service n'est ouvert, aucune dépense.** Document d'architecture
du fil Places, à lire avec [NATIONAL_COVERAGE.md](NATIONAL_COVERAGE.md) (mesures) et, côté application,
`docs/volt/ONLINE_SEARCH.md` (complément en ligne du fil Application, déjà codé et éteint par défaut). Chaque
chiffre est marqué *mesuré* ou *estimé*.

## 1. Principe

Le téléphone répond seul, tout de suite, avec ce qu'il a installé. Le réseau n'ajoute que ce qui manque, après coup,
et jamais à la place du local.

| Étage | Où | Contenu | Quand |
|---|---|---|---|
| 0. Historique et favoris | téléphone | ce que l'utilisateur a choisi | dès la 1re lettre |
| 1. Packs installés | téléphone | `places-FR-xx` (+ `places-osm-FR-xx`) des zones téléchargées | dès 2-3 lettres (fil Application : objectifs 100 / 300 ms) |
| 2. Index national embarqué | téléphone (APK, mis à jour à part) | `places-index-FR` (communes, codes postaux, 4,5 Mo gz, *mesuré*) + `places-brands-FR` (magasins des enseignes connues et grands lieux, 3,1 Mo gz, *mesuré*, prototype) | même passe que l'étage 1 |
| 3. Complément national | VPS VoltNav (non déployé) | les mêmes packs, France entière | seulement si l'étage 1-2 ne suffit pas, après 250 ms sans frappe, interrupteur allumé |

Hors ligne, les étages 0 à 2 fonctionnent seuls ; l'étage 3 n'est qu'un plus. Un pack absent n'empêche pas de
trouver « leclerc caen » : l'étage 2 donne les magasins et leur commune, l'application propose alors la navigation
directe (position connue) **et** le téléchargement du département pour la fiche complète.

## 2. Ce que l'index national embarqué apporte (étage 2)

Prototype `voltplaces/brand_index.py` (5056a781), France entière, sources SIRENE + Overture, sans OSM donc sans
contrainte ODbL dans l'APK. Mesures du 20/12 sur les observations nationales :

| Contenu | Lignes | Taille |
|---|---|---|
| `brand_place` : un magasin par ligne (enseigne, commune INSEE, position à 1 m, nom s'il précise l'enseigne : « Leclerc Drive ») | 118 746 (107 enseignes) | 9,2 Mo brut, **3,1 Mo gzip** avec `landmark` |
| `landmark` : gares 5 280, hôpitaux et cliniques 5 132, centres commerciaux 4 023, aéroports et aérodromes 1 703, aires de service 29 | 16 167 | (inclus) |

Génération 7,9 s, 0,8 Go. Essais de lecture (Python, index national + ce fichier, aucun pack) : « leclerc caen » →
5 magasins à Caen (drive, Express…) ; « gare angers » → Saint-Laud, Saint-Serge, Maître-École ; « mcdo nevers »,
« hopital amiens », « ikea lille », « aeroport beauvais » trouvés ; « auchan berck » → rien (aucun Auchan à Berck
dans aucune source, déjà constaté) ; « carrefour roye » → Carrefour City de Roye, **à condition** que
« carrefour » cherche toute la famille (Market, City, Contact, Express : règle d'alias à appliquer dans le moteur).

Limites mesurées du prototype : environ 30 % de lignes de trop pour les grandes enseignes (2 100 McDonald's pour
~1 600 restaurants réels, 67 IKEA dont points de retrait et bureaux) car il dédoublonne seulement par enseigne et
distance ; aires d'autoroute quasi absentes d'Overture (29). **Recommandation : produire ce fichier à partir de la
génération nationale des packs** (même rapprochement, mêmes identifiants `vn:` que les packs et le VPS, donc
dédoublonnage exact), et compléter les aires de service par le fichier carburants et les cartes (fil Maps).

Choix du fichier : un fichier séparé `places-brands-FR` (kind `places-brands`) plutôt que des tables de plus dans
`places-index-FR`, car il change chaque mois (ouvertures, fermetures) alors que les communes changent une fois par
an ; les deux sont petits et se mettent à jour sans l'APK (§ 6). Schéma provisoire déjà transmis au fil Application.

### 2 bis. Commune saisie et correction proposée (contrat Application, 21/12/2026)

Décision de Guillaume (21/12) : **la commune réellement saisie garde la priorité absolue**. Une correction peut être
**proposée** explicitement, jamais substituée automatiquement.

Règles (moteur de référence Python `voltplaces/search.py`, à reproduire dans le C++ du fil Application) :

1. Un mot qui est une vraie commune française (index national) **n'est jamais corrigé**. Si elle est installée, elle
   sert de pivot ; sinon la recherche répond « hors données » pour cette commune (`last_pivot = (…,
   "hors_donnees", commune)`) et l'application propose le téléchargement de son département. Jamais les magasins
   de la ville qui lui ressemble.
2. Si ce mot est en plus à une lettre d'**une seule** commune installée de 2 000 habitants ou plus, le moteur
   renvoie une offre à côté des résultats : `last_suggestion = {"kind": "commune", "typed": "calas", "proposed":
   "Calais", "query": "subway calais"}`. Elle ne change ni les résultats ni leur ordre.
3. Un mot qui n'est **pas** une commune et qui est à une lettre d'une seule grande commune installée (« abeville »)
   reste corrigé comme avant ; l'application affiche alors la commune retenue (« Résultats à Abbeville »), sans offre.

Affichage attendu côté application : une ligne au-dessus des résultats, « Vouliez-vous dire **Calais** ? », qui
relance la recherche avec `query` quand on la touche. Rien n'est mémorisé : la même faute reproduit la même offre.

Mesures (packs q3f + index national, 21/12) : les 7 requêtes ambiguës du corpus de développement
`bench/town_typo_strict_193.tsv` (calas ×3, clais, longeau, hordain, feuges) restent sur la commune tapée et
reçoivent toutes l'offre attendue (Calais ×4, Longueau, Houdain, Fruges) ; **aucune offre** sur les 186 requêtes
claires de ce corpus ni sur les 359 du corpus de développement ; corpus gelés, agrégats seulement : 1 offre sur 534
(holdout, non examinée) et 0 sur 650 (indépendant). Résultats inchangés (l'offre n'entre pas dans le classement).

## 3. Complément national sur le VPS (étage 3)

- **Un seul relais VoltNav** : le serveur de recherche du fil Application (`tools/volt/search_server`, fournisseurs
  `ban-pack` et `ign`) reçoit un fournisseur `places` qui lit les packs Places (`voltplaces.search.Engine`, déjà
  écrit et testé dans `tools/volt/places/server/`). Pas deux services à exploiter.
- Déclenchement : règle déjà codée côté téléphone (`OnlineSearchPolicy` : interrupteur allumé, réseau, ≥ 3
  caractères, moins de 3 résultats locaux ou un numéro introuvable, 250 ms après la recherche locale, annulée à la
  frappe suivante). Pour Places on ajoute : commune nommée connue de l'index national mais dont le pack n'est pas
  installé (cas « leclerc caen » si `places-brands` n'y suffit pas, « boulangerie caen »).
- Données envoyées : texte saisi et position arrondie à 0,01° (~1 km). Rien d'autre.
- Mémoire et temps côté serveur : voir NATIONAL_COVERAGE.md § 6 (mesuré sur 13 départements).

## 4. Dédoublonnage local / distant

1. Même identifiant `vn:FR-xx:NNNNNNN` → même lieu (les packs du téléphone et du serveur viennent de la même
   génération ; les registres garantissent des ids stables d'une génération à l'autre, un id fusionné renvoie vers
   son remplaçant).
2. Versions différentes (pack local d'un mois plus ancien) : l'id reste le même ; l'application garde la fiche la
   plus récente (`meta.version`) et ne montre qu'une ligne.
3. Résultat d'une autre source (adresse BAN, fournisseur `ign`, cartes) : règles de fusion déjà codées par le fil
   Application (7261e538, 5389efa6 : doublon à 250 m), appliquées aussi aux résultats distants.
4. Ordre : les résultats locaux ne bougent jamais quand la réponse distante arrive ; le distant s'ajoute dessous
   (« En ligne · Places · lot du … ») sauf s'il est seul.

## 5. Cache et vie privée

- Cache des recherches récentes **sur le téléphone seulement** : 50 requêtes distantes au plus, 24 h, en mémoire
  puis effacé à la fermeture de l'application ; une clé = texte plié + position arrondie à 0,01°. Il évite de
  renvoyer la même question en tapant / effaçant. Il est vidé avec l'historique de recherche.
- Serveur : aucun historique par défaut. Pas de journal des requêtes (seulement méthode, chemin, statut, durée),
  pas de compte, pas d'identifiant d'appareil, positions arrondies dès la réception, `Cache-Control: no-store`,
  limitation de débit en mémoire. Un cache serveur éventuel serait par requête anonyme (texte + case de 1 km),
  en mémoire, de quelques minutes, jamais écrit sur disque, et n'est pas nécessaire aux volumes prévus.
- Ouvrir le service demande l'accord de Guillaume et la mise à jour de la politique de confidentialité.

## 6. Mises à jour indépendantes des cartes et de l'APK

| Donnée | Fréquence | Taille d'une mise à jour (mesurée 80/62, extrapolée France) | Déclencheur |
|---|---|---|---|
| Packs `places-FR-xx` (cœur) | mensuelle, après la sortie Overture (3e mercredi) et le stock SIRENE (1er du mois) | pack complet : 7,0 Mo (80) et 15,8 Mo (62) en gzip ; **journal de lignes : 0,43 et 0,89 Mo, soit 6 %** | manifeste signé |
| Couche ODbL `places-osm-FR-xx` | mensuelle avec le cœur | complet 3,6 et 8,4 Mo ; journal 7 et 14 Ko (seuls les rattachements changent si l'extrait OSM ne change pas) | idem |
| `places-brands-FR` | mensuelle | 3,1 Mo complet (pas de diff utile à cette taille) | idem |
| `places-index-FR` | annuelle (COG) + codes postaux | 4,5 Mo | idem |

Mesure du différentiel (20/12, même code, mêmes SIRENE/carburants/OSM, seule la sortie Overture change :
2026-11-18.0 → 2026-12-16.0, registres enchaînés comme en production) :

| Zone | Lieux | Ajoutés | Retirés | Modifiés | dont déplacés > 50 m | Pack gzip | Journal gzip | Patch binaire zstd |
|---|---|---|---|---|---|---|---|---|
| FR-80 | 15 475 → 18 239 | 2 821 | 57 | 1 848 | 208 | 7,0 Mo | 0,43 Mo | 3,1 Mo |
| FR-62 | 36 922 → 41 892 | 5 101 | 131 | 4 249 | 476 | 15,8 Mo | 0,89 Mo | 9,0 Mo |

Le patch binaire (zstd avec l'ancien pack comme référence) ne gagne que 45 à 55 % : SQLite réécrit ses pages
(index plein texte, arbres). Le **journal de lignes** (ids supprimés + lignes complètes des lieux ajoutés ou
modifiés, noms et attributs compris) fait 5,6 à 6,2 % du pack. SIRENE change bien moins qu'Overture : 550 à
1 200 établissements par mois sur 80/62 (*mesuré* sur `dateDernierTraitementEtablissement`, juin-novembre 2026),
soit 1 à 3 % ; Overture a ajouté 18 % de lieux en un mois sur 80/62 (sortie de décembre plus riche).

Conséquence pour un utilisateur qui a installé sa région (5 départements moyens, ~50 Mo, NATIONAL_COVERAGE.md
§ 3) : ~3 Mo par mois en journal au lieu de ~50 Mo en packs complets (*estimé* avec le taux de 6 % mesuré ; un mois
où Overture change peu coûte moins).

**Recommandation :**

1. Catalogue commun signé (contrat `DATA_CONTRACT.md`) avec une entrée par pack et **sa propre version** : un
   pack Places change sans nouvelle version de cartes ni d'APK. L'application vérifie le manifeste une fois par
   semaine (Wi-Fi par défaut) et ne télécharge que les zones installées dont la version a changé.
2. Version mensuelle unique pour toute la France (même lot de sources), publiée tout ou rien après `validate.py`
   zone par zone ; la version précédente reste servie (retour arrière).
3. Mises à jour par **journal de lignes** dès que la France est générée : le serveur garde le pack complet du
   mois et le journal depuis le mois précédent ; un téléphone qui a sauté une version reçoit le pack complet.
   Application sur le téléphone dans une transaction SQLite (suppression puis insertion des lignes, index plein
   texte en `contentless_delete`), contrôle par empreinte du résultat attendue dans le manifeste, sinon
   téléchargement complet. À coder côté application (lecture) et pipeline (`voltplaces.diff`, non écrit) ;
   d'ici là, pack complet (16 Mo par département en moyenne).
4. Aucune dépendance au calendrier des cartes (fil Maps) ni à l'APK : l'APK n'embarque qu'un index national
   de secours (`places-index-FR` + `places-brands-FR`), remplacé dès qu'un plus récent est téléchargé.
