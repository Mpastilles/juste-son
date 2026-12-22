# Vérification des outils de construction

Pour fabriquer l'app, Gradle télécharge des outils : Android Gradle Plugin (AGP), Kotlin, JUnit et leurs dépendances. Aucun
n'est inclus dans l'app, sauf la bibliothèque standard de Kotlin, mais un outil piégé pourrait modifier l'APK. Chacun est
donc comparé à une empreinte SHA-256 connue (D67) ; s'il diffère, **la construction s'arrête**.

| Quoi | Où est l'empreinte |
| --- | --- |
| Gradle | `gradle/wrapper/gradle-wrapper.properties` (`distributionSha256Sum`) |
| AGP, Kotlin, JUnit et leurs dépendances | `gradle/verification-metadata.xml` |
| Actions GitHub de la CI | commit écrit en entier dans `.github/workflows/ci.yml`, version en commentaire |

**Limite** : les empreintes ont été relevées sur les fichiers téléchargés le 22/12/2026. Elles garantissent que rien ne change
depuis, pas que ces fichiers étaient sains ce jour-là. Le SDK Android et le JDK installés sur la machine ne sont pas couverts.

## Quand la construction échoue avec « Dependency verification failed »

- **Après un changement de version voulu** : suivre la marche ci-dessous.
- **Sans aucun changement** : ne pas régénérer le fichier pour faire passer la construction. Un outil a changé alors qu'il
  n'aurait pas dû : chercher pourquoi (téléchargement abîmé, dépôt modifié) avant toute publication.

## Changer la version d'AGP, de Kotlin ou de JUnit

1. Changer la version dans `gradle/libs.versions.toml`.
2. Compléter la liste, avec un dossier de téléchargement neuf (sinon un fichier déjà présent sur le PC serait pris pour
   référence). Dans Git Bash :

   ```sh
   export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
   ./gradlew --no-daemon -g "$(cygpath -m ~)/gradle-neuf" --write-verification-metadata sha256 \
     :dsp:test :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug \
     --rerun-tasks --no-configuration-cache --no-build-cache
   ```

   Le dossier `gradle-neuf` peut être supprimé ensuite. Gradle ajoute les nouvelles empreintes et garde les anciennes : supprimer à
   la main les blocs `<component>` des versions qui ne servent plus.
3. **Ajouter `aapt2` pour Linux et macOS.** Gradle n'inscrit que la version du système utilisé, ici Windows ; sans celle de Linux,
   la CI et F-Droid échoueraient. La version (`VERSION`) est celle du bloc `aapt2` que Gradle vient d'ajouter :

   ```sh
   V=VERSION; U=https://dl.google.com/dl/android/maven2/com/android/tools/build/aapt2/$V
   for os in linux osx; do
     curl -sSf "$U/aapt2-$V-$os.jar" | sha256sum      # empreinte du fichier
     curl -sSf "$U/aapt2-$V-$os.jar.sha256"; echo     # empreinte publiée par Google : doit être la même
   done
   ```

   Recopier les deux blocs `<artifact>` de l'ancienne version, avec les nouveaux noms et empreintes.
4. Garder des fins de ligne Unix : `sed -i 's/\r$//' gradle/verification-metadata.xml`.
5. Lancer les vérifications habituelles, relire la différence du fichier (seuls les outils attendus doivent changer), puis
   comparer l'APK à celle de la CI ([signature.md](signature.md)).

Pour Gradle lui-même, changer `distributionUrl` et `distributionSha256Sum` ensemble ; l'empreinte est publiée sur
<https://gradle.org/release-checksums/>. Pour une action GitHub, écrire le commit de la nouvelle version, donné par
`git ls-remote https://github.com/actions/checkout.git 'refs/tags/v4*'`.
