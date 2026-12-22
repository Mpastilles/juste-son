# Guide des testeurs

Merci de tester **Juste son** avant sa publication. Il faut environ 15 minutes, une enceinte Bluetooth
(ou la chaîne de votre voiture) et un endroit calme. Android 9 ou plus récent.

L'app est libre, sans publicité ni traceur, et n'a pas la permission d'accéder à Internet : rien ne quitte
votre téléphone.

## Installer

**Avec Obtainium (mises à jour automatiques)** : dans Obtainium, « Ajouter une app », collez
`https://github.com/Mpastilles/juste-son`, cochez **« Inclure les pré-versions »** (les versions de test
`1.0.0-rc…` sont des pré-versions), puis « Ajouter » et « Installer ». Obtainium proposera ensuite chaque
nouvelle version. Elle s'installe par-dessus l'APK reçue de Mathias, sans perdre vos profils.

**À la main** :

1. Ouvrez sur votre téléphone l'APK `juste-son-….apk` (environ 670 Ko) fournie par Mathias ou téléchargée
   depuis la page « Releases » du dépôt GitHub.
2. Android demande d'autoriser l'installation depuis cette source (messagerie, gestionnaire de
   fichiers…) : acceptez, puis « Installer ».
3. Au premier lancement, autorisez le micro (pour mesurer), les notifications et le Bluetooth (pour
   reconnaître vos appareils).

Pour vérifier que l'APK vient bien de Mathias, l'empreinte SHA-256 du certificat de signature est :

```
48:E0:8A:BC:69:13:72:CB:53:BA:6A:E6:29:84:2F:0A:A8:33:72:69:8E:2D:24:4E:33:A6:E6:03:B7:2A:9A:91
```

L'empreinte du fichier lui-même change à chaque version : elle est donnée avec l'APK.

## À tester en 15 minutes

1. **Mesure** : connectez l'enceinte, touchez « Enceinte, chaîne ou voiture » et suivez les consignes. Le téléphone
   est posé sur un support stable (pile de livres…), pas tenu en main. Restez silencieux pendant les
   sweeps et ne touchez pas au volume entre les points. 5 points suffisent.
2. **Résultat** : la mesure aboutit-elle ? Les courbes vous semblent-elles cohérentes ? Puis « Appliquer
   cette correction ».
3. **Écoute** : lancez de la musique dans **Spotify** puis **YouTube**. Le son change-t-il ? Maintenez
   « Maintenir pour écouter sans correction » pour comparer avant / après. Réglez l'intensité à 50 %
   puis à 100 %.
4. **Vérification** (facultatif, 3 minutes) : dans le profil, « Mesure de vérification », au même volume
   que la première mesure. L'app compare l'écart à la cible avant, prévu et obtenu.
5. **Bluetooth** : déconnectez puis reconnectez l'enceinte, ou passez sur des écouteurs. Le bon profil
   revient-il tout seul ?
6. **Mes appareils** : renommez un appareil, choisissez son type ; ouvrez un profil et changez son « Son
   visé ».
7. Si vous avez un fichier de mesure ou un profil AutoEq pour vos écouteurs : « Casque ou écouteurs ».
8. Fermez l'app, relancez de la musique : la correction doit rester active.
9. **Raccourcis** : appui long sur l'icône de l'app ; tuile « Juste son » dans les
   réglages rapides (pause et reprise). Supprimez un profil puis touchez « Annuler » : revient-il ?

## Questions fréquentes

**La correction ne commence que vers 40–50 Hz et s'arrête vers 5 kHz, c'est normal ?**
Oui. Le micro d'un téléphone n'est juste qu'entre 40 Hz et 5 kHz environ, et l'app ne pousse jamais le
grave sous la coupure de l'enceinte : elle préfère corriger moins que corriger à tort. La zone grisée des
courbes montre ce qui n'est pas corrigé. Détails : [méthode de mesure](methode-de-mesure.md).

**Un message dit que le volume a changé entre deux points.**
Gardez le même volume (téléphone et enceinte) pendant toute la mesure, puis refaites le point concerné.

**Un point est refusé (« ne dépasse le bruit de fond que de… », « les sweeps diffèrent… »).**
Coupez ce qui fait du bruit (ventilation, télévision), ne bougez pas pendant les sweeps, rapprochez le
téléphone de l'enceinte ou montez un peu le volume, puis refaites le point. « Le son capté sature » :
baissez le volume de l'enceinte.

**Le son est décalé par rapport à l'image dans les vidéos.**
La correction d'Android ajoute environ 170 ms de retard, en plus de celui du Bluetooth. Sans importance pour
la musique ; pour une vidéo, coupez la correction avec l'interrupteur de l'écran d'accueil.

**Un petit clic quand l'enceinte se connecte.** Connu et sans danger.

**Comment tout couper ?** L'interrupteur « Correction automatique » de l'écran d'accueil.

**À quoi sert « Calibration du micro » dans les réglages ?**
Seulement si vous avez un fichier qui décrit le micro de *votre* téléphone. Un fichier de micro de mesure
USB (UMIK…) ne s'applique pas : ignorez cette section.

**L'app ne reconnaît pas mon enceinte ou mélange deux appareils.**
Vérifiez que l'autorisation Bluetooth est accordée : sinon, un rappel avec le bouton « Autoriser » s'affiche sur l'accueil.

**Je réinstalle l'app : comment garder mes profils ?**
Avant : Réglages → « Exporter mes profils ». Après : Réglages → « Importer une sauvegarde » (ou « Importer
un profil » depuis l'accueil, qui reconnaît aussi ce fichier).

## Envoyer vos retours

En cas de problème : passez en mode Expert (en haut de l’accueil), puis Réglages → « Copier les infos pour un signalement », puis collez le texte dans votre
message. Il contient le modèle du téléphone et l'état de l'app, sans nom ni adresse d'appareil. Une
capture d'écran aide beaucoup.

**Coupure ou double son de connexion en Bluetooth ?** Copiez ces infos peu après, sans fermer l'app ni redémarrer le
téléphone : elles contiennent l'heure des dernières connexions (appareils numérotés BT1, BT2…), gardée en mémoire
seulement. Notez aussi l'heure à laquelle vous l'avez entendu, et si l'appareil avait un profil actif.

Remplissez la fiche ci-dessous et envoyez-la à Mathias (message ou courriel), ou ouvrez un ticket sur
GitHub.

## Fiche de retour

```
Téléphone (marque, modèle) et version d'Android :
Enceinte / appareil mesuré (marque, modèle) :

La mesure a-t-elle abouti ?            oui / non  (si non : à quelle étape, quel message)
Le résultat est-il cohérent ?          oui / non / je ne sais pas
La correction s'applique-t-elle
  dans Spotify ?                       oui / non
  dans YouTube ?                       oui / non
  dans une autre appli (laquelle) ?    oui / non
Le son est-il meilleur avec ?          oui / non / pas de différence
Mesure de vérification (si faite) :    écart avant … dB, prévu … dB, obtenu … dB
Bluetooth (déconnexion /
  reconnexion) : le profil revient ?   oui / non ; clic entendu : oui / non
Plantages ou blocages (quand) :
Textes peu clairs, idées, remarques :
```
