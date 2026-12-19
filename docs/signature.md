# Signature de la version publiée

La clé de signature est générée et gardée **par Mathias seul** (D34). Elle ne va jamais dans le dépôt
(`.gitignore` exclut `*.jks`, `*.keystore` et `keystore.properties`). Sans clé, la version publiée se
construit quand même, **non signée** : c'est ce qu'il faut pour F-Droid, qui signe avec sa propre clé.
Une APK signée avec votre clé sert aux testeurs et aux publications hors F-Droid (GitHub).

> Une clé perdue = impossible de publier une mise à jour qui s'installe par-dessus l'ancienne version.

## 1. Créer la clé (une seule fois)

Dans PowerShell :

```powershell
mkdir "$env:USERPROFILE\.justeson"
& "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair -v `
  -keystore "$env:USERPROFILE\.justeson\justeson-release.jks" `
  -alias justeson -keyalg RSA -keysize 4096 -validity 10000
```

`keytool` demande un mot de passe du fichier de clés, puis votre nom et organisation (facultatifs ; vous
pouvez répondre « Mathias », « Juste son »…), puis un mot de passe de la clé (Entrée = le même).
Choisissez un mot de passe long, **que vous seul connaissez**.

## 2. Fichier de paramètres (hors du dépôt)

Créez `%USERPROFILE%\.justeson\keystore.properties` (ou n'importe où, en donnant son chemin dans la
variable d'environnement `JUSTESON_KEYSTORE_PROPERTIES`) :

```properties
storeFile=C:/Users/allou/.justeson/justeson-release.jks
storePassword=VOTRE_MOT_DE_PASSE
keyAlias=justeson
keyPassword=VOTRE_MOT_DE_PASSE
```

Adaptez le chemin de `storeFile` (barres obliques `/`, même sous Windows).

## 3. Construire l'APK signée

Dans Git Bash, à la racine du dépôt :

```sh
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
./gradlew --no-daemon :app:assembleRelease
```

Résultat : `app/build/outputs/apk/release/app-release.apk` (signée si le fichier de paramètres existe,
sinon `app-release-unsigned.apk`).

## 4. Vérifier la signature

```sh
"$LOCALAPPDATA/Android/Sdk/build-tools/<version>/apksigner.bat" verify --print-certs app/build/outputs/apk/release/app-release.apk
```

(`<version>` : le dossier présent dans `Sdk\build-tools`.) Il doit afficher « Verified using v2 scheme… » ou
v3, et l'empreinte `SHA-256` du certificat. **Notez cette empreinte** : c'est l'identité de votre app.
Pour afficher l'empreinte de la clé elle-même : `keytool -list -v -keystore justeson-release.jks -alias justeson`.

## 5. Sauvegarder (important)

- Faites **deux copies** de `justeson-release.jks` **et** de son mot de passe (gestionnaire de mots de
  passe ou papier), **hors du PC** : clé USB gardée ailleurs, disque externe, coffre en ligne chiffré.
- Ne l'envoyez jamais par courriel non chiffré, ne la mettez jamais dans le dépôt, ne la partagez à personne
  (pas même à l'assistant).
- Ne régénérez pas la clé « pour essayer » : une nouvelle clé = une autre app pour Android.
