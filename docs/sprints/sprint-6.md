# Sprint 6 · Charte graphique

**Statut : lancé par Mathias le 19/12/2026 (« passe au sprint 6 »).**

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
