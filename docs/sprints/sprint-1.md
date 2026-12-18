# Sprint 1 · Lever les deux risques majeurs

**Statut : terminé, validé par Mathias le 18/12/2026.** Revue en fin de fichier.

## Objectif
Savoir, sur ton téléphone, si les deux points les plus incertains du projet sont faisables avant
de construire tout le reste :
1. appliquer un EQ à **tout** le son du téléphone (risque R1) ;
2. capter le micro **sans limiteur** (risque R2).

Si l'un des deux échoue, on le sait maintenant et on adapte le plan, au lieu de le découvrir au
sprint 3.

## Stories retenues
- **Spike US-08 · EQ global** : un écran avec un interrupteur qui applique un EQ très marqué
  (par exemple −15 dB autour de 1 kHz) à tout le son du téléphone. Tu lances ta musique dans ton
  lecteur habituel et tu entends, ou non, la différence. Méthode essayée : `DynamicsProcessing` sur
  la session 0, puis repli sur les sessions annoncées par les lecteurs.
- **US-02 · Test du micro** : l'écran de test de linéarité (1 kHz à −24 puis −12 dBFS).
- **US-03 · Avertissement et bouton Arrêt** : nécessaires dès qu'on joue un son de test.
- **Socle de l'app** : module Android `app`, écran d'accueil, CI qui produit un APK de test
  téléchargeable.

## Livrable
Un APK de test (non publié), installable sur ton téléphone, avec deux écrans : « Test EQ global »
et « Test du micro ».

## Démo prévue
1. Installer l'APK depuis la CI.
2. Activer l'EQ de test, écouter un morceau dans deux applis (par exemple ton lecteur de musique
   et YouTube) : la différence s'entend-elle ?
3. Lancer le test du micro, enceinte Bluetooth connectée : verdict linéaire ou non.
4. Noter les résultats dans la revue du sprint.

## Décisions à prendre pour ce sprint
- **D16 · Interface** (revue pour l'exigence « app la plus légère possible ») : voir
  [decisions.md](../decisions.md#d16-interface-et-légèreté). Recommandation : vues Android natives,
  sans AppCompat ni Compose.
- **D17 · Version d'Android minimale** : Android 9 (API 28) ou plus récent.
  Recommandation : Android 9, pour `DynamicsProcessing` et les infos du micro.
- **D18 · Dépendances Android** : uniquement les bibliothèques AndroidX / Jetpack, libres
  (Apache 2.0) et sans télémétrie, ni Google Play Services ni Firebase. Recommandation : oui.
- **D19 · Permission `INTERNET`** : ne pas la demander du tout. Recommandation : oui (garantit
  l'absence de traceur, même par erreur).

## Ce dont j'ai besoin de toi
- Le modèle de ton téléphone et sa version d'Android.
- Une enceinte Bluetooth pour la démo.

## Hors sprint
Mesure complète, courbes, profils : sprints 2 et suivants.

## En fin de sprint
Proposer d'écrire une skill technique Android / audio à partir des pièges rencontrés (capture
micro, effets audio, Bluetooth), pour les sprints suivants.

## Revue du sprint (18/12/2026)

Essais faits sur le téléphone de Mathias (Ulefone Armor X31 Pro, Android 14) avec l'enceinte
« Bose Solo system » en A2DP, pilotés par ADB.

### Livré
- Module `app` en vues Android natives, sans aucune dépendance : accueil (sortie audio actuelle),
  écran « Test EQ global », écran « Test du micro », avertissement sur le bruit (US-03) avec rappel
  de 22 h à 7 h, refus de jouer sur casque ou écouteurs, bouton Arrêt.
- Test de linéarité du micro (US-02) : calcul dans `dsp/ToneLinearity.kt` (Goertzel fenêtré,
  localisation des tonalités sans connaître la latence Bluetooth, dérive et irrégularité du niveau),
  orchestration audio dans `app/audio/MicLinearityTester.kt`.
- Spike EQ global (US-08) : `DynamicsProcessing` sur la session 0, et sur les sessions annoncées par
  les lecteurs, dans un service au premier plan.
- CI : tests `dsp` et `app`, APK release, contrôle de la taille (5 Mo max) et de l'absence de
  permission `INTERNET`, APK publié en artefact.
- 54 tests automatiques verts (37 `dsp`, 17 `app`). APK release : 98 Ko.

### Résultat 1 : l'EQ global fonctionne (risque R1 levé sur ce téléphone)
- La session 0 est acceptée (`enabled=true`, `hasControl=true`) et l'effet est attaché à la sortie
  Bluetooth (`dumpsys media.audio_flinger`).
- Mathias a entendu le son devenir sourd dans l'appli Fichiers de Google, qui n'annonce pas sa
  session audio : c'est donc bien la session 0 qui agit sur tout le son.
- À confirmer sur d'autres marques (sprint 6) : la session 0 dépend du constructeur.

### Résultat 2 : le micro est linéaire (risque R2 levé, avec deux règles de mesure)
- Le téléphone ne déclare pas la source `UNPROCESSED` : la capture se fait en `VOICE_RECOGNITION`.
  AGC, NS et AEC sont trouvés et désactivés.
- Essais de près (≈ 50 cm) : écart mesuré de 11,4 dB au lieu de 12, très stable, **identique pour
  des niveaux captés de −15, −29 et −36 dBFS** et pour deux volumes de l'enceinte (7 et 5 sur 15).
  Une compression du micro dépendrait du niveau capté : elle est donc ailleurs. En Bluetooth le volume
  est appliqué par l'enceinte (volume absolu AVRCP) : la compression de 0,6 dB porte sur le signal
  numérique, avant le volume, soit dans le traitement d'entrée de la Bose, soit dans la chaîne du
  téléphone.
- Essai de loin (2 à 3 m, −55 dBFS capté) : le gain du micro remonte lentement (dérive de +1,5 dB),
  signe d'un réglage automatique résiduel à très bas niveau.
- **Règles pour la mesure (sprint 2)** : capter le sweep entre environ −30 et −15 dBFS ; jouer le
  sweep plus bas qu'en sprint 0 (−18 dBFS crête par défaut, réglable) ; contrôle automatique de
  linéarité de la chaîne avant chaque mesure.

### Corrigé pendant la revue
- Un 1 kHz non détecté (volume à 2 sur 15) donnait « Mesure non concluante » : c'est désormais
  « Trop faible : montez le volume ».

### Rétrospective
- Les deux agents (interface et acoustique) ont travaillé en parallèle sans conflit grâce au contrat
  `MicLinearity.kt` écrit d'abord : à refaire pour chaque sprint.
- Le test de linéarité seul ne distingue pas le micro de l'enceinte : il faut faire varier le
  niveau capté (distance) et le niveau numérique. Le sprint 2 ajoute les niveaux de test réglables.
- Le téléphone était utilisé pendant les essais automatisés : laisser Mathias lancer les tests
  qui jouent du son, et lire les résultats par ADB.
