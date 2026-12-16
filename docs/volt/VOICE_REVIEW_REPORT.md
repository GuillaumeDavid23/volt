# Contre-expertise de VoltNav Voice (PR #6)

16/12/2026. Réponse point par point à la contre-expertise « GO pour poursuivre le chantier expérimental, pas de fusion ». La PR reste en brouillon, n'a aucun effet sur v0.1.0-alpha.1 et ne change pas la licence Apache 2.0 de VoltNav.

Les tests JVM (36) passent avec kotlinc 2.2.10 et JUnit 4.13.2 ; ktlint 1.8.0 et detekt 1.23.8 passent sur les fichiers ajoutés. Gradle n'a pas pu tourner dans l'environnement cloud (Maven Central répondait 429) : la CI de la PR fait foi. Rien n'a été essayé sur le téléphone ni dans Android Auto.

## P1 : fiabilité de la navigation

| # | Demande | Correction | Preuve |
|---|---|---|---|
| 1 | Mode Essentielle : garder les annonces anticipées indispensables | **Fait.** `ManeuverType` reprend les valeurs de `CarDirection` ; l'annonce anticipée est gardée pour sortie d'autoroute, rond-point (entrée, sortie, rester), virage léger ou serré, demi-tour, changement de voie demandé (`lanes`), et quand le type est inconnu | `VoiceTest.essentialKeepsPreviewsDriversNeed` |
| 2 | Échéances de synthèse, annulation, repli Android, annonces obsolètes, pas de double annonce | **Fait.** `SpeechQueue` : clé (itinéraire, manœuvre, type), synthèse annulée à l'échéance puis voix système, son tardif ignoré, échec de lecture rejoué une fois sur la voix système, annonces des manœuvres précédentes supprimées, expiration, manœuvre dépassée | `SpeechQueueTest` (15 cas) |
| 3 | Entrées numériques invalides dans `EvAnnouncements` | **Fait.** NaN, infinis, distance négative, ancienneté négative, pourcentages et réserve hors 0 à 100 %, lecture datée dans le futur : aucune annonce | `arrivalBatteryRejectsInvalidOrStaleInput`, `lowBatteryOnlyFromReadings`, `chargerAvailabilityOnlyWhenFreshAndNeverCertain` |
| 4 | Batterie à destination toujours estimative, même en concis | **Fait.** « estimée » dans les quatre personnalités | `arrivalBatteryIsAlwaysWordedAsAnEstimate` |
| 5 | Interruptions audio, appels, recalculs, changements d'itinéraire | **Fait dans la logique.** `hold()` / `resume()` pour appel ou perte du focus : arrêt, annonce urgente rejouée une fois si encore valable, information abandonnée ; `onRouteChanged` arrête l'annonce en cours, vide la file et refuse les demandes de l'ancien itinéraire. **Branchement Android non fait** : il faudra relier `AudioFocusManager` et l'état d'appel à `hold`/`resume` | `callHoldsUrgentInstructionAndReplaysItOnce`, `longCallDropsWhatExpiredMeanwhile`, `routeChangeStopsEverythingAndRejectsOldRequests` |

## P2 : architecture

| # | Demande | Correction |
|---|---|---|
| 6 | Corrections phonétiques propres au moteur et à la langue | `SpeechNormalizer(langue, phonétiseur)` : règles de langue pour tous, respellings seulement pour espeak-ng en français. Google ou Samsung ne les reçoivent pas (`respellingsOnlyForTheirPhonemizer`) |
| 7 | Versions dans la clé du cache | Clé = pack + version du modèle + locuteur + débit effectif + `SpeechNormalizer.VERSION` + texte (`cacheKeyChangesWithVoiceRateAndNormalizerVersion`) |
| 8 | Tailles, licences, attributions des packs | Tailles mesurées sur les archives de release Sherpa-ONNX (Content-Length et taille installée), licences relues dans les fiches de chaque voix, attribution par pack dans `VoicePacks` |
| 9 | Séparer personnalité, voix et niveau | `Persona`, `AcousticVoice`, `AssistanceLevel` réglables séparément dans `VoiceSettings` (`identityAxesAreIndependent`) |
| 10 | Tests de cas limites | 36 tests au lieu de 12 : entrées invalides, files vides, doublons, repli, expirations, appels, recalculs, percentiles, chaîne de repli des moteurs |

## P2 : étude juridique et technique

| # | Demande | Réponse |
|---|---|---|
| 11 | Option E : moteur installé à part via `TextToSpeech` | Ajoutée dans `VOICE.md`, recommandée pour commencer : VoltNav reste sous Apache 2.0, le moteur GPL est un programme séparé que le conducteur installe |
| 12 | SC Kokoro, HayaiTTS, Marmalade, ML Kit | SC Kokoro : anglais seulement, **écarté**. HayaiTTS : GPL, GitHub seulement, français non confirmé, permet de mesurer Piper et Kokoro sur le téléphone. Marmalade : français par Pocket TTS (Kyutai, CC BY 4.0), F-Droid. ML Kit GenAI : S26 pris en charge, fr-FR, alpha, SDK propriétaire, hors ligne non affirmé par la documentation. SherpaTTS ajouté. Sélection explicite du moteur : constructeur `TextToSpeech(…, enginePackage)`, démontrée par le Laboratoire vocal. Android Auto : à vérifier par moteur |
| 13 | Licence Apache 2.0 inchangée | Aucun changement. Les options A et B (APK GPLv3) restent soumises à une décision explicite |

## P2 : qualité vocale

| # | Demande | Réponse |
|---|---|---|
| 14 | Ne pas écarter Kokoro sur des mesures x86 | Kokoro reste candidat pour Nova ; la recommandation « Piper d'abord » ne vaut que pour l'intégration embarquée, en attendant les mesures ARM |
| 15 | Banc Android sur S26 : démarrage à froid, P50/P95/P99, consommation, RAM, chauffe, anticipation | **Fait en partie.** Réglages > Laboratoire vocal mesure démarrage à froid, première phrase, P50/P95/P99, premier morceau audio et facteur temps réel pour tout moteur installé (donc Piper et Kokoro via HayaiTTS ou SherpaTTS), avec CSV. RAM, batterie et chauffe ne se mesurent pas depuis une autre application : commandes ADB dans `VOICE.md`. Anticipation : seuils dans `VOICE.md`, à confronter aux mesures |
| 16 | Chiffres normalisés avant le WER, écoute à l'aveugle, noms des Hauts-de-France | Chiffres et unités écrits en lettres des deux côtés ; 10 phrases des Hauts-de-France ajoutées ; `blind_test.py` prépare une écoute à l'aveugle. Respellings ajoutés pour Tourcoing, Steenvoorde, Wambrechies, Hondschoote, Hellemmes, Lens, Saint-Omer après vérification avec espeak-ng |
| 17 | Identité sonore au-delà du débit | Profils distincts par voix (locuteurs différents), personnalité rédactionnelle, hauteur et signal sonore propre (`earcon`, à composer). Un test garantit que Nova, Atlas et Pulse n'ont pas la même voix |

## Limites et désaccords argumentés

- « Intersections complexes » : Organic Maps ne fournit pas cette information. Elles sont approchées par les virages légers ou serrés et les changements de voie ; une vraie détection demanderait des données de carrefour que le routeur n'expose pas.
- Consommation et chauffe depuis l'application : impossible de façon fiable pour le processus d'un autre moteur ; d'où ADB.
- Personnalités pour les manœuvres : elles ne s'appliquent aujourd'hui qu'aux annonces VE ; les manœuvres gardent le texte d'Organic Maps tant qu'un constructeur de phrases à partir de `RoutingInfo` n'est pas écrit.
- Pulse sur upmc Jessica : choix provisoire, cette voix est moins intelligible que siwis au banc ; l'écoute à l'aveugle tranchera.

## Décisions restantes

1. Valider l'option E comme voie principale.
2. Choisir moteur et voix de chaque profil après le Laboratoire vocal sur le S26 Ultra et l'écoute à l'aveugle.
3. Décider du branchement sur la navigation réelle (modifie `TtsPlayer`, fichier upstream).
4. Options A ou B seulement avec accord explicite pour un APK GPLv3.

## Suite du 16/12/2026 (option E validée, passage en conduite réelle)

| Demande de Guillaume | État |
|---|---|
| Laboratoire : réussites et erreurs séparées | Fait : `BenchSummary` (réussites, erreurs, délais, refus), latences sur les réussites seules ; testé en JVM |
| Délai par synthèse | Fait : 15 s dans le laboratoire, 2,5 s pour commencer à parler en navigation (`TtsEngineSession`) |
| Verrouiller moteur, voix et débit pendant la mesure | Fait, avec un bouton « Arrêter la mesure » |
| Rappels tardifs et focus audio | Fait : rappels ignorés après fermeture ou fin d'une annonce ; focus rendu en fin, erreur, arrêt, sortie d'écran |
| Repli sur la voix système | Fait dans le laboratoire, l'écran de réglage et la navigation (+ disjoncteur après deux échecs) |
| Intégration via `TtsPlayer`, désactivée par défaut | Fait : `TtsPlayer.Delegate`, interrupteur éteint par défaut |
| `SpeechQueue` sur les vrais événements | Fait : consignes du cœur, recalculs, perte de focus, appels (mode audio) |
| Android Auto, musique, Bluetooth, hors ligne | Mêmes attributs et focus qu'Organic Maps, recommandation limitée aux voix hors ligne ; **non essayé** |
| Interface simple, détection, installation guidée, aperçu | Fait : `VoiceSettingsActivity` ; **non vu sur téléphone** |
| Marmalade, Piper, Kokoro sans choix définitif | Ordre de recommandation provisoire, aucune voix figée |
| Apache 2.0, pas de cloud obligatoire | Respecté : aucun moteur embarqué, aucun service réseau requis |
