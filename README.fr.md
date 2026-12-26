<p align="center">
  <img src="fastlane/metadata/android/fr-FR/images/icon.png" alt="" width="128">
</p>

<h1 align="center">Juste son</h1>

<p align="center">Mesurez votre enceinte avec le micro de votre téléphone.<br>Corrigez le son partout, sans traceur.</p>

<p align="center">
  <a href="LICENSE"><img alt="Licence GPL v3 ou ultérieure" src="https://img.shields.io/badge/licence-GPL%20v3%2B-15A880?style=flat-square"></a>
  <img alt="Android 9 ou plus récent" src="https://img.shields.io/badge/Android-9%2B-15A880?style=flat-square">
  <a href="CHANGELOG.md"><img alt="Version 1.0.0-rc4" src="https://img.shields.io/badge/version-1.0.0--rc4-15A880?style=flat-square"></a>
  <img alt="Aucun traceur" src="https://img.shields.io/badge/traceurs-aucun-15A880?style=flat-square">
  <img alt="Aucune permission Internet" src="https://img.shields.io/badge/Internet-aucune%20permission-15A880?style=flat-square">
  <img alt="Aucune dépendance" src="https://img.shields.io/badge/d%C3%A9pendances-aucune-15A880?style=flat-square">
  <img alt="APK de 700 Ko" src="https://img.shields.io/badge/APK-700%20Ko-15A880?style=flat-square">
  <a href="README.md"><img alt="Français et anglais" src="https://img.shields.io/badge/langues-fran%C3%A7ais%20%7C%20anglais-15A880?style=flat-square"></a>
</p>

Juste son est une application Android libre qui mesure une enceinte Bluetooth, une chaîne ou l'autoradio de
votre voiture **là où vous l'écoutez**, calcule un égaliseur correctif et l'applique à **tout le son du
téléphone** (Spotify, YouTube, podcasts…). Chaque appareil garde son profil, rechargé automatiquement à la
connexion. Une mesure de vérification montre, chiffres à l'appui, ce que la correction a changé.

[English version](README.md) · [Notice d'utilisation](docs/notice.md) ·
[Méthode de mesure (document technique)](docs/methode-de-mesure.md) · [Licence GPL-3.0-or-later](LICENSE)

<p align="center">
  <img src="fastlane/metadata/android/fr-FR/images/phoneScreenshots/1_accueil.png" width="30%" alt="Accueil en mode Normal : correction automatique, appareil connecté et étape suivante">
  <img src="fastlane/metadata/android/fr-FR/images/phoneScreenshots/2_expert.png" width="30%" alt="Accueil en mode Expert : l’afficheur de niveau monte jusqu’au violet, outils techniques">
  <img src="fastlane/metadata/android/fr-FR/images/phoneScreenshots/3_points.png" width="30%" alt="Mesure : plan des emplacements autour de la place d’écoute">
</p>
<p align="center">
  <img src="fastlane/metadata/android/fr-FR/images/phoneScreenshots/4_appareils.png" width="30%" alt="Mes appareils : chaque appareil avec son profil et sa courbe de correction">
  <img src="fastlane/metadata/android/fr-FR/images/phoneScreenshots/5_profil.png" width="30%" alt="Profil de correction : intensité, écoute avant / après, son visé">
  <img src="fastlane/metadata/android/fr-FR/images/phoneScreenshots/6_courbes.png" width="30%" alt="Courbes mesurée, cible, correction et résultat attendu, bande corrigée">
</p>

## Pourquoi

Une enceinte ne sonne jamais comme sur sa fiche technique : la pièce ajoute des bosses de 10 à 15 dB dans
le grave, l'habitacle d'une voiture encore plus. Les solutions de correction existent, mais elles sont
liées à une marque (Sonos, WiiM, Bose…), demandent un ordinateur et un micro de mesure (REW, Dirac Live,
SoundID), ou se règlent à l'oreille (égaliseurs Android). Juste son fait tout sur le téléphone, pour
n'importe quelle enceinte.

## Ce que fait l'app

- **Accueil guidé** : une carte montre l'appareil connecté et propose l'étape suivante : mesurer, importer, écouter.
- **Mesure guidée** : 5 à 9 emplacements autour de la place d'écoute, ou conducteur et passager en voiture.
  Sweeps sinusoïdaux, contrôle du niveau, du bruit et de la cohérence de chaque point.
- **Correction** : égaliseur paramétrique (jusqu'à 2 plateaux et 10 cloches) qui rapproche la moyenne des
  points d'une courbe cible, en coupant les bosses plutôt qu'en remplissant les creux. Intensité réglable,
  comparaison avant / après, édition des filtres.
- **Partout, automatiquement** : la correction s'applique à tout le son du téléphone et change toute seule
  quand vous connectez un autre appareil. Interrupteur général pour tout couper.
- **Vérification** : une nouvelle mesure, correction active, compare l'écart à la cible avant, attendu et
  obtenu.
- **Casques et écouteurs** : import des mesures AutoEq (cibles Harman) ou d'un profil ParametricEQ.
- **Exports** : Equalizer APO pour un ordinateur, sauvegarde et restauration des profils.
- **Deux modes** : *Normal* (l'essentiel, textes courts) et *Expert* (filtres, chiffres de chaque point, export,
  outils). Une page animée explique chaque écran au premier passage.
- **Au quotidien** : tuile des réglages rapides pour mettre la correction en pause, raccourcis depuis l'icône,
  « Annuler » après une suppression.
- **Français et anglais**, thème clair et sombre.

## Une correction qu'on peut vérifier

Exemple réel, enceinte Bose Solo dans une pièce d’habitation, téléphone Ulefone Armor X31 Pro, 7 points :

| Écart à la cible, 50 Hz–5 kHz | |
| --- | --- |
| Avant correction | 4,9 dB |
| Attendu (calcul de l'app) | 2,7 dB |
| **Mesuré avec la correction** | **2,6 dB** |

Les résonances de la pièce entre 120 et 200 Hz (jusqu'à +15 dB) tombent vers +5 dB.

## Ce qu'elle ne prétend pas faire

L'app préfère corriger moins que corriger à tort :

- **Bande limitée à ce qui est fiable.** Le micro d'un téléphone n'est juste qu'entre 40 Hz et 5 kHz
  environ : sans calibration, la correction s'arrête là. Elle s'arrête aussi là où la mesure est noyée
  dans le bruit (rapport signal/bruit sous 20 dB sur un seul des points), et sous la coupure basse de
  l'enceinte, qu'on ne pousse jamais.
- **Avertissements** quand le volume a changé entre deux points ou depuis la mesure d'origine.
- **Certains téléphones limitent l'égaliseur d'Android.** Sur un Pixel 8 Pro, l'app ne peut corriger le grave que par
  larges zones, et elle le signale.
- **Amplitude seulement** : ni la phase, ni le temps, ni les creux d'annulation de la pièce, qu'aucun
  égaliseur ne peut combler.
- Tous les biais connus sont décrits dans la [méthode de mesure](docs/methode-de-mesure.md)
  ([English](docs/measurement-method.md)), avec les sources dans le code.

## Documentation

| Document | Contenu |
| --- | --- |
| [Méthode de mesure](docs/methode-de-mesure.md) ([English](docs/measurement-method.md)) | Pour les ingénieurs du son et acousticiens : chaîne de mesure (sweep, déconvolution, latence, dérive d'horloge), contrôles de validité, calcul de la correction, application dans Android, calibration, vérification, biais et limites, exemple réel chiffré, sources dans le code. |
| [Notice d'utilisation](docs/notice.md) | Mode d'emploi complet, dépannage. |
| [Spécification de la V1](Spécification%20application%20de%20correction%20EQ%20par%20mesure%20acoustique.md) | Besoin d'origine. |
| [Journal des décisions](docs/decisions.md) | Choix du projet et leurs raisons (prioritaire sur la spécification). |
| [Guide des testeurs](docs/testeurs.md) | Ce qu'on attend des testeurs et comment signaler un problème. |
| [Journal des versions](CHANGELOG.md) | Nouveautés de chaque version. |

## Confidentialité

Aucune publicité, aucun traceur, aucune télémétrie, **aucune permission Internet** : rien ne quitte le
téléphone. Le micro ne sert que pendant les mesures, et la version publiée ne garde aucun enregistrement :
seulement les courbes et les profils, dans l'espace privé de l'app.

Permissions : micro (mesure), Bluetooth (reconnaître l'appareil connecté), notification et service au
premier plan (garder la correction active), démarrage du téléphone (la relancer), réglages audio.

## Installation

- **APK** : fichier `.apk` de la dernière version dans les *Releases* du dépôt, à ouvrir sur le téléphone
  (autoriser l'installation depuis cette source). Environ 700 Ko.
- **F-Droid** : à venir.

Empreinte SHA-256 du certificat de signature, pour vérifier que l'APK vient bien de l'auteur :

```
48:E0:8A:BC:69:13:72:CB:53:BA:6A:E6:29:84:2F:0A:A8:33:72:69:8E:2D:24:4E:33:A6:E6:03:B7:2A:9A:91
```

## Utilisation rapide

1. Connectez l'enceinte, ouvrez l'app, touchez **Mesurer cet appareil**.
2. Posez le téléphone sur un support stable à la place d'écoute, suivez les emplacements proposés, restez
   silencieux et gardez le même volume.
3. Consultez le résultat, puis **Appliquer cette correction**.
4. Réglez l'intensité, comparez avant / après, lancez une **mesure de vérification**.

Guide complet : [notice](docs/notice.md). Testeurs : [docs/testeurs.md](docs/testeurs.md).

## Compatibilité et limites connues

- Android 9 (API 28) ou plus récent.
- La correction passe par l'effet global d'Android (`DynamicsProcessing`, session 0) : certaines
  applications ou certains téléphones peuvent le contourner ou le refuser.
- Cet effet ajoute environ 170 ms de latence, en plus de celle du Bluetooth : sans importance pour la
  musique, parfois visible sur la synchronisation des lèvres en vidéo.
- Un léger clic est possible au changement d'appareil Bluetooth.
- La mesure de casques et d'écouteurs au micro du téléphone n'est pas possible : on importe une mesure faite
  sur coupleur.
- Le haut-parleur du téléphone ne se mesure pas : le micro est collé à lui, la mesure ne serait pas fiable.

## Construire

JDK 17 ou plus récent, SDK Android (compileSdk 37). Aucune dépendance externe.

```sh
./gradlew :dsp:test :app:testDebugUnitTest      # tests
./gradlew :app:assembleDebug                    # version de développement (garde les enregistrements, écrans de test)
./gradlew :app:assembleRelease                  # version publiée, non signée : signée ensuite par l’auteur (docs/signature.md)
```

La construction de la version publiée est reproductible : deux constructions donnent la même APK.

| Dossier | Rôle |
| --- | --- |
| `dsp/` | Cœur de calcul en Kotlin pur, sans Android : sweep, déconvolution, lissage, moyenne spatiale, filtres, calcul de l'EQ, import |
| `app/` | Application Android (vues natives, aucune bibliothèque) |
| `docs/` | Notice, méthode de mesure, décisions, sprints, signature, guide des testeurs |
| `fastlane/` | Description et captures pour F-Droid |

## Licence

GPL v3 ou ultérieure (voir [`LICENSE`](LICENSE)). Les courbes cibles viennent
d'[AutoEq](https://github.com/jaakkopasanen/AutoEq), © Jaakko Pasanen, licence MIT (voir `docs/licences/`).
