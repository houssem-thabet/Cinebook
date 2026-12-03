package com.cinebook.server;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.*;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import com.cinebook.common.Pricing;
import com.cinebook.common.TcpClient;
import static com.cinebook.common.Protocol.*;
import static com.cinebook.server.Database.*;
import static org.junit.jupiter.api.Assertions.*;

class DatabaseAndDomainTest {
    @TempDir Path temp;

    @Test void passwordUsesUniqueSaltAndValidatesCorrectly() {
        String password="AcademicPass27!";
        String first=Passwords.hash(password),second=Passwords.hash(password);
        assertNotEquals(first,second);
        assertFalse(first.contains(password));
        assertTrue(Passwords.matches(password,first));
        assertTrue(Passwords.matches(password,second));
        assertFalse(Passwords.matches("different",first));
    }

    @Test void pricingUsesIntegerMillimesAndRejectsInvalidParameters() {
        assertEquals(14000,Pricing.seatPrice(14000,"STANDARD","STANDARD"));
        assertEquals(21000,Pricing.seatPrice(14000,"PREMIUM","VIP"));
        assertEquals(37800,Pricing.quote(14000,"PREMIUM","VIP",2,10));
        assertThrows(IllegalArgumentException.class,() -> Pricing.quote(14000,"PREMIUM","VIP",0,10));
    }

    @Test void databaseConstraintRejectsDuplicateClaimAndRollsBackAnEntireBooking() throws Exception {
        String jdbc="jdbc:h2:"+temp.resolve("constraint");
        try (var database=new Database(jdbc);
             var c=database.open()) {
            c.setAutoCommit(false);
            DemoData.initialize(c);
            String first=UUID.randomUUID().toString();
            String second=UUID.randomUUID().toString();
            long now=System.currentTimeMillis();
            update(c,"INSERT INTO reservations VALUES(?,?,?,?,?,?,?,?)",first,UUID.randomUUID().toString(),2,1,"PENDING",now,now+30000,17000);
            update(c,"INSERT INTO reservation_seats VALUES(?,?,?)",first,"C5",17000);
            update(c,"INSERT INTO claims VALUES(?,?,?)",1,"C5",first);
            c.commit();
            update(c,"INSERT INTO reservations VALUES(?,?,?,?,?,?,?,?)",second,UUID.randomUUID().toString(),3,1,"PENDING",now,now+30000,34000);
            update(c,"INSERT INTO reservation_seats VALUES(?,?,?)",second,"C4",17000);
            update(c,"INSERT INTO claims VALUES(?,?,?)",1,"C4",second);
            update(c,"INSERT INTO reservation_seats VALUES(?,?,?)",second,"C5",17000);
            SQLException error=assertThrows(SQLException.class,
                () -> update(c,"INSERT INTO claims VALUES(?,?,?)",1,"C5",second));
            assertEquals("23505",error.getSQLState());
            c.rollback();
            assertEquals("1",rows(c,"SELECT COUNT(*) FROM reservations WHERE screening_id=1")[0][0]);
            assertEquals("C5",rows(c,"SELECT seat FROM claims WHERE screening_id=1")[0][0]);
            assertEquals("1",rows(c,"SELECT COUNT(*) FROM claims WHERE screening_id=1")[0][0]);
        }
    }

    @Test void fileDatabasePersistsConfirmedReservationAcrossInstances() throws Exception {
        String jdbc="jdbc:h2:"+temp.resolve("persistent");
        String reference;
        try (var server=server(jdbc); var a=new TcpClient("127.0.0.1",server.port())) {
            String token=login(a,"demo1","CineDemo27!");
            String show=ok(a,Operation.SCREENINGS,token)[0][0];
            reference=ok(a,Operation.HOLD,token,show,"C5,C6")[0][0];
            ok(a,Operation.PAY,token,reference,"WALLET","SUCCESS");
        }
        assertTrue(java.nio.file.Files.isRegularFile(temp.resolve("persistent.mv.db")));
        try (var server=server(jdbc); var a=new TcpClient("127.0.0.1",server.port())) {
            String token=login(a,"demo1","CineDemo27!");
            assertEquals("CONFIRMED",ok(a,Operation.RESERVATIONS,token)[0][1]);
            assertEquals(2,ok(a,Operation.TICKETS,token,reference).length);
        }
    }

    @Test void movieAndScreeningValidationRunOnTheServer() throws Exception {
        String jdbc="jdbc:h2:"+temp.resolve("validation");
        try (var server=server(jdbc); var admin=new TcpClient("127.0.0.1",server.port())) {
            String token=login(admin,"admin","CineAdmin27!");
            String[] movie={"","Validation Film","Drama","-1","Demo synopsis","2026-12-01","PG","English","Director","Cast","","SHOWING"};
            assertFalse(admin.send(Request.create(Operation.SAVE_MOVIE,token,movie)).success());
            movie[3]="95";
            ok(admin,Operation.SAVE_MOVIE,token,movie);
            ok(admin,Operation.ADD_ROOM,token,"1","Test Studio","5","8","E8","A1");
            String added=java.util.Arrays.stream(ok(admin,Operation.ROOMS,token)).filter(row -> row[2].equals("Test Studio"))
                .findFirst().orElseThrow()[0];
            ok(admin,Operation.UPDATE_ROOM,token,added,"1","Updated Studio","6","8","F8","A1");
            assertEquals("F8",java.util.Arrays.stream(ok(admin,Operation.ROOMS,token)).filter(row -> row[0].equals(added))
                .findFirst().orElseThrow()[6]);
            var show=ok(admin,Operation.SCREENINGS,token)[0];
            assertFalse(admin.send(Request.create(Operation.UPDATE_ROOM,token,show[10],"1","Locked","6","8","F8","A1")).success());
            String[] overlap={"",show[8],show[10],show[4],show[6],show[5]};
            assertEquals("Room already has an overlapping screening",
                admin.send(Request.create(Operation.SAVE_SCREENING,token,overlap)).message());
            overlap[3]=Long.toString(System.currentTimeMillis()-60_000);
            assertFalse(admin.send(Request.create(Operation.SAVE_SCREENING,token,overlap)).success());
            overlap[3]=Long.toString(Instant.now().plus(Duration.ofDays(40)).toEpochMilli());
            ok(admin,Operation.SAVE_SCREENING,token,overlap);
        }
    }

    @Test void independentClientsCanBookDifferentMultipleSeatsSimultaneously() throws Exception {
        String jdbc="jdbc:h2:"+temp.resolve("disjoint");
        try (var server=server(jdbc); var a=new TcpClient("127.0.0.1",server.port());
             var b=new TcpClient("127.0.0.1",server.port());
             var threads=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            String tokenA=login(a,"demo1","CineDemo27!"),tokenB=login(b,"demo2","CineDemo27!");
            String show=ok(a,Operation.SCREENINGS,tokenA)[0][0];
            var start=new java.util.concurrent.CyclicBarrier(2);
            var first=threads.submit(() -> { start.await(); return ok(a,Operation.HOLD,tokenA,show,"C5,C6")[0][0]; });
            var second=threads.submit(() -> { start.await(); return ok(b,Operation.HOLD,tokenB,show,"C7,C8")[0][0]; });
            long time=8;
            var seconds=java.util.concurrent.TimeUnit.SECONDS;
            ok(a,Operation.PAY,tokenA,first.get(time,seconds),"CARD","SUCCESS");
            ok(b,Operation.PAY,tokenB,second.get(time,seconds),"CARD","SUCCESS");
            try (var c=java.sql.DriverManager.getConnection(jdbc,"sa","")) {
                assertEquals("4",rows(c,"SELECT COUNT(*) FROM claims WHERE screening_id=?",show)[0][0]);
            }
        }
    }

    private CinemaServer server(String jdbc) throws Exception {
        return new CinemaServer("127.0.0.1",0,0,0,"127.0.0.1",jdbc,60000,"tcp://127.0.0.1:1",true);
    }

    private static String login(TcpClient c, String username,String password) throws Exception {
        return ok(c,Operation.LOGIN,"",username,password)[0][0];
    }

    private static String[][] ok(TcpClient c,Operation op,String token,String... args) throws Exception {
        var response=c.send(Request.create(op,token,args));
        assertTrue(response.success(),response.code()+": "+response.message());
        return response.rows();
    }
}
