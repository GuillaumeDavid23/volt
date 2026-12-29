# Recherche : complément en ligne facultatif (prototype local, Alpha 5)

**État : prototype local, rien n'est déployé.** Aucune recherche ne sort du téléphone tant que l'utilisateur n'a
pas activé « Compléter les recherches en ligne » (Recherche hors ligne), et aucune adresse de service n'est
configurée par défaut : même activé, rien n'est envoyé tant qu'un service VoltNav n'est pas ouvert. Ouvrir un
service sur le VPS demande l'accord de Guillaume et la mise à jour de la politique de confidentialité (le site en
production n'est pas modifié).

## Téléphone

- En ligne d'abord (6.1, livré éteint) : `OnlineSearchPolicy.shouldAskAtStart` (testé). Interrupteur éteint ou
  pas de réseau (mode avion) → rien ; texte de moins de 3 caractères ou commande `?…` → rien. Sinon le texte part
  EN MÊME TEMPS que la recherche locale (`SearchFragment.startOnline`, après la temporisation de frappe de
  l'écran, jamais à chaque touche) ; un nouveau texte annule la demande en cours, les lots locaux ne l'annulent
  plus. Les lignes locales s'affichent sans attendre le réseau.
- Données envoyées : le texte saisi et la position arrondie à 0,05° (zone d'environ 20 km², au-dessus du seuil de
  3 km² que Google Play compte comme position précise), aucune position si le téléphone n'en a pas ; rien d'autre
  (ni identifiant, ni historique, ni télémétrie). Rien n'est envoyé le long de l'itinéraire. L'accord de
  télémétrie de test ne vaut pas accord pour cet usage.
- Question (`OnlineSearchConsent`, testé ; `VoltOnlineConsent`) : posée une seule fois, à la première recherche
  faite avec du réseau quand le service est configuré, jamais en guidage. « Chercher aussi sur Internet ? »,
  boutons « Activer » et « Rester hors ligne », lien vers la politique de confidentialité ; rien ne part avant
  « Activer ». Fermer sans choisir laisse la recherche hors ligne. Réglage : Réglages, Données et
  confidentialité, « Recherche sur Internet ».
- Verrou : l'app ne pose la question et n'envoie rien tant que le service n'a pas répondu à son contrôle de santé
  (`GET …/healthz` → `{"ok": true}`, sans texte, position ni identifiant, au plus toutes les 6 h, valable 24 h ;
  `OnlineSearchPolicy.isHealthy/isReady`, testés). Adresse par défaut : `https://volt.hexoria.fr/search/v1/search`.
  Le relais ne répond à l'app qu'une fois ses journaux relus et la politique de confidentialité en ligne.
  En-tête `User-Agent: VoltNav/<version>`, sans modèle de téléphone.
- Révocation immédiate : désactiver l'interrupteur annule ce qui est en attente et une réponse arrivée ensuite est
  ignorée (`VoltOnlineSearch.isActive` revérifié avant l'affichage).
- HTTPS obligatoire ; HTTP seulement vers `10.0.2.2` (l'ordinateur hôte de l'émulateur) dans les compilations
  debug, pour essayer le prototype (`app/src/debug/res/xml/network_security_config.xml`). La compilation release
  garde « HTTPS partout, aucune exception ».
- Délai total (`OnlineSearchPolicy.TOTAL_BUDGET_MS`, testé) : 2 s du début de la recherche à l'affichage,
  connexion, envoi et lecture compris ; chaque attente est bornée par ce qui reste, une réponse plus tardive est
  ignorée (arbitrage de Guillaume du 28/12).
- Fusion (`HybridOrder`, `StableResults`, testés) : la recherche locale s'affiche sans attendre, et l'arrivée des
  lignes en ligne ne déplace jamais une ligne déjà affichée (28/12) : avant le dernier lot local comme après, elles
  viennent dessous. Seul le tri final unique du dernier lot local les place par pertinence : une ligne nommée
  exactement comme le texte, ou avec tous ses mots, passe avant la première ligne locale moins bien nommée ; les
  autres suivent les lignes locales. Les lignes locales gardent leur ordre entre elles, les doublons sont retirés
  (`SearchDedup`), et une liste touchée ou défilée garde ses lignes vues en place (aucune sélection déplacée).
  Marquées « En ligne · source · lot du … » ; un clic pose un repère sur la carte (lien `om://map`).

## Prototype serveur (`tools/volt/search_server`)

- `POST /v1/search {"q", "lat", "lon", "limit"}` → `{"results": [{"name", "address", "lat", "lon", "kind",
  "exact", "source", "source_date"}]}` ; `GET /healthz`. Bibliothèque standard Python seulement.
- Fournisseur remplaçable : `ban-pack` (les mêmes packs BAN que le téléphone, lecture seule) ou `ign`
  (autocomplétion Géoplateforme, `data.geopf.fr/geocodage/completion`, limite 10 requêtes/s par IP). Le
  fournisseur `ign` envoie à l'IGN le texte seul, jamais la position : il demande 15 réponses et les classe
  lui-même (rang de l'IGN + 1 rang par 50 km).
- Aucune requête, position ni adresse IP n'est écrite : le journal ne garde que méthode, chemin, statut, durée
  (test `server_test.py`). Requête de 2 Ko et texte de 120 caractères au plus, 10 résultats au plus.
- Limites (28/12, testées) : par appareil, 6 requêtes d'un coup puis 1 par seconde ; pour tous ensemble, 8 par
  seconde au plus vers l'IGN dans toute fenêtre d'une seconde (qui en accepte 10 par serveur ; fenêtre glissante,
  pas de réserve en plus). Au-delà : 429 tout de suite, `Retry-After: 1`, rien
  n'est envoyé à l'IGN ; un appareil au-delà de sa limite n'entame pas la part des autres. L'appareil n'est connu
  que par une empreinte HMAC de l'adresse vue par Caddy (`X-Forwarded-For`, que Caddy remplace : vérifié avec
  Caddy 2.10), clé tirée au démarrage et jamais écrite ; une empreinte disparaît au plus 60 s après la dernière
  demande de l'appareil (`CLIENT_TTL_S`, testé), et toutes au redémarrage.
- Délai : l'IGN a 1,5 s pour tout l'échange (`IGN_BUDGET_S`), sinon 504 ; réponse de l'IGN de 256 Ko au plus.
- `run.sh <port> ign` ou `run.sh <port> ban-pack <packs…>` : essais sur un ordinateur, sur 127.0.0.1, 512 Mo
  d'espace d'adressage, `nice 10`. Plus de limite de temps CPU (`--cpu` compte toute la vie du processus et
  arrêtait le relais au bout de 2 minutes de calcul).
- Serveur : `compose.yaml` (image figée par empreinte, utilisateur 65534, lecture seule, sans port publié, réseau
  Docker de Caddy, 128 Mo, 0,5 CPU) et `deploy.sh install|rollback|check` (sauvegarde complète dans
  `/root/backups/voltnav-search/`, contrôle `/healthz` dans le conteneur, retour arrière automatique s'il ne
  répond pas ; essayé dans Docker avec l'installation du 28/12 et avec un `server.py` cassé). `deploy.sh` ne
  touche jamais Caddy : la route publique (`search.caddy`, validée par `caddy validate`) est une étape à part,
  fermée jusqu'à la relecture des journaux et la mise en ligne de la politique.
- Repli : `deploy.sh rollback`, ou arrêter le conteneur ; le téléphone retombe sur les packs seuls sans message.

Mesures (20/12, cloud, pack 80/62) : 23-37 ms par requête côté serveur avec `ban-pack`, ~0,4 s de bout en bout
avec `ign` depuis le cloud. Essai sur l'émulateur : dans la campagne finale (`http://10.0.2.2:8787/v1/search`).

## Mesures « en ligne d'abord » (27/12, relais IGN depuis le cloud)

Relais `--provider ign` local, l'IGN ne reçoit que le texte, classement par proximité dans le relais (position
envoyée arrondie à 0,05°). Fusion simulée hors téléphone avec la règle de `HybridOrder` sur les 5 premières lignes
locales du banc C++ et les 5 premières en ligne ; « bon en tête » = le lieu attendu en 1re ligne.

| Corpus | Local seul (cartes + packs) | Hybride | Local seul, 5 premières | Hybride, 5 premières |
| --- | --- | --- | --- | --- |
| e2e (151, destinations nationales) | 116 | 128 | 128 | 147 |
| dev (360, lieux autour de l'utilisateur) | 298 | 298 | 342 | 342 |
| e2e, cartes sans packs | 73 | 89 | 81 | 104 |
| e2e, ni carte ni pack | 75 | 92 | 76 | 99 |

Latence du relais (cloud → IGN) : p50 541 ms, p95 637-662 ms. Aucune mesure sur téléphone ni sur réseau mobile
lent : le délai d'attente est de 2 s, au-delà la liste reste locale. Le gain vient des destinations hors des cartes
et packs installés ; sur les lieux proches et les fautes de frappe, l'IGN n'apporte presque rien.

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
