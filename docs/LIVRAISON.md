# Rapport de livraison

Date de vérification locale · 3 décembre 2026

## Projet et exécution

Le projet se trouve dans `C:\Users\Aziz\Desktop\cinebook`. La JVM centrale possède la base H2 et arbitre les écritures. Les applications Customer et Administration s’exécutent indépendamment et dialoguent avec le serveur. Le courtier ActiveMQ et le démonstrateur CORBA sont des processus séparés.

| Processus | Classe exécutable | Commande PowerShell |
| --- | --- | --- |
| Serveur central | `com.cinebook.server.CinemaServer` | `.\scripts\start-server.ps1` |
| Client | `com.cinebook.desktop.CustomerMain` | `.\scripts\start-customer.ps1` |
| Administration | `com.cinebook.desktop.AdminMain` | `.\scripts\start-admin.ps1` |
| Courtier | `com.cinebook.server.BrokerMain` | `.\scripts\start-broker.ps1` |
| Client RMI | `com.cinebook.server.RmiDemo` | `.\scripts\start-rmi-demo.ps1` |
| Serveur CORBA et annuaire | `com.cinebook.corba.PricingServer` | `.\scripts\start-corba-server.ps1` |
| Client CORBA | `com.cinebook.corba.PricingClient` | `.\scripts\start-corba-client.ps1` |

Le raccourci `start-demo.ps1` ouvre le courtier, le serveur et les trois interfaces. Exécuter `build.ps1` avant le premier lancement. Les comptes sont indiqués dans le [README](../README.md), avec les réglages LAN et les commandes détaillées.

## Logiciels

Oracle JDK 27+35-2325, Maven 3.9.16 fourni par IntelliJ IDEA 2026.2.3, JavaFX 27.0.1, H2 2.4.240, ActiveMQ Classic 6.3.3 avec Jakarta JMS 3.1.0, ZXing 3.5.3, SLF4J Simple 2.0.17, JUnit Jupiter 5.13.4, Surefire 3.5.4 et Eclipse Temurin JDK 8u512 pour l’IDL. La suite a exécuté ActiveMQ sur Oracle JDK 27. La matrice de support publiée par Apache pour la branche Classic 6.3 s’arrête avant Java 26. [Matrice ActiveMQ Classic](https://activemq.apache.org/components/classic/download/)

## Fonctionnalités et persistance

- Site client JavaFX avec connexion, inscription, profil, films, filtres, salles, séances, plan de sièges et notifications.
- Prix en millimes, holds temporaires, simulation carte/cinéma/portefeuille, annulation, historique, QR et export PNG.
- Administration des films, cinémas, salles, sièges, séances, comptes et réservations. Tableau de bord, analyse de ventes, annonces, validation de l’admission et journal récent de la supervision.
- H2 stocke comptes, films, cinémas, salles, sièges, séances, réservations, places, revendications actives, billets, paiements, annonces et événements en attente. La clé de revendication empêche les doublons. Les sessions sont en mémoire.
- Les 12 scènes de films fictifs ont été générées pour CineBook et sont livrées dans l’[atlas d’illustrations](../cinebook-desktop/src/main/resources/film-artwork.png).

## Résultats observés

| Vérification | Résultat |
| --- | --- |
| Maven `clean verify` | Construction réussie sur Java 27. 15 exécutions JUnit, zéro échec, zéro erreur, zéro test ignoré. |
| TCP et concurrence | Quatre courses sur C5. Une réservation confirmée et un rejet à chaque exécution. Un seul enregistrement actif pour C5 et événements JMS reçus. |
| Transactions et redémarrage | Rollback vérifié suite à violation de la contrainte unique. Réservation confirmée et billets retrouvés après réouverture du fichier H2. |
| UDP et RMI/JNDI | Le test UDP vérifie le contenu et le port source. JNDI résout le service distant et les contrôles de rôle s’appliquent aux appels RMI. |
| JMS | Topic reçu, queue d’audit consommée et reprise après arrêt puis redémarrage du courtier avec le même serveur. |
| CORBA | `idlj -fall` exécuté, serveur et client lancés. Résolution COS Naming et retour de 37.800 TND. Une quantité nulle produit l’exception IDL prévue. |
| Interface | Parcours client réel avec un observateur connecté. Le second plan affiche C5 réservé. Le QR se décode vers l’identifiant affiché. Le tableau de bord et une annonce UDP ont été vérifiés. |

Le [tableau des TP](../TP_MAPPING.md) associe chaque protocole à son scénario. Le [guide de soutenance](DEMONSTRATION.md) donne l’ordre des écrans et la commande de la course C5. Les [captures](../screenshots) documentent les parcours graphiques. Les résultats CLI se reproduisent avec les scripts de vérification. Les journaux locaux de la dernière vérification se trouvent dans `data/verification`.

## Périmètre restant

Le LAN sur deux ordinateurs et les lancements graphiques depuis IntelliJ restent à tester. Les réglages sont fournis dans le README. H2 est le moteur livré. MySQL, chat UDP, export PDF et captures de console restent hors du résultat vérifié. Le transport de démonstration est en clair et le broker est en mémoire.
