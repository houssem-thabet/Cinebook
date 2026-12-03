package com.cinebook.server;

import org.apache.activemq.broker.BrokerService;

public final class BrokerMain {
    static BrokerService start(String endpoint) throws Exception {
        var broker = new BrokerService();
        broker.setBrokerName("cinebook");
        broker.setUseJmx(false);
        broker.setPersistent(false);
        broker.getSystemUsage().getTempUsage().setLimit(64L*1024*1024);
        broker.addConnector(endpoint);
        try {
            broker.start();
            broker.waitUntilStarted();
            return broker;
        } catch (Exception e) {
            broker.stop();
            throw e;
        }
    }

    public static void main(String[] args) throws Exception {
        String endpoint = System.getProperty("cinebook.broker", "tcp://127.0.0.1:61616");
        BrokerService broker = start(endpoint);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try { broker.stop(); } catch (Exception ignored) {}
        }));
        System.out.println("CineBook ActiveMQ broker ready at " + endpoint);
        broker.waitUntilStopped();
    }
}
