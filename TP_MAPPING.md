# Correspondance avec les travaux pratiques

Les TP sont identifiés à partir du cahier de projet. Aucun PDF TP n’était présent dans le répertoire initial.

| TP | Concept et usage | Code et réglages | Démonstration et résultat |
| --- | --- | --- | --- |
| 1 | Connexion TCP, requête-réponse persistante, délais et reconnexion. | `common.TcpClient`, `server.CinemaServer`, TCP 5000. | Lancer le serveur et les clients. Le test de reconnexion TCP réutilise une session après fermeture du socket. |
| 2 | Échange d’objets Java sérialisables, trames bornées et filtrage des classes. | `common.Protocol.Request`, `Response`, `Operation`, `ObjectInputFilter`. | Connexion, catalogue, réservation et paiement passent par les objets. Le test transmet en plus une classe hors protocole et observe la fermeture de la connexion. |
| 3 | Gestionnaires multiples et ressource critique, la place d’une séance. | `server.CinemaServer`, `CinemaService`, `Bookings`, clé primaire de `claims`. | Deux sockets indépendants et une barrière lancent la course C5. Quatre répétitions, un succès et un conflit par répétition. La base et les événements JMS sont vérifiés. |
| 4 | Datagrammes asynchrones et diffusion d’annonces. | `server.AnnouncementHub`, `desktop.LiveNotifications`, UDP 5001. | Publier depuis l’administration après connexion du client. Le test d’intégration valide le texte et le port source du datagramme. L’interface peut retrouver l’annonce dans l’historique TCP. |
| 5 | Invocation distante et découverte par annuaire. | `common.CinemaRemote`, `server.RemoteDirectory`, `RmiDemo`, registre 1099. | Lancer `start-rmi-demo.ps1`. Le test utilise JNDI, appelle le catalogue, obtient un devis et vérifie les statistiques avec et sans rôle administrateur. |
| 6 | Interface IDL, stub, POA, IIOP et annuaire COS. | `cinebook-corba/src/main/idl/CinemaPricing.idl`, `PricingServer`, `PricingClient`, `Pricing`, JDK 8 et port 900. | Compilation avec `idlj -fall`, lancement du serveur, puis invocation distante. Test exécuté sur le port 19090. Résultat 37.800 TND, puis exception IDL pour une quantité nulle. |
| 7 | Producteur, topic, queue et listeners JMS avec ActiveMQ. | `server.BrokerMain`, `EventPublisher`, `desktop.LiveNotifications`, TCP 61616, tables `outbox` et `claims`. | La suite reçoit l’événement de hold puis de confirmation pour C5. La queue journalise un audit. Les événements d’une réservation validée avec courtier indisponible sont remis après démarrage et après redémarrage du courtier sans arrêter le serveur. |

Les packages complets utilisent le préfixe `com.cinebook`. Les démonstrations locales et les ports personnalisables sont détaillés dans le [README](README.md).
