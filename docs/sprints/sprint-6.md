# Sprint 6 · Charte graphique

**Statut : terminé, validé par Mathias le 19/12/2026.**

## Objectif
Donner à l'app son allure finale avant la publication (D27, D31).

## Contenu
- Palette « studio sobre », accent bleu-vert / turquoise, thèmes clair et sombre suivant le
  téléphone ; contrastes WCAG AA (4,5:1 pour le texte).
- Typographie : police système (Roboto), échelle de tailles cohérente (titre, sous-titre, corps,
  légende), chiffres tabulaires pour les valeurs en dB et Hz.
- Composants communs dans `ui/` : boutons principal / secondaire, cartes, en-têtes de section,
  listes, puces d'état, marges et espacements uniformes (grille de 8 dp).
- Courbes : couleurs harmonisées avec la palette, lisibles en clair et en sombre, daltonisme pris
  en compte (avant / après distinguables autrement que par la couleur).
- Icône adaptative vectorielle (membrane d'enceinte de studio + courbe), version monochrome
  (Android 13+), et icône de notification.
- Mise en page de tous les écrans.
- Captures d'écran pour F-Droid (téléphone de Mathias, clair et sombre).
- **Rotation de l’écran** (demande de Mathias) : plus de verrouillage en portrait ; une rotation ne
  recrée pas l’écran et n’interrompt jamais une mesure ; graphiques et schémas se redessinent ;
  écrans utilisables en paysage.

## Validation
Mathias valide l'allure de chaque écran sur son téléphone, en clair et en sombre.

## Tests sur le téléphone (19/12/2026)
- Thème sombre (captures) et thème clair (Mathias) : tous les écrans cohérents et lisibles.
- Rotation : paysage, et retournement à 180° (micro en haut) demandé par Mathias en cours de
  sprint ; une rotation pendant un point de mesure ne l'interrompt pas.
- Ajouts demandés en cours de sprint : courbe d'égalisation du profil actif dans « Mes appareils »
  et de chaque profil sur la fiche de l'appareil ; icône redessinée en enceinte de studio complète.
- Graphique : échelle plafonnée à −30 / +20 dB (le grave sous la coupure écrasait la zone utile).

## Revue (19/12/2026)

### Livré
- Palette studio sobre, accent turquoise, clair/sombre suivant le téléphone, contrastes WCAG AA.
- Composants communs (`ui/Ui.kt`) : boutons, cartes, puces, encadrés, insets bord à bord.
- Courbes distinguables sans la couleur (tirets, plein, pointillé, tiret-point).
- Icône adaptative et monochrome, icône de notification.
- Rotation dans les 4 sens (`fullUser`) sans recréer l'écran.
- 164 tests verts. APK release ≈ 390 Ko, sans permission Internet.

### Points ouverts
- Passage clair/sombre pendant une mesure : le point en cours est interrompu (à refaire).
- Captures F-Droid : reportées au sprint 7 (avec la version publiée).
