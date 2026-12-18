# Définition de « terminé »

## Une story est terminée quand

1. **Critères d'acceptation** : tous ceux de la story ([backlog.md](backlog.md)) sont remplis.
2. **Tests automatiques** : le code de calcul a des tests unitaires ; la CI est verte sur la PR.
3. **Essai sur téléphone** : toute story visible dans l'app a été essayée sur un vrai téléphone
   Android (celui de Mathias au minimum), avec le résultat noté dans la PR. Les stories de pur
   calcul (module `dsp`) en sont dispensées.
4. **Légèreté** : l'APK de version finale reste sous la cible fixée (D20), vérifié par la CI.
5. **Sans traceur** : aucune nouvelle dépendance non validée par Mathias. Toute dépendance ajoutée
   est vérifiée (licence compatible GPL, aucun SDK d'analyse, de publicité, de crash reporting
   ou de Google Play Services). L'app ne demande pas la permission `INTERNET`, sauf décision
   contraire notée au journal.
6. **Journal à jour** : chaque décision prise pendant la story est dans [decisions.md](decisions.md).
7. **Revue** : la PR explique le quoi et le pourquoi, et Mathias l'a acceptée.

## Un sprint est terminé quand

- Toutes ses stories sont terminées, ou celles qui ne le sont pas sont renvoyées au backlog avec
  l'accord de Mathias.
- La revue du sprint est écrite dans `sprints/sprint-N.md` et Mathias a validé le livrable.
