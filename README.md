# CineBook

**Conception et développement d’une application répartie de réservation de billets de cinéma en temps réel**

Faculté des Sciences de Sfax · Département d’informatique et des Communications
Licence Sciences de l’Informatique, LSI 3 · Développement d’applications réparties · 2026–2027

## Présentation et objectifs

Deux clients peuvent sélectionner le même siège avant que l’un d’eux reçoive la confirmation. CineBook centralise les décisions de réservation et synchronise l’affichage des disponibilités entre processus. Le scénario C5 démontre l’exclusion concurrente, la transaction JDBC et la diffusion d’événements. Les films, établissements et horaires sont fictifs.

Le client JavaFX permet l’inscription, la gestion du profil, la recherche de films, le filtrage des séances, la sélection de sièges, le paiement simulé, l’historique et l’annulation. Le poste d’administration dispose de son propre écran de connexion, du catalogue, des salles, des séances, des comptes, des réservations, du contrôle des billets, des statistiques et des annonces. L’interface est en anglais.

## Installation et lancement

Le projet principal utilise Java 27. Exécuter depuis la racine dans PowerShell. Le script Maven choisit la commande trouvée sur le PATH puis cherche le Maven intégré à IntelliJ IDEA. Son cache est dans le projet. Si Maven exige la variable `JAVA_HOME`, lui fournir le chemin du JDK 27 pour le terminal courant. Importer le `pom.xml` racine dans IntelliJ et sélectionner le SDK 27.

```powershell
.\scripts\build.ps1
.\scripts\start-demo.ps1
```

Le lancement groupé ouvre le courtier, le serveur, deux clients et l’administration. Les diagnostics se trouvent dans `data/demo`. Arrêter la démonstration avec `.\scripts\stop-demo.ps1`. Pour observer les journaux directement, lancer ces commandes dans des terminaux différents. Ctrl+C ferme proprement un serveur lancé au premier plan.

```powershell
.\scripts\start-broker.ps1
.\scripts\start-server.ps1
.\scripts\start-customer.ps1
.\scripts\start-customer.ps1
.\scripts\start-admin.ps1
```

| Rôle | Identifiant | Mot de passe de démonstration |
| --- | --- | --- |
| Client 1 | `demo1` | `CineDemo27!` |
| Client 2 | `demo2` | `CineDemo27!` |
| Administration | `admin` | `CineAdmin27!` |

Le fichier H2 se trouve dans `data/cinebook.mv.db`. Les données initiales comprennent douze films, trois cinémas, six salles, des séances sur sept jours et une réservation d’exemple distincte de la course C5. Pour une nouvelle démonstration, arrêter le serveur puis lancer `.\scripts\reset-demo-database.ps1`. Le script renomme le fichier en sauvegarde. Le démarrage suivant régénère les séances.

### Ports et réseau local

| Service | Adresse ou port par défaut | Paramètre |
| --- | --- | --- |
| TCP | 127.0.0.1:5000 | `-Bind`, `-Port` |
| UDP | 127.0.0.1:5001 | `-UdpPort` |
| Registre RMI | 127.0.0.1:1099 | `-RmiPort`, `-Advertise` |
| ActiveMQ | 127.0.0.1:61616 | `-Endpoint`, `-Broker` |
| CORBA | 127.0.0.1:900 | `-Port` dans les scripts CORBA |

Sur un LAN privé, choisir l’adresse IPv4 locale de l’ordinateur serveur. Exemple pour `192.168.1.20`, à adapter à la machine réelle.

```powershell
# Sur l'ordinateur serveur, dans deux terminaux.
.\scripts\start-broker.ps1 -Endpoint 'tcp://192.168.1.20:61616'
.\scripts\start-server.ps1 -Bind 192.168.1.20 -Advertise 192.168.1.20 -Broker 'tcp://192.168.1.20:61616'

# Sur chaque ordinateur client équipé de Java 27 et des artefacts construits.
.\scripts\start-customer.ps1 -Server 192.168.1.20
.\scripts\start-admin.ps1 -Server 192.168.1.20
```

Le poste client doit pouvoir joindre TCP 5000 et 61616. En UDP, le client ouvre un port éphémère et s’y abonne par sa connexion TCP. Pour RMI, le registre et le port du stub doivent être joignables. Le stub utilise un port éphémère. CORBA est limité à la boucle locale. La validation a été réalisée sur une seule machine Windows. Le test sur deux ordinateurs reste à effectuer.

## Architecture et technologies

| Élément | Implémentation |
| --- | --- |
| Langage et build | Oracle JDK 27, Maven 3.9.16 multi-module |
| Interface | JavaFX 27.0.1, CSS, composants JavaFX construits en Java |
| Persistance | H2 2.4.240, JDBC et pool embarqué |
| Messagerie | Apache ActiveMQ Classic 6.3.3, Jakarta Messaging 3.1 |
| Annuaire Java | RMI Registry et JNDI du JDK 27 |
| Service IDL | ORB, COS Naming et `idlj` d’Eclipse Temurin 8u512 |
| Billets et journalisation | ZXing 3.5.3, SLF4J et SLF4J Simple |
| Tests | JUnit Jupiter 5.13.4, Surefire 3.5.4 |

| Dossier | Rôle et points d’entrée |
| --- | --- |
| `cinebook-common` | `Protocol`, `TcpClient`, `CinemaRemote`, règle commune `Pricing` |
| `cinebook-server` | `com.cinebook.server.CinemaServer`, `BrokerMain`, `RmiDemo`, schéma SQL, données et tests réseau |
| `cinebook-desktop` | `com.cinebook.desktop.CustomerMain` et `AdminMain`, deux JVM indépendantes |
| `cinebook-corba` | IDL et classes `PricingServer` et `PricingClient`, compilées séparément en Java 8 |
| `scripts`, `.run` | Lancement Windows, configurations IntelliJ et vérification |
| `docs`, `screenshots` | Diagrammes, guide oral et captures de l’exécution |

### Modèle de données

Les cinémas possèdent des salles. Une salle possède des sièges standards, VIP ou indisponibles. Une séance référence le film, sa salle, sa date, son tarif de base en millimes et son format. Une réservation appartient à un compte et une séance. `reservation_seats` conserve les sièges et leurs prix. `claims` représente l’occupation courante. Le paiement est unique par réservation. Le billet a un identifiant aléatoire et une marque d’utilisation. Les annonces et la boîte d’envoi JMS sont stockées séparément.

### TCP, sérialisation et serveur multithread

`ServerSocket` accepte les connexions persistantes. Un `ExecutorService` borne le nombre de gestionnaires simultanés. Chaque trame TCP contient une longueur puis un objet `Request` ou `Response` sérialisé. La requête porte un UUID, une opération, un jeton et des arguments bornés. Le filtre impose une liste de classes autorisées et des limites de profondeur, de références et de tableaux. Le client associe la réponse à la requête par UUID. Après une erreur réseau, une demande ultérieure recrée la connexion.

### Accès concurrents et cycle de réservation

L’écriture du dossier, des places et des revendications s’effectue dans une transaction. Un verrou Java sérialise les écritures sur le serveur. La clé primaire `(screening_id, seat)` protège les revendications en base. Une réservation de plusieurs places est atomique. Un conflit sur une place empêche l’attribution de l’ensemble demandé.

Un hold passe de `PENDING` à `CONFIRMED`, `FAILED`, `CANCELLED` ou `EXPIRED`. Le serveur contrôle l’horloge et libère les revendications expirées. Une tentative de hold répétée réutilise l’UUID original. Une confirmation répétée renvoie le résultat du paiement déjà inscrit. Après confirmation, seul un billet encore valide peut être marqué utilisé. Les annulations client sont possibles avant le début si aucun billet de la réservation a été utilisé.

### UDP, RMI et CORBA

Les annonces quittent un `DatagramSocket` dès leur validation. Les clients les reçoivent dans un thread dédié. UDP peut perdre, dupliquer ou réordonner des messages. L’interface récupère aussi l’historique des annonces enregistré par le serveur.

`RmiDemo` résout `CineBook` avec JNDI et lit le catalogue via RMI. Un devis de places et les statistiques réutilisent le service central et ses contrôles d’accès.

```powershell
.\scripts\start-rmi-demo.ps1
.\scripts\build-corba.ps1
# Dans deux terminaux après la compilation IDL.
.\scripts\start-corba-server.ps1
.\scripts\start-corba-client.ps1
```

Pour CORBA, définir `CINEBOOK_JDK8` si le JDK 8 existant se trouve hors de `~/.jdks`. Le client découvre `CinemaPricing` via COS Naming. Il demande deux places VIP Premium avec 10 % de promotion et attend **37.800 TND**. Il vérifie aussi le rejet d’une quantité nulle. Le code de tarif par place est partagé avec le serveur Java 27. Les promotions saisies dans la démonstration CORBA concernent les devis de ce service.

### JMS et ActiveMQ

Une écriture dans la boîte d’envoi H2 accompagne la transaction métier. Un producteur envoie l’événement au topic `cinebook.availability` pour l’affichage et à la queue `cinebook.audit` pour le listener serveur. L’événement transporte l’identifiant de l’événement, son type et l’identifiant de séance. Les clients rechargent la grille via TCP quand ils reçoivent un événement pour la séance ouverte. En cas d’interruption, la grille interroge aussi le serveur toutes les cinq secondes. Le serveur reprend les publications restant dans la boîte d’envoi.

## Tests et résultats

Le bilan détaillé figure dans le [rapport de livraison](docs/LIVRAISON.md).

```powershell
.\scripts\test.ps1
.\scripts\verify-desktop.ps1
```

La suite JUnit exerce deux connexions TCP indépendantes à quatre reprises sur C5. Une seule tentative concurrente obtient la place, H2 conserve une revendication et la confirmation produit un événement JMS. Les tests couvrent également la confirmation répétée, les droits d’administration, le refus d’objet inattendu, les sessions, le rejeu, la libération, les tickets, UDP, RMI et JNDI. Le test bureau parcourt les vrais écrans, confirme une réservation et vérifie le tableau de bord à partir du même serveur. Le test CORBA s’exécute séparément avec les scripts de la section précédente.

### Captures de l’exécution

![Accueil client](screenshots/customer-home.png)
![Sélection de siège](screenshots/seat-selection.png)
![Billet numérique](screenshots/digital-ticket.png)
![Tableau de bord](screenshots/admin-dashboard.png)

Les captures [disponibilité sur le second client](screenshots/customer-live-availability.png) et [annonce UDP reçue](screenshots/customer-udp-announcement.png) montrent le scénario inter-processus. Le dossier [screenshots](screenshots) contient aussi la connexion, le catalogue, la fiche film, le paiement, la confirmation, la gestion des films et la surveillance serveur. Les preuves de TP en ligne de commande sont décrites dans [TP_MAPPING.md](TP_MAPPING.md).

## Limites et perspectives

Le déploiement vise une boucle locale ou un LAN privé. Le transport TCP, RMI et JMS de démonstration utilise des connexions en clair. Le courtier de démonstration est en mémoire et sans authentification. L’outbox autorise les doublons en cas de reprise entre publication et suppression. Pour une exploitation plus large, prévoir TLS, authentification du courtier, stockage de messages durable et supervision centralisée. H2 est la base vérifiée. MySQL demeure une migration à réaliser. Le périmètre et les vérifications restantes figurent dans [DEVELOPMENT_PLAN.md](DEVELOPMENT_PLAN.md).

## Présentation

Consulter les [diagrammes](docs/DIAGRAMMES.md), le [guide de démonstration](docs/DEMONSTRATION.md) et les [questions de soutenance](docs/QUESTIONS.md). Le cas C5 montre comment les protocoles coopèrent autour d’une même décision transactionnelle.
