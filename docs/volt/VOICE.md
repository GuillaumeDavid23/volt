# VoltNav Voice : étude et preuve de concept

État au 16/12/2026, 8 h : **chantier expérimental, PR #6 en brouillon, aucune fusion prévue sans accord de Guillaume**. Guillaume a validé l'option E (moteur vocal installé à part) le 16/12. La voix choisie peut maintenant servir **pendant une vraie navigation**, derrière un interrupteur expérimental **désactivé par défaut** (Paramètres › Voix de navigation) ; interrupteur éteint, la navigation suit exactement le chemin Organic Maps d'origine. **Rien de cela n'a encore été essayé sur le S26 Ultra, en voiture ni dans Android Auto** : seules la compilation, les tests JVM et l'analyse statique ont été faits. Rapport des corrections demandées par la contre-expertise : [VOICE_REVIEW_REPORT.md](VOICE_REVIEW_REPORT.md).

## Objectif

Donner à VoltNav une identité sonore (voix naturelle, formulations propres, signaux sonores) au lieu d'une voix GPS robotique : hors ligne après téléchargement, sans facturation par annonce, faible latence, compatible Android Auto, retour automatique à la voix Android standard en cas d'échec, licences vérifiées, **sans changer la licence Apache 2.0 de VoltNav** sans décision explicite de Guillaume.

## Ce qui existe aujourd'hui

- `NavigationService.onLocationUpdated` appelle `Framework.nativeGenerateNotifications()` (texte produit par le cœur C++) puis `TtsPlayer.playTurnNotifications()` (`TextToSpeech` Android, moteur par défaut du téléphone).
- `AudioFocusManager` demande un focus `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` avec `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE` : la musique baisse, Bluetooth et Android Auto routent ce flux comme une consigne de navigation. Toute nouvelle voix doit **réutiliser exactement ces attributs**.
- Le panneau d'une sortie (numéro, route, deux premières villes) est toujours annoncé en français quand la carte le connaît ; le rappel, juste avant, ne redit que le numéro et la route. Rejouer un trajet sur ordinateur : `routing_integration_tests --filter=VoltGuidanceReplay` avec `VOLT_REPLAY_ROUTES` et `VOLT_REPLAY_OUT` (`VOLT_REPLAY_STREETS=1` pour les noms de rues).
- Un rond-point et sa sortie sont une seule phrase en français (6.2) : « Dans quatre cents mètres, au rond-point, prenez la deuxième sortie, direction Dole ». La direction est celle du panneau après la sortie, quand la carte le connaît ; un virage à moins de 50 m après la sortie est dit avec elle (« Puis tournez à gauche. ») ; une sortie sans numéro connu garde l'ancienne phrase. Texte `at_the_roundabout` de `data/strings/sound.txt`, à `NULL` dans les autres langues, qui ne changent pas.
- Les noms de rues sont annoncés si l'option « Annoncer les noms de rues » est active, en assemblant « distance + manœuvre + sur + rue ».
- Le bouton « couper la voix » de la notification de navigation (PR #4) passe par `TtsPlayer.setEnabled` : toute autre voix doit lire le même réglage.
- Tournures françaises maladroites (« Dans un virgule cinq kilomètre », « Dans cents mètres », « À droite toute », « Sortie sur ») corrigées le 25/12/2026 dans `data/strings/sound.txt`, pour la voix du système comme pour les autres. À écouter sur le S26.

## Voix naturelle en navigation (expérimental, option E)

### Ce qui est réellement en place (compilé, testé en JVM, jamais essayé sur téléphone)

- **Paramètres › Voix de navigation** (`VoiceSettingsActivity`) : interrupteur « Utiliser pendant la navigation (expérimental) », éteint par défaut ; trois choix : *Voix système*, *Voix naturelle recommandée*, *Personnalisation avancée* (moteur, voix française, débit 80 à 130 %, niveau complète / essentielle / silencieuse). L'écran interroge chaque moteur installé (voix françaises hors ligne et réseau), propose d'installer Marmalade, SherpaTTS et HayaiTTS s'ils manquent (lien F-Droid ou GitHub ; VoltNav ne les inclut pas), ouvre le téléchargement de voix d'un moteur (`ACTION_INSTALL_TTS_DATA`) et les réglages Android de synthèse vocale, et fait écouter un aperçu avec la voix qu'utiliserait la navigation (repli sur la voix système si l'aperçu échoue). Le Laboratoire vocal est accessible depuis cet écran.
- **Recommandation provisoire** (`NaturalVoiceRecommender`) : premier moteur installé ayant une voix française *hors ligne*, dans l'ordre de test demandé par Guillaume : Marmalade, HayaiTTS (Piper, Kokoro), SherpaTTS (Piper), puis Google, puis Samsung. Ce n'est **pas** un choix de voix : il sera revu après l'écoute sur le S26 Ultra et la comparaison avec les meilleures voix Samsung et Google.
- **Branchement** (`VoltNavVoice`, point d'accroche `TtsPlayer.Delegate`) : quand l'interrupteur est allumé, chaque lot de consignes du cœur (`nativeGenerateNotifications`) devient une annonce (`NavAnnouncementPlanner` : type, échéance, expiration, niveau d'assistance avec le type de manœuvre et la présence de voies) confiée à `SpeechQueue`, puis dite par le moteur choisi avec les mêmes attributs audio qu'Organic Maps (`USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`, focus transitoire qui baisse la musique, silence de 50 ms quand la musique joue pour réveiller une sortie Bluetooth, mode SCO conservé avec un kit mains libres), le volume et le bouton « couper la voix » d'Organic Maps.
- **Repli garanti sur la voix système** : moteur pas encore prêt ou en échec au démarrage, langue des consignes absente du moteur, erreur, refus, annonce non commencée après 2,5 s ou trop longue : la consigne est dite par le chemin Organic Maps inchangé. Après deux échecs de suite, le moteur est mis de côté 10 minutes (`EngineCircuitBreaker`). En mode *Voix système*, seul le niveau d'assistance s'applique, la voix reste celle d'Organic Maps.
- **Recalcul et nouvel itinéraire** : annonce en cours arrêtée, file vidée. **Appel ou autre app qui prend le focus** : arrêt, consigne urgente rejouée une fois à la reprise si elle n'a pas expiré (une consigne « maintenant » expire après 6 s), sinon abandonnée.
- **Bilan de trajet** : à la fin de chaque navigation avec l'interrupteur allumé, l'écran affiche le moteur utilisé, son démarrage à froid, le nombre de consignes dites par lui, d'échecs, de replis sur la voix système, d'annonces écartées par le niveau, expirées ou interrompues. C'est la preuve à regarder après un essai, pas une impression.
- **Laboratoire vocal corrigé** : réussites, erreurs, délais dépassés et refus comptés à part, latences calculées sur les seules réussites (la première réussite est donnée à part, elle paie le chargement du modèle) ; délai de 15 s par synthèse ; moteur, voix, débit et aperçu verrouillés pendant la mesure (bouton « Arrêter la mesure ») ; rappels tardifs d'un moteur abandonné ignorés ; focus audio rendu à la fin, en cas d'erreur, d'arrêt et en quittant l'écran ; aperçu en échec rejoué avec la voix système.

### Limites connues

- La première consigne d'un trajet peut partir sur la voix système : le moteur choisi est ouvert quand l'itinéraire est calculé et met parfois plusieurs secondes à démarrer.
- Pendant un repli, la file ne sait pas quand la voix système a fini (Organic Maps ne le signale pas) : elle attend une durée estimée (90 ms par caractère).
- La détection d'appel repose sur le mode audio et la perte du focus, sans permission supplémentaire ; une app de VoIP qui ne prend pas le focus n'est pas détectée.
- Les consignes restent les phrases d'Organic Maps (pas de personnalité Nova/Atlas/Pulse en navigation pour l'instant) ; seules les abréviations sont développées (`SpeechNormalizer`, sans respellings espeak, inutiles pour ces moteurs).
- Un moteur qui joue lui-même son audio sans passer par Android pourrait ignorer les attributs de navigation : à vérifier dans Android Auto pour chaque moteur.
- Rien n'est validé en voiture : routage Android Auto, Bluetooth, musique, appels et minutage sont à essayer (liste ci-dessous).

### Essais à faire sur le S26 Ultra puis en voiture

1. Installer Marmalade (F-Droid), SherpaTTS (F-Droid, voix Piper siwis ou upmc) et HayaiTTS (GitHub, voix Piper et Kokoro françaises si proposées) ; vérifier dans l'écran que chacun annonce une voix française hors ligne.
2. Laboratoire vocal, pour chaque moteur et pour les meilleures voix Samsung et Google : démarrage à froid, P50/P95 des phrases suivantes, nombre d'erreurs ; garder les CSV.
3. Écoute à l'aveugle à l'arrêt (kit `voltnav-voice/ecoute-aveugle`), puis choix provisoire.
4. Interrupteur allumé, trajet court connu sans Android Auto : chaque consigne dite une seule fois, au bon moment par rapport à la voix système, noms de rues des Hauts-de-France compréhensibles ; lire le bilan de trajet.
5. Même trajet avec musique en Bluetooth : la musique baisse puis reprend ; un appel entrant pendant une consigne : la consigne s'arrête, l'appel n'est pas perturbé, une consigne urgente non expirée est redite après.
6. Android Auto (e-208) : la voix sort par la voiture, comme la voix système ; mode avion pour confirmer le hors ligne.
7. Forcer un échec (désinstaller le moteur ou couper ses voix) : la voix système doit prendre le relais sans silence.

## Options étudiées

| | Principe | Licence pour VoltNav | Français | Hors ligne |
|---|---|---|---|---|
| A | Sherpa-ONNX 1.13 (espeak-ng intégré) dans l'APK | APK GPLv3 | Piper, Kokoro | Oui |
| B | Sherpa-ONNX 2.x + espeak-ng compilé à part dans l'APK | APK GPLv3 | Piper, Kokoro | Oui |
| C | Sherpa-ONNX 2.x + phonétiseur français sans GPL à écrire | Apache 2.0 intacte | à prouver | Oui |
| D | Phonèmes précalculés hors du téléphone | Apache 2.0 (à confirmer juridiquement) | phrases fixes seulement | Oui |
| **E** | **Moteur vocal installé à part, piloté par l'API Android `TextToSpeech`** | **Apache 2.0 intacte** | selon le moteur | selon le moteur |
| F | Google ML Kit GenAI Text-to-Speech (SDK dans l'APK) | Apache 2.0 + conditions Google | oui (fr-FR, fr-CA) | modèles sur l'appareil, alpha |
| — | Pack de phrases enregistrées par un comédien | selon contrat | — | Oui |

Le pack enregistré est écarté comme solution principale : les phrases se combinent (distance × manœuvre × « puis » × rue), les noms de rues sont infinis, et une voix humaine enregistrée à côté d'une voix synthétique casse le timbre.

### Option E : moteurs installés indépendamment

VoltNav les utilise déjà sans le savoir : `TtsPlayer` parle par le moteur par défaut du téléphone. L'option E consiste à laisser le conducteur choisir **dans VoltNav** le moteur et la voix (constructeur `TextToSpeech(context, listener, enginePackage)`, `setVoice`, `setSpeechRate`), avec retour automatique au moteur par défaut si le moteur choisi ne démarre pas, ne parle pas français ou échoue.

| Moteur | Paquet | Licence | Français | Hors ligne | Distribution | Remarques |
|---|---|---|---|---|---|---|
| Google Speech Services | `com.google.android.tts` | propriétaire, gratuit | oui, plusieurs voix | oui pour les voix téléchargées | Play Store | Souvent déjà installé ; base de comparaison |
| Samsung TTS | `com.samsung.SMT` | propriétaire | oui | oui | préinstallé | Moteur par défaut probable du S26 Ultra |
| HayaiTTS | `dev.ahmedmohamed.hayaitts` (déduit du code, à confirmer) | GPL-3.0 | non confirmé (Piper ≈ 70 langues annoncées) | oui | GitHub seulement (pas Play) | Sherpa-ONNX : Piper, Kokoro, Matcha, Kitten… ; « moins d'une seconde » annoncé ; audio mis en mémoire avant lecture |
| Marmalade TTS | `app.marmalade.tts` | code MIT, APK GPL-3.0+ (espeak-ng) | oui (Pocket TTS de Kyutai) | oui après téléchargement du moteur | F-Droid, GitHub | Pocket TTS : poids CC BY 4.0, ≈ 100 M paramètres, ≈ 200 ms avant le premier son annoncé sur CPU de bureau |
| SherpaTTS | `org.woheller69.ttsengine` | GPL-3.0 | voix Piper (français non vérifié) | oui | F-Droid | Sherpa-ONNX, voix téléchargées depuis Hugging Face |
| SC Kokoro | `com.labsii.voices` | GPL-3.0+ | **non** (anglais seulement) | oui | Play Store | Kokoro sur GPU via OpenCL (Adreno) ; **écarté** faute de français |

**Point juridique.** Un moteur installé à part est un programme distinct qui communique avec VoltNav par l'interface système `TextToSpeech` (IPC Binder). VoltNav n'embarque, ne lie et ne distribue aucun de leurs fichiers : leur GPL ne s'étend pas à VoltNav, qui reste sous Apache 2.0. Conditions : ne pas inclure leurs APK dans celui de VoltNav ni dans la même archive de release, renvoyer vers leur page officielle pour l'installation, ne pas présenter leurs noms ou logos comme ceux de VoltNav. Analyse à faire relire avant une diffusion publique.

**Android Auto.** Le service `TextToSpeech` joue l'audio avec les attributs demandés par l'application (`setAudioAttributes`), et le focus audio reste demandé par VoltNav : le comportement devrait être celui de la voix actuelle. Un moteur qui jouerait l'audio lui-même pourrait les ignorer : **à vérifier moteur par moteur sur DHU puis dans la voiture**.

**Limites.** Pas de garantie de latence (HayaiTTS et SherpaTTS synthétisent toute la phrase avant de jouer) ; dépendance à une application tierce que le conducteur installe et met à jour ; certains moteurs sont freinés par l'optimisation batterie (SC Kokoro le signale sur Samsung).

### Option F : Google ML Kit GenAI Text-to-Speech

`com.google.mlkit:genai-text-to-speech:1.0.0-alpha2`. Huit voix, 21 langues dont fr-FR, modèles téléchargés sur l'appareil, audio par morceaux. Appareils pris en charge : Pixel 8 à 11 et **Samsung Galaxy S25, S26**, Z Fold8 et Z Flip8 ; nécessite `com.google.android.tts` à jour. Conditions : alpha sans engagement de service, politique d'usage interdit de Google, information des utilisateurs sur les métriques envoyées à Google, pas de rétro-ingénierie. Aucune clause ne vise la navigation ; la documentation ne dit pas explicitement que la synthèse marche sans réseau. SDK propriétaire : possible dans la variante Google de VoltNav, pas dans une variante F-Droid. À essayer sur le S26 Ultra dans un second temps, toujours avec repli sur `TextToSpeech`.

### Option G : Pocket TTS (Kyutai) intégré, sans GPL

Piste ouverte le 16/12/2026 après l'essai de Marmalade par Guillaume (rendu jugé bon, mais l'app tierce gêne) et l'annonce d'une future version payante (pas de GPL ni de licence « non commerciale »).

- **Licences** : poids `kyutai/pocket-tts` et `kyutai/pocket-tts-without-voice-cloning` en CC BY 4.0 (usage commercial permis, crédit à Kyutai obligatoire, usages interdits : imitation d'une personne sans consentement, tromperie). Voix française « Estelle » = embedding calculé à partir de `unmute-prod-website/developpeuse-3.wav` du dépôt `kyutai/tts-voices`, rangé parmi les enregistrements des mainteneurs publiés en CC0 (à reconfirmer avant diffusion). Ne jamais utiliser les voix `expresso/` et `ears/` (CC BY-NC). Tokeniseur SentencePiece, **aucun espeak-ng** : rien de GPL. Moteur Android visé : ONNX Runtime (MIT) avec un export ONNX du modèle, ou sherpa-onnx 2.x (Apache 2.0) s'il prend en charge le modèle français.
- **Mesures sur le CPU cloud** (bibliothèque Python `pocket-tts` 4.0.1, PyTorch CPU, 32 phrases du corpus, `tools/volt/voice/run_pocket.py`) :

| Variante | Taille | 1er son P50 | Phrase complète P50 / max | RTF | WER | Noms HdF |
|---|---|---|---|---|---|---|
| `french` (6 couches), 2 cœurs | 209 Mo + 7 Mo voix | 111 ms | 913 / 1 526 ms | 0,38 | **0,150** | **19/34** |
| `french` quantifié, 2 cœurs | idem (quantifié au chargement) | 70 ms | 684 / 1 090 ms | 0,27 | 0,186 | 17/34 |
| `french` (6 couches), 1 cœur | 209 Mo | 162 ms | 1 403 / 2 299 ms | 0,59 | | |
| `french_24l`, 2 cœurs | 642 Mo | 312 ms | 2 679 / 4 271 ms | 1,14 | 0,190 | 18/34 |

  Référence, même corpus et même transcription : Piper siwis 0,161 et 15/34, Kokoro fp32 0,149 et 16/34. Pocket TTS diffuse l'audio pendant le calcul : la parole peut commencer environ 0,1 s après la demande, mieux que Piper, qui doit finir la phrase avant de la jouer. Échantillons : project-files `voltnav-voice/pocket-tts/`.
- **VoltNav Natural (16/12, chantier expérimental en pause)** : export ONNX du modèle français réussi (parité 1e-6 avec PyTorch), int8 120 Mo téléchargés, premier morceau 28 ms et RTF 0,20 sur le CPU cloud, socle Kotlin dans `libs/ev/.../voice/natural/`. Moteur Android pas encore écrit. Détails : `docs/volt/reviews/GLOBAL_REVIEW_NATURAL.md`, scripts `tools/volt/voice/natural/`.
- **Reste à prouver** : export ONNX du modèle français et boucle d'inférence (modèle de langue en flux + décodeur Mimi) en Kotlin, latence et chauffe sur le S26 Ultra, consommation, mémoire (~250 Mo chargés pendant la navigation), téléchargement du modèle dans l'app (données, pas de code exécutable). Plusieurs jours de travail : c'est l'option recommandée si Guillaume veut une voix intégrée.

## Mesures sur PC (Piper et Kokoro)

Banc : `tools/volt/voice/`, Sherpa-ONNX en Python, 32 phrases dont 22 avec noms de rues ou de villes (10 des Hauts-de-France) et 3 annonces VE. **Processeur cloud x86 à 4 cœurs, pas le S26 Ultra** : un ordre de grandeur et un classement, pas la latence réelle. Kokoro n'est pas écarté sur cette base : à remesurer sur le téléphone.

Durée de génération d'une phrase complète (2 fils) et mémoire de pointe hors interpréteur :

| Voix | Archive | Installé | Fréq. | Médiane | Pire | RTF | RAM |
|---|---|---|---|---|---|---|---|
| Piper siwis medium | 67,2 Mo | 81,1 Mo | 22 kHz | 122 ms | 215 ms | 0,05 | 190 Mo |
| Piper upmc medium (Jessica, Pierre) | 80,4 Mo | 94,7 Mo | 22 kHz | 117 ms | 233 ms | 0,05 | 210 Mo |
| Kokoro v1.0 fp32 (ff_siwis) | 349,9 Mo | 401,2 Mo | 24 kHz | 1 067 ms | 1 991 ms | 0,48 | 525 Mo |
| Kokoro v1.0 int8 (ff_siwis) | 132,4 Mo | 189,9 Mo | 24 kHz | 2 259 ms | 3 740 ms | 0,97 | 340 Mo |

Sur un seul fil : Piper ≈ 200 ms (pire 440 ms), Kokoro fp32 ≈ 1,6 s (pire 3,3 s). Kokoro int8 est plus lent que fp32 sur ce processeur (quantification dynamique) : à remesurer sur ARM.

Intelligibilité : transcription automatique (Whisper medium, français), **chiffres et unités écrits en lettres des deux côtés avant le calcul** (« 300 m » → « trois cents mètres »), puis taux d'erreur de mots (WER) et noms reconnus. C'est un indicateur indirect : il ne remplace pas une écoute humaine. « Normalisé » = même phrase passée par `SpeechNormalizer` (respellings espeak-ng) avant synthèse.

| Voix | WER moyen | Noms reconnus (34) | dont Paris et France (15) | dont Hauts-de-France (17) |
|---|---|---|---|---|
| Kokoro fp32 (ff_siwis) | 0,15 | 16 | 11 | 4 |
| Kokoro int8 (ff_siwis) | 0,16 | 15 | 10 | 4 |
| Piper siwis medium | 0,16 | 15 | 9 | 5 |
| Piper upmc Pierre | 0,24 | 11 | 8 | 2 |
| Piper upmc Jessica | 0,24 | 11 | 8 | 2 |
| Piper siwis medium, normalisé | 0,16 | 17 | 10 | 6 |
| Kokoro fp32, normalisé | 0,16 | 17 | 10 | 6 |
| Piper upmc Pierre, normalisé | 0,26 | 13 | 8 | 4 |

Lecture : Kokoro et Piper siwis sont au même niveau et nettement devant les voix upmc (Atlas et Pulse candidats). Les respellings font gagner 2 noms par voix (Tourcoing, Saint-Omer, Metz, Saint-Antoine), sans dégrader le reste. Les noms des Hauts-de-France restent mal reconnus par toutes les voix, mais **Whisper lui-même les connaît mal** (Wattrelos devient « Waterloo », un Lens bien prononcé /lɑ̃s/ est écrit « Lance ») : ce score sous-estime la prononciation, d'où l'écoute à l'aveugle obligatoire. Transcriptions complètes dans les fichiers `asr*.json` produits par le banc.

VoltNav Natural (Pocket TTS int8, voix Estelle), noms signalés peu nets, 28/12 : cinq phrases et sept tirages, 18 transcriptions par écriture (Whisper medium ; 6 pour Neufchâtel). « Yvetot » est méconnaissable 3 fois sur 18, « Yveto » jamais : cette écriture est utilisée, pour cette voix seulement. « Monti-villiers » ne fait pas mieux que « Montivilliers », et « Neuchâtel » fait moins bien que « Neufchâtel-en-Bray » : ces deux noms restent tels quels. Indicateur indirect, jamais écouté en voiture.

Sherpa-ONNX 2.x sans espeak-ng, testé : sans phonèmes il refuse de parler ; avec un lexique mot à mot, le son est inintelligible (WER 0,93) ; avec la suite de phonèmes de la phrase entière (`GenerationConfig.tokens`), le résultat équivaut à l'espeak intégré. Les options C et D demandent donc un phonétiseur de phrase, pas un simple lexique.

Phonétisation vérifiée avec espeak-ng 1.51 : Laon, Oberkampf, Haussmann, Roubaix, Dunkerque, Bailleul sont corrects ; Metz, Auxerre, Rueil, Lens, Hellemmes, la liaison de Saint-Antoine et Saint-Omer sont faux ; Tourcoing, Steenvoorde, Wambrechies, Hondschoote et « Tailly » basculent en prononciation anglaise. Les respellings de `SpeechNormalizer` ne s'appliquent qu'aux moteurs à base d'espeak-ng ; Rueil reste faux faute de graphie qui donne /ʁɥɛj/ (il faudra un lexique de phonèmes).

## Banc sur le téléphone

Réglages > Laboratoire vocal (`VoiceLabActivity`, code Volt, aucun moteur embarqué) :

- liste les moteurs installés avec leur licence quand elle est connue, puis les voix françaises (hors ligne d'abord, voix « réseau » signalées) ;
- débit 80 à 130 %, bouton Aperçu joué avec les attributs audio de navigation et le focus « baisser la musique » ;
- Mesurer : démarrage à froid du moteur, puis 14 phrases synthétisées une à une : durée de la première phrase, P50 / P95 / P99 des suivantes, premier morceau audio, facteur temps réel ; CSV et fichiers audio dans `Android/data/fr.hexoria.volt/files/voice-bench/` ;
- si le moteur choisi ne démarre pas en 10 s ou renvoie une erreur, retour automatique au moteur Android par défaut.

Piper et Kokoro se mesurent sur le S26 Ultra **à travers HayaiTTS ou SherpaTTS**, sans rien embarquer dans VoltNav. Ce que l'écran ne mesure pas, à relever par ADB pendant une boucle de mesures de 30 minutes :

```bash
adb shell dumpsys meminfo <paquet du moteur>        # RAM du moteur
adb shell dumpsys batterystats --reset              # avant la boucle, puis après :
adb shell dumpsys batterystats <paquet du moteur>   # énergie attribuée
adb shell dumpsys thermalservice | head -30         # état thermique
adb shell top -m 5 -n 1                             # CPU
```

Anticipation : Organic Maps prévient plusieurs centaines de mètres avant une manœuvre en ville et jusqu'à quelques kilomètres sur autoroute ; à 130 km/h, 200 ms représentent 7 m. Une latence P99 sous 500 ms est sans conséquence ; au-delà d'une seconde, la synthèse doit être lancée à l'avance (`SpeechQueue`) ou l'annonce passe sur la voix système.

## Écoute à l'aveugle

`tools/volt/voice/blind_test.py` copie les mêmes phrases de plusieurs voix sous des numéros aléatoires, avec une feuille à remplir (naturel de 1 à 5, noms compris oui/non) et la clé à garder cachée. Protocole : à l'arrêt puis en roulant, sur les haut-parleurs de la e-208 via Android Auto, volume habituel, au moins deux auditeurs.

## Identité sonore

Trois axes indépendants (`VoiceSettings`) :

- **voix acoustique** (`AcousticVoice`) : modèle, locuteur, débit et hauteur de base ;
- **personnalité rédactionnelle** (`Persona`) : la façon de dire ;
- **niveau d'assistance** (`AssistanceLevel`) : combien parler.

| Profil | Voix envisagée (candidate, à confirmer à l'aveugle) | Personnalité | Exemple VE |
|---|---|---|---|
| Nova | féminine, naturelle : Piper siwis, Kokoro ff_siwis ou meilleure voix française d'un moteur E | phrases complètes, chaleureuses | « Arrêt recharge dans 12 kilomètres, Aire de Beaune. » |
| Atlas | masculine, posée : Piper upmc Pierre, débit 0,95, hauteur 0,95 | sujet d'abord, ton rassurant | « Prochain arrêt recharge : Aire de Beaune, dans 12 kilomètres. » |
| Pulse | autre timbre féminin (upmc Jessica), débit 1,08 | court et rythmé | « Recharge dans 12 kilomètres. » |
| Système | moteur Android choisi | formulations d'Organic Maps | — |

Signal sonore court propre à chaque profil (`earcon`) avant une manœuvre urgente, à composer pour VoltNav (aucun son tiers). Les personnalités ne s'appliquent aujourd'hui qu'aux annonces VE ; pour les manœuvres, il faudra construire la phrase à partir de `RoutingInfo` (`carDirection`, `distToTurn`, `nextStreet`, `exitNum`, `lanes`) au lieu du texte C++, en gardant le texte d'Organic Maps en secours.

## Niveaux d'assistance

| | Complète | Essentielle | Silencieuse |
|---|---|---|---|
| Annonce anticipée d'un virage simple | oui | non | non |
| Annonce anticipée : sortie d'autoroute, rond-point, virage léger ou serré, demi-tour, changement de voie demandé, type inconnu | oui | **oui** | non |
| Manœuvre imminente, arrivée | oui | oui | non |
| Recalcul | oui | non | non |
| Arrêt de recharge, batterie faible | oui | oui | non |
| Batterie estimée à l'arrivée | oui | non | non |

Le type vient de `CarDirection` (miroir `ManeuverType`) et le changement de voie des `lanes` de `RoutingInfo`. Organic Maps ne signale pas les « intersections complexes » en tant que telles : elles sont couvertes par les virages légers ou serrés et les changements de voie.

## File d'annonces (`SpeechQueue`)

Logique pure, testée (`SpeechQueueTest`, scénario de navigation dans `NavVoiceTest`), branchée sur la navigation par `VoltNavVoice` quand l'interrupteur expérimental est allumé. Avec un moteur installé, la synthèse se fait pendant la lecture : chaque annonce est « prête » tout de suite et l'échéance porte sur le début de la parole (2,5 s).

- une annonce à la fois, priorité la plus haute d'abord ;
- clé (version d'itinéraire, manœuvre, type) : jamais dite deux fois ; un son neuronal arrivé après le repli est ignoré ;
- synthèse neuronale non prête à l'échéance : annulée, phrase entière sur la voix système ;
- échec de lecture : une seule nouvelle tentative sur la voix système ;
- nouvelle manœuvre : les annonces en attente des manœuvres précédentes sont supprimées ; manœuvre dépassée : arrêt et suppression ;
- recalcul ou nouvel itinéraire : arrêt de l'annonce en cours, suppression de tout ce qui attend, refus des demandes de l'ancien itinéraire ;
- appel téléphonique ou perte du focus audio : arrêt immédiat ; une annonce urgente est rejouée une fois à la reprise si elle n'a pas expiré, une information est abandonnée.

## Annonces propres aux véhicules électriques

Règles appliquées dans `EvAnnouncements` (tests dans `VoiceTest`) :

- entrée invalide (NaN, infini, négatif, hors 0 à 100 %, lecture datée dans le futur) : aucune annonce ;
- aucune annonce à partir d'une lecture batterie de plus de 2 minutes ;
- batterie à l'arrivée toujours dite « estimée », quelle que soit la personnalité, arrondie au multiple de 5 inférieur ;
- batterie faible seulement sur une lecture du véhicule (ou du simulateur, annoncée comme telle), jamais sur une estimation ;
- disponibilité des bornes dite seulement si un relevé temps réel a moins de 10 minutes, toujours « signalées … récemment », jamais « disponible » tout court ; Volt n'a aujourd'hui aucune source temps réel.

Futures annonces, une fois la donnée fiable : recalcul d'arrêt si la batterie baisse plus vite que prévu, fin de recharge conseillée, température batterie (PID non validé : interdit tant que `OBD2.md` ne le valide pas).

## Code

| Emplacement | Rôle |
|---|---|
| `ev/voice/VoiceIdentity.kt` | Moteurs, packs (tailles mesurées, version, licence, attribution), `AcousticVoice`, `Persona`, `VoiceProfile`, `VoiceSettings` |
| `ev/voice/AssistanceLevel.kt` | Niveaux, types d'annonce, `ManeuverType`, politique |
| `ev/voice/SpeechNormalizer.kt` | Règles par langue, respellings par phonétiseur, `VERSION` dans la clé de cache |
| `ev/voice/EvAnnouncements.kt` | Phrases VE prudentes par personnalité |
| `ev/voice/SpeechQueue.kt` | Échéances, annulation, repli, sans doublon, interruptions, recalculs |
| `ev/voice/SpeechRouter.kt` | Choix de la source, latence apprise, cache LRU (clé : pack, version, locuteur, débit, normaliseur, texte) |
| `ev/voice/VoiceBench.kt` | Phrases du banc, percentiles, moteurs connus et chaîne de repli |
| `ev/voice/UtteranceTracker.kt` | Une fin par annonce (démarrage, fin, erreur, délais), `VoiceAvailability` hors ligne / réseau / non téléchargée |
| `ev/voice/NavVoice.kt` | Choix stocké (`NavVoiceChoice`, navigation éteinte par défaut), recommandation provisoire, `NavAnnouncementPlanner`, `EngineCircuitBreaker` |
| `app/.../voice/TtsEngineSession.kt` | Connexion à un moteur installé : délai de démarrage, délai par annonce, rappels tardifs ignorés |
| `app/.../voice/NavAudioFocus.kt` | Focus audio identique à celui d'Organic Maps, détection d'appel |
| `app/.../voice/VoltNavVoice.kt` | Branchement expérimental sur la navigation, repli, bilan de trajet |
| `app/.../voice/VoiceSettingsActivity.kt` | Écran « Voix de navigation » (fragment + `volt_fragment_voice_settings.xml`, restylable par le design #8 sans toucher à la logique) |
| `app/.../voice/VoiceLabels.kt` | Libellés et ordre des voix (hors ligne d'abord) |
| `app/.../voice/VoiceLabActivity.kt` | Laboratoire vocal (option E) |

Points d'accroche upstream : `TtsPlayer.java` (interface `Delegate` avec `playTurnNotifications`, `stop`, `onSystemVoiceStarted`, `onSystemVoiceEnded` ; champ `sDelegate` ; chemin d'origine renommé `playTurnNotificationsWithSystemVoice`, qui indique s'il a parlé ; `onStop` relayé ; la perte de focus audio n'arrête plus que la voix système), une ligne dans `MwmApplication.java`, une entrée dans `prefs_main.xml`, trois lignes dans `SettingsPrefsFragment.java`, deux activités dans `AndroidManifest.xml`. Le délégué est toujours installé. Voix expérimentale allumée : toutes les paroles (consignes d'Organic Maps, `TtsPlayer.speak`, alertes VE) passent par la même file, et en cas d'erreur dans la file la consigne repart par le chemin d'Organic Maps. Éteinte (par défaut) : les consignes gardent exactement le chemin d'Organic Maps ; seules les annonces VoltNav sont en file et attendent la fin de la voix système (événements réels).

## Fonctions vocales historiques préservées

Vérifié par lecture du code (pas encore sur téléphone) :

| Fonction d'Organic Maps | Avec la voix expérimentale |
|---|---|
| Interrupteur « Instructions vocales » (`Config.TTS.isEnabled`) | Respecté : le délégué n'est appelé que s'il est vrai |
| Langue des instructions (`Config.TTS.getLanguage`) | Seules les voix de cette langue sont retenues, sinon voix système |
| Volume des instructions | Appliqué à chaque annonce (paramètre `KEY_PARAM_VOLUME`) |
| Noms de rues dans les annonces | Texte produit par le cœur, inchangé |
| Bouton « Tester » des réglages historiques | Passe par le délégué, voix système si aucune session |
| Couper la voix depuis la notification | `setEnabled(false)` + `stop()`, qui arrête aussi le délégué |
| Bips de radars | Non touchés (autre chemin) |
| Focus audio, baisse de la musique, Bluetooth SCO | Mêmes réglages qu'Organic Maps (`NavAudioFocus`) |
| Entrée « Instructions vocales » des réglages | Gardée à côté de « Voix de navigation » dans la catégorie Voix (branche d'intégration) |

Corrections de la contre-expertise globale du 16/12 (complétées à la deuxième relecture, voir plus bas) : le délégué passe avant `isReady()` du moteur système ; délai de démarrage plafonné à 2,5 s et plus court pour les consignes immédiates (1,5 s) ; une consigne immédiate n'est jamais remplacée par un aperçu plus récent ; après un recalcul, les consignes en attente et la voix système en cours sont coupées ; à l'expiration d'un délai le moteur est arrêté avant le repli (pas de double consigne) ; seules les voix hors ligne servent en navigation. Protocole d'essai : [VOICE_TEST_PROTOCOL.md](VOICE_TEST_PROTOCOL.md). Rapport : [reviews/GLOBAL_REVIEW_PR6.md](reviews/GLOBAL_REVIEW_PR6.md).

## File vocale commune (annonces hors guidage)

Contre-expertises du 16/12 (PR #6, PR #10) : voix expérimentale allumée, toutes les annonces parlées passent par la même `SpeechQueue` : consignes d'Organic Maps par `TtsPlayer.Delegate.playTurnNotifications`, autres messages par `TtsPlayer.speak` (délégué `speak`) ou `VoltNavVoice.announce`. Éteinte (par défaut, tant que rien n'est validé en voiture), le guidage d'Organic Maps n'est pas modifié et les annonces VoltNav ne démarrent jamais par-dessus. Moteurs derrière l'interface `NavSpeechEngine` (moteur Android installé aujourd'hui, VoltNav Natural demain), repli automatique sur la voix système.

- **API** : `VoltNavVoice.announce(Announcement(kind, text, id, validForMs), speedMps)` (fil principal), réponse `AnnouncementVerdict` : `QUEUED`, `TOO_CLOSE_TO_MANEUVER`, `VOICE_BUSY`, `DUPLICATE`, `MUTED`. `EvAnnouncements` produit déjà des `Announcement`. À utiliser par les alertes de conduite (PR #10) à la place de `TtsPlayer.speak`, et plus tard par VoltNav Natural.
- **Priorités** : une consigne urgente (tourner maintenant, arrivée, batterie sous la réserve) n'est jamais coupée. Elle coupe une annonce secondaire en cours (aperçu de manœuvre abandonné, annonce VE redite une fois ensuite si encore valable).
- **Politique** (`SecondaryAnnouncementPolicy`, remplace la garde fixe de 500 m) : une annonce secondaire ne démarre pas si une voix parle ou a parlé il y a moins de 8 s, ni à moins de 20 s de la prochaine manœuvre (au moins 150 m) quand la vitesse est connue, ni à moins de 500 m sinon. Une information seule (batterie à l'arrivée) n'est pas dite quand la musique joue (`MUSIC_PLAYING` : à afficher seulement) ; une alerte de conduite (`DRIVING_ALERT` : zone de danger, excès de vitesse, recharge ou carburant à prévoir) l'est (6.1). Les annonces urgentes sont toujours mises en file. Un même sujet (`id`) n'est pas redit avant 5 min (`RepeatGuard`).
- **Musique** : chaque annonce prend un focus transitoire « baisser le volume » (`GAIN_TRANSIENT_MAY_DUCK`, comme Organic Maps) : la musique baisse puis reprend, elle n'est jamais mise en pause par VoltNav ; le focus est rendu dès que la file est vide.
- **Voix système d'Organic Maps** : ses débuts et fins réels (événements `TextToSpeech`) mettent la file en attente. Aucune annonce VoltNav ne démarre par-dessus une consigne. Depuis la 6.1, l'attente commence dès que la consigne est remise à la voix système, avant son premier son, et couvre la pause entre ses deux phrases (`GuidanceGate`).
- **Coupure** : le bouton « couper la voix » (menu, Android Auto, assistant) vide la file et coupe la phrase en cours. Un moteur en échec ou une langue non téléchargée ne change plus le choix du conducteur : la voix revient dès que le moteur est réparé (6.1).
- **Langue et arrivée** (6.1) : les annonces de recharge, de carburant et d'alerte sont dites dans la langue de la voix (`spokenContext`), même si le téléphone est dans une autre langue. L'annonce d'arrivée va jusqu'au bout ; un guidage arrêté en route se tait tout de suite. Testé sur PC seulement.

## Délais de secours et latence audible

- **Délai de déclenchement du secours** : un réglage, pas une mesure. Le moteur choisi a 1,5 s pour commencer une consigne immédiate et 2,5 s au plus pour les autres, sinon il est arrêté et la voix système prend le relais.
- **Scénario du laboratoire** : « Lancer le scénario de navigation » joue en 26 s, avec les réglages de la voix de navigation, un aperçu, une alerte VE refusée parce que la voix parle, une alerte VE coupée par une consigne urgente puis redite, un recalcul qui coupe un aperçu, et une information batterie. Le journal donne pour chaque étape l'attendu et les événements de la file et des moteurs.
- **Latence mesurée** : le bilan de trajet donne le P50 et le P95 du temps entre la demande et le début signalé par le moteur (`début_moteur`), et par la voix système en secours (`début_voix_système`). C'est le début signalé par Android (`onStart`), pas encore le son mesuré au micro ; ce dernier reste à mesurer sur le téléphone (protocole, étape 1).
- **Fin des annonces système** : prise sur les vrais événements de fin ou d'interruption, plus sur une estimation de 90 ms par caractère. Un plafond, 180 ms par caractère, ne sert que si la fin n'est jamais signalée ; ce cas est noté dans le bilan.
- **Basculement de moteur** : si le moteur parlait déjà quand il a échoué ou dépassé son délai, la voix système attend 200 ms après l'arrêt du moteur, pour éviter un chevauchement. À vérifier à l'oreille.
- **Voix intégrée, un seul interrupteur** (28/12) : « Utiliser VoltNav Natural en navigation » allume aussi l'interrupteur général, et l'éteindre rend le guidage à la voix du téléphone.
- **Voix intégrée, pannes** (28/12) : avant de servir, elle dit une phrase en silence, jusqu'à six fois pendant les deux premières minutes ; tant qu'elle dépasse 0,7 fois le temps réel, la voix du téléphone parle. Pendant une phrase, `PlaybackWatch` suit la lecture : arrêt de 0,7 s = voix bloquée, la voix du téléphone redit la consigne (2 s de plus si elle allait expirer, sauf si une consigne plus récente attend) ; 0,3 s de trous = trop lente. Bloquée, trop lente ou en échec deux fois, elle est écartée jusqu'à la fin du trajet (`TripVoiceGuard`). Elle ne se charge pas si la mémoire est basse ou si le guidage n'est pas en français. Un plantage du code natif reste un plantage de l'app.
- **Essai dans une app allégée (R8)** : `VoltNav built-in voice` (étiquette `voice`), `tools/volt-e2e/voice.sh` : téléchargement, interrupteur, trajet dit par la voix, puis ralentissement volontaire et reprise par la voix système. Vu le 28/12 sur émulateur : quatre consignes dites par la voix intégrée et enregistrées, puis deux échecs provoqués et tout le reste du trajet dit par la voix système, sans arrêt de l'app. Il ne dit rien de la vitesse d'un vrai téléphone ni du son en voiture.

## Contrat de télémétrie (PR #9)

Les annonces de batterie suivent `docs/volt/TELEMETRY.md` (branche de la PR #9).

- Lire une seule fois `VoltVehicle.snapshot(...)`, et n'annoncer que si `usable` est vrai.
- Dire « estimé » pour l'arrivée et l'autonomie.
- Ne jamais présenter comme une mesure une valeur `SIMULATED`, `TYPED_BY_DRIVER` ou `APPROVED_BY_DRIVER` (provisoire).
- Signaler une perte OBD2 une seule fois, quand `status` passe à `STALE` ou `WAITING` pendant un trajet.

Sur cette branche, sans la PR #9 : `EvAnnouncements` n'annonce que les données `MEASURED` ou `SIMULATED` (cette dernière toujours dite comme une simulation), et `ESTIMATED` seulement pour l'arrivée. Le passage à `VehicleTelemetry` se fera après la fusion de la PR #9. La branche d'intégration exclut déjà `MANUAL`.

## Décisions restantes (Guillaume)

1. ~~Voie principale~~ : option E validée par Guillaume le 16/12/2026 (Apache 2.0 intacte, aucune dépendance cloud obligatoire). A ou B seulement avec accord explicite pour un APK GPLv3 ; F en complément éventuel.
2. Moteur et voix recommandés, après le banc sur le S26 Ultra, l'écoute à l'aveugle et la comparaison avec Samsung et Google.
3. Option G (Pocket TTS intégré, Apache 2.0 intacte) : à lancer ou non, carte de décision du 16/12.
4. Fusion de la PR #6 (interrupteur éteint par défaut) dans un APK de test commun, puis activation par défaut seulement après les essais routiers.

## Validations restantes

Backlog de la dernière relecture (GO pour l'intégration expérimentale dans l'alpha à `0eae5da0`, sous réserve de la CI) :

1. ~~Identifiants uniques pour les annonces système~~ : fait (`volt-sys-N`).
2. Priorité des manœuvres voix expérimentale éteinte : les annonces VoltNav attendent la fin de la voix système (fait) ; faire passer aussi les consignes d'Organic Maps par la file quand la voix expérimentale est éteinte est prêt dans le code mais réservé à la voix allumée, jusqu'à validation en voiture (« non validé = désactivé par défaut »).
3. Vérification physique des chevauchements audio aux basculements de moteur, malgré la pause de 200 ms.
4. Annonces batterie sur `VoltVehicle.snapshot()` (PR #9) et alertes de la PR #10 sur `VoltNavVoice.announce()`.

1. Laboratoire vocal sur le S26 Ultra : Google, Samsung, HayaiTTS (Piper, Kokoro), Marmalade (Pocket TTS), SherpaTTS ; RAM, batterie, chauffe par ADB.
2. Écoute à l'aveugle, à l'arrêt puis en roulant.
3. Android Auto (DHU puis e-208) : routage audio, baisse et reprise de la musique, Bluetooth, appel en cours, pour chaque moteur retenu.
4. Minutage : instant de début de chaque annonce comparé à la voix actuelle sur un même trajet rejoué.
5. Relecture juridique de l'option E avant diffusion publique.
6. Correction des tournures françaises d'Organic Maps dans `data/strings/sound.txt`.

## Sources

- Piper : [OHF-Voice/piper1-gpl](https://github.com/OHF-Voice/piper1-gpl), fiches des voix [rhasspy/piper-voices](https://huggingface.co/rhasspy/piper-voices)
- Kokoro : [hexgrad/Kokoro-82M](https://huggingface.co/hexgrad/Kokoro-82M), [VOICES.md](https://huggingface.co/hexgrad/Kokoro-82M/blob/main/VOICES.md)
- Sherpa-ONNX : [releases](https://github.com/k2-fsa/sherpa-onnx/releases), [retrait d'espeak-ng (#3731)](https://github.com/k2-fsa/sherpa-onnx/issues/3731), [question de licence (#4257)](https://github.com/k2-fsa/sherpa-onnx/issues/4257), [liste des modèles](https://k2-fsa.github.io/sherpa/onnx/tts/all/)
- Moteurs Android : [SC Kokoro](https://github.com/speech-central/sc-voices-android), [HayaiTTS](https://github.com/HayaiApp/HayaiTTS), [Marmalade TTS (F-Droid)](https://f-droid.org/packages/app.marmalade.tts/), [Marmalade (GitHub)](https://github.com/maxwhipw/marmalade-tts-android), [Pocket TTS](https://huggingface.co/kyutai/pocket-tts), [SherpaTTS (F-Droid)](https://f-droid.org/en/packages/org.woheller69.ttsengine/)
- ML Kit : [GenAI Text to Speech](https://developers.google.com/ml-kit/genai/text-to-speech/android), [conditions GenAI](https://developers.google.com/ml-kit/genai-terms)
