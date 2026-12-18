# Juste son

Application Android open source qui mesure un système audio Bluetooth (enceinte, voiture) dans
son environnement, calcule un EQ correctif et l'applique sur le téléphone, avec un profil par
appareil chargé automatiquement à la connexion. Elle sait aussi générer le profil inverse
d'écouteurs ou de casques à partir de mesures importées.

- Licence : GPL v3 ou ultérieure.
- Aucun traceur, aucune télémétrie, aucun SDK Google ou tiers.

## État

Le cœur de calcul (`dsp/`) est en Kotlin pur, sans dépendance Android, et se teste sur n'importe
quelle JVM :

| Fichier | Rôle |
| --- | --- |
| `ExpSweep.kt` | Sweep sinusoïdal exponentiel (Farina), 20 Hz à 20 kHz, fondus, niveau crête |
| `Deconvolution.kt` | Enregistrement → réponse impulsionnelle (division spectrale régularisée, bande limitée à phase minimale, fenêtrage autour du pic) |
| `FrequencyResponse.kt` | Grille 1/48 d'octave, FFT de la réponse impulsionnelle, normalisation, calibration micro |
| `Smoothing.kt` | Lissage par fraction d'octave (1/6 affichage, 1/12 puis 1/3 pour la correction) |
| `SpatialAverage.kt` | Moyenne en énergie pondérée des points de mesure et écart-type entre points |
| `Biquad.kt` | Filtres peaking et plateaux (RBJ), réponse et traitement temporel |
| `TargetCurves.kt` | Cibles plate, pièce et voiture |
| `EqDesigner.kt` | Calcul de l'EQ : placement glouton puis Levenberg–Marquardt, règles de la spec, préampli, export Equalizer APO |
| `MeasurementChecks.kt` | Saturation, rapport signal sur bruit, cohérence des sweeps, test de linéarité du micro |

Toute l'analyse se fait en pondération Z (aucune pondération).

## Lancer les tests

```sh
./gradlew :dsp:test
```

JDK 17 ou plus récent.
