# Revue PR #6 — Voix de navigation (VoltNav Voice)

**Branche** `claude/project-thread-tj67lt` · **PR** https://github.com/GuillaumeDavid23/volt/pull/6 (brouillon) · **Version auditée** `6c990800` (code, points de clôture ; relectures précédentes sur `c67c68c3`/`a8bf1266` puis `b7c764f2`/`0eae5da0` ; les commits de ce fichier ne contiennent que de la documentation) · ne pas fusionner sans accord de Guillaume.

Rapports détaillés : [`docs/volt/VOICE.md`](../VOICE.md) (étude, options, code, fonctions historiques), [`docs/volt/VOICE_REVIEW_REPORT.md`](../VOICE_REVIEW_REPORT.md) (contre-expertise de la PR), [`docs/volt/VOICE_TEST_PROTOCOL.md`](../VOICE_TEST_PROTOCOL.md) (protocole téléphone et voiture).

Choix validé : option E (moteur TTS installé à part, piloté par l'API `TextToSpeech` d'Android). Rien n'est embarqué : licence Apache 2.0 intacte, pas de cloud, pas de télémétrie. La voix expérimentale est éteinte par défaut (Paramètres › Voix › Voix de navigation) ; éteinte, `TtsPlayer` se comporte exactement comme Organic Maps.

### État par niveau de preuve

| Élément | Implémenté | Compilé | Testé auto | Simulé | Téléphone | Android Auto | Véhicule |
|---|---|---|---|---|---|---|---|
| Accroche `TtsPlayer.Delegate` (avant `isReady()`, `stop()` relayé) | oui | oui (CI verte jusqu'à 3ece6265 ; da1bf5a5 et c67c68c3 en cours) | lecture du code | — | non | non | non |
| File d'annonces (`SpeechQueue`, priorités, recalcul, rappels tardifs) | oui | oui | tests JVM | scénario de trajet rejoué en test | non | non | non |
| Délais de démarrage et de fin, repli voix système (`UtteranceTracker`, `TtsEngineSession`) | oui | oui | tests JVM (`UtteranceTrackerTest`) | — | non | non | non |
| Voix hors ligne / réseau / non téléchargée (`VoiceAvailability`) | oui | oui | tests JVM | — | non | — | — |
| Focus audio, baisse de la musique, appel en cours (`NavAudioFocus`) | oui (mêmes réglages qu'OM) | oui | — | — | non | non | non |
| Écran « Voix de navigation » (fragment + layout) | oui | oui (local, stubs) | — | — | Phase 3 vue par Guillaume (capture du 16/12), refonte non vue | — | — |
| Laboratoire vocal, banc CSV | oui | oui | — | — | Marmalade installé par Guillaume, banc pas encore lancé | — | — |
| Annonces VE (`EvAnnouncements`, origine des données) | oui | oui | tests JVM | — | non | non | non |

« Compilé (local) » : code de l'app compilé contre `android.jar` et des stubs, `libs/ev` testé avec kotlinc + JUnit, ktlint et detekt en binaires (l'APK complet n'est compilé que par la CI). Une CI verte n'est pas une validation matérielle.

### Corrections demandées (contre-expertise globale du 16/12) et faites

| Demande | Fait | Où | Test |
|---|---|---|---|
| `isReady()` ne doit pas bloquer le moteur alternatif | Le délégué est appelé avant ; `isReady()` ne garde que le chemin système | `TtsPlayer.java` (accroche upstream) | lecture du code |
| Délai de repli de 2,5 s trop long pour une consigne urgente | Délai de démarrage par type : 1,5 s consigne immédiate, 2,5 s maximum ailleurs | `NavAnnouncementPlanner.startTimeoutMs` | `UtteranceTrackerTest.actNowFallsBackFasterThanPreview` |
| Aucune consigne obsolète après recalcul | Consignes en attente annulées et voix système coupée au recalcul ; une consigne immédiate n'est jamais remplacée par un aperçu plus récent | `SpeechQueue`, `VoltNavVoice.onRouteBuilt` | `SpeechQueueTest.newerPreviewNeverReplacesAnOlderActNowInstruction`, `NavVoiceTest` (trajet rejoué) |
| Rappels tardifs, interruptions | Une seule fin par annonce ; rappel tardif ignoré ; rappels traités seulement si la session est prête | `UtteranceTracker`, `TtsEngineSession` | `UtteranceTrackerTest` (8 tests), `NavVoiceTest` |
| Pas de doublon ni de perte au repli système | À l'expiration, le moteur est arrêté avant le repli ; la consigne repasse une seule fois par la voix système | `TtsEngineSession.schedule` | `UtteranceTrackerTest` ; à vérifier sur téléphone |
| Appels, focus audio, Spotify, Android Auto | Focus identique à OM (`GAIN_TRANSIENT_MAY_DUCK`, `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`) ; rien n'est dit pendant un appel ou une sonnerie | `NavAudioFocus` | non testé : protocole étape 3 |
| Distinguer voix hors ligne et réseau | Seules les voix hors ligne de la langue des instructions servent en navigation ; libellés « hors ligne », « réseau (non utilisée en navigation) », « non téléchargée » | `UtteranceTracker.kt` (`VoiceAvailability`), `VoiceLabels.kt` | `UtteranceTrackerTest.voiceAvailability` |
| Intégrer les réglages au design de la PR #8 | Écran passé en `BaseToolbarActivity` + fragment + layout ; variante au design #8 (mêmes id, `Volt.Screen`, `Volt.Card`, `Volt.Notice`, `Volt.Button`, `Volt.Switch`) fournie au fil d'intégration | `VoiceSettingsActivity.kt`, `volt_fragment_voice_settings.xml` | compilation locale ; captures à faire sur la branche d'intégration |
| Préserver les fonctions vocales historiques | Interrupteur, langue, volume, noms de rues, bouton Tester, coupure depuis la notification, bips radars, entrée historique des réglages | tableau dans `VOICE.md` | lecture du code |
| Voix expérimentale éteinte par défaut | Oui | `NavVoiceChoice` | `NavVoiceTest` |
| Aucune licence incompatible embarquée | Aucun moteur ni modèle dans l'APK ; GPL et CC BY-NC exclues (version payante prévue) | `VOICE.md` | — |
| Protocole de test comparatif | Rédigé | `VOICE_TEST_PROTOCOL.md` | — |

### Deuxième relecture (ChatGPT, a8bf1266) : corrections faites dans b7c764f2

Verdict reçu : corrections précédentes satisfaisantes, GO pour l'intégration expérimentale dans l'alpha sous réserve de la CI.

| Demande | Fait | Où | Test |
|---|---|---|---|
| Remplacer l'estimation de 90 ms par caractère par de vrais événements | La voix système signale son début, sa fin et son interruption (`onStart`, `onDone`, `onError`, `onStop`) au délégué ; la file avance sur ces événements ; plafond de 180 ms par caractère seulement si la fin n'arrive jamais (noté au bilan) | `TtsPlayer.java` (`onSystemVoiceStarted/Ended`), `VoltNavVoice.playWithSystemVoice` | compilation ; à vérifier sur téléphone |
| Annuler une annonce système encore audible après un recalcul | Au recalcul, la voix système est coupée si elle parle encore (état réel, plus une estimation), qu'elle dise notre secours ou une consigne d'Organic Maps (voix expérimentale allumée) ; la consigne coupée n'est pas redite | `VoltNavVoice.onRouteBuilt`, `stopSystemVoice` | lecture du code ; protocole étape 3 (sortie ratée) |
| `FOCUS_ECHO_MS` ne doit jamais bloquer une coupure volontaire, un arrêt de navigation ou une interruption | Garde supprimée : la perte de focus d'Organic Maps n'arrête plus que la voix système et ne passe plus par le délégué ; `stop()` (coupure, fin de navigation) vide toujours la file ; coupure depuis le menu, Android Auto ou l'assistant (`setEnabled(false)` sans `stop()`) vide aussi la file | `TtsPlayer.java`, `VoltNavVoice.stop`, écouteur d'état TTS | lecture du code |
| Préemption contrôlée d'une annonce secondaire par une consigne immédiate | Une consigne urgente coupe une annonce secondaire en cours ; aperçu coupé abandonné, annonce VE redite une fois si encore valable ; une consigne urgente n'est jamais coupée | `SpeechQueue.preempt` | `SpeechQueueTest` (3 tests), `NavVoiceTest` |
| Distinguer délai de secours et latence audible | Délai de secours = réglage (1,5 s / 2,5 s) ; bilan de trajet : P50/P95 du début signalé par le moteur et par la voix système, délais dépassés séparés des erreurs ; son au micro encore à mesurer | `TripStats`, `VOICE.md` | à lire dans le bilan après un trajet |
| Chevauchements aux basculements de moteur | Si le moteur parlait déjà, la voix système attend 200 ms après son arrêt ; la file attend la vraie fin de la voix système avant le moteur ; rien ne démarre pendant une consigne système d'Organic Maps | `VoltNavVoice.onUtteranceFailed`, `onSystemVoiceStarted` | à vérifier à l'oreille (protocole étape 3) |
| Annonces VE et contrat de télémétrie de la PR #9 | Règles du contrat reprises dans `VOICE.md` ; passage à `VehicleTelemetry` après fusion de la PR #9 (types absents de cette branche) | `VOICE.md` | — |
| File vocale commune (revue de la PR #10) | `VoltNavVoice.announce(Announcement, speedMps)`, politique `SecondaryAnnouncementPolicy` (20 s avant la manœuvre en roulant, 500 m sans vitesse, jamais par-dessus une voix) ; délégué toujours installé pour ordonner les alertes même voix expérimentale éteinte | `Announcement.kt`, `VoltNavVoice` | `AnnouncementPolicyTest` (5 tests) |

### Points de clôture (Guillaume, 16/12 10h) : faits dans 969f25eb, guidage par défaut préservé dans 6c990800

| Demande | État | Où | Preuve |
|---|---|---|---|
| Prioriser les consignes imminentes et les alertes critiques | Consigne urgente jamais coupée, coupe une annonce secondaire ; voix expérimentale éteinte, les annonces VoltNav attendent la fin des consignes d'Organic Maps | `SpeechQueue`, `VoltNavVoice.queueGuidance` | tests JVM ; scénario du laboratoire |
| Supprimer les annonces obsolètes après recalcul | File vidée et voix système coupée à chaque recalcul (voix expérimentale éteinte : seules nos annonces sont coupées, comportement d'Organic Maps inchangé) | `VoltNavVoice.onRouteBuilt` | `SpeechQueueTest` ; scénario (étape recalcul) |
| Éviter les annonces répétitives ou trop rapprochées | Clé unique par consigne ; 8 s de silence avant une annonce secondaire ; même sujet pas redit avant 5 min | `SecondaryAnnouncementPolicy`, `RepeatGuard` | `AnnouncementPolicyTest` |
| Aucun chevauchement navigation / notifications / alertes VE | Une seule file pour tous (`playTurnNotifications`, `TtsPlayer.speak`, `announce`) ; rien ne démarre pendant la voix système | `TtsPlayer.java` (délégué `speak`), `VoltNavVoice` | lecture du code ; scénario ; physique à faire |
| Ne pas interrompre la musique pour du secondaire | Musique baissée, jamais en pause ; information seule non dite si la musique joue | `NavAudioFocus`, politique `MUSIC_PLAYING` | test JVM ; à écouter avec Spotify |
| Audio focus, baisse/restauration de la musique, appels, Bluetooth, Android Auto, hors ligne | Code : mêmes attributs et focus qu'Organic Maps, mise en attente pendant un appel, silence de 50 ms pour réveiller le Bluetooth, voix hors ligne seulement | `NavAudioFocus`, `VoltNavVoice.onReady` | **non testé** : protocole étapes 1 bis et 3 |
| File commune imposée à tous les producteurs | Voix expérimentale allumée : oui pour tous (consignes, `TtsPlayer.speak`, alertes), repli sur le chemin d'Organic Maps en cas d'erreur. Éteinte : guidage d'Organic Maps inchangé, alertes en file derrière lui | `VoltNavVoice.playTurnNotifications`, `speak` | lecture du code |
| Interface indépendante du moteur | `NavSpeechEngine` (speak, silence, annulation, une fin par annonce) ; `TtsEngineSession` l'implémente ; VoltNav Natural s'y branchera | `NavSpeechEngine.kt` | compilation |
| Retour automatique vers le moteur Android | Délai dépassé, erreur, moteur absent ou sans voix hors ligne : voix système ; moteur mis de côté 10 min après 2 échecs | `VoltNavVoice`, `EngineCircuitBreaker` | tests JVM |
| Scénario de test vocal dans le laboratoire | « Lancer le scénario de navigation » (26 s, 8 étapes, attendu affiché, journal horodaté) | `VoiceScenario`, `VoiceLabActivity` | `VoiceScenarioTest` ; à jouer sur le S26 |
| Latences logicielles et acoustiques distinguées | Journal et bilan = événements Android (logiciel) ; acoustique = méthode vidéo du protocole | `VOICE_TEST_PROTOCOL.md` étape 1 bis | — |

Backlog restant : chevauchements à vérifier à l'oreille malgré la pause de 200 ms ; annonces batterie sur `VoltVehicle.snapshot()` (PR #9) ; alertes de la PR #10 sur la file commune (adaptateur de la branche d'intégration).

### Tests

72 tests JVM du paquet `ev/voice` verts (148 dans `libs/ev`), ktlint et detekt propres sur les fichiers voix, code de l'app compilé (stubs). CI `volt-android` verte sur 69c7ff9a et 3ece6265 ; les têtes suivantes sont à vérifier.

### Points qui dépendent d'autres fils

- **Interface 2.0 (PR #8)** : entrée `volt_nav_voice` dans `volt_cat_voice` et intent dans `VoltSettings.bind` déjà présents sur la branche d'intégration, à côté de l'entrée historique `pref_tts_screen` (deux écrans différents, pas de doublon). Remplacer `volt_fragment_voice_settings.xml` par la variante #8. Les boutons d'installation créés par le code restent au style par défaut.
- **Alertes de conduite (PR #10)** : remplacer `TtsPlayer.INSTANCE.speak` par `VoltNavVoice.announce` (le fil notifications est prévenu).
- **OBD2 (PR #9)** : `DataOrigin.MANUAL` ajouté par la branche d'intégration dans `EvAnnouncements.speakable` (jamais annoncé). À reporter ici quand #9 sera dans main.
- **Android Auto (PR #7)** : le routage de la voix vers l'autoradio et la baisse de la musique sont à tester avec la PR #7 dans l'APK unifié.

### Anomalies et risques restants

- Rien n'a été essayé sur le S26 Ultra en navigation, ni dans Android Auto, ni en voiture.
- La première consigne d'un trajet peut sortir en voix système si le moteur n'est pas encore prêt.
- À l'expiration d'un délai, un reste de son du moteur peut encore chevaucher la voix système malgré la pause de 200 ms.
- Aucun changement du guidage par défaut : voix expérimentale éteinte, les consignes d'Organic Maps gardent leur chemin d'origine. La file complète (y compris coupure de la voix système au recalcul) ne s'applique qu'avec la voix expérimentale allumée.
- La détection d'appel repose sur le mode audio (`IN_CALL`, `IN_COMMUNICATION`, `RINGTONE`) ; certaines applis de VoIP peuvent y échapper.
- Les durées de repli sont des réglages, pas des mesures sur téléphone.
- Marmalade, HayaiTTS et SherpaTTS sont des applis tierces : Guillaume trouve cela peu intégré ; l'option G (Pocket TTS intégré, CC BY 4.0) attend sa décision.

### Prochaines étapes

Mener `VOICE_TEST_PROTOCOL.md` sur le S26 Ultra puis en voiture ; décider l'option G ; ne pas activer la voix expérimentale par défaut avant ces essais.
