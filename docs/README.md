# Documentation du projet

Le projet suit une méthode agile légère : Mathias valide le plan de chaque sprint avant le
début du code, puis valide le livrable à la fin du sprint.

| Document | Contenu |
| --- | --- |
| [methode-de-mesure.md](methode-de-mesure.md) ([English](measurement-method.md)) | La description technique de la mesure et de la correction |
| [notice.md](notice.md) | Le mode d'emploi de l'app |
| [testeurs.md](testeurs.md) | Le guide des testeurs |
| [signature.md](signature.md) | Construction, contrôle et signature des versions publiées |
| [roadmap.md](roadmap.md) | Les sprints jusqu'à la V1 et leur objectif |
| [backlog.md](backlog.md) | Les user stories, avec leurs critères d'acceptation |
| [risques.md](risques.md) | Les risques connus et comment on les traite |
| [definition-de-termine.md](definition-de-termine.md) | Ce qu'il faut pour qu'une story ou un sprint soit « terminé » |
| [decisions.md](decisions.md) | Le journal des décisions |
| [outils-de-construction.md](outils-de-construction.md) | Vérification des outils téléchargés pendant la construction, marche à suivre pour les mettre à jour |
| [sprints/](sprints/) | Plan et revue de chaque sprint |

## Cycle d'un sprint

1. **Plan** : l'agent propose l'objectif, les stories retenues, le livrable et la démo prévue
   (`sprints/sprint-N.md`). Mathias valide, modifie ou refuse.
2. **Réalisation** : une PR par story ou par fonctionnalité, avec le quoi et le pourquoi. Toute
   décision qui engage le projet est soumise à Mathias avant d'être appliquée.
3. **Revue** : l'agent présente le livrable, ce qui a été fait, ce qui ne l'a pas été et comment le
   vérifier. Mathias valide le livrable ou demande des corrections.
4. **Rétrospective** : ce qu'on garde, ce qu'on change pour le sprint suivant (quelques lignes).

Rien n'est fusionné dans `main` sans l'accord de Mathias.
