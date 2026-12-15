# VoltNav Voice : étude et preuve de concept

État au 15/12/2026 : **étude et cœur logique seulement**. Rien n'est branché sur la navigation, aucune voix neuronale n'est dans l'APK, rien n'a été écouté ni mesuré sur le téléphone ou dans Android Auto. La voix Android actuelle reste la seule utilisée.

## Objectif

Remplacer la voix robotique héritée d'Organic Maps par une voix naturelle, hors ligne après téléchargement, sans abonnement ni appel réseau pendant la navigation, sans dégrader le moment où les instructions tombent, avec des licences redistribuables.

## Ce qui existe aujourd'hui

- `NavigationService.onLocationUpdated` appelle `Framework.nativeGenerateNotifications()` (texte produit par le cœur C++) puis `TtsPlayer.playTurnNotifications()` (`TextToSpeech` Android).
- `AudioFocusManager` demande un focus `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` avec `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE` : la musique baisse, Bluetooth et Android Auto routent ce flux comme une consigne de navigation. Toute nouvelle voix doit **réutiliser exactement ces attributs**.
- Les noms de rues sont annoncés si l'option « Annoncer les noms de rues » est active (`Config.TTS.getAnnounceStreets()`), en assemblant « distance + manœuvre + sur + rue ».
- Les phrases françaises (`data/sound-strings/fr.json`) ont des tournures maladroites : « Dans un virgule cinq kilomètre », « Dans cents mètres ». À corriger dans `data/strings/sound.txt` puis régénération (fichiers générés, à ne pas éditer à la main), indépendamment du moteur. En attendant, `FrenchSpeechNormalizer` corrige « virgule cinq ».

## Moteurs étudiés

| | Licence moteur | Voix françaises | Phonétisation du français | Android |
|---|---|---|---|---|
| **Piper** (`OHF-Voice/piper1-gpl`) | GPL-3.0 (l'ancien `rhasspy/piper`, MIT, est archivé) | siwis (F), upmc Jessica/Pierre (F/H), gilles (H), mls, tom | espeak-ng intégré (GPL-3.0) | Pas de bibliothèque Android officielle ; on exécute ses modèles ONNX avec Sherpa-ONNX |
| **Kokoro-82M** | Apache-2.0 (poids) | une seule : `ff_siwis`, note B- de l'auteur, < 11 h de données | espeak-ng (`fr-fr`) en repli de misaki | Via Sherpa-ONNX |
| **Sherpa-ONNX** (k2-fsa) | Apache-2.0 ; ONNX Runtime MIT | exécute Piper (VITS), Kokoro, Matcha… | **la 2.x a retiré espeak-ng et piper-phonemize** pour rester sans GPL ; il faut fournir les phonèmes (lexique ou phonétiseur externe) | AAR officiel (50 Mo, 4 ABI), API Kotlin |
| **Packs préenregistrés** | selon l'enregistrement | à produire | aucune | Lecture `MediaPlayer`/`AudioTrack` |

Licences des voix (fiches `MODEL_CARD` du dépôt `rhasspy/piper-voices`) :

| Voix | Données | Licence | Redistribuable dans VoltNav |
|---|---|---|---|
| fr_FR-siwis | SIWIS (Univ. Édimbourg), affiné depuis Hi-Fi TTS 92 | CC BY 4.0 | Oui, avec attribution |
| fr_FR-upmc (Jessica, Pierre) | MaryTTS UPMC | CC BY-SA 4.0 | Oui, avec attribution ; le modèle reste sous CC BY-SA |
| fr_FR-gilles | Kaggle « French single speaker » | CC0 | Oui |
| fr_FR-mls | Multilingual LibriSpeech | CC BY 4.0 | Oui |
| fr_FR-tom | — | AGPLv3 | **Non retenu** |
| Kokoro ff_siwis | SIWIS | Apache-2.0 (poids) + CC BY (données) | Oui, avec attribution |

## Mesures

Banc : `tools/volt/voice/` (Sherpa-ONNX en Python), 22 phrases de navigation dont 12 avec noms de rues ou de villes et 3 annonces VE. **Processeur cloud x86 à 4 cœurs, pas le S26 Ultra** : les chiffres donnent un ordre de grandeur et un classement, pas la latence réelle sur le téléphone.

Durée de génération d'une phrase complète (2 fils), mémoire de pointe du processus moins l'interpréteur (≈ 50 Mo) :

| Voix | Modèle ONNX | Pack complet | Fréq. | Médiane | Pire | RTF | RAM |
|---|---|---|---|---|---|---|---|
| Piper siwis low | 21 Mo | 39 Mo | 16 kHz | 75 ms | 130 ms | 0,03 | 130 Mo |
| Piper siwis medium | 63 Mo | 81 Mo | 22 kHz | 122 ms | 215 ms | 0,05 | 190 Mo |
| Piper upmc medium (Pierre) | 77 Mo | 95 Mo | 22 kHz | 117 ms | 233 ms | 0,05 | 210 Mo |
| Piper gilles low | 63 Mo | 81 Mo | 16 kHz | 124 ms | 202 ms | 0,05 | 190 Mo |
| Kokoro fp32 (ff_siwis) | 326 Mo | 401 Mo | 24 kHz | 1 067 ms | 1 991 ms | 0,48 | 525 Mo |
| Kokoro int8 (ff_siwis) | 114 Mo | 190 Mo | 24 kHz | 2 259 ms | 3 740 ms | 0,97 | 340 Mo |

Sur un seul fil : Piper medium ≈ 200 ms (pire 440 ms), Kokoro fp32 ≈ 1,6 s (pire 3,3 s). Chargement : 0,6 à 0,9 s pour Piper, 1,5 s pour Kokoro. La version int8 de Kokoro est plus lente que la fp32 sur ce processeur (quantification dynamique) : à remesurer sur ARM.

Qualité du français : transcription automatique des fichiers générés (Whisper medium, français) puis taux d'erreur de mots (WER) et noms reconnus. C'est un **indicateur indirect** : les chiffres sont écrits en lettres dans le texte et en chiffres par Whisper, ce qui gonfle le WER de toutes les voix de la même façon. Aucune écoute humaine n'a été faite.

| Voix | WER moyen | Noms reconnus (17) | Erreurs notables |
|---|---|---|---|
| Kokoro fp32 | 0,18 | 11 | Rueil, Beaune-Tailly, Châtaigniers |
| Kokoro int8 | 0,18 | 11 | idem |
| Piper siwis medium (espeak intégré, Sherpa 1.13) | 0,21 | 7 | Saint-Antoine → « Saint-Ouen », Haussmann, Oberkampf, Rueil |
| Piper siwis medium (Sherpa 2.0.4 + phonèmes externes) | 0,21 | 11 | Oberkampf, Rueil |
| Piper siwis low | 0,22 | 7 | |
| Piper upmc Pierre | 0,26 | 11 | « quai » → « kit », « recharge » → « recherche » |
| Piper upmc Jessica | 0,35 | 7 | |
| Piper gilles low | 0,37 | 7 | |

Écart de 7 à 11 noms entre deux rendus quasi identiques de la même voix siwis : la mesure est bruitée sur un si petit corpus. Ce qui ressort de façon stable : Kokoro et Piper siwis sont les plus intelligibles, Kokoro un peu mieux sur les noms propres ; upmc et gilles sont nettement en dessous. Échantillons à écouter : dossier `voltnav-voice/echantillons` des fichiers du projet.

Phonétisation, vérifiée avec espeak-ng 1.51 : Laon, Oberkampf, Haussmann sont corrects ; **Metz** (mɛts), **Auxerre** (oksɛʁ), **Rueil** (ʁœj) et la liaison de **Saint-Antoine** sont faux ; « Tailly » bascule en anglais. Les erreurs de noms viennent donc à la fois de la phonétisation et du modèle acoustique.

### Sherpa-ONNX 2.x sans espeak-ng

Testé : la 2.0.4 refuse de parler avec un modèle Piper sans lexique (« no frontend available »). Avec un lexique mot à mot (généré par espeak-ng), le modèle reçoit des phonèmes sans le découpage attendu par Piper et produit un son inintelligible (WER 0,93) : **inutilisable tel quel**. En passant la suite de phonèmes de la phrase entière (`GenerationConfig.tokens`), le résultat est équivalent à l'espeak intégré (WER 0,21). Il faut donc un phonétiseur de phrase, pas un simple lexique.

## Recommandation

1. **Moteur : Sherpa-ONNX + voix Piper medium.** Seule option assez rapide pour une consigne qui tombe au bon moment, même sur un seul cœur ; 80 à 95 Mo par voix ; 200 Mo de RAM pendant la navigation. Kokoro prononce un peu mieux mais coûte 5 à 10 fois plus de calcul et 400 Mo : à réévaluer sur le S26 Ultra comme voix « premium » optionnelle, pas comme base.
2. **Pas de pack préenregistré par des comédiens** : les phrases d'Organic Maps se combinent (distance × manœuvre × « puis » × rue), les noms de rues sont infinis, et une voix humaine enregistrée à côté d'une voix synthétique casse forcément le timbre.
3. **Hybride sans rupture** : toutes les phrases, fixes ou non, viennent du **même modèle et de la même voix**. Les phrases fixes (≈ 110 en français) sont générées une fois au téléchargement de la voix et mises en cache ; les phrases avec nom de rue sont générées à l'avance dès que la manœuvre suivante est connue (souvent plusieurs centaines de mètres avant l'annonce). Une phrase n'est **jamais coupée en morceaux de sources différentes** : coller un fragment en cache et un fragment généré ferait entendre une rupture d'intonation.
4. **Le minutage passe avant la voix** : si la voix neuronale ne peut pas être prête avant l'échéance (prédiction apprise sur le téléphone, marge × 1,5), toute la phrase part sur la voix Android. C'est `SpeechRouter` + `SynthesisLatencyModel`.

### Décision de licence à prendre (bloquante)

Les deux moteurs ont besoin d'espeak-ng (GPL-3.0) pour lire du français. Options :

| Option | Conséquence |
|---|---|
| A. Sherpa-ONNX 1.13.x (dernière branche avec espeak-ng intégré) | Le plus simple. L'APK distribué devient une œuvre combinée GPLv3 : code source publié (déjà le cas sur GitHub), pas de version fermée possible plus tard. Branche 1.x sans évolution. |
| B. Sherpa-ONNX 2.x + espeak-ng compilé à part et appelé pour les phonèmes | Même conséquence GPLv3 tant qu'espeak-ng est dans l'APK ; demande de compiler espeak-ng (NDK, que l'environnement cloud n'a pas). |
| C. Sherpa-ONNX 2.x + phonétiseur français sans GPL | Licence Apache intacte. Il faut un phonétiseur de phrase français (règles + lexique sous licence libre compatible, gestion des liaisons) : chantier de plusieurs jours, qualité à prouver. |
| D. Phonèmes précalculés hors du téléphone | Possible pour les ≈ 110 phrases fixes et pour les noms de rues d'une région (générés avec espeak-ng sur un serveur ; la sortie d'un programme GPL n'est en général pas couverte par la GPL, à faire confirmer). Ne couvre pas les phrases dynamiques complètes. |

Avis : A pour une preuve de concept sur le téléphone, C (éventuellement aidé par D) si VoltNav doit rester sous Apache 2.0. Ce choix revient à Guillaume.

## Architecture prévue

Code pur déjà écrit et testé dans `android/libs/ev/.../ev/voice/` :

| Classe | Rôle |
|---|---|
| `VoiceProfile`, `VoicePack`, `VoiceSettings` | Nova (siwis), Atlas (upmc Pierre, locuteur 1), Pulse (siwis, débit 1,12, phrases courtes), Voix système Android. Débit 0,8 à 1,3, volume 0 à 1. Licence et attribution par pack. |
| `AssistanceLevel`, `AnnouncementPolicy` | Complète : tout. Essentielle : manœuvre proche, arrivée, arrêt de recharge, batterie faible ; pas d'annonce lointaine, de recalcul ni de batterie à l'arrivée. Silencieuse : rien. Classement des phrases françaises d'Organic Maps (aperçu « Dans… »/« Puis… » ou manœuvre). |
| `FrenchSpeechNormalizer` | Abréviations OSM, tournures d'Organic Maps, %, km, liaison « Saint- », respellings (Metz, Auxerre, Tailly). |
| `EvAnnouncements` | Phrases VE prudentes (voir plus bas). |
| `SpeechRouter`, `SynthesisLatencyModel`, `UtteranceCache` | Choix cache / neuronal / système par phrase entière, latence apprise, cache LRU borné en octets. |

À écrire côté Android (non commencé) :

- `NeuralTtsEngine` (Sherpa-ONNX `OfflineTts`) sur un fil dédié, chargé au début de la navigation et libéré à la fin ; `AudioTrack` avec les **mêmes `AudioAttributes`** et le même `AudioFocusManager` que `TtsPlayer` pour garder baisse de la musique, Bluetooth et Android Auto.
- Point d'accroche unique dans `TtsPlayer.playTurnNotifications` (upstream) qui délègue à un `VoltSpeech` si une voix neuronale est choisie, sinon comportement actuel inchangé.
- Le bouton « couper la voix » de la notification de navigation (PR #4) passe par `TtsPlayer.setEnabled` : la voix neuronale doit lire le même réglage.
- `VoicePackStore` : téléchargement (HTTPS, SHA-256 vérifié, reprise), suppression, espace occupé ; jamais pendant la navigation.
- Écran Réglages > Voix : liste des profils, taille, licence, bouton Aperçu (phrase type générée localement), Télécharger, Supprimer, curseurs Débit et Volume, choix du niveau d'assistance.

Android Auto : la voix passe par le flux audio du téléphone, Android Auto ne fournit pas de moteur vocal ; tant que le focus audio et les attributs sont identiques, le comportement doit être le même que la voix actuelle. **Non vérifié** : à tester sur DHU puis dans la e-208.

## Annonces propres aux véhicules électriques

Règles appliquées dans `EvAnnouncements` (tests dans `VoiceTest`) :

- aucune annonce à partir d'une lecture batterie de plus de 2 minutes ;
- batterie à l'arrivée toujours dite « estimée » et « environ », arrondie au multiple de 5 inférieur ;
- batterie faible seulement sur une lecture du véhicule (ou du simulateur, annoncée comme telle), jamais sur une estimation ;
- une donnée simulée est toujours précédée de « Simulation. » ;
- disponibilité des bornes dite seulement si un relevé temps réel a moins de 10 minutes, toujours au conditionnel de fait (« signalées libres récemment »), jamais « disponible » tout court. Aujourd'hui Volt n'a aucune source temps réel : la phrase n'apparaît donc jamais.

Futures annonces possibles, une fois la donnée fiable : recalcul d'arrêt si la batterie baisse plus vite que prévu, fin de recharge conseillée, température batterie (PID non validé : interdit tant que `OBD2.md` ne le valide pas).

## Validations restantes

1. Choix de licence (A, B ou C ci-dessus).
2. Mesure sur le S26 Ultra : latence par phrase sur 1 et 2 cœurs, RAM, consommation sur 1 h de navigation, chauffe.
3. Écoute humaine des échantillons et d'un trajet réel ; liste de noms de rues difficiles de la région de Guillaume.
4. Bluetooth (voiture, casque), baisse puis reprise de la musique, appel téléphonique en cours, Android Auto filaire.
5. Minutage : comparer l'instant de début de chaque annonce avec la voix Android sur un même trajet rejoué.
6. Correction des tournures françaises d'Organic Maps dans `data/strings/sound.txt`.

## Sources

- Piper : [OHF-Voice/piper1-gpl](https://github.com/OHF-Voice/piper1-gpl), fiches des voix [rhasspy/piper-voices](https://huggingface.co/rhasspy/piper-voices)
- Kokoro : [hexgrad/Kokoro-82M](https://huggingface.co/hexgrad/Kokoro-82M), [VOICES.md](https://huggingface.co/hexgrad/Kokoro-82M/blob/main/VOICES.md)
- Sherpa-ONNX : [releases](https://github.com/k2-fsa/sherpa-onnx/releases), [retrait d'espeak-ng (#3731)](https://github.com/k2-fsa/sherpa-onnx/issues/3731), [question de licence (#4257)](https://github.com/k2-fsa/sherpa-onnx/issues/4257), [liste des modèles](https://k2-fsa.github.io/sherpa/onnx/tts/all/)
