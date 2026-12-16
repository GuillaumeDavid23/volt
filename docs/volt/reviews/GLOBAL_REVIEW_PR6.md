# Revue PR #6 — Voix de navigation (VoltNav Voice)

**Branche** `claude/project-thread-tj67lt` · **PR** https://github.com/GuillaumeDavid23/volt/pull/6 (brouillon) · **Version auditée** `c67c68c3` (code ; le commit qui ajoute ce fichier ne contient que de la documentation) · ne pas fusionner sans accord de Guillaume.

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

### Tests

59 tests JVM du paquet `ev/voice` verts, ktlint et detekt propres sur les fichiers voix, code de l'app compilé (stubs). CI `volt-android` verte sur 69c7ff9a et 3ece6265 ; les têtes suivantes sont à vérifier.

### Points qui dépendent d'autres fils

- **Interface 2.0 (PR #8)** : entrée `volt_nav_voice` dans `volt_cat_voice` et intent dans `VoltSettings.bind` déjà présents sur la branche d'intégration, à côté de l'entrée historique `pref_tts_screen` (deux écrans différents, pas de doublon). Remplacer `volt_fragment_voice_settings.xml` par la variante #8. Les boutons d'installation créés par le code restent au style par défaut.
- **OBD2 (PR #9)** : `DataOrigin.MANUAL` ajouté par la branche d'intégration dans `EvAnnouncements.speakable` (jamais annoncé). À reporter ici quand #9 sera dans main.
- **Android Auto (PR #7)** : le routage de la voix vers l'autoradio et la baisse de la musique sont à tester avec la PR #7 dans l'APK unifié.

### Anomalies et risques restants

- Rien n'a été essayé sur le S26 Ultra en navigation, ni dans Android Auto, ni en voiture.
- La première consigne d'un trajet peut sortir en voix système si le moteur n'est pas encore prêt.
- À l'expiration d'un délai, une syllabe du moteur peut chevaucher le début de la voix système.
- La détection d'appel repose sur le mode audio (`IN_CALL`, `IN_COMMUNICATION`, `RINGTONE`) ; certaines applis de VoIP peuvent y échapper.
- Les durées de repli sont des réglages, pas des mesures sur téléphone.
- Marmalade, HayaiTTS et SherpaTTS sont des applis tierces : Guillaume trouve cela peu intégré ; l'option G (Pocket TTS intégré, CC BY 4.0) attend sa décision.

### Prochaines étapes

Mener `VOICE_TEST_PROTOCOL.md` sur le S26 Ultra puis en voiture ; décider l'option G ; ne pas activer la voix expérimentale par défaut avant ces essais.
