# Consignes pour les agents (IA) qui travaillent sur Juste son

Ce fichier s'adresse à tout agent de code (assistant IA). Il complète le
[README](README.fr.md) ([English](README.md)) ; en cas de doute, la spécification et le journal des décisions font foi.

## Le projet en bref

Application Android libre (GPL-3.0-or-later) qui mesure une enceinte, une chaîne ou une voiture au micro
du téléphone, calcule un égaliseur correctif et l'applique à tout le son du téléphone, avec un profil par
appareil. Mainteneur : Mathias ; c'est lui qui décide.

| Document | Rôle |
| --- | --- |
| [Spécification de la V1](Spécification%20application%20de%20correction%20EQ%20par%20mesure%20acoustique.md) | Besoin d'origine (18/12/2026). Certains points ont évolué : voir les décisions. |
| [docs/decisions.md](docs/decisions.md) | Décisions numérotées D1, D2… : ce qui a été choisi, pourquoi, par qui. Prioritaire sur la spécification. |
| [docs/methode-de-mesure.md](docs/methode-de-mesure.md) ([EN](docs/measurement-method.md)) | Méthode de mesure, contrôles, biais et limites, sources dans le code. |
| [docs/sprints/](docs/sprints/) | Objectifs et bilans de chaque sprint. |
| [docs/notice.md](docs/notice.md), [docs/testeurs.md](docs/testeurs.md) | Notice d'utilisation, guide des testeurs. |
| [CHANGELOG.md](CHANGELOG.md) | Journal des versions. |

## Principes à ne jamais trahir

1. **Fidélité et honnêteté de la mesure** (D30, D42). L'app se dit « juste » : ne corriger que là où la
   mesure est fiable (bande fiable, coupure de l'enceinte, plage de la calibration), avertir plutôt que
   corriger à tort, ne jamais présenter un chiffre qu'on ne peut pas justifier. Toute affirmation de la
   documentation technique doit pouvoir être retrouvée dans le code.
2. **Vie privée** : aucune permission Internet, aucun traceur, aucune télémétrie, aucun SDK Google ou tiers
   (D3). La version publiée ne garde aucun enregistrement brut (D29).
3. **Aucune dépendance externe** : pas d'AndroidX, pas de bibliothèque ; vues natives construites en code.
4. **Secrets** : la clé de signature et son mot de passe ne sont jamais dans le dépôt ni lus par un agent
   (D34) ; voir [docs/signature.md](docs/signature.md).

## Structure du code

| Dossier | Rôle |
| --- | --- |
| `dsp/` | Calcul en Kotlin pur, sans Android : sweep, déconvolution, analyse d'un point, lissage, moyenne spatiale, calcul de l'EQ, import de fichiers. Se teste sur n'importe quelle JVM. |
| `app/` | Application Android (`android.app.Activity`, vues construites en code via `ui/Ui.kt`). |
| `docs/` | Documentation (voir le tableau ci-dessus). |
| `fastlane/` | Description et captures pour F-Droid. |

## Construire et tester

JDK 17 ou plus récent et SDK Android. Sur le PC de Mathias, Java n'est pas dans le PATH : utiliser le JDK
d'Android Studio.

```sh
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"   # Git Bash, PC de Mathias
./gradlew :dsp:test :app:testDebugUnitTest :app:assembleDebug
```

- Tout changement passe ces trois tâches avant d'être proposé.
- `:app:lintDebug` passe sans erreur (les 3 faux positifs connus sont neutralisés avec leur raison en commentaire) : ne pas en ajouter.
- La version publiée (`:app:assembleRelease`) est construite non signée et reproductible ; la signature se
  fait à part (docs/signature.md).
- Les outils téléchargés sont vérifiés par empreinte (`gradle/verification-metadata.xml`, D67) : changer une version demande de
  suivre [docs/outils-de-construction.md](docs/outils-de-construction.md) ; ne jamais désactiver cette vérification.

## Règles d'écriture

- **Commentaires du code en anglais** (depuis le 20/12/2026, dépôt public), **documentation en français**,
  style des fichiers existants ; en-tête
  `// SPDX-License-Identifier: GPL-3.0-or-later` sur chaque nouveau fichier.
- **Textes visibles par l'utilisateur** : toujours dans `app/src/main/res/values/strings.xml` (anglais,
  langue de repli pour toute langue non traduite) **et** `values-fr/strings.xml` (français), jamais écrits en
  dur dans le code (D44). Les deux
  fichiers ont exactement les mêmes clés. Le module `dsp` ne contient pas de texte d'interface : il remonte
  des causes structurées que l'app traduit (`UiMessages.kt`).
- **Nombres affichés** formatés avec la langue de l'app ; nombres écrits dans des fichiers ou journaux avec
  `Locale.ROOT`.
- **Compatibilité des données** : les profils enregistrés et les sauvegardes doivent toujours se relire.
  Un nouveau champ est facultatif, avec une valeur par défaut qui reproduit l'ancien comportement.
- **Tests** : toute règle de calcul a des tests JVM ; ne pas modifier l'attente d'un test existant sans
  l'expliquer.
- Journal Android : étiquettes `JusteSon/Measure`, `JusteSon/EQ`… ; c'est par là qu'on vérifie les mesures
  sur téléphone (`adb logcat -s "JusteSon/*"`).

## Façon de travailler

- Un sprint = une branche `sprint-N/nom` ; un commit par changement cohérent, message en anglais (dépôt public ; depuis le 20/12/2026).
- **Demander à Mathias** avant de pousser, de fusionner, de publier quoi que ce soit (release, tag, F-Droid,
  rendre le dépôt public) ou d'envoyer des données à un service extérieur.
- Une décision qui engage le projet est proposée à Mathias avec ses options, puis notée dans
  docs/decisions.md.
- Les vérifications sur téléphone qui jouent du son sont lancées par Mathias, pas par l'agent ; ne pas
  changer les réglages du téléphone (volume, mise en veille…) sans son accord.
