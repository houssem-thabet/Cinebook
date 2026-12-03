# Diagrammes CineBook

Les blocs Mermaid ci-dessous constituent les sources. Ils sont rendus par les lecteurs Markdown compatibles Mermaid.

## 1. Cas d’utilisation

```mermaid
flowchart LR
  Client([Client]) --> Catalogue(Consulter les films et les séances)
  Client --> Compte(Gérer son compte)
  Client --> Réserver(Réserver et payer)
  Client --> Annuler(Annuler une réservation)
  Client --> Billet(Consulter ses billets)
  Admin([Administrateur]) --> CatalogueAdmin(Gérer le catalogue et les séances)
  Admin --> Salles(Configurer les salles et les sièges)
  Admin --> Comptes(Activer ou suspendre un compte)
  Admin --> Contrôle(Contrôler les billets)
  Admin --> Annonce(Publier une annonce)
  Admin --> Supervision(Consulter les statistiques et le serveur)
```

## 2. Classes principales

```mermaid
classDiagram
  DesktopApp <|-- CustomerApp
  DesktopApp <|-- AdminApp
  DesktopApp --> TcpClient
  TcpClient --> Request
  TcpClient --> Response
  CinemaServer --> CinemaService
  CinemaServer --> EventPublisher
  CinemaServer --> RemoteDirectory
  CinemaServer --> AnnouncementHub
  CinemaService --> Database
  CinemaService --> Bookings
  CinemaService --> Catalog
  Bookings --> Pricing
  RemoteDirectory --> CinemaRemote
  RemoteDirectory --> CinemaService
  PricingServer --> Pricing
```

## 3. Entités et relations

```mermaid
erDiagram
  USERS ||--o{ RESERVATIONS : possede
  CINEMAS ||--o{ ROOMS : contient
  ROOMS ||--o{ SEATS : configure
  MOVIES ||--o{ SCREENINGS : programme
  ROOMS ||--o{ SCREENINGS : accueille
  SCREENINGS ||--o{ RESERVATIONS : concerne
  SCREENINGS ||--o{ CLAIMS : limite
  RESERVATIONS ||--|{ RESERVATION_SEATS : detaille
  RESERVATION_SEATS ||--o| CLAIMS : occupe
  RESERVATION_SEATS ||--o| TICKETS : genere
  RESERVATIONS ||--o| PAYMENTS : paie
```

Les tables indépendantes `announcements`, `outbox` et `demo_seed` stockent respectivement l’historique UDP, les événements JMS en attente et le marqueur de données fictives.

## 4. Composants

```mermaid
flowchart LR
  Common[Protocol, contrats et tarifs]
  Desktop[Deux lanceurs JavaFX] --> Common
  Core[Serveur et services métier] --> Common
  Core --> H2[(Base H2)]
  Core --> JMS[Producteur et listener audit]
  Desktop --> Listener[Listener du topic]
  JMS --> Broker[ActiveMQ]
  Broker --> Listener
  Legacy[CORBA Java 8] --> Pricing[Source de Pricing.java]
  Common --> Pricing
```

## 5. Déploiement

```mermaid
flowchart LR
  subgraph PosteA[Poste client A]
    A[JVM CustomerMain]
  end
  subgraph PosteB[Poste client B]
    B[JVM CustomerMain]
  end
  subgraph PosteServeur[Poste serveur]
    ADM[JVM AdminMain]
    TCP[JVM CinemaServer]
    H2[(Fichier H2 local)]
    MQ[JVM BrokerMain]
    CORBA[JVM PricingServer · boucle locale]
    CLI[JVM PricingClient]
  end
  A -->|TCP 5000| TCP
  B -->|TCP 5000| TCP
  ADM -->|TCP 5000| TCP
  TCP --> H2
  A -->|JMS| MQ
  B -->|JMS| MQ
  TCP -->|JMS| MQ
  CLI -->|IIOP| CORBA
```

## 6. Architecture client/serveur

```mermaid
flowchart LR
  Client[Client JavaFX] <-->|Requêtes et réponses TCP| Server[Serveur central]
  Admin[Administration JavaFX] <-->|Requêtes et réponses TCP| Server
  RMI[Client de démonstration RMI] -->|Invocation| Server
  Server -->|JDBC| H2[(H2)]
  Server -.->|Annonces UDP| Client
  Server -->|Événements JMS| Broker[ActiveMQ]
  Broker -.->|Topic JMS| Client
```

## 7. Échange d’objets TCP

```mermaid
sequenceDiagram
  participant C as TcpClient
  participant H as Gestionnaire TCP
  participant S as CinemaService
  C->>H: Longueur + Request sérialisée
  H->>H: Filtrer la classe, la taille et les références
  H->>S: Valider et traiter la commande
  S-->>H: Response corrélée
  H-->>C: Longueur + Response sérialisée
  C->>C: Vérifier l’identifiant de la réponse
```

## 8. Authentification

```mermaid
sequenceDiagram
  participant C as Client
  participant S as CinemaService
  participant D as H2
  C->>S: LOGIN utilisateur, mot de passe
  S->>D: Charger le dérivé PBKDF2 et le statut
  D-->>S: Dérivé, rôle, compte actif
  S->>S: Comparer le dérivé et créer la session
  S-->>C: Jeton, rôle
  C->>S: Commande authentifiée + jeton
  S->>D: Relire le rôle du compte actif
```

## 9. Réservation et paiement

```mermaid
sequenceDiagram
  participant C as Client
  participant S as Service
  participant D as H2
  participant J as Publication JMS
  C->>S: HOLD séance, sièges, UUID
  S->>D: Créer le dossier et toutes les revendications
  D-->>S: COMMIT et événement outbox
  S-->>C: Référence, total, expiration
  C->>S: PAY référence, méthode, résultat simulé
  S->>D: Valider le hold, payer et générer les billets
  D-->>S: COMMIT et événement outbox
  S-->>C: Paiement unique
  J->>D: Lire les événements
  J-->>C: Notification de disponibilité via ActiveMQ
```

## 10. Course sur C5

```mermaid
sequenceDiagram
  participant A as Client A
  participant B as Client B
  participant S as Serveur
  participant D as H2
  par Départ synchronisé
    A->>S: HOLD séance 1, C5
  and
    B->>S: HOLD séance 1, C5
  end
  S->>D: Transaction du gagnant et revendication unique
  D-->>S: COMMIT
  S-->>A: Hold accepté
  S->>D: Vérifier la disponibilité de C5
  D-->>S: C5 détenu
  S-->>B: SEAT_CONFLICT
```

A et B peuvent échanger les rôles de gagnant et de perdant.

## 11. RMI et JNDI

```mermaid
sequenceDiagram
  participant C as RmiDemo
  participant R as Annuaire JNDI et registre RMI
  participant S as CineBook distant
  participant M as CinemaService
  C->>R: lookup CineBook
  R-->>C: Stub CinemaRemote
  C->>S: catalog()
  S->>M: Opération MOVIES
  M-->>S: Films H2
  S-->>C: Réponse de catalogue
```

## 12. Diffusion UDP

```mermaid
sequenceDiagram
  participant A as Admin
  participant S as Serveur
  participant U as Thread UDP du client
  U->>S: Port d’écoute enregistré par TCP
  A->>S: ANNOUNCE via TCP
  S->>S: Autorisation et enregistrement H2
  S-->>U: DatagramPacket d’annonce
  U->>U: Affichage via Platform.runLater
```

## 13. Messagerie JMS

```mermaid
flowchart LR
  Transaction[Transaction réservation] --> Outbox[(Outbox H2)]
  Outbox --> Producer[EventPublisher]
  Producer --> Topic[cinebook.availability]
  Producer --> Queue[cinebook.audit]
  Topic --> ClientA[Listener client A]
  Topic --> ClientB[Listener client B]
  Queue --> Audit[Listener audit serveur]
  ClientA -->|Actualiser par TCP| API[Service de disponibilité]
  ClientB -->|Actualiser par TCP| API
```

## 14. CORBA

```mermaid
flowchart LR
  IDL[CinemaPricing.idl] --> IDLJ[idlj -fall]
  IDLJ --> Stub[Stub client]
  IDLJ --> POA[POA généré]
  Client[PricingClient] -->|Résolution CinemaPricing| Names[Annuaire COS]
  Client --> Stub
  Stub -->|IIOP| ORB[ORB JDK 8]
  ORB --> POA
  POA --> Servant[Servant de tarification]
  Servant --> Pricing[Tarifs communs]
```
