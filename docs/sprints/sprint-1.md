# Sprint 1 · Lever les deux risques majeurs

**Statut : proposé, en attente de validation par Mathias. Aucun code n'est écrit avant.**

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
