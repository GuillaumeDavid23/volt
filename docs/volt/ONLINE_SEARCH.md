# Recherche : complément en ligne facultatif (prototype local, Alpha 5)

**État : prototype local, rien n'est déployé.** Aucune recherche ne sort du téléphone tant que l'utilisateur n'a
pas activé « Compléter les recherches en ligne » (Recherche hors ligne), et aucune adresse de service n'est
configurée par défaut : même activé, rien n'est envoyé tant qu'un service VoltNav n'est pas ouvert. Ouvrir un
service sur le VPS demande l'accord de Guillaume et la mise à jour de la politique de confidentialité (le site en
production n'est pas modifié).

## Téléphone

- `fr.hexoria.volt.ev.search.OnlineSearchPolicy` (testé) : interrupteur éteint ou pas de réseau (mode avion) →
  rien ; texte de moins de 3 caractères ou commande `?…` → rien ; texte avec un chiffre → seulement si aucun
  résultat local n'a ce numéro ; autre texte → seulement si moins de 3 résultats locaux. Délai de 250 ms après
  la fin de la recherche locale, jamais à chaque touche ; une nouvelle frappe annule la demande en cours.
- Données envoyées : le texte saisi et la position arrondie à 0,01° (~1 km), rien d'autre (ni identifiant, ni
  historique, ni télémétrie). L'accord de télémétrie de test ne vaut pas accord pour cet usage.
- Révocation immédiate : désactiver l'interrupteur annule ce qui est en attente et une réponse arrivée ensuite est
  ignorée (`VoltOnlineSearch.isActive` revérifié avant l'affichage).
- HTTPS obligatoire ; HTTP seulement vers `10.0.2.2` (l'ordinateur hôte de l'émulateur) dans les compilations
  debug, pour essayer le prototype (`app/src/debug/res/xml/network_security_config.xml`). La compilation release
  garde « HTTPS partout, aucune exception ».
- Les résultats en ligne s'ajoutent après les résultats locaux, marqués « En ligne · source · lot du … » ; un
  clic pose un repère sur la carte (lien `om://map`), comme une destination d'arrivée.

## Prototype serveur (`tools/volt/search_server`)

- `POST /v1/search {"q", "lat", "lon", "limit"}` → `{"results": [{"name", "address", "lat", "lon", "kind",
  "exact", "source", "source_date"}]}` ; `GET /healthz`. Bibliothèque standard Python seulement.
- Fournisseur remplaçable : `ban-pack` (les mêmes packs BAN que le téléphone, lecture seule) ou `ign`
  (autocomplétion Géoplateforme, `data.geopf.fr/geocodage/completion`, limite 10 requêtes/s par IP).
- Aucune requête, position ni adresse IP n'est écrite : le journal ne garde que méthode, chemin, statut, durée
  (test `server_test.py`). Requête de 2 Ko et texte de 120 caractères au plus, 10 résultats au plus.
- `run.sh` : processus non privilégié sur 127.0.0.1, `prlimit` (512 Mo d'espace d'adressage, 64 fichiers,
  120 s de CPU), `nice 10`. Contrôle de santé : `curl -s 127.0.0.1:<port>/healthz`.
- Repli : arrêter le processus ; le téléphone retombe sur les packs seuls sans message d'erreur.

Mesures (20/12, cloud, pack 80/62) : 23-37 ms par requête côté serveur avec `ban-pack`, ~0,4 s de bout en bout
avec `ign` depuis le cloud. Essai sur l'émulateur : dans la campagne finale (`http://10.0.2.2:8787/v1/search`).

## Gain face aux packs seuls

Sur la Somme et le Pas-de-Calais, le pack BAN installé sur le téléphone donne déjà 99,5 % en tête sur BAN 200
([reviews/RECHERCHE_ADRESSES_ALPHA5.md](reviews/RECHERCHE_ADRESSES_ALPHA5.md)) : un service `ban-pack` n'y
apporte rien. Le complément n'a d'intérêt qu'**hors des régions installées** (trajet vers une autre région) ;
là, le fournisseur `ign` couvre toute la France sans base lourde à installer. Recommandation : packs d'abord,
complément `ign` derrière un petit relais VoltNav (pour ne pas exposer l'IP du téléphone à un tiers et pouvoir
changer de fournisseur) seulement si les essais montrent des recherches hors région ratées.

## Budget et coût estimé (hypothèses, non mesurées en usage réel)

Hypothèses : 6 recherches par utilisateur actif et par jour, 30 % complétées en ligne (moins avec un pack
installé), 1 Ko de réponse, 5 Ko d'échange TLS par requête, 25 ms de CPU par requête `ban-pack`.

| Utilisateurs actifs | Requêtes / mois | CPU / mois | Trafic / mois | Mémoire | Disque |
|---|---|---|---|---|---|
| 100 | ~5 400 | ~2 min | ~35 Mo | ~60 Mo | 25 Mo (80/62) à ~650 Mo (France) |
| 1 000 | ~54 000 | ~23 min | ~350 Mo | ~60 Mo | idem |

Coût : marginal (≈ 0 €) sur le VPS existant à ces volumes ; un petit VPS dédié coûterait quelques euros par mois
(tarif à vérifier). Fournisseur `ign` : service public gratuit, à 1 000 utilisateurs la charge (< 1 requête par
minute en moyenne) reste très loin de la limite de 10/s. À comparer avec la seule distribution des packs :
9,8 Mo par mise à jour du pilote 80/62, ~260 Mo compressés pour la France entière (extrapolé), soit
~10 Go/mois (pilote) à ~260 Go/mois (France) pour 1 000 utilisateurs à une mise à jour mensuelle.
