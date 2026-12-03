package com.cinebook.desktop;

import jakarta.jms.*;
import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import org.apache.activemq.ActiveMQConnectionFactory;

final class LiveNotifications implements AutoCloseable {
    private final DatagramSocket datagrams;
    private final Thread udpThread;
    private final Thread jmsThread;

    LiveNotifications(String host, int udpPort, String broker, Consumer<String> onAnnouncement,
                      Consumer<String> onEvent) throws IOException {
        datagrams=new DatagramSocket();
        datagrams.connect(InetAddress.getByName(host),udpPort);
        udpThread=Thread.ofVirtual().start(() -> {
            while (!datagrams.isClosed()) {
                var packet=new DatagramPacket(new byte[1100],1100);
                try {
                    datagrams.receive(packet);
                    onAnnouncement.accept(new String(packet.getData(),0,packet.getLength(),StandardCharsets.UTF_8));
                } catch (IOException e) {
                    if (datagrams.isClosed()) return;
                }
            }
        });
        jmsThread=Thread.ofVirtual().start(() -> {
            var factory=new ActiveMQConnectionFactory(broker+(broker.contains("?")?"&":"?")+"connectionTimeout=2000");
            factory.setCloseTimeout(1000);
            while (!Thread.currentThread().isInterrupted()) {
                var done=new java.util.concurrent.CountDownLatch(1);
                try (JMSContext context=factory.createContext();
                     JMSConsumer consumer=context.createConsumer(context.createTopic("cinebook.availability"))) {
                    context.setExceptionListener(error -> done.countDown());
                    consumer.setMessageListener(message -> {
                        if (message instanceof TextMessage text) {
                            try { onEvent.accept(text.getText()); } catch (JMSException ignored) {}
                        }
                    });
                    done.await();
                } catch (JMSRuntimeException ignored) {
                    // The seat map keeps polling TCP while the broker reconnects.
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                try { Thread.sleep(1500); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
        });
    }

    int udpPort() { return datagrams.getLocalPort(); }

    @Override public void close() {
        datagrams.close();
        udpThread.interrupt();
        jmsThread.interrupt();
    }
}
