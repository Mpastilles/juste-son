# Sprint 7 · V1 publiable

**Statut : lancé par Mathias le 19/12/2026 (« passe au sprint 7 »).**

## Objectif
Une version signée, testée et prête pour F-Droid (US-18).

## Contenu
- Version publiée allégée : aucun enregistrement brut conservé (D29), pas de « Tests techniques » (D32).
- Nettoyage : doublons de code relevés aux sprints 3 et 5.
- Signature : clé générée et gardée par Mathias hors du dépôt (D34) ; le build lit ses paramètres
  dans un fichier hors du dépôt.
- Construction reproductible (pas d'horodatage ni de métadonnées de dépendances dans l'APK).
- Dossier F-Droid : métadonnées fastlane fr/en (titre, résumé, description, captures, journal des
  modifications), licence, catégories.
- README, notice d'utilisation, guide et fiche de retour pour les testeurs.
- Captures d'écran sur le téléphone de Mathias.
- **Son visé modifiable sur un profil** (D35, demande de Mathias) ; « Catégorie » devient « Type
  d’appareil ».

## Validation
- Au moins 3 testeurs sur des téléphones de marques différentes (trouvés par Mathias).
- Aucun traceur (analyse Exodus Privacy), aucune permission Internet, aucune dépendance non libre.
- Le dépôt devient public à la fin du sprint, par Mathias, après relecture (D33).
