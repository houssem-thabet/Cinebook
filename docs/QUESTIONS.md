# Questions de soutenance

**Pourquoi une architecture client/serveur ?**

Les clients présentent les données et envoient des demandes. Le serveur applique les règles communes et possède seul la connexion à la base de données. Deux postes voient donc le même état de réservation.

**Quelle est la différence entre TCP et UDP ?**

TCP transporte un flux ordonné sur une connexion. CineBook utilise des trames pour délimiter les objets. UDP transmet des datagrammes indépendants et convient ici aux annonces dont la réception immédiate peut être manquée.

**Pourquoi utiliser Serializable ?**

Il représente directement un objet de requête et un objet de réponse en Java. CineBook encadre la taille des trames et filtre les classes lors de la lecture.

**Comment fonctionne le serveur multithread ?**

Le thread d’acceptation reçoit les sockets. Un exécuteur traite chaque connexion. Les écritures métier sont sérialisées et les consultations peuvent se dérouler pendant le traitement d’autres clients.

**Qu’est-ce qu’une ressource critique ?**

Elle est partagée et doit respecter un invariant malgré les accès simultanés. Dans CineBook, il s’agit d’un siège précis pour une séance précise.

**Comment empêchez-vous la double réservation ?**

Une transaction attribue les places et la clé primaire de la table des revendications ne permet qu’un propriétaire pour une paire séance et siège. Un verrou Java ordonne les écritures métier. Les clients reçoivent ensuite le résultat.

**Pourquoi un verrou et une transaction ?**

Le verrou protège la suite de décisions en mémoire et en base au sein de la JVM. La transaction regroupe les écritures persistantes, et la contrainte de base défend l’invariant indépendamment du code de l’écran.

**Quelle est la différence entre RMI et CORBA ?**

RMI expose des interfaces distantes Java. CORBA décrit un contrat en IDL pouvant être traduit en bindings pour plusieurs langages, puis utilise un ORB pour les appels. La démonstration CineBook utilise deux JVM Java 8 pour l’exercice CORBA.

**Quel est le rôle de JNDI ?**

Le client résout un nom logique dans un annuaire. Le fournisseur JNDI RMI retourne le stub associé au nom CineBook.

**Quelle est la différence entre synchrone et asynchrone ?**

Un appel synchrone attend une réponse pour continuer. L’appel TCP de confirmation suit ce modèle. Un événement JMS ou un datagramme peut être traité plus tard par un autre thread.

**Quel est le rôle du broker ActiveMQ ?**

Il reçoit les messages des producteurs, les route et les remet aux consommateurs. La boîte d’envoi H2 conserve les événements dont la publication doit être reprise.

**Quelle est la différence entre une queue et un topic ?**

Une queue répartit ses messages entre ses consommateurs. Le topic notifie chacun de ses abonnés actifs. CineBook utilise la queue pour l’audit et le topic pour les mises à jour de disponibilité.

**Que se passe-t-il si le serveur devient indisponible ?**

Les appels ont un délai maximum. Le client indique l’erreur et recrée la connexion à la prochaine demande. Au redémarrage du serveur, il faut se reconnecter pour obtenir une nouvelle session. L’état des réservations reste dans H2.

**Que se passe-t-il si deux clients réservent la même place ?**

Le premier hold valide inscrit la revendication. Le second obtient un conflit si sa demande arrive après. Si sa grille a déjà été actualisée, la place devient indisponible avant la demande.

**Comment sécurisez-vous les opérations administrateur ?**

Le serveur associe un jeton limité dans le temps à un compte actif, récupère son rôle puis vérifie le rôle pour chaque opération réservée. Les mots de passe sont stockés sous forme de dérivés PBKDF2 avec un sel différent par compte.

**Pourquoi un paiement confirmé peut-il être rejoué ?**

Un délai réseau peut cacher une transaction déjà commitée. Le serveur relit le paiement unique lié à la réservation et renvoie le même résultat.
