# Notice d'utilisation

## 1. Principe
Juste son joue un son de test (un « sweep » de 20 Hz à 20 kHz) sur votre enceinte, l'enregistre avec le micro
du téléphone, en déduit la réponse de l'enceinte dans votre pièce, puis calcule un égaliseur qui la rapproche
d'une courbe cible. Cet égaliseur est appliqué à tout le son du téléphone.

## 2. Mesurer une enceinte
1. Connectez l'enceinte au téléphone (Bluetooth) et envoyez-lui le son. Réglez son volume à un niveau moyen.
2. Touchez **Nouvelle mesure**. Choisissez *Pièce* ou *Voiture*, la courbe cible (*Pièce* par défaut,
   *Plate*, *Voiture*) et le nombre de points (5 à 9).
3. **Un avertissement** annonce un son fort : prévenez votre entourage, éloignez les animaux. Entre 22 h et 7 h,
   l'app le rappelle. Le test ne joue jamais sur un casque ou des écouteurs.
4. **Support du téléphone** : posez-le sur un support stable (pile de livres, pied), à hauteur d'oreille, à la
   place d'écoute, micro vers le plafond. Ne le tenez pas en main. Restez immobile et silencieux, à l'écart.
5. **Contrôle du niveau** : un son de 1 kHz vérifie que le micro capte assez fort sans saturer. Suivez le
   conseil (monter ou baisser le volume de l'enceinte), puis continuez.
6. **Les points** : l'écran montre un schéma de la pièce vu de dessus. Placez le téléphone à la position
   indiquée (centre, gauche, droite, devant, derrière…), touchez **Mesurer ce point**, attendez la fin du sweep.
   Un point « à refaire » (bruit, saturation) est signalé : touchez **Refaire**. Vous pouvez régler le poids de
   chaque point. Il faut au moins 3 points valides.
7. En voiture : véhicule à l'arrêt, moteur coupé, contact mis, portes et vitres fermées, ventilation coupée,
   EQ de l'autoradio à plat, loudness et effets coupés.

## 3. Résultat, correction et intensité
- Le graphe montre la mesure moyenne (avec la zone d'écart entre les points), la cible, la correction et le
  résultat attendu. La zone grisée est hors de la bande corrigée.
- Sans calibration de micro, la correction est limitée à la bande où le micro du téléphone est fiable
  (environ 40 Hz–5 kHz).
- **Appliquer cette correction** enregistre un nouveau profil pour l'appareil actuel et l'active.
- Dans l'écran du profil : **Intensité** (100 % = correction entière, 0 % = aucun changement) ; **Maintenir
  pour écouter sans correction** pour comparer avant / après ; **Éditer les filtres** pour modifier fréquence,
  gain et Q à la main (*Rétablir le calcul d'origine* annule vos retouches) ; interrupteur **Correction active**.

## 4. Vérification
**Mesure de vérification** (écran du profil) refait une mesure correction active, avec le même nombre de
points, et compare l'écart à la cible avant / attendu / mesuré. Le profil doit être celui de l'appareil connecté.

## 5. Mes appareils et profils
- **Mes appareils** liste les appareils audio connus. Chacun a un nom, une catégorie (enceinte, voiture,
  écouteurs, casque, autre) qui oriente la cible proposée, un interrupteur d'activation et ses profils.
- Le profil coché est chargé automatiquement à chaque connexion de l'appareil. Un appareil nouveau est signalé
  par une notification et le badge NOUVEAU : choisissez sa catégorie.
- Vous pouvez renommer, supprimer un profil ou « oublier » un appareil. Autorisez Bluetooth pour que les
  appareils soient reconnus.

## 6. Importer des écouteurs ou un casque
**Importer un profil** accepte :
- une **mesure** de casque ou d'écouteurs (CSV, TXT, export REW, FRD) téléchargée par vos soins : l'app calcule
  l'EQ vers une cible Harman (intra 2019 pour écouteurs, casque 2018 pour casques ; variantes sans renfort de
  grave, champ diffus ou plate pour les connaisseurs) ;
- un **profil déjà calculé** (ParametricEQ.txt d'AutoEq, Equalizer APO) enregistré tel quel ;
- une **calibration de micro** (voir plus bas).
Choisissez l'appareil, le nom du profil, puis **Enregistrer le profil**. L'écoute en direct est possible quand
l'appareil choisi est celui qui joue la musique. Une mesure d'écouteurs n'a pas de mesure de vérification.

## 7. Calibration du micro
Dans **Réglages**, importez le fichier de calibration d'un micro de mesure (type UMIK) : la correction peut alors
couvrir 20 Hz–20 kHz. *Retirer la calibration* revient au micro du téléphone.

## 8. Exporter vers Equalizer APO
Dans l'écran du profil (ou du résultat), **Exporter (Equalizer APO)** / **Copier le profil Equalizer APO** donne
un texte utilisable sur un ordinateur avec Equalizer APO.

## 9. Dépannage
- **La correction ne s'entend pas** : vérifiez *Correction active* et que l'appareil est activé dans *Mes
  appareils*. L'effet est global mais certaines applications ou certains téléphones le contournent : essayez
  une autre application de lecture.
- **« Son trop faible / trop fort »** : ajustez le volume de l'enceinte et refaites le contrôle du niveau.
- **Points refusés** : bruit ambiant ou mouvement ; faites le silence, rapprochez le téléphone, refaites.
- **Appareil Bluetooth non reconnu** : accordez l'autorisation Bluetooth (Réglages Android > Applications).
- **Clic au changement d'appareil Bluetooth** : normal, limite connue.
- **Le profil ne se recharge pas au démarrage** : ouvrez l'app une fois ; évitez les « optimisations de
  batterie » qui bloquent les applications en arrière-plan.
- **Mesure instable / fausse** : lancez l'écran de contrôle du niveau ; certains téléphones compressent le
  micro (limiteur), l'app le signale.
