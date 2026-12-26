# Signature de la version publiée

La clé de signature est générée et gardée **par Mathias seul** (D34). Elle ne va jamais dans le dépôt
(`.gitignore` exclut `*.jks`, `*.keystore` et `keystore.properties`). **Toutes les APK publiées sont signées
avec cette clé**, y compris celles de F-Droid (D43) : l'app installée depuis F-Droid, depuis GitHub ou envoyée
aux testeurs a la même identité, et chacune se met à jour par-dessus l'autre.

> Une clé perdue = impossible de publier une mise à jour qui s'installe par-dessus l'ancienne version.

## Principe : construction reproductible, signature à part

`:app:assembleRelease` construit une APK **non signée** et **reproductible** (deux constructions du même
commit donnent exactement les mêmes octets). On la signe ensuite à la main avec `apksigner`, qui demande le
mot de passe dans le terminal : il n'est écrit nulle part.

F-Droid s'appuie sur cette reproductibilité : il reconstruit l'app depuis le code source, télécharge l'APK
signée de la release GitHub (`Binaries` dans ses métadonnées), vérifie qu'elle est identique à sa
construction à la signature près, puis publie **l'APK signée avec votre clé** (`AllowedAPKSigningKeys` =
empreinte du certificat). Si les deux diffèrent, F-Droid ne publie pas cette version : il faut alors trouver
ce qui change (JDK, build-tools…), jamais la signer autrement.

## 1. Créer la clé (une seule fois, fait le 20/12/2026)

Dans PowerShell :

```powershell
mkdir "$env:USERPROFILE\.justeson"
& "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair -v `
  -keystore "$env:USERPROFILE\.justeson\justeson-release.jks" `
  -alias justeson -keyalg RSA -keysize 4096 -validity 10000
```

`keytool` demande un mot de passe du fichier de clés, puis votre nom et organisation (facultatifs), puis un
mot de passe de la clé (Entrée = le même). Choisissez un mot de passe long, **que vous seul connaissez**.

Empreinte SHA-256 du certificat de Juste son :

```
48:E0:8A:BC:69:13:72:CB:53:BA:6A:E6:29:84:2F:0A:A8:33:72:69:8E:2D:24:4E:33:A6:E6:03:B7:2A:9A:91
```

## 2. Construire l'APK non signée

Dans Git Bash, à la racine du dépôt, sur le commit de la version (étiquette `vX.Y.Z`) :

```sh
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
./gradlew --no-daemon clean :app:assembleRelease
```

Résultat : `app/build/outputs/apk/release/app-release-unsigned.apk`.

### Contrôle avant de signer : même APK que sous Linux

F-Droid construit sous Linux, avec le JDK de son image Debian. Avant de signer, vérifiez que l'APK construite
sous Windows est identique à une construction Linux du même commit. La CI GitHub (`.github/workflows/ci.yml`,
Ubuntu, JDK Temurin 17) en produit une à chaque poussée sur `main` : téléchargez l'artefact `juste-son-apk`
du passage de la CI sur ce commit (onglet Actions, connecté à GitHub), décompressez-le, puis comparez :

```sh
sha256sum app/build/outputs/apk/release/app-release-unsigned.apk ~/Downloads/juste-son-apk/app-release-unsigned.apk
```

Les deux empreintes doivent être égales. Sinon, ne signez pas : cherchez d'abord ce qui diffère (JDK,
build-tools, fins de ligne…), car F-Droid refuserait cette version.

Contrôles faits :

| Commit | Windows (JDK 25.0.4.1 d'Android Studio) | Linux | Résultat |
| --- | --- | --- | --- |
| `5ba1c26` (20/12/2026) | `71de9ce2…030afc` | `71de9ce2…030afc` (deux constructions, revue F-Droid) | identiques |
| `b40b3d1` (20/12/2026, candidat 1.0.0) | `f1046d77…2481dc` | `f1046d77…2481dc` (artefact CI, Ubuntu, JDK Temurin 17) | identiques |
| `e3ffb05` (21/12/2026, 1.0.0-rc1) | `4187dd05…7df8c` | `4187dd05…7df8c` (artefact CI, Ubuntu, JDK Temurin 17) | identiques |
| `1a38814` (22/12/2026, 1.0.0-rc2) | `b0eb3954…5c8338` | `b0eb3954…5c8338` (artefact CI, Ubuntu, JDK Temurin 17) | identiques |
| `8555516` (25/12/2026, 1.0.0-rc3) | `fc637e27…5e61ef` | `fc637e27…5e61ef` (artefact CI, Ubuntu, JDK Temurin 17) | identiques |
| `af12acc` (25/12/2026, 1.0.0-rc4) | `150dd7fc…fa79d5` | `150dd7fc…fa79d5` (artefact CI, Ubuntu, JDK Temurin 17) | identiques |
| `4cf6cc9` (26/12/2026, 1.0.0-rc8) | `4a323e97…d34aaf` | `4a323e97…d34aaf` (artefact CI, Ubuntu, JDK Temurin 17) | identiques |

Depuis `5ba1c26`, Gradle n'impose plus de JDK 25 et tourne sur le JDK installé : la ligne `b40b3d1` montre
que la construction reste identique entre le JDK 25 (Windows) et le JDK 17 (Linux). À refaire pour tout
nouveau commit candidat à une version.

## 3. La signer (vous seul)

Dans PowerShell, à la racine du dépôt (remplacez `1.0.0` par la version) :

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\apksigner.bat" sign `
  --ks "$env:USERPROFILE\.justeson\justeson-release.jks" --ks-key-alias justeson `
  --out app\build\outputs\apk\release\juste-son-1.0.0.apk `
  app\build\outputs\apk\release\app-release-unsigned.apk
```

`apksigner` demande le mot de passe (rien ne s'affiche pendant la saisie). Aucun message = signature réussie.
Le fichier `.idsig` créé à côté ne sert pas : ne le publiez pas.

## 4. Vérifier

```sh
"$LOCALAPPDATA/Android/Sdk/build-tools/36.0.0/apksigner.bat" verify --print-certs app/build/outputs/apk/release/juste-son-1.0.0.apk
```

L'empreinte `SHA-256` affichée doit être celle du paragraphe 1. C'est ce fichier qu'on publie dans la release
GitHub, sous le nom attendu par F-Droid (`juste-son-<version>.apk`).

## Variante : signature par Gradle (déconseillée)

La construction sait aussi signer seule si un fichier `keystore.properties` existe (`~/.justeson/` ou chemin
dans `JUSTESON_KEYSTORE_PROPERTIES`), avec les clés `storeFile`, `storePassword`, `keyAlias`, `keyPassword`.
Le mot de passe y est alors écrit en clair, à côté de la clé : préférez la signature à la main. Un fichier
incomplet fait échouer la construction ; supprimez-le si vous ne vous en servez pas.

## 5. Sauvegarder (important)

- Faites **deux copies** de `justeson-release.jks` **et** de son mot de passe (gestionnaire de mots de
  passe ou papier), **hors du PC** : clé USB gardée ailleurs, disque externe, coffre en ligne chiffré.
- Ne l'envoyez jamais par courriel non chiffré, ne la mettez jamais dans le dépôt, ne la partagez à personne
  (pas même à l'assistant).
- Ne régénérez pas la clé « pour essayer » : une nouvelle clé = une autre app pour Android.
