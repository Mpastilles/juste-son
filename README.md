# Juste son

**Mesurez votre enceinte avec le micro de votre téléphone, corrigez le son partout.**

Juste son est une application Android libre qui mesure un système audio Bluetooth (enceinte, chaîne,
voiture) dans son environnement, calcule un égaliseur correctif et l'applique à tout le son du téléphone.
Chaque appareil garde son profil, chargé automatiquement à la connexion. Elle génère aussi le profil
d'écouteurs ou de casques à partir de mesures importées.

*English summary — Juste son is a free Android app that measures a Bluetooth speaker, hi-fi or car with
the phone's microphone, computes a corrective EQ and applies it system-wide (Spotify, YouTube…), with one
profile per device loaded automatically when it connects. It also builds headphone/earbud profiles from
imported measurements (AutoEq/Harman targets). No ads, no trackers, no Internet permission. GPL-3.0-or-later.
See the English text in the Fastlane description and the [user guide](docs/notice.md) (French).*

## Captures d'écran

<!-- Captures ajoutées par le mainteneur dans fastlane/metadata/android/fr-FR/images/phoneScreenshots/ -->
Voir `fastlane/metadata/android/fr-FR/images/phoneScreenshots/` (et `en-US/…`).

## Fonctions

- Mesure guidée de 5 à 9 points (pièce) ou conducteur et passager (voiture), avec contrôle du niveau et du bruit.
- Calcul de l'égaliseur, courbes avant / après / cible, intensité réglable, comparaison avant / après.
- Édition des filtres, mesure de vérification, export Equalizer APO.
- Mes appareils : profils par appareil, bascule automatique à la connexion Bluetooth.
- Import d'écouteurs et casques (cibles Harman d'AutoEq), de profils ParametricEQ, calibration du micro du téléphone.
  Pour trouver la mesure de votre modèle de casque ou d'écouteurs : voir [la notice, section 6](docs/notice.md#où-trouver-la-mesure-de-votre-casque-ou-de-vos-écouteurs).
- Principe : le son le plus fidèle à ce que l'auteur a voulu faire, c'est-à-dire le rendu d'enceintes neutres dans une bonne pièce.

## Installation

- **F-Droid** : recherchez « Juste son » (une fois la V1 publiée).
- **APK** : téléchargez le fichier `.apk` de la dernière version dans les *Releases* du dépôt, puis ouvrez-le
  sur le téléphone (autorisez l'installation depuis cette source).

## Utilisation rapide

1. Connectez l'enceinte, ouvrez l'app, touchez **Nouvelle mesure**.
2. Posez le téléphone sur un support stable à la place d'écoute, suivez les points proposés (restez silencieux).
3. Consultez le résultat, puis **Appliquer cette correction** : elle agit sur tout le son du téléphone.
4. Réglez l'intensité, comparez avant / après, vérifiez par une mesure de vérification.

Guide complet : [docs/notice.md](docs/notice.md). Testeurs : [docs/testeurs.md](docs/testeurs.md).

## Confidentialité

Aucune publicité, aucun traceur, aucune télémétrie, aucune permission Internet : rien ne quitte le
téléphone. Le micro n'est utilisé que pendant les mesures. Les enregistrements bruts des mesures ne sont pas
conservés dans la version publiée ; seuls les courbes et les profils sont gardés, dans l'espace privé de l'app.

## Compatibilité et limites connues

- Android 9 (API 28) ou plus récent.
- La correction est un **effet global** d'Android (DynamicsProcessing, session 0) : certaines applications
  ou certains téléphones peuvent le contourner ou le refuser.
- Sans calibration, le micro du téléphone n'est fiable que de **40 Hz à 5 kHz** environ : la correction est
  limitée à cette bande (calibration du micro du téléphone possible dans Réglages).
- Un léger clic est possible au changement d'appareil Bluetooth.
- Les mesures d'écouteurs ne sont pas fournies : on importe le fichier de son choix.

## Licence

GPL v3 ou ultérieure (voir `LICENSE`). Les courbes cibles viennent d'[AutoEq](https://github.com/jaakkopasanen/AutoEq),
© Jaakko Pasanen, licence MIT (voir `docs/licences/`).

## Construire

JDK 17 ou plus récent, SDK Android (compileSdk 37).

```sh
./gradlew :dsp:test :app:testDebugUnitTest      # tests
./gradlew :app:assembleDebug                    # APK de développement (garde les enregistrements, écrans de test)
./gradlew :app:assembleRelease                  # APK publiée (non signée sans clé, voir docs/signature.md)
```

La construction de la version publiée est reproductible (deux constructions donnent la même APK).

## Structure

| Dossier | Rôle |
| --- | --- |
| `dsp/` | Cœur de calcul en Kotlin pur, sans Android (sweep, déconvolution, lissage, moyenne spatiale, filtres, calcul de l'EQ, import) |
| `app/` | Application Android (vues natives, zéro dépendance) |
| `docs/` | Décisions, sprints, signature, notice, guide des testeurs |
| `fastlane/` | Métadonnées pour F-Droid |
