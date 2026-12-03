package com.cinebook.server;

import java.net.InetAddress;
import java.sql.*;
import java.time.DateTimeException;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.LoggerFactory;
import static com.cinebook.common.Protocol.*;
import static com.cinebook.server.Database.*;

final class CinemaService {
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(CinemaService.class);
    private static final long SESSION_MILLIS = 8 * 60 * 60_000L;
    private record Session(long user, long expires) {}
    private final Map<String,Session> sessions = new java.util.concurrent.ConcurrentHashMap<>();
    private final String dummyPassword = Passwords.hash(UUID.randomUUID().toString());
    private final Database db;
    private final long holdMillis;
    final AtomicLong requests = new AtomicLong(), successes = new AtomicLong(), failures = new AtomicLong();
    final AtomicLong conflicts = new AtomicLong(), connections = new AtomicLong();
    private final Deque<String[]> activity = new ArrayDeque<>();
    final long started = System.currentTimeMillis();
    AnnouncementHub udp;
    java.util.function.Supplier<String[][]> monitor = () -> new String[0][];

    CinemaService(Database db, long holdMillis, boolean demo) throws Exception {
        if (holdMillis<100 || holdMillis>900_000) throw new IllegalArgumentException("Hold duration must be 100–900000 ms");
        this.db = db;
        this.holdMillis = holdMillis;
        if (demo) {
            try (Connection c = db.open()) {
                c.setAutoCommit(false);
                DemoData.initialize(c);
                c.commit();
            }
        }
    }

    Response handle(Request request, InetAddress peer) {
        requests.incrementAndGet();
        try {
            validate(request);
            Response response;
            switch (request.operation()) {
                case MOVIES, CINEMAS, ROOMS, PROFILE, TICKETS, STATS, ANALYTICS, CUSTOMERS,
                     UDP_SUBSCRIBE -> response = transact(request,peer);
                case SCREENINGS, SEATS, QUOTE, RESERVATIONS -> {
                    expire();
                    response = transact(request,peer);
                }
                default -> {
                    // Writers share a monitor; H2's claim primary key independently guards seat ownership.
                    synchronized (this) {
                        if (request.operation()==Operation.HOLD || request.operation()==Operation.PAY) expire();
                        response = transact(request,peer);
                    }
                }
            }
            switch (request.operation()) {
                case HOLD, PAY, CANCEL, RELEASE, VERIFY, ANNOUNCE, CANCEL_SCREENING ->
                    activity(request.operation().name()+" completed");
                default -> { }
            }
            successes.incrementAndGet();
            return response;
        } catch (DomainError e) {
            if (e.code.equals("SEAT_CONFLICT")) {
                conflicts.incrementAndGet();
                activity("Seat conflict rejected");
            }
            failures.incrementAndGet();
            return Response.error(request, e.code, e.getMessage());
        } catch (IllegalArgumentException | DateTimeException e) {
            failures.incrementAndGet();
            return Response.error(request, "INVALID", "Invalid request fields");
        } catch (SQLException e) {
            failures.incrementAndGet();
            if ("23505".equals(e.getSQLState())) return Response.error(request, "DUPLICATE", "That record already exists");
            if ("23506".equals(e.getSQLState())) return Response.error(request, "INVALID", "Referenced record does not exist");
            LOG.error("Database operation failed, SQL state {}", e.getSQLState());
            return Response.error(request, "DATABASE", "Database operation failed");
        }
    }

    private Response transact(Request request, InetAddress peer) throws SQLException {
        try (Connection c = db.open()) {
            c.setAutoCommit(false);
            try {
                var response = Response.ok(request, dispatch(c, request, peer));
                c.commit();
                if (request.operation() == Operation.ANNOUNCE && udp != null) udp.publish(request.args()[0].strip());
                return response;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    synchronized void expire() throws SQLException {
        try (Connection c = db.open()) {
            c.setAutoCommit(false);
            Bookings.expire(c);
            c.commit();
        }
    }

    private String[][] dispatch(Connection c, Request request, InetAddress peer) throws SQLException {
        var op = request.operation();
        String[] a = request.args();
        if (op == Operation.LOGIN) {
            count(a, 2);
            return login(c, a);
        }
        if (op == Operation.REGISTER) {
            count(a, 6);
            String username = username(a[0]);
            String email = email(a[1]);
            require(a[4].equals(a[5]), "Passwords do not match");
            update(c, "INSERT INTO users(username,email,first_name,last_name,password_hash,role) VALUES(?,?,?,?,?,'CUSTOMER')",
                username, email, required(a[2],60), required(a[3],60), password(a[4]));
            return empty();
        }
        if (op == Operation.MOVIES && request.token().isEmpty()) return Catalog.movies(c, false);
        Session session = sessions.get(request.token());
        if (session == null || session.expires() <= System.currentTimeMillis()) {
            sessions.remove(request.token());
            throw new DomainError("AUTH_REQUIRED", "Sign in to continue");
        }
        long user = session.user();
        var profile = rows(c, "SELECT username,email,first_name,last_name,role,password_hash FROM users WHERE id=? AND active", user);
        if (profile.length == 0) throw new DomainError("AUTH_REQUIRED", "Account is inactive");
        boolean admin = profile[0][4].equals("ADMIN");
        switch (op) {
            case LOGOUT -> sessions.remove(request.token());
            case PROFILE -> { return new String[][]{Arrays.copyOf(profile[0],5)}; }
            case UPDATE_PROFILE -> {
                count(a,3);
                update(c, "UPDATE users SET first_name=?,last_name=?,email=? WHERE id=?",
                    required(a[0],60), required(a[1],60), email(a[2]), user);
            }
            case CHANGE_PASSWORD -> {
                count(a,2);
                require(Passwords.matches(a[0],profile[0][5]), "Current password is incorrect");
                update(c, "UPDATE users SET password_hash=? WHERE id=?",password(a[1]),user);
                sessions.entrySet().removeIf(entry -> entry.getValue().user()==user);
            }
            case MOVIES -> { return Catalog.movies(c,admin); }
            case CINEMAS -> { return rows(c,"SELECT id,name,city FROM cinemas ORDER BY name"); }
            case ROOMS -> {
                admin(admin);
                return rows(c,"""
                    SELECT r.id,c.name,r.name,r.row_count,r.column_count,c.id,
                      (SELECT LISTAGG(s.label, ',') WITHIN GROUP(ORDER BY s.label)
                       FROM seats s WHERE s.room_id=r.id AND s.category='VIP'),
                      (SELECT LISTAGG(s.label, ',') WITHIN GROUP(ORDER BY s.label)
                       FROM seats s WHERE s.room_id=r.id AND s.category='UNAVAILABLE')
                    FROM rooms r JOIN cinemas c ON c.id=r.cinema_id ORDER BY r.id
                    """);
            }
            case SCREENINGS -> { return Catalog.screenings(c,admin); }
            case SEATS -> { count(a,1); return Bookings.seats(c,id(a[0])); }
            case QUOTE -> {
                count(a,2);
                return Bookings.quote(c,id(a[0]),csv(a[1])).entrySet().stream()
                    .map(entry -> new String[]{entry.getKey(),entry.getValue().toString()}).toArray(String[][]::new);
            }
            case HOLD -> { count(a,2); return Bookings.hold(c,user,request.id(),id(a[0]),csv(a[1]),holdMillis); }
            case PAY -> {
                count(a,3);
                return Bookings.pay(c,user,uuid(a[0]),a[1],choice(a[2],"SUCCESS","FAIL").equals("FAIL"));
            }
            case CANCEL, RELEASE -> { count(a,1); Bookings.cancel(c,uuid(a[0]),user,admin,op==Operation.RELEASE); }
            case RESERVATIONS -> {
                if (admin && a.length == 1) return rows(c,Bookings.HISTORY+" WHERE r.user_id=? ORDER BY r.created DESC FETCH FIRST 200 ROWS ONLY",id(a[0]));
                return admin ? rows(c,Bookings.HISTORY+" ORDER BY r.created DESC FETCH FIRST 200 ROWS ONLY")
                    : rows(c,Bookings.HISTORY+" WHERE r.user_id=? ORDER BY r.created DESC FETCH FIRST 200 ROWS ONLY",user);
            }
            case TICKETS -> {
                count(a,1);
                return rows(c,Bookings.TICKETS+" WHERE r.id=? AND r.status='CONFIRMED' AND (r.user_id=? OR ?) ORDER BY t.seat",uuid(a[0]),user,admin);
            }
            case VERIFY -> { admin(admin); count(a,1); Bookings.verify(c,uuid(a[0])); }
            case STATS -> { admin(admin); return stats(c); }
            case ANALYTICS -> {
                admin(admin);
                return rows(c,"""
                    SELECT 'Status',status,COUNT(*) FROM reservations GROUP BY status
                    UNION ALL SELECT 'Film',m.title,COUNT(*) FROM reservations r
                        JOIN screenings s ON s.id=r.screening_id JOIN movies m ON m.id=s.movie_id
                        WHERE r.status='CONFIRMED' GROUP BY m.title
                    UNION ALL SELECT 'Daily bookings',FORMATDATETIME(DATEADD('MILLISECOND',created,TIMESTAMP '1970-01-01 00:00:00'),'yyyy-MM-dd'),COUNT(*)
                        FROM reservations GROUP BY FORMATDATETIME(DATEADD('MILLISECOND',created,TIMESTAMP '1970-01-01 00:00:00'),'yyyy-MM-dd')
                    UNION ALL SELECT 'Daily revenue',FORMATDATETIME(DATEADD('MILLISECOND',p.created,TIMESTAMP '1970-01-01 00:00:00'),'yyyy-MM-dd'),SUM(p.amount)
                        FROM payments p JOIN reservations r ON r.id=p.reservation_id
                        WHERE p.status='PAID' AND r.status='CONFIRMED' GROUP BY FORMATDATETIME(DATEADD('MILLISECOND',p.created,TIMESTAMP '1970-01-01 00:00:00'),'yyyy-MM-dd')
                    UNION ALL SELECT 'Occupancy',CONCAT(m.title,' #',s.id),
                        ROUND(100.0*COUNT(*)/(SELECT COUNT(*) FROM seats t WHERE t.room_id=s.room_id AND t.category<>'UNAVAILABLE'),1)
                        FROM screenings s JOIN movies m ON m.id=s.movie_id JOIN claims x ON x.screening_id=s.id
                        JOIN reservations r ON r.id=x.reservation_id WHERE r.status='CONFIRMED' AND NOT s.cancelled
                        GROUP BY m.title,s.id,s.room_id
                    """);
            }
            case SAVE_MOVIE -> { admin(admin); Catalog.saveMovie(c,a); event(c,"MOVIE_PUBLISHED",0); }
            case ARCHIVE_MOVIE -> {
                admin(admin); count(a,1);
                require(update(c,"UPDATE movies SET status='ARCHIVED' WHERE id=?",id(a[0]))==1,"Movie not found");
                event(c,"MOVIE_CHANGED",0);
            }
            case SAVE_CINEMA -> { admin(admin); Catalog.saveCinema(c,a); }
            case ADD_ROOM -> {
                admin(admin); count(a,6);
                Catalog.room(c,id(a[0]),required(a[1],80),integer(a[2],1,16),integer(a[3],1,20),csv(a[4]),csv(a[5]));
            }
            case UPDATE_ROOM -> {
                admin(admin); count(a,7);
                Catalog.updateRoom(c,id(a[0]),id(a[1]),required(a[2],80),integer(a[3],1,16),
                    integer(a[4],1,20),csv(a[5]),csv(a[6]));
            }
            case SAVE_SCREENING -> { admin(admin); Catalog.saveScreening(c,a); }
            case CANCEL_SCREENING -> { admin(admin); count(a,1); Bookings.cancelScreening(c,id(a[0])); }
            case CUSTOMERS -> {
                admin(admin);
                return rows(c,"SELECT id,username,email,first_name,last_name,active FROM users WHERE role='CUSTOMER' ORDER BY username FETCH FIRST 500 ROWS ONLY");
            }
            case SET_ACTIVE -> {
                admin(admin); count(a,2);
                long target = id(a[0]);
                boolean active = choice(a[1],"true","false").equals("true");
                require(update(c,"UPDATE users SET active=? WHERE id=? AND role='CUSTOMER'",active,target)==1,"Customer not found");
                if (!active) sessions.entrySet().removeIf(entry -> entry.getValue().user()==target);
            }
            case ANNOUNCE -> {
                admin(admin); count(a,1);
                String message = required(a[0],250);
                update(c,"INSERT INTO announcements(message,created) VALUES(?,?)",message,System.currentTimeMillis());
                event(c,"CINEMA_ANNOUNCEMENT",0);
            }
            case UDP_SUBSCRIBE -> {
                count(a,1);
                if (udp != null && peer != null) udp.subscribe(peer,integer(a[0],1024,65535));
                return rows(c,"SELECT message,created FROM announcements ORDER BY id DESC FETCH FIRST 25 ROWS ONLY");
            }
            default -> throw new DomainError("INVALID","Unknown operation");
        }
        return empty();
    }

    private String[][] login(Connection c, String[] a) throws SQLException {
        var found = rows(c,"SELECT id,username,role,password_hash,active FROM users WHERE username=?",a[0].strip().toLowerCase(Locale.ROOT));
        String hash = found.length == 0 ? dummyPassword : found[0][3];
        if (!Passwords.matches(a[1],hash) || found.length == 0 || !Boolean.parseBoolean(found[0][4]))
            throw new DomainError("BAD_CREDENTIALS","Invalid username or password");
        sessions.entrySet().removeIf(entry -> entry.getValue().expires() <= System.currentTimeMillis());
        require(sessions.size() < 2000, "Session capacity reached");
        String token = UUID.randomUUID().toString()+UUID.randomUUID();
        sessions.put(token,new Session(Long.parseLong(found[0][0]),System.currentTimeMillis()+SESSION_MILLIS));
        return new String[][]{{token,found[0][1],found[0][2]}};
    }

    private String[][] stats(Connection c) throws SQLException {
        List<String[]> result = new ArrayList<>();
        Collections.addAll(result,rows(c,"""
            SELECT 'Movies',COUNT(*) FROM movies UNION ALL SELECT 'Cinemas',COUNT(*) FROM cinemas
            UNION ALL SELECT 'Screenings',COUNT(*) FROM screenings UNION ALL SELECT 'Users',COUNT(*) FROM users
            UNION ALL SELECT 'Reservations',COUNT(*) FROM reservations
            UNION ALL SELECT 'Active holds',COUNT(*) FROM reservations WHERE status='PENDING'
            UNION ALL SELECT 'Confirmed',COUNT(*) FROM reservations WHERE status='CONFIRMED'
            UNION ALL SELECT 'Cancelled',COUNT(*) FROM reservations WHERE status='CANCELLED'
            UNION ALL SELECT 'Tickets sold',COUNT(*) FROM tickets t JOIN reservations r ON r.id=t.reservation_id WHERE r.status='CONFIRMED'
            UNION ALL SELECT 'Simulated revenue (millimes)',COALESCE(SUM(total),0) FROM reservations WHERE status='CONFIRMED'
            UNION ALL SELECT 'Database outbox backlog',COUNT(*) FROM outbox
            """));
        String occupancy=rows(c,"""
            SELECT ROUND(COALESCE(AVG(100.0*
              (SELECT COUNT(*) FROM claims x JOIN reservations r ON r.id=x.reservation_id
                WHERE x.screening_id=s.id AND r.status='CONFIRMED')/
              NULLIF((SELECT COUNT(*) FROM seats t WHERE t.room_id=s.room_id AND t.category<>'UNAVAILABLE'),0)),0),1)
            FROM screenings s WHERE NOT s.cancelled
            """)[0][0];
        result.add(new String[]{"Average occupancy",occupancy+"%"});
        result.add(new String[]{"Reservation successes",rows(c,"SELECT COUNT(*) FROM payments WHERE status='PAID'")[0][0]});
        result.add(new String[]{"Reservation rejections",Long.toString(conflicts.get())});
        result.add(new String[]{"Database","H2 online"});
        result.add(new String[]{"Uptime (seconds)",Long.toString((System.currentTimeMillis()-started)/1000)});
        result.add(new String[]{"Total connections",connections.toString()});
        result.add(new String[]{"Requests",requests.toString()});
        result.add(new String[]{"Successful requests",successes.toString()});
        result.add(new String[]{"Failed requests",failures.toString()});
        result.add(new String[]{"Seat conflicts",conflicts.toString()});
        Collections.addAll(result,monitor.get());
        synchronized (activity) { result.addAll(activity); }
        return result.toArray(String[][]::new);
    }

    void activity(String message) {
        synchronized (activity) {
            activity.addFirst(new String[]{"Log "+java.time.Instant.now().toString(),message});
            if (activity.size()>15) activity.removeLast();
        }
    }

    static void event(Connection c,String type,long screening) throws SQLException {
        update(c,"INSERT INTO outbox(event,screening) VALUES(?,?)",type,screening);
    }
    private static void validate(Request request) {
        require(request.operation()!=null && request.token()!=null && request.token().length()<=80
            && request.args()!=null && request.args().length<=16,"Invalid request envelope");
        uuid(request.id());
        for (String a : request.args()) bounded(a,2000);
    }
    private static void count(String[] a,int expected) { require(a.length==expected,"Missing or unexpected request fields"); }
    private static void admin(boolean admin) { if (!admin) throw new DomainError("FORBIDDEN","Administrator access required"); }
    private static String username(String v) {
        String value = required(v,40).toLowerCase(Locale.ROOT);
        require(value.matches("[a-z0-9_]{3,40}"),"Username must contain 3 to 40 letters, digits or underscores");
        return value;
    }
    private static String email(String v) {
        String value = required(v,160).toLowerCase(Locale.ROOT);
        require(value.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"),"Invalid email");
        return value;
    }
    private static String password(String v) {
        require(v.length()>=10 && v.length()<=128,"Password must contain 10 to 128 characters");
        return Passwords.hash(v);
    }
    static String uuid(String v) { require(v!=null && v.length()==36 && UUID.fromString(v).toString().equals(v),"Invalid reference"); return v; }
    static long id(String v) { long value=Long.parseLong(v); require(value>0,"Invalid ID"); return value; }
    static int integer(String v,int min,int max) { int value=Integer.parseInt(v); require(value>=min && value<=max,"Number outside supported range"); return value; }
    static String bounded(String v,int max) { require(v!=null && v.length()<=max,"Text exceeds supported length"); return v.strip(); }
    static String required(String v,int max) { String value=bounded(v,max); require(!value.isEmpty(),"Required field is empty"); return value; }
    static String choice(String v,String... values) { require(Arrays.asList(values).contains(v),"Unsupported value"); return v; }
    static Set<String> csv(String v) {
        Set<String> result = new LinkedHashSet<>();
        if (!v.isBlank()) for (String item : v.split(",",-1)) {
            String seat=item.strip().toUpperCase(Locale.ROOT);
            require(seat.matches("[A-P](?:[1-9]|1[0-9]|20)") && result.add(seat),"Invalid or duplicate seat");
        }
        return result;
    }
    static void require(boolean check,String message) { if (!check) throw new DomainError("INVALID",message); }
    private static String[][] empty() { return new String[0][]; }
    static final class DomainError extends RuntimeException {
        final String code;
        DomainError(String code,String message) { super(message); this.code=code; }
    }
}
