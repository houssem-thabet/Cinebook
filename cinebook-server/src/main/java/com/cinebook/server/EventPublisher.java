package com.cinebook.server;

import jakarta.jms.*;
import java.sql.SQLException;
import org.apache.activemq.ActiveMQConnectionFactory;
import org.slf4j.LoggerFactory;
import static com.cinebook.server.Database.*;

final class EventPublisher implements AutoCloseable {
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(EventPublisher.class);
    private final Database database;
    private final ActiveMQConnectionFactory factory;
    private volatile JMSContext context;
    private volatile boolean reconnect;
    private JMSConsumer audit;
    private volatile String status = "Waiting for broker";

    EventPublisher(Database database, String endpoint) {
        this.database = database;
        factory = new ActiveMQConnectionFactory(endpoint + (endpoint.contains("?") ? "&" : "?") + "connectionTimeout=2000");
        factory.setSendTimeout(2000);
        factory.setCloseTimeout(1000);
        factory.setWarnAboutUnstartedConnectionTimeout(-1);
    }

    String status() { return status; }

    synchronized void pump() {
        if (reconnect) {
            reconnect=false;
            close();
        }
        try {
            if (context == null) {
                context = factory.createContext();
                JMSContext active=context;
                active.setExceptionListener(error -> {
                    if (context==active) {
                        status="Unavailable";
                        reconnect=true;
                    }
                });
                audit = context.createConsumer(context.createQueue("cinebook.audit"));
                audit.setMessageListener(message -> {
                    if (message instanceof TextMessage text) {
                        try { LOG.info("Event audit {}", text.getText()); }
                        catch (JMSException e) { LOG.warn("Could not read audit message"); }
                    }
                });
            }
            try (var c = database.open()) {
                var producer = context.createProducer();
                for (String[] row : rows(c,"SELECT id,event,screening FROM outbox ORDER BY id FETCH FIRST 50 ROWS ONLY")) {
                    String payload = row[0]+"|"+row[1]+"|"+row[2];
                    producer.send(context.createTopic("cinebook.availability"),payload);
                    producer.send(context.createQueue("cinebook.audit"),payload);
                    update(c,"DELETE FROM outbox WHERE id=?",Long.parseLong(row[0]));
                }
            }
            if (!reconnect) status = "Connected";
        } catch (JMSRuntimeException e) {
            if (!status.equals("Unavailable")) LOG.warn("ActiveMQ unavailable; events remain in the database outbox");
            status = "Unavailable";
            close();
        } catch (SQLException e) {
            LOG.warn("Outbox access failed, SQL state {}", e.getSQLState());
        }
    }

    @Override public synchronized void close() {
        if (audit != null) {
            try { audit.close(); } catch (JMSRuntimeException ignored) {}
            audit = null;
        }
        if (context != null) {
            try { context.close(); } catch (JMSRuntimeException ignored) {}
            context = null;
        }
    }
}
