# GLOBAL REVIEW : VoltNav Natural (Pocket TTS intégré, option G)

Rapport destiné à la contre-expertise. Chantier expérimental décidé par Guillaume le 16/12/2026, mis en pause pendant la stabilisation de l'alpha, **relancé le 16/12 vers 11 h pour l'Alpha 2** (lot A2-10 de `docs/volt/ALPHA2_PLAN.md`). **Éteint par défaut** : sans l'interrupteur expérimental du laboratoire Natural et sans le paquet installé, la navigation garde la voix système.

- Branche : `claude/project-thread-jlj440`, PR #14 (brouillon) vers `integration/alpha-2`, qu'elle a fusionnée (dernière fusion : `2c16e8f9`).
- Code audité : `66108ed1` (moteur Android, laboratoire, nombres). Première partie (export, boucle Kotlin) auditée à `8626a6ef`.

## Statut, sans ambiguïté

| Élément | Développé | Testé automatiquement | Testé sur matériel réel |
|---|---|---|---|
| Export ONNX du modèle français 6 couches (script VoltNav) | oui | oui : écart avec PyTorch ≤ 3,4e-6 (fp32) | non |
| Boucle d'inférence de référence (Python + ONNX Runtime, CPU x86 cloud) | oui | oui : corpus de 32 phrases, 3 tirages | **non (pas de téléphone)** |
| Portage Kotlin `libs/ev` : tokeniseur, texte, nombres en toutes lettres, boucle, cache, voix, téléchargement vérifié | oui | oui : 15 tests JVM (Gradle) ; boucle Kotlin + ONNX Runtime 1.28 sur JVM x86 : sorties identiques à Python, phrases transcrites correctement | non |
| Moteur Android `NaturalEngine` (ONNX Runtime Android 1.28, AudioTrack en flux, focus et attributs de navigation, début et fin lus sur la tête de lecture) | oui | compilation, ktlint, detekt ; APK CI (ci-dessous) | **non** |
| Branchement dans `VoltNavVoice` (mode `NATURAL`, identifiant `voltnav-natural`, repli voix système) | oui | compilation | **non** |
| Laboratoire Natural (téléchargement ou import vérifié, interrupteur, aperçu, banc de synthèse) | oui | compilation | **non** |
| Publication des fichiers ONNX (release GitHub) | **publiée** le 16/12 : pré-release `voltnav-natural-fr6-1` | empreintes servies revérifiées (`sha256sum -c` OK) | — |
| Gestion de la voix dans Paramètres › Voix de navigation (télécharger, mettre à jour, supprimer, interrupteur) | oui | compilation, test JVM des versions | **non** |

## Licences (vérifiées le 16/12/2026)

| Composant | Source | Licence | Conséquence |
|---|---|---|---|
| Poids Pocket TTS français 6 couches, **sans clonage** (encodeur Mimi mis à zéro par Kyutai) | `kyutai/pocket-tts-without-voice-cloning`, non soumis à validation d'accès | CC BY 4.0 | usage commercial permis, crédit à Kyutai obligatoire, mention de la conversion ONNX |
| Tokeniseur (`tokenizer.json`, Unigram SentencePiece) | même dépôt | CC BY 4.0 (fichier du dépôt) | idem ; lu par un code Kotlin VoltNav, aucune bibliothèque native |
| Voix « Estelle » (état précalculé `estelle.safetensors`) | même dépôt ; source `kyutai/tts-voices/unmute-prod-website/developpeuse-3.wav` | **CC0** : le README de `kyutai/tts-voices` (rév. `323332d3`) range les enregistrements de `unmute-prod-website` parmi « our own recordings and you may use them as CC0 », hors `degaulle-2`, `ex04_narration…` (CC-NC) et `p329_022` (CC BY) | aucune obligation ; crédit affiché par courtoisie. Droits commerciaux : CC0 les accorde ; **relecture juridique conseillée avant diffusion payante** |
| Graphes ONNX | export VoltNav des poids ci-dessus | œuvre dérivée, CC BY 4.0 | à distribuer avec l'attribution (`NaturalPacks.ATTRIBUTION`) |
| ONNX Runtime Android **1.28.0** | Microsoft, Maven Central | MIT | compatible Apache 2.0 et version payante ; version figée (télémétrie, ci-dessous) |
| Code VoltNav (Kotlin, scripts) | ce dépôt | Apache 2.0 | inchangé |

Écartés : voix `expresso/` et `ears/` (CC BY-NC) ; le dépôt `kyutai/pocket-tts` avec clonage (soumis à acceptation de conditions, inutile ici) ; le script d'export communautaire PocketTTS.cpp (MIT, non exécuté : il télécharge les poids depuis un miroir non officiel « ungated ») ; espeak-ng (GPL), dont Pocket TTS n'a pas besoin. Usages interdits par Kyutai (imitation d'une personne sans consentement, tromperie) : sans objet, aucune voix utilisateur.

## Audit avant publication des modèles (16/12, 11 h 30)

Demandé par Guillaume le 16/12 : le principe de modèles téléchargés à part est validé ; **rien n'est publié** avant sa validation finale.

### Fichier par fichier

| Fichier du paquet | Origine vérifiée | Licence | Redistribution commerciale | Attribution exigée | SHA-256 contrôlé |
|---|---|---|---|---|---|
| `model.json` | écrit par l'export VoltNav (dimensions, config) | Apache 2.0 (VoltNav) ; valeurs reprises de la config Kyutai | oui | — | `0b9f237f…` = fichier prêt |
| `text_embed`, `lm_step`, `flow`, `mimi_decoder` `.int8.onnx` | export VoltNav de `languages/french/model.safetensors`, SHA-256 `56366cfe…bc699`, **identique à la révision actuelle** `0fc18535` du dépôt Kyutai (API Hugging Face, 16/12) | CC BY 4.0 (fiche du dépôt, `license: cc-by-4.0`) | **oui** : CC BY 4.0 autorise l'usage commercial, la modification et la redistribution | nom de Kyutai, lien vers la licence, mention des modifications (conversion ONNX, int8), pas de restriction ajoutée sur ces fichiers | les 4 = `NaturalPacks` ; réexport identique octet pour octet ; aucun chemin local ni donnée personnelle dans les graphes (vérifié) |
| `tokenizer.json` | téléchargé chez Kyutai, révision `8843db76` | CC BY 4.0 (même dépôt) | oui | idem | `6211acff…` revérifié le 16/12, identique à la révision actuelle |
| `estelle.safetensors` | téléchargé chez Kyutai, révision `0fc18535` (actuelle) ; source `kyutai/tts-voices/unmute-prod-website/developpeuse-3.wav` | **CC0** : README de `kyutai/tts-voices` (révision actuelle `323332d3`) : « The others are our own recordings and you may use them as CC0 » ; exceptions listées (`degaulle-2`, `ex04_narration…`, `p329_022`), dont Estelle ne fait pas partie | oui (CC0) | aucune ; crédit affiché par courtoisie | `d9efd556…` revérifié le 16/12, égal à l'empreinte LFS publiée |

Les fichiers prêts (`voltnav-natural/fr6-int8/`) passent `sha256sum -c SHA256SUMS`. `ATTRIBUTION.txt` (notes de la release) donne l'auteur, la licence, les modifications, la révision source et la politique d'usage de Kyutai.

### Code tiers dans l'APK

| Composant | Licence | Notice |
|---|---|---|
| ONNX Runtime Android 1.28.0 (© Microsoft) | MIT | ajoutée à `data/copyright.html` (écran des licences de l'app) |
| Portage Kotlin de `prepare_text_prompt` et de la boucle d'échantillonnage de `pocket-tts` 4.0.1 (© Kyutai) | MIT | **manquait** : ajoutée à `data/copyright.html` et aux en-têtes de `NaturalText.kt` et `NaturalGenerator.kt` |
| Graphes, tokeniseur, voix | CC BY 4.0 / CC0 | hors APK ; crédit dans le laboratoire Natural et dans `data/copyright.html` |

### Points juridiques restants (non bloquants pour l'alpha privée, à faire relire avant la version payante)

- **Politique d'usage Kyutai** : la fiche du modèle interdit notamment l'imitation ou le clonage d'une voix sans consentement et la présentation d'un audio généré comme un enregistrement réel. VoltNav (consignes de navigation, voix fournie par Kyutai, sans clonage) la respecte. Ce texte est la condition d'accès du dépôt *avec* clonage ; sur le dépôt sans clonage il figure dans la fiche mais aucun accès n'est demandé. CC BY 4.0 interdit d'ajouter des restrictions : on la cite, on ne l'impose pas en plus.
- **Voix Estelle** : CC0 lève le droit d'auteur, pas forcément les droits de la personnalité de la locutrice (voix = attribut de la personne en droit français). Kyutai indique qu'il s'agit de ses propres enregistrements publiés pour être réutilisés ; une confirmation écrite de Kyutai ou une relecture juridique reste conseillée avant une version payante.
- Une release GitHub sur ce dépôt **public** est une diffusion publique (voir `docs/volt/NATURAL_RELEASE.md`) ; l'import local permet les essais sans elle.

### ONNX Runtime 1.28.0 : sécurité et maintenance

- **Vulnérabilités connues** : aucune référencée contre 1.28.0 au 16/12 (base Snyk du paquet `onnxruntime` : 0 vulnérabilité directe de 1.25.0 à 1.32.0). La 1.28.0 embarque ONNX 1.22.0 et protobuf 6.33.5 et corrige CVE-2026-0994 (protobuf). CVE-2026-14647 (lecture hors limites dans l'inférence de formes ONNX, modèle piégé) touche ONNX ≤ 1.21 : pas la 1.28. Les CVE Fedora « onnxruntime » de 2026 (node-tar, shell-quote, image-size, xmldom) concernent des outils JavaScript, pas la bibliothèque Android.
- **Correctifs absents de 1.28** : les versions 1.29 et suivantes ajoutent des contrôles de forme et de bornes sur des opérateurs face à des **modèles malformés**. Risque faible ici : l'app ne charge que les 4 graphes dont l'empreinte SHA-256 est compilée dans l'APK ; un fichier modifié (serveur compromis, interception) est refusé avant d'atteindre ONNX Runtime.
- **Maintenance** : une version par trimestre environ, correctifs ponctuels sur la dernière branche ; pas de version à support long. La 1.28.0 ne recevra plus de correctif.
- **Pourquoi pas la dernière** : 1.29+ embarque la télémétrie (vérifié dans les AAR 1.29 à 1.32 : `ContentProvider` au démarrage, permissions réseau, identifiant d'appareil ; les notes de 1.29 l'annoncent pour Android quand le build l'active, ce qui est le cas de l'AAR Maven).
- **Recommandation** : 1.28.0 pour l'alpha (expérimentale, éteinte par défaut, modèles verrouillés par empreinte). Avant une diffusion publique ou payante : **build ONNX Runtime à partir de la dernière version, sans télémétrie et réduit aux opérateurs des 4 graphes** (build « minimal » documenté par ONNX Runtime, plus petit que les 28,6 Mo actuels), produit par la CI ; à défaut, revue trimestrielle de 1.28 contre les avis de sécurité. Alternative écartée pour l'instant : LiteRT (Apache 2.0), qui demanderait de reconvertir et revalider les modèles.

## Export ONNX

`tools/volt/voice/natural/export_onnx.py` (Apache 2.0, écrit pour VoltNav) charge le modèle avec `pocket-tts 4.0.1` et exporte quatre graphes, opset 18 :

| Graphe | Rôle | fp32 | int8 |
|---|---|---|---|
| `text_embed` | jetons → plongements | 16,4 Mo | 4,1 Mo |
| `lm_step` | transformeur 6 couches, cache clés/valeurs explicite (entrées `past_*`, sorties `new_*`) | 302,4 Mo | 75,9 Mo |
| `flow` | une étape LSD (tête de flot) | 39,1 Mo | 10,0 Mo |
| `mimi_decoder` | décodeur audio en flux, fenêtre d'attention de 250, états des convolutions en entrées/sorties | 41,3 Mo | 22,4 Mo |
| + `tokenizer.json`, `estelle.safetensors`, `model.json` | | 7,8 Mo | 7,8 Mo |
| **Total téléchargé** | | **407 Mo** | **120 Mo** |

Les poids officiels sont en bf16 (219 Mo) : le fp32 double leur taille, l'int8 la divise par deux. Les modèles ne sont pas dans l'APK.

Choix techniques :
- Cache « past » plutôt qu'une écriture dans un tampon de taille fixe : pas d'opérateur `ScatterND`, et côté Android chaque `past_k{i}` est une tranche contiguë du cache, passée sans recopie.
- La voix n'est jamais recalculée : l'état de Kyutai sert directement de début de cache (154 positions). Aucun encodeur n'est exporté.
- Fenêtre du décodeur : l'exécution garde les 250 dernières positions ; le masque compare des positions relatives, le RoPE reçoit la position absolue (`offset`).

Parité (`parity.py`, modules PyTorch d'origine contre graphes, voix Estelle, 5 pas du transformeur, 40 trames du décodeur donc au-delà de la fenêtre) : écart maximal **3,3e-6** en fp32 ; en int8, 0,16 à 0,51 sur les sorties cachées et 0,13 sur l'audio (attendu pour une quantification dynamique, jugé à l'oreille et par transcription ci-dessous).

Reproductibilité : deux exports successifs avec les versions épinglées (torch 2.15.0+cpu, onnx 1.23.2, onnxruntime 1.32.0, pocket-tts 4.0.1, révision des poids `1e08e6a2`) donnent des fichiers identiques octet pour octet. Empreintes SHA-256 dans `NaturalPacks.kt`.

## Mesures (CPU cloud x86, 4 cœurs ; pas le S26 Ultra)

Corpus `tools/volt/voice/corpus.py` (32 phrases, 22 noms de lieux dont 17 des Hauts-de-France), première phrase exclue des percentiles, ONNX Runtime 1.32 en Python. « 1er morceau » = premiers 80 ms d'audio décodés, **pas encore le premier son audible** (il faudra ajouter la latence d'AudioTrack, mesurée sur téléphone).

| Variante | Fils | Chargement | 1er morceau P50 / P95 / P99 | Phrase entière P50 / P95 / max | RTF P50 | Mémoire (RSS) |
|---|---|---|---|---|---|---|
| fp32 | 2 | 0,8 s | 62 / 71 / 74 ms | 920 / 1 603 / 1 700 ms | 0,38 | 611 Mo |
| **int8** | 2 | 0,4 s | **28 / 37 / 38 ms** | **540 / 784 / 993 ms** | **0,20** | **290 Mo** |
| int8, décodeur fp32 | 2 | 0,4 s | 28 / 35 / 37 ms | 500 / 865 / 964 ms | 0,21 | 290 Mo |
| int8 | 1 | 0,3 s | 36 / 43 / 45 ms | 635 / 1 021 / 1 070 ms | 0,27 | 290 Mo |
| fp32 | 1 | 1,0 s | 94 / 131 / 135 ms | 1 434 / 2 472 / 2 500 ms | 0,62 | 580 Mo |

Rappel (`docs/volt/VOICE.md`, bibliothèque PyTorch d'origine, même machine) : 1er son 111 ms, RTF 0,38 en fp32 2 fils. L'export ONNX est donc au moins aussi rapide en fp32 et deux fois plus rapide en int8.

Intelligibilité (Whisper medium, chiffres écrits en lettres, 3 tirages aléatoires : l'échantillonnage du modèle varie d'un tirage à l'autre) :

| Variante | Tirage 0 | Tirage 1 | Tirage 2 | Moyenne WER | Noms reconnus (34), moyenne |
|---|---|---|---|---|---|
| fp32 | 0,203 (17) | 0,185 (18) | 0,193 (16) | **0,194** | 17,0 |
| int8 | 0,185 (17) | 0,211 (15) | 0,215 (17) | 0,204 | 16,3 |
| int8, décodeur fp32 | 0,179 (17) | 0,196 (15) | 0,209 (16) | 0,195 | 16,0 |

Lecture : l'int8 perd en moyenne 0,01 de WER, moins que l'écart entre deux tirages d'une même variante (0,03) ; la transcription ne départage pas nettement les précisions. **L'int8 est le candidat par défaut** (4 fois plus petit, 2 fois plus rapide), sous réserve de l'écoute à l'aveugle. Ces WER sont un peu au-dessus du 0,150 mesuré avec la bibliothèque d'origine sur un seul tirage : à vérifier à l'écoute (exemples dans les fichiers du projet, `voltnav-natural/`).

## ONNX Runtime ou sherpa-onnx

| | ONNX Runtime Android (retenu) | sherpa-onnx |
|---|---|---|
| Licence | MIT | Apache 2.0 (embarque ONNX Runtime) |
| Pocket TTS | graphes VoltNav, voix Kyutai précalculées, modèle français | prise en charge Pocket depuis 2026, archive publiée en anglais int8 (`sherpa-onnx-pocket-tts-int8-2026-01-26`) |
| Voix | état précalculé, **pas de clonage** | voix obtenue **par clonage** d'un extrait audio (`--reference-audio`) : il faudrait embarquer l'encodeur Mimi, ce que la version sans clonage exclut |
| Contrôle | boucle Kotlin à nous : annulation à chaque trame, événements réels, préemption | boucle en C++, moins de prise sur l'annulation fine |
| Taille APK | +28,9 Mo arm64 (mesuré, ci-dessous) | même ordre, plus la bibliothèque sherpa |

Conclusion : ONNX Runtime seul. sherpa-onnx imposerait le clonage vocal et un modèle français à convertir quand même.

## Portage Kotlin (`android/libs/ev/.../voice/natural/`)

- `UnigramTokenizer` : Unigram + Metaspace + repli sur octets UTF-8, lit `tokenizer.json` ; **identique à la bibliothèque HuggingFace** sur 42 phrases (corpus, émoji, majuscules accentuées, guillemets, tabulations).
- `NaturalText` : portage de `prepare_text_prompt` (remplacements, majuscule, ponctuation finale, trames après la fin) ; identique sur les mêmes 42 phrases.
- `NaturalGenerator` : boucle d'échantillonnage sur une interface `NaturalBackend` (les 4 graphes) ; annulation vérifiée avant chaque pas et avant chaque envoi d'audio, plafond de longueur, fondu de 5 ms, fenêtre du décodeur. Tests sur un faux moteur.
- `KvCache`, `SafeTensors`, `VoiceState`, `NaturalConfig` : cache contigu, lecture de la voix Kyutai.
- `NaturalInstaller` + `NaturalPacks` : téléchargement à la demande dans un fichier `.part`, contrôle de taille et de SHA-256 avant usage, marqueur `READY` écrit en dernier, vérification de l'espace libre. Voix et tokeniseur téléchargés chez Kyutai à une révision épinglée ; graphes depuis une release GitHub VoltNav **pas encore publiée** (le téléchargement échoue proprement d'ici là). Fichiers int8 prêts dans les fichiers du projet, `voltnav-natural/fr6-int8/`.

Vérifications : 12 tests JVM (compilés avec kotlinc 2.2.21 + JUnit 4, la CI Gradle les rejouera), ktlint 1.8.0 et detekt 1.23.8 sans remarque.

## Moteur Android (Alpha 2)

- **ONNX Runtime 1.28.0, pas plus récent.** Les AAR 1.29 et suivants ajoutent une télémétrie Microsoft : un `ContentProvider` lancé au démarrage de l'app, les permissions `INTERNET` et `ACCESS_NETWORK_STATE`, un client d'envoi et un identifiant d'appareil. Vérifié en ouvrant les AAR (manifeste et classes). La 1.28.0 n'a ni provider ni permission ; son manifeste ne déclare que `minSdk 24`. La version est commentée dans `libs.versions.toml` pour qu'on ne la monte pas sans revérifier.
- `minSdk` : l'AAR veut 24, l'app 23. `tools:overrideLibrary="ai.onnxruntime"` dans le manifeste, et le moteur n'est jamais créé sous Android 7 (`NaturalVoice.supported`).
- R8 : l'AAR ne fournit pas de règles alors que sa couche JNI cherche les classes Java par leur nom : `-keep class ai.onnxruntime.**` ajouté.
- Bibliothèques natives arm64 alignées sur 16 Ko (exigence Android 15+), vérifié avec `readelf`.
- `NaturalEngine` : chargement et synthèse sur un fil dédié ; lecture `AudioTrack` PCM flottant 24 kHz, attributs de navigation ; **début = la tête de lecture a avancé**, **fin = elle a atteint la dernière trame écrite** ; `cancelAll` arrête la synthèse à la trame suivante et vide le tampon ; délais de démarrage et total de la file de la PR #6 (au délai : synthèse et son coupés, puis la voix système prend le relais, jamais les deux).
- Repli : chargement impossible, erreur ONNX Runtime ou audio, délai dépassé, paquet absent, interrupteur éteint, Android < 7 : la voix système parle (même disjoncteur que les moteurs installés).
- Nombres : Pocket TTS ne lit pas les chiffres (« 18 % » donnait « APSE »). `FrenchNumbers` les écrit en toutes lettres (entiers, séparateurs de milliers, décimales, 1er/2e, N118, A1), uniquement sur le chemin Natural.
- Laboratoire Natural (Paramètres › Voix de navigation › VoltNav Natural) : téléchargement sur demande seulement (taille affichée), **import depuis le téléphone** pour essayer sans release publique, suppression, interrupteur « Utiliser VoltNav Natural en navigation » éteint par défaut (il règle le mode `NATURAL` + `voltnav-natural` ; l'éteindre remet la voix système), aperçu qui affiche le délai jusqu'au son réel, banc silencieux des 14 phrases (premier morceau, synthèse complète P50/P95/P99, RTF, CSV). Le banc ne joue pas le son : en lecture, l'écriture bloque sur le tampon audio et masquerait le vrai temps de synthèse.

### Poids dans l'APK

APK de debug google arm64 construits par la CI (`volt-android.yaml`) :

| Construction | APK | Bibliothèques ONNX Runtime |
|---|---|---|
| `integration/alpha-2` @ `2c16e8f9` (référence, run 49777544764) | 165,5 Mo | — |
| PR #14 @ `67ecc146`, sans filtre d'ABI (run 49779658460) | 284,3 Mo | 118 Mo : l'AAR apporte ses 4 ABI |
| PR #14 @ `66108ed1`, filtre d'ABI de l'app | 194,4 Mo (run 49780884116), soit **+28,9 Mo** | `libonnxruntime.so` 28,6 Mo + JNI 0,08 Mo, stockées non compressées |

Aucune permission ajoutée (vérifié avec `aapt2 dump permissions` sur l'APK `66108ed1`, SHA-256 `1bfbfd8a…6732e`). Coût réel pour un téléphone arm64 : **≈ 28,7 Mo** (bibliothèques non compressées dans l'APK, chargées en mémoire seulement quand la voix est utilisée). Les modèles (120 Mo) restent hors APK. Piste si c'est trop : build d'ONNX Runtime réduit aux opérateurs des 4 graphes (quelques Mo d'après la documentation ORT, non mesuré).

## Portabilité iOS (contrainte du 16/12, sans travail iOS)

- **Formats communs** : graphes ONNX (ONNX Runtime existe pour iOS, même API C), `model.json`, `tokenizer.json` HuggingFace, état de voix safetensors, `SHA256SUMS`. Aucun format propre à Android.
- **Logique hors Android** : tokeniseur, préparation du texte, nombres en toutes lettres, boucle d'échantillonnage, cache, lecture de la voix, installateur vérifié et gestion des versions sont dans `android/libs/ev` en Kotlin pur sans dépendance Android (tests JVM) : candidats directs à Kotlin Multiplatform. La file d'annonces et ses règles (`SpeechQueue`, `NavAnnouncementPlanner`, `UtteranceTracker`, `SpeechNormalizer`) y sont aussi.
- **Spécifique Android, à réécrire pour iOS** : `OrtNaturalBackend` (≈ 100 lignes, appels ONNX Runtime), `NaturalEngine` (AudioTrack → AVAudioEngine), téléchargement en arrière-plan (WorkManager → URLSession), écrans de réglages.
- **Écart restant** : la liste des fichiers du paquet et leurs empreintes sont dans `NaturalPacks.kt`. Un manifeste JSON publié avec la release, lu par les deux plateformes, serait plus neutre ; à faire avec la prochaine version du paquet (ne change rien aux fichiers publiés).

## Réponses aux points de la décision du 16/12

| Point | État |
|---|---|
| Export ONNX du modèle français | fait, parité 1e-6 |
| ONNX Runtime contre sherpa-onnx | ONNX Runtime retenu (ci-dessus) |
| Modèle compact 6 couches | retenu (24 couches : 642 Mo, RTF 1,14 en PyTorch, écarté) |
| Standard contre quantifié | mesuré ; int8 candidat par défaut |
| Téléchargement vérifié à la demande | fait (et import local) ; release préparée, à publier par Guillaume |
| Ne pas alourdir l'APK | modèles hors APK ; ONNX Runtime mesuré ci-dessus |
| Licences exactes | ci-dessus ; relecture juridique conseillée pour la version payante |
| Pas de GPL, pas de NC | respecté |
| Pas de clonage vocal | respecté : poids sans clonage, aucun encodeur exporté |
| Hors ligne après téléchargement | oui par construction (aucun appel réseau dans la boucle) ; non vérifié sur téléphone |
| Banc Android P50/P95/P99, 1er son audible, mémoire, CPU, chauffe, énergie | laboratoire Natural prêt (synthèse P50/P95/P99, RTF, délai jusqu'au son) ; mémoire, CPU, chauffe, énergie par ADB ; **aucune mesure sur le S26 Ultra à ce jour** |
| Prononciation, communes, nombres, sorties, ronds-points | corpus mesuré par transcription ; écoute à l'aveugle à faire |
| Dictionnaire de prononciation, normalisation | nombres faits (`FrenchNumbers`) ; dictionnaire des noms à faire après écoute (Pocket TTS lit l'orthographe, pas de phonèmes) |
| Trois modes (Natural, système, personnalisé) | fait : `NavVoiceMode.NATURAL` + `voltnav-natural` posé par le laboratoire Natural ; l'écran Voix de navigation garde ses trois modes (choisir « naturelle recommandée » y reprend un moteur installé) |
| Réutiliser la file et la sécurité de la PR #6 | fait : `NavSpeechEngine`, `UtteranceTracker`, délais du planificateur, disjoncteur |
| Pas d'activation par défaut | respecté : interrupteur éteint et paquet absent par défaut |

## Reste à faire

1. Essais sur le S26 Ultra (Guillaume) : import ou téléchargement, aperçu, banc, puis navigation avec l'interrupteur allumé ; noter premier son, RTF, chauffe ; essai avec Android Auto et l'OBD2 actifs. Protocole : `docs/volt/VOICE_TEST_PROTOCOL.md`, section à compléter avec le laboratoire Natural.
2. Envoi par Guillaume de la demande de confirmation à Kyutai sur la voix Estelle (brouillon et trace des échanges : `docs/volt/licenses/VOLTNAV_NATURAL.md`).
3. Écoute à l'aveugle (Estelle int8 contre Google, Samsung, Piper) et dictionnaire des noms.
4. Si le poids d'ONNX Runtime gêne : build réduit aux opérateurs utilisés.
5. Avant une version publique ou payante : build ONNX Runtime minimal sans télémétrie ; confirmation des droits sur la voix Estelle.
