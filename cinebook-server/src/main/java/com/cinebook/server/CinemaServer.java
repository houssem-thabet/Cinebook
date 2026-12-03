package com.cinebook.server;

import java.io.*;
import java.net.*;
import java.sql.SQLException;
import java.util.Set;
import java.util.concurrent.*;
import org.slf4j.LoggerFactory;
import static com.cinebook.common.Protocol.*;

public final class CinemaServer implements AutoCloseable {
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(CinemaServer.class);
    private final ServerSocket server;
    private final CinemaService service;
    private final ExecutorService workers = new ThreadPoolExecutor(0,64,30,TimeUnit.SECONDS,new SynchronousQueue<>());
    private final ScheduledExecutorService timers = Executors.newScheduledThreadPool(2);
    private final Set<Socket> clients = ConcurrentHashMap.newKeySet();
    private final EventPublisher publisher;
    private final Database database;
    private AnnouncementHub udp;
    private RemoteDirectory rmi;
    private Thread acceptor;

    CinemaServer(String bind, int tcp, int udpPort, int rmiPort, String advertised, String jdbc,
                 long holdMillis, String broker, boolean demo) throws Exception {
        InetAddress address = InetAddress.getByName(bind);
        database = new Database(jdbc);
        try { service = new CinemaService(database,holdMillis,demo); }
        catch (Exception e) {
            database.close();
            throw e;
        }
        publisher = new EventPublisher(database,broker);
        server = new ServerSocket();
        try {
            server.bind(new InetSocketAddress(address,tcp));
            udp = new AnnouncementHub(address,udpPort);
            service.udp = udp;
            if (rmiPort > 0) rmi = new RemoteDirectory(address,advertised,rmiPort,service);
        } catch (Exception e) {
            close();
            throw e;
        }
        service.monitor = () -> new String[][]{
            {"Bind address",bind},{"TCP port",Integer.toString(port())},{"UDP port",Integer.toString(udpPort())},
            {"RMI registry",rmi == null ? "Disabled" : "Port "+rmi.port()},
            {"CORBA","Separate JDK 8 demonstration"},{"ActiveMQ",publisher.status()},{"Connected clients",Integer.toString(clients.size())},
            {"Client addresses",clients.stream().map(socket -> socket.getInetAddress().getHostAddress()).distinct().sorted()
                .collect(java.util.stream.Collectors.joining(", "))},
            {"Active workers",Integer.toString(((ThreadPoolExecutor)workers).getActiveCount())}
        };
        timers.scheduleWithFixedDelay(() -> {
            try { service.expire(); }
            catch (SQLException e) { LOG.warn("Hold expiration failed, SQL state {}",e.getSQLState()); }
        },1,1,TimeUnit.SECONDS);
        timers.scheduleWithFixedDelay(publisher::pump,0,400,TimeUnit.MILLISECONDS);
        acceptor = Thread.ofPlatform().name("cinebook-tcp").start(this::accept);
        service.activity("Server listening on "+bind+":"+port()+" · UDP "+udpPort());
        LOG.info("CineBook listening on {}:{} (UDP {})",bind,port(),udpPort());
    }

    int port() { return server.getLocalPort(); }
    int udpPort() { return udp.port(); }

    private void accept() {
        while (!server.isClosed()) {
            try {
                Socket client = server.accept();
                clients.add(client);
                service.connections.incrementAndGet();
                try { workers.execute(() -> handle(client)); }
                catch (RejectedExecutionException e) { disconnect(client); }
            } catch (IOException e) {
                if (!server.isClosed()) LOG.warn("TCP accept failed: {}",e.getClass().getSimpleName());
            }
        }
    }

    private void handle(Socket client) {
        try {
            client.setSoTimeout(120_000);
            var input = new DataInputStream(new BufferedInputStream(client.getInputStream()));
            var output = new DataOutputStream(new BufferedOutputStream(client.getOutputStream()));
            while (!client.isClosed()) {
                Request request = read(input,Request.class);
                write(output,service.handle(request,client.getInetAddress()));
            }
        } catch (EOFException | SocketTimeoutException ignored) {
            // Normal disconnect or inactivity.
        } catch (IOException e) {
            LOG.debug("TCP connection closed: {}",e.getClass().getSimpleName());
        } finally { disconnect(client); }
    }

    private void disconnect(Socket socket) {
        clients.remove(socket);
        try { socket.close(); } catch (IOException ignored) {}
    }

    @Override public void close() {
        try { server.close(); } catch (IOException ignored) {}
        if (acceptor != null) {
            try { acceptor.join(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        clients.forEach(this::disconnect);
        workers.shutdownNow();
        timers.shutdownNow();
        if (udp != null) udp.close();
        if (rmi != null) rmi.close();
        publisher.close();
        database.close();
    }

    public static void main(String[] args) throws Exception {
        String bind = System.getProperty("cinebook.bind","127.0.0.1");
        var instance = new CinemaServer(bind,Integer.getInteger("cinebook.tcp",5000),
            Integer.getInteger("cinebook.udp",5001),Integer.getInteger("cinebook.rmi",1099),
            System.getProperty("cinebook.advertise",bind),
            System.getProperty("cinebook.jdbc","jdbc:h2:./data/cinebook"),
            Long.getLong("cinebook.holdMillis",300_000),
            System.getProperty("cinebook.broker","tcp://127.0.0.1:61616"),
            Boolean.parseBoolean(System.getProperty("cinebook.demo","true")));
        Runtime.getRuntime().addShutdownHook(new Thread(instance::close));
        instance.acceptor.join();
    }
}
