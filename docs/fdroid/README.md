# Métadonnées F-Droid

[`io.github.mpastilles.justeson.yml`](io.github.mpastilles.justeson.yml) est le brouillon du fichier à
soumettre en merge request au dépôt [fdroiddata](https://gitlab.com/fdroid/fdroiddata), sous
`metadata/io.github.mpastilles.justeson.yml`. Il est écrit sans commentaire, dans la forme que produit
`fdroid rewritemeta`.

À soumettre une fois publiés l'étiquette `v1.0.0` et la release GitHub contenant `juste-son-1.0.0.apk`
signée par Mathias (D43, [signature.md](../signature.md)).

- **Construction reproductible** (`Binaries:`) : F-Droid reconstruit l'app depuis l'étiquette, compare sa
  construction à l'APK de la release GitHub, octet pour octet hors signature, et publie l'APK de la
  release, signée avec la clé de l'auteur.
- **`AllowedAPKSigningKeys`** : empreinte SHA-256 du certificat de signature, en minuscules sans
  deux-points (la même que dans le README).
- **`UpdateCheckMode: Tags ^v[0-9.]+$`** : seules les étiquettes de la forme `v1.2.3` annoncent une
  nouvelle version.
- **`Categories: Multimedia`** : aucune catégorie plus précise n'existe pour un égaliseur.
- **Nom, résumé et description** viennent de `fastlane/metadata/android/` : ne pas ajouter `Name`,
  `Summary` ni `Description` dans le YAML, ils les remplaceraient.
