package com.cinebook.server;

import com.cinebook.common.TcpClient;
import jakarta.jms.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.*;
import org.apache.activemq.ActiveMQConnectionFactory;
import org.apache.activemq.broker.BrokerService;
import org.junit.jupiter.api.*;
import static com.cinebook.common.Protocol.*;
import static com.cinebook.server.Database.rows;
import static org.junit.jupiter.api.Assertions.*;

class CinemaIntegrationTest {
    private CinemaServer server;
    private BrokerService broker;
    private String db;

    @BeforeEach void start() throws Exception {
        db = "jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1";
    }

    @AfterEach void stop() throws Exception {
        if (server != null) server.close();
        if (broker != null) { broker.stop(); broker.waitUntilStopped(); }
        try (var c = java.sql.DriverManager.getConnection(db,"sa",""); var s = c.createStatement()) {
            s.execute("SHUTDOWN");
        }
    }

    private void server(long holdMillis, int rmi, String endpoint) throws Exception {
        server = new CinemaServer("127.0.0.1",0,0,rmi,"127.0.0.1",db,holdMillis,endpoint,true);
    }

    private String broker() throws Exception {
        broker = BrokerMain.start("tcp://127.0.0.1:0");
        return broker.getTransportConnectors().getFirst().getPublishableConnectString();
    }

    private TcpClient client() { return new TcpClient("127.0.0.1",server.port()); }

    private static Response call(TcpClient client,Operation op,String token,String... args) throws IOException {
        return client.send(Request.create(op,token,args));
    }

    private static String[][] ok(Response response) {
        assertTrue(response.success(),response.code()+" "+response.message());
        return response.rows();
    }

    private static String login(TcpClient client,String name) throws IOException {
        return ok(call(client,Operation.LOGIN,"",name,name.equals("admin")?"CineAdmin27!":"CineDemo27!"))[0][0];
    }

    @RepeatedTest(4) void concurrentC5HasExactlyOneWinnerAndAnEvent() throws Exception {
        String endpoint = broker();
        server(60_000,0,endpoint);
        var factory = new ActiveMQConnectionFactory(endpoint);
        try (JMSContext jms = factory.createContext();
             JMSConsumer listener = jms.createConsumer(jms.createTopic("cinebook.availability"));
             TcpClient a = client(); TcpClient b = client();
             var executor = Executors.newFixedThreadPool(2)) {
            String tokenA = login(a,"demo1");
            String tokenB = login(b,"demo2");
            String show = ok(call(a,Operation.SCREENINGS,tokenA))[0][0];
            CyclicBarrier barrier = new CyclicBarrier(2);
            var first = executor.submit(() -> { barrier.await(5,TimeUnit.SECONDS); return call(a,Operation.HOLD,tokenA,show,"C5"); });
            var second = executor.submit(() -> { barrier.await(5,TimeUnit.SECONDS); return call(b,Operation.HOLD,tokenB,show,"C5"); });
            Response one = first.get(8,TimeUnit.SECONDS);
            Response two = second.get(8,TimeUnit.SECONDS);
            assertNotEquals(one.success(),two.success());
            assertEquals("SEAT_CONFLICT",(one.success()?two:one).code());
            String reservation = (one.success()?one:two).rows()[0][0];
            var winner = one.success()?a:b;
            String owner = one.success()?tokenA:tokenB;
            String payment = ok(call(winner,Operation.PAY,owner,reservation,"CARD","SUCCESS"))[0][1];
            assertEquals(payment,ok(call(winner,Operation.PAY,owner,reservation,"CARD","SUCCESS"))[0][1]);
            try (var c = java.sql.DriverManager.getConnection(db,"sa","")) {
                assertEquals("1",rows(c,"SELECT COUNT(*) FROM claims WHERE screening_id=? AND seat='C5'",show)[0][0]);
                assertEquals("CONFIRMED",rows(c,"SELECT status FROM reservations WHERE id=?",reservation)[0][0]);
                assertEquals("1",rows(c,"SELECT COUNT(*) FROM payments WHERE reservation_id=?",reservation)[0][0]);
            }
            assertTrue(assertInstanceOf(TextMessage.class,listener.receive(5000)).getText().endsWith("|SEAT_AVAILABILITY_CHANGED|"+show));
            assertTrue(assertInstanceOf(TextMessage.class,listener.receive(5000)).getText().endsWith("|RESERVATION_CONFIRMED|"+show));
            assertEquals("RESERVED",seatState(winner,owner,show,"C5"));
        }
    }

    @Test void rollbackExpiryFailedPaymentAndRebooking() throws Exception {
        server(1750,0,"tcp://127.0.0.1:1");
        try (var a=client(); var b=client(); var admin=client()) {
            String owner=login(a,"demo1"), other=login(b,"demo2"), manager=login(admin,"admin");
            String show=ok(call(a,Operation.SCREENINGS,owner))[0][0];
            Request hold=Request.create(Operation.HOLD,owner,show,"C5,C6");
            String ref=ok(a.send(hold))[0][0];
            assertEquals(ref,ok(a.send(hold))[0][0]);
            assertEquals("SEAT_CONFLICT",call(b,Operation.HOLD,other,show,"C4,C5").code());
            assertEquals("AVAILABLE",seatState(b,other,show,"C4"));
            assertEquals("HELD",seatState(b,other,show,"C6"));
            Thread.sleep(1800);
            assertEquals("AVAILABLE",seatState(b,other,show,"C5"));
            assertEquals("EXPIRED",ok(call(a,Operation.RESERVATIONS,owner))[0][1]);
            String failed=ok(call(b,Operation.HOLD,other,show,"C5"))[0][0];
            assertEquals("FAILED",ok(call(b,Operation.PAY,other,failed,"WALLET","FAIL"))[0][0]);
            String confirmed=ok(call(a,Operation.HOLD,owner,show,"C5,C6"))[0][0];
            ok(call(a,Operation.PAY,owner,confirmed,"CINEMA","SUCCESS"));
            String[][] tickets=ok(call(a,Operation.TICKETS,owner,confirmed));
            assertEquals(2,tickets.length);
            ok(call(a,Operation.CANCEL,owner,confirmed));
            assertFalse(call(admin,Operation.VERIFY,manager,tickets[0][0]).success());
            String rebooked=ok(call(b,Operation.HOLD,other,show,"C5"))[0][0];
            ok(call(b,Operation.PAY,other,rebooked,"CARD","SUCCESS"));
            String ticket=ok(call(b,Operation.TICKETS,other,rebooked))[0][0];
            ok(call(admin,Operation.VERIFY,manager,ticket));
            assertFalse(call(admin,Operation.VERIFY,manager,ticket).success());
            assertFalse(call(b,Operation.CANCEL,other,rebooked).success());
        }
    }

    @Test void roleChecksInvalidObjectsRegistrationAndReconnect() throws Exception {
        server(60_000,0,"tcp://127.0.0.1:1");
        try (var client=client()) {
            assertEquals("BAD_CREDENTIALS",call(client,Operation.LOGIN,"","demo1","wrong").code());
            String token=login(client,"demo1");
            assertEquals("FORBIDDEN",call(client,Operation.STATS,token).code());
            ok(call(client,Operation.REGISTER,"","new_user","new@cinebook.invalid","New","User","Password27!","Password27!"));
            client.close();
            String newToken=ok(call(client,Operation.LOGIN,"","new_user","Password27!"))[0][0];
            ok(call(client,Operation.CHANGE_PASSWORD,newToken,"Password27!","Replacement27!"));
            assertEquals("AUTH_REQUIRED",call(client,Operation.PROFILE,newToken).code());
        }
        try (var socket=new Socket("127.0.0.1",server.port())) {
            socket.setSoTimeout(2000);
            write(new DataOutputStream(socket.getOutputStream()),new java.util.Date());
            assertEquals(-1,socket.getInputStream().read());
        }
        try (var client=client()) { assertEquals(12,ok(call(client,Operation.MOVIES,"")).length); }
    }

    @Test void udpAndRmiJndiUseCentralService() throws Exception {
        int port;
        try (var ephemeral=new ServerSocket(0)) { port=ephemeral.getLocalPort(); }
        server(60_000,port,"tcp://127.0.0.1:1");
        try (var customer=client(); var admin=client(); var udp=new DatagramSocket(0)) {
            String token=login(customer,"demo1"), manager=login(admin,"admin");
            var remote=RemoteDirectory.lookup("127.0.0.1",port);
            assertEquals(12,ok(remote.catalog()).length);
            assertEquals("FORBIDDEN",remote.statistics(token).code());
            ok(remote.statistics(manager));
            String show=ok(call(customer,Operation.SCREENINGS,token))[0][0];
            assertEquals("C5",ok(remote.quote(token,show,"C5"))[0][0]);
            ok(call(customer,Operation.UDP_SUBSCRIBE,token,Integer.toString(udp.getLocalPort())));
            udp.setSoTimeout(2500);
            ok(call(admin,Operation.ANNOUNCE,manager,"Sfax premiere tonight"));
            var packet=new DatagramPacket(new byte[1024],1024);
            udp.receive(packet);
            assertEquals(server.udpPort(),packet.getPort());
            assertEquals("Sfax premiere tonight",new String(packet.getData(),0,packet.getLength(),StandardCharsets.UTF_8));
        }
    }

    @Test void reservationsSurviveServerRestartAndBrokerOutage() throws Exception {
        server(60_000,0,"tcp://127.0.0.1:1");
        String reservation;
        try (var client=client()) {
            String token=login(client,"demo1"), show=ok(call(client,Operation.SCREENINGS,token))[0][0];
            reservation=ok(call(client,Operation.HOLD,token,show,"C5"))[0][0];
            ok(call(client,Operation.PAY,token,reservation,"CARD","SUCCESS"));
        }
        server.close();
        server(60_000,0,broker());
        try (var client=client()) {
            String token=login(client,"demo1");
            assertEquals(reservation,ok(call(client,Operation.RESERVATIONS,token))[0][0]);
            assertEquals(1,ok(call(client,Operation.TICKETS,token,reservation)).length);
        }
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(6);
        try (var c=java.sql.DriverManager.getConnection(db,"sa","")) {
            while (System.nanoTime()<deadline) {
                if (rows(c,"SELECT id FROM outbox").length==0) break;
                Thread.sleep(100);
            }
            assertEquals(0,rows(c,"SELECT id FROM outbox").length);
        }
    }

    @Test void publisherReconnectsAfterAnEstablishedBrokerStops() throws Exception {
        int port;
        try (var socket=new ServerSocket(0)) { port=socket.getLocalPort(); }
        String address="tcp://127.0.0.1:"+port;
        broker=BrokerMain.start(address);
        server(60_000,0,address);
        try (var client=client()) {
            String token=login(client,"demo1");
            String show=ok(call(client,Operation.SCREENINGS,token))[0][0];
            String booking=ok(call(client,Operation.HOLD,token,show,"C5"))[0][0];
            awaitOutboxDrain();
            broker.stop();
            broker.waitUntilStopped();
            ok(call(client,Operation.PAY,token,booking,"CARD","SUCCESS"));
            try (var c=java.sql.DriverManager.getConnection(db,"sa","")) {
                assertEquals("RESERVATION_CONFIRMED",rows(c,"SELECT event FROM outbox")[0][0]);
            }
            broker=BrokerMain.start(address);
            awaitOutboxDrain();
            assertEquals("CONFIRMED",ok(call(client,Operation.RESERVATIONS,token))[0][1]);
        }
    }

    private void awaitOutboxDrain() throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
        try (var c=java.sql.DriverManager.getConnection(db,"sa","")) {
            while (System.nanoTime()<deadline) {
                if (rows(c,"SELECT id FROM outbox").length==0) return;
                Thread.sleep(100);
            }
        }
        fail("Outbox failed to drain after ActiveMQ became available");
    }

    private static String seatState(TcpClient client,String token,String show,String seat) throws IOException {
        for (String[] row : ok(call(client,Operation.SEATS,token,show))) if (row[0].equals(seat)) return row[2];
        throw new AssertionError("Missing seat "+seat);
    }
}
