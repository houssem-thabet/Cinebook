# Développement CineBook

## Environnement et décisions

- Répertoire initial sans source Java ni PDF TP. Métadonnées IntelliJ et SDK 27 présents. Git initialisé localement.
- Java et javac 27 vérifiés. Maven 3.9.16 trouvé dans IntelliJ IDEA, avec un dépôt Maven local au projet. L’environnement système et les JDK installés sont conservés.
- Maven construit les modules commun, serveur et bureau. Les deux points d’entrée JavaFX partagent les composants et s’exécutent dans des JVM distinctes. La démonstration CORBA se compile avec le JDK 8 déjà présent.

## Phases vérifiées

| Phases | Réalisation | Vérification |
| --- | --- | --- |
| 1–4 | Maven, protocole, TCP, filtrage des objets, serveur multithread | Maven sur Java 27. Connexions TCP et rejet d’un objet hors protocole. |
| 5–7 | Schéma H2, catalogue et données fictives, comptes, rôles, sessions | Validation serveur, droits, lecture du catalogue et planning anti-chevauchement. |
| 8–10 | Inventaire transactionnel, hold, échéance, paiement et billets | Quatre courses C5, deux réservations multi-sièges disjointes, rollback, reprise en base fichier et QR décodé. |
| 11–14 | RMI/JNDI, UDP, JMS et CORBA | Tests loopback. JVM CORBA séparées, annuaire COS, devis 37.800 TND et rejet d’une quantité invalide. |
| 15–17 | Clients JavaFX, administration, tableaux de bord et supervision | Parcours graphique avec deux clients et un administrateur, captures issues des scènes réelles. |
| 18–20 | Tests, interface, scripts, configurations IntelliJ et dossier académique | Voir le rapport de livraison, les sources Mermaid et les captures. |

## Exécution locale du 5 décembre 2026

- Le build Maven sous JDK 27 a réussi. Les 15 tests serveur ont réussi, dont les courses de réservation entre clients TCP indépendants avec vérification des revendications dans H2.
- Le lanceur groupé a signalé cinq processus actifs. Windows a confirmé les deux fenêtres client et la fenêtre d’administration. Le serveur écoutait sur TCP 5000 et UDP 5001. Le client RMI/JNDI a lu les douze films du catalogue.

## Vérifications restantes et extensions

- Correctif du lanceur groupé sous Windows PowerShell 5.1. Les arguments facultatifs absents sont retirés avant l’appel à `Start-Process`. Le démarrage des cinq processus, la lecture du catalogue par RMI et l’arrêt groupé ont été vérifiés avec cette version.
- Le lanceur réutilise le serveur et le courtier encore actifs et rouvre les fenêtres fermées. Vérification sous Windows PowerShell 5.1 avec les trois interfaces fermées, puis avec les cinq processus actifs. Le second lancement a conservé les cinq PID.

- Faire une démonstration entre deux ordinateurs du même LAN. Les ports de départ sont configurables. Les tests réalisés utilisent des processus sur le même poste.
- Ouvrir et exécuter les configurations `.run` depuis IntelliJ après import Maven. Les scripts PowerShell servent de voie de lancement vérifiée.
- Ajouter les captures de console si elles sont demandées pour la soutenance. Les tests, la preuve CORBA et la démonstration RMI donnent des sorties reproductibles. Les captures fournies concernent les applications JavaFX.
- MySQL éventuel, migration et tests sur un serveur MySQL. H2 est le moteur implémenté et testé.
- Renforcer le transport, l’authentification du broker et la durabilité pour un déploiement hors démonstration. Le chat UDP et l’export PDF restent des extensions.
- La démonstration de reprise se limite à un serveur principal et un courtier sur le réseau local. Le service CORBA conserve sa JVM Java 8 et son interface d’administration en ligne de commande.

Pour reprendre, consulter [AGENTS.md](AGENTS.md), exécuter `scripts/build.ps1` puis `scripts/verify-desktop.ps1` sur un poste graphique. Regénérer le scénario CORBA avec `scripts/verify-corba.ps1`.
