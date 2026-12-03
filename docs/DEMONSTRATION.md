# Guide de démonstration

## Préparation

Depuis la racine, lancer `.\scripts\build.ps1`, puis `.\scripts\start-demo.ps1`. Pour projeter les journaux, lancer séparément le courtier et le serveur au premier plan. Préparer trois terminaux supplémentaires pour RMI, le serveur CORBA et le client CORBA. Utiliser la base de démonstration et les identifiants du README. Sur un PC déjà utilisé pour une réservation, choisir une nouvelle séance ou restaurer les données de démonstration avec le script de sauvegarde.

## Déroulé

1. Présenter le problème. Deux personnes aperçoivent la même place disponible en même temps.
2. Montrer le démarrage du serveur, sa connexion à H2 et les ports des services.
3. Ouvrir les deux clients JavaFX dans des processus distincts.
4. Ouvrir le poste d’administration et afficher le tableau de bord.
5. Connecter `demo1` et `demo2`. Montrer au besoin l’inscription d’un nouvel utilisateur.
6. Ouvrir un même film puis sélectionner la même séance dans les deux clients. Comparer le cinéma, la salle, la date et l’heure.
7. Sélectionner C5 sur les deux plans avant de cliquer sur **Hold selected seats**.
8. Déclencher les deux demandes aussi rapprochées que possible. Montrer le hold obtenu, le compteur et l’échec de la tentative concurrente si les deux requêtes atteignent le serveur. Si le second écran reçoit l’événement avant le clic, montrer que le siège devient indisponible en direct.
9. Pour une course reproductible, lancer le test ciblé ci-dessous. Sa barrière libère les deux tâches ensemble. Examiner la revendication unique en H2 et l’événement reçu.
10. Montrer la couleur du siège dans l’autre client après mise à jour JMS. Comparer l’événement de disponibilité et celui de confirmation dans les journaux du serveur.
11. Payer en mode simulé, ouvrir le billet et relever l’identifiant opaque. Saisir cet identifiant dans **Verify ticket**. Refaire le contrôle et observer le refus de réutilisation.
12. Rafraîchir le tableau de bord et ouvrir **Analytics**. Afficher les statistiques et les compteurs dans **Server monitor**.
13. Publier une annonce depuis **Management → Announcements**. Montrer la réception immédiate et la liste dans **Notifications**.
14. Exécuter `.\scripts\start-rmi-demo.ps1` et expliquer la résolution JNDI avant l’appel distant.
15. Lancer `.\scripts\start-corba-server.ps1` puis `.\scripts\start-corba-client.ps1`. Identifier l’IDL, le stub généré, l’ORB, l’annuaire et le servant.
16. Présenter le diagramme de séquence de la course C5 et les résultats des tests.
17. Conclure sur la centralisation de l’état, l’atomicité et le rôle distinct de chaque protocole.

```powershell
.\scripts\maven.ps1 -B -pl cinebook-server -am '-Dtest=CinemaIntegrationTest#concurrentC5HasExactlyOneWinnerAndAnEvent' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

Pour montrer l’expiration plus rapidement, lancer le serveur de démonstration avec `-HoldMillis 10000`, effectuer un hold et attendre dix secondes. Pour observer la reprise JMS, conserver le serveur en cours, fermer le courtier, confirmer un paiement puis relancer le courtier.
