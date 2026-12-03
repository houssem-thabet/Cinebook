package com.cinebook.server;

import java.sql.*;
import java.util.*;
import static com.cinebook.server.Database.*;
import static com.cinebook.server.CinemaService.*;

final class Bookings {
    static final String HISTORY = """
        SELECT r.id,r.status,m.title,c.name,rm.name,s.starts,
          (SELECT LISTAGG(rs.seat, ', ') WITHIN GROUP(ORDER BY rs.seat)
           FROM reservation_seats rs WHERE rs.reservation_id=r.id),r.total,r.expires,r.user_id
        FROM reservations r JOIN screenings s ON s.id=r.screening_id JOIN movies m ON m.id=s.movie_id
        JOIN rooms rm ON rm.id=s.room_id JOIN cinemas c ON c.id=rm.cinema_id
        """;

    static final String TICKETS = """
        SELECT t.code,m.title,c.name,rm.name,s.starts,t.seat,st.category,rs.price,r.id,t.used,m.poster
        FROM tickets t JOIN reservations r ON r.id=t.reservation_id
        JOIN screenings s ON s.id=r.screening_id JOIN movies m ON m.id=s.movie_id
        JOIN rooms rm ON rm.id=s.room_id JOIN cinemas c ON c.id=rm.cinema_id
        JOIN reservation_seats rs ON rs.reservation_id=r.id AND rs.seat=t.seat
        JOIN seats st ON st.room_id=rm.id AND st.label=t.seat
        """;

    static String[][] seats(Connection c, long screening) throws SQLException {
        String[][] result = rows(c, """
            SELECT t.label,t.category,CASE
              WHEN t.category='UNAVAILABLE' OR s.cancelled OR s.starts<=? OR m.status<>'SHOWING' THEN 'UNAVAILABLE'
              WHEN r.status='CONFIRMED' THEN 'RESERVED'
              WHEN r.status='PENDING' THEN 'HELD' ELSE 'AVAILABLE' END,s.price,s.format
            FROM screenings s JOIN seats t ON t.room_id=s.room_id JOIN movies m ON m.id=s.movie_id
            LEFT JOIN claims x ON x.screening_id=s.id AND x.seat=t.label
            LEFT JOIN reservations r ON r.id=x.reservation_id
            WHERE s.id=? ORDER BY LEFT(t.label,1),CAST(SUBSTRING(t.label,2) AS INT)
            """, System.currentTimeMillis(), screening);
        require(result.length > 0, "Screening not found");
        for (String[] seat : result) seat[3] = Integer.toString(com.cinebook.common.Pricing.seatPrice(Integer.parseInt(seat[3]), seat[4], seat[1]));
        return result;
    }

    static Map<String,Integer> quote(Connection c, long screening, Set<String> selected) throws SQLException {
        require(!selected.isEmpty() && selected.size() <= 12, "Select between 1 and 12 seats");
        Map<String,Integer> prices = new LinkedHashMap<>();
        for (String[] seat : seats(c, screening)) {
            if (!selected.contains(seat[0])) continue;
            if (!seat[2].equals("AVAILABLE")) throw new DomainError("SEAT_CONFLICT", "Seat " + seat[0] + " is no longer available");
            prices.put(seat[0], Integer.parseInt(seat[3]));
        }
        require(prices.size() == selected.size(), "Invalid seats");
        return prices;
    }

    static String[][] hold(Connection c, long user, String request, long screening, Set<String> seats, long holdMillis)
        throws SQLException {
        var previous = rows(c, HISTORY + " WHERE r.user_id=? AND r.request_id=?", user, request);
        if (previous.length != 0) {
            require(rows(c, "SELECT id FROM reservations WHERE id=? AND screening_id=?",previous[0][0],screening).length == 1
                && csv(previous[0][6]).equals(seats), "Request ID was already used for different seats");
            return previous;
        }
        var show = rows(c, "SELECT starts,cancelled FROM screenings WHERE id=? FOR UPDATE", screening);
        long now = System.currentTimeMillis();
        require(show.length == 1 && !Boolean.parseBoolean(show[0][1]) && Long.parseLong(show[0][0]) > now,
            "Screening is unavailable");
        Map<String,Integer> prices = quote(c, screening, seats);
        int total = prices.values().stream().mapToInt(Integer::intValue).sum();
        String reference = UUID.randomUUID().toString();
        update(c, "INSERT INTO reservations VALUES(?,?,?,?,?,?,?,?)", reference, request, user, screening,
            "PENDING", now, Math.min(now+holdMillis,Long.parseLong(show[0][0])), total);
        for (var seat : prices.entrySet()) {
            update(c, "INSERT INTO reservation_seats VALUES(?,?,?)", reference, seat.getKey(), seat.getValue());
            update(c, "INSERT INTO claims VALUES(?,?,?)", screening, seat.getKey(), reference);
        }
        event(c, "SEAT_AVAILABILITY_CHANGED", screening);
        return rows(c, HISTORY + " WHERE r.id=?", reference);
    }

    static String[][] pay(Connection c, long user, String reference, String method, boolean fail) throws SQLException {
        choice(method, "CARD", "CINEMA", "WALLET");
        var booking = find(c, reference, user, false);
        String status = booking[0];
        if (status.equals("CONFIRMED") || status.equals("FAILED")) {
            return rows(c, "SELECT status,reference,method,amount,created FROM payments WHERE reservation_id=?", reference);
        }
        require(status.equals("PENDING") && Long.parseLong(booking[2]) > System.currentTimeMillis(), "Seat hold has expired or ended");
        long screening = Long.parseLong(booking[1]);
        update(c, "INSERT INTO payments VALUES(?,?,?,?,?,?)", reference, UUID.randomUUID().toString(), method,
            fail ? "FAILED" : "PAID", Integer.parseInt(booking[3]), System.currentTimeMillis());
        if (fail) {
            end(c, reference, screening, "FAILED", "RESERVATION_FAILED");
        } else {
            update(c, "UPDATE reservations SET status='CONFIRMED' WHERE id=?", reference);
            for (String[] seat : rows(c, "SELECT seat FROM reservation_seats WHERE reservation_id=?", reference)) {
                update(c, "INSERT INTO tickets(code,reservation_id,seat) VALUES(?,?,?)", UUID.randomUUID().toString(), reference, seat[0]);
            }
            event(c, "RESERVATION_CONFIRMED", screening);
        }
        return rows(c, "SELECT status,reference,method,amount,created FROM payments WHERE reservation_id=?", reference);
    }

    static void cancel(Connection c, String reference, long user, boolean admin, boolean release) throws SQLException {
        var booking = find(c, reference, user, admin);
        if (booking[0].equals("CANCELLED")) return;
        require(booking[0].equals("PENDING") || (!release && booking[0].equals("CONFIRMED")), "Reservation cannot be cancelled");
        require(Long.parseLong(booking[4]) > System.currentTimeMillis(), "Screening has already started");
        require(rows(c, "SELECT code FROM tickets WHERE reservation_id=? AND used", reference).length == 0,
            "A ticket has already been used");
        end(c, reference, Long.parseLong(booking[1]), "CANCELLED", "RESERVATION_CANCELLED");
    }

    static void cancelScreening(Connection c, long screening) throws SQLException {
        require(update(c, "UPDATE screenings SET cancelled=TRUE WHERE id=? AND NOT cancelled AND starts>?",
            screening, System.currentTimeMillis()) == 1, "Screening cannot be cancelled");
        for (String[] reservation : rows(c, "SELECT id FROM reservations WHERE screening_id=? AND status IN ('PENDING','CONFIRMED')", screening)) {
            end(c, reservation[0], screening, "CANCELLED", "RESERVATION_CANCELLED");
        }
        event(c, "SCREENING_CANCELLED", screening);
    }

    static void expire(Connection c) throws SQLException {
        for (String[] hold : rows(c, "SELECT id,screening_id FROM reservations WHERE status='PENDING' AND expires<=?", System.currentTimeMillis())) {
            end(c, hold[0], Long.parseLong(hold[1]), "EXPIRED", "SEAT_HOLD_EXPIRED");
        }
    }

    static void verify(Connection c, String ticket) throws SQLException {
        require(update(c, """
            UPDATE tickets SET used=TRUE WHERE code=? AND NOT used AND EXISTS (
                SELECT 1 FROM reservations r JOIN screenings s ON s.id=r.screening_id
                WHERE r.id=tickets.reservation_id AND r.status='CONFIRMED' AND NOT s.cancelled AND s.ends_at>?)
            """, ticket, System.currentTimeMillis()) == 1, "Ticket is invalid, cancelled, expired or already used");
    }

    private static String[] find(Connection c, String reference, long user, boolean admin) throws SQLException {
        var booking = rows(c, """
            SELECT r.status,r.screening_id,r.expires,r.total,s.starts FROM reservations r
            JOIN screenings s ON s.id=r.screening_id WHERE r.id=? AND (r.user_id=? OR ?)
            """, reference, user, admin);
        require(booking.length == 1, "Reservation not found");
        return booking[0];
    }

    private static void end(Connection c, String reference, long screening, String status, String eventName)
        throws SQLException {
        update(c, "UPDATE reservations SET status=? WHERE id=?", status, reference);
        update(c, "DELETE FROM claims WHERE reservation_id=?", reference);
        event(c, eventName, screening);
    }
}
