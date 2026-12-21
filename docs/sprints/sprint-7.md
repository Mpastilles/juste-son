# Sprint 7 · V1 publiable

**Statut : lancé par Mathias le 19/12/2026 (« passe au sprint 7 »).**

## Objectif
Une version signée, testée et prête pour F-Droid (US-18).

## Contenu
- Version publiée allégée : aucun enregistrement brut conservé (D29), pas de « Tests techniques » (D32).
- Nettoyage : doublons de code relevés aux sprints 3 et 5.
- Signature : clé générée et gardée par Mathias hors du dépôt (D34) ; le build lit ses paramètres
  dans un fichier hors du dépôt.
- Construction reproductible (pas d'horodatage ni de métadonnées de dépendances dans l'APK).
- Dossier F-Droid : métadonnées fastlane fr/en (titre, résumé, description, captures, journal des
  modifications), licence, catégories.
- README, notice d'utilisation, guide et fiche de retour pour les testeurs.
- Captures d'écran sur le téléphone de Mathias.
- **Son visé modifiable sur un profil** (D35, demande de Mathias) ; « Catégorie » devient « Type
  d’appareil ».

## Validation
- Au moins 3 testeurs sur des téléphones de marques différentes (trouvés par Mathias).
- Aucun traceur (analyse Exodus Privacy), aucune permission Internet, aucune dépendance non libre.
- Le dépôt devient public à la fin du sprint, par Mathias, après relecture (D33).

## Revue (20/12/2026) · sprint laissé ouvert par Mathias (testeurs, Exodus, release)

### Livré
- **Version publiée allégée** : aucun enregistrement brut gardé hors version de développement (D29,
  `SweepPointMeasurer`, `MicLinearityTester`), « Tests techniques » masqués (D32, `MainActivity`).
- **Son visé modifiable sur un profil** (D35) ; « Catégorie » devient « Type d'appareil ».
- **Ajouts en cours de sprint** : interrupteur général (D39) ; export et import des profils (D40,
  restauration d'une sauvegarde aussi depuis « Importer un profil ») ; bouton « Copier les infos
  pour un signalement » ; langue choisie dans l'app (D41) et anglais comme langue de repli (D44) ;
  correction limitée à la bande fiable (D42) et calibration partielle limitée à sa plage ;
  avertissement de volume entre les points et à la vérification ; adresse Bluetooth masquée
  retrouvée par les appareils appairés ; `allowBackup="false"` ; Bluetooth demandé seulement quand
  le son part en Bluetooth ; retours des premiers essais : compte à rebours de 10 s, premier point =
  place d'écoute principale, bouton « Actualiser » dans « Mes appareils ».
- **Signature** (D34, D43) : clé générée et gardée par Mathias, signature à part avec `apksigner` ;
  APK 977ca96 signé, installé et essayé sur le téléphone de test.
- **Construction reproductible** : même APK Windows (JDK 25) et Linux (CI, JDK 17) sur `b40b3d1`
  (`f1046d77…2481dc`, voir [signature.md](../signature.md)).
- **Dossier F-Droid** : métadonnées fastlane en-US et fr-FR (titre, résumés, description, captures,
  journal 100), fichier `docs/fdroid/io.github.mpastilles.justeson.yml` ; revue F-Droid F2–F9 traitée.
- **Documentation** : README anglais et français, notice, guide des testeurs, méthode de mesure FR et
  EN, AGENTS.md ; historique et commentaires du code en anglais ; dépôt rendu public par Mathias (D33).
- **Contrôles** : 231 tests verts (108 `dsp`, 123 `app`) ; APK release de 469 Ko (limite D20 : 5 Mo) ;
  aucune permission `INTERNET` dans le manifeste fusionné ; aucune dépendance hors du module `dsp`
  (lui-même sans dépendance, sauf `kotlin("test")` pour ses tests).

### Corrigé après la revue (20/12/2026, APK signé 217e6b1 essayé par Mathias)
- Doublons de code : `MicLinearityTester` réutilise `measure/MeasureAudio` (capture, effets,
  lecture) au lieu de ses copies (relevé au sprint 2) ; celui du sprint 5
  (`ImportLogic.correctionOf` / `ImportedCorrection`) avait déjà disparu.
- Bouton « Actualiser la liste » sur une ligne ; l'explication passe dans l'introduction de
  « Mes appareils ».
- Passage clair/sombre (point ouvert du sprint 6) : le contrôle de niveau, les points de mesure et
  le test du micro gèrent `uiMode` eux-mêmes. Sans son en cours, l'écran se redessine ; pendant le
  compte à rebours ou le son, la mesure continue et l'écran garde ses couleurs jusqu'à ce qu'on le
  quitte.

### Critères de validation
| Critère | État |
| --- | --- |
| 3 testeurs sur des marques différentes | **Non fait** : mis en pause par Mathias le 20/12 |
| Analyse Exodus Privacy | **Non faite** : service extérieur, à lancer avec l'accord de Mathias |
| Aucune permission Internet, aucune dépendance non libre | Fait (manifeste fusionné, Gradle) |
| Dépôt public après relecture | Fait par Mathias le 20/12 |
| US-18 CA1 : APK signé publié sur GitHub, dossier F-Droid prêt | APK signé et dossier prêts ; **release et tag `v1.0.0` (F1) en attente du feu vert** |

### Points ouverts
- Textes français restés dans le code (messages du journal, `@Deprecated`, textes par défaut du
  module `dsp`, noms de tests) : les traduire changerait l'APK.
- Défaut connu : clic dans le haut-parleur du téléphone quand un appareil Bluetooth se connecte ou
  se déconnecte.
- Reporter le sprint 7 dans la V1.1 (fusion dans `sprint-8/studio`).

### Captures refaites (21/12/2026)
- Six captures par langue (fr-FR, en-US), thème sombre, nouvelle charte : accueil Normal, accueil Expert, carte
  des points, Mes appareils, profil, courbes (Expert). Prises sur l'émulateur (720 × 1612, densité 320) avec les
  appareils et profils réels de Mathias copiés depuis l'app de dev, nom « Juste son » (sans « (dev) ») le temps
  de la capture. L'écran des points a été atteint en levant le blocage du haut-parleur (D56) dans cette APK de
  capture seulement, jamais commitée ; la sortie y est le haut-parleur de l'émulateur, d'où « aucune correction ».
