package com.cinebook.server;

import java.sql.*;
import java.time.*;
import java.util.*;
import static com.cinebook.server.Database.*;
import static com.cinebook.server.CinemaService.*;

final class Catalog {
    static final String MOVIES = "SELECT id,title,genre,minutes,synopsis,release_date,rating,language,director,cast_names,poster,status, (SELECT COUNT(*) FROM reservations b JOIN screenings s ON s.id=b.screening_id WHERE s.movie_id=movies.id AND b.status='CONFIRMED') FROM movies";
    static final String SCREENINGS = """
        SELECT s.id,m.title,c.name,r.name,s.starts,s.format,s.price,
          (SELECT COUNT(*) FROM seats t WHERE t.room_id=r.id AND t.category<>'UNAVAILABLE'
            AND NOT EXISTS(SELECT 1 FROM claims x WHERE x.screening_id=s.id AND x.seat=t.label)),
          s.movie_id,c.id,s.room_id,s.cancelled
        FROM screenings s JOIN movies m ON m.id=s.movie_id JOIN rooms r ON r.id=s.room_id
        JOIN cinemas c ON c.id=r.cinema_id
        """;

    static String[][] movies(Connection c, boolean admin) throws SQLException {
        return rows(c, MOVIES + (admin ? "" : " WHERE status<>'ARCHIVED'") + " ORDER BY title");
    }

    static String[][] screenings(Connection c, boolean admin) throws SQLException {
        return admin ? rows(c, SCREENINGS + " ORDER BY s.starts") :
            rows(c, SCREENINGS + " WHERE NOT s.cancelled AND s.starts>? AND m.status='SHOWING' ORDER BY s.starts",
                System.currentTimeMillis());
    }

    static void saveMovie(Connection c, String[] a) throws SQLException {
        require(a.length == 12, "Expected movie fields");
        LocalDate release = LocalDate.parse(a[5]);
        int duration = integer(a[3], 1, 400);
        String status = choice(a[11], "SHOWING", "SOON", "ARCHIVED");
        Object[] fields = {required(a[1],120), required(a[4],2000), required(a[2],40), duration,
            release, required(a[6],12), required(a[7],40), required(a[8],90), required(a[9],200),
            bounded(a[10],500), status};
        if (a[0].isBlank()) {
            insert(c, "INSERT INTO movies(title,synopsis,genre,minutes,release_date,rating,language,director,cast_names,poster,status) VALUES(?,?,?,?,?,?,?,?,?,?,?)", fields);
        } else {
            Object[] parameters = Arrays.copyOf(fields, 12);
            parameters[11] = id(a[0]);
            require(update(c, "UPDATE movies SET title=?,synopsis=?,genre=?,minutes=?,release_date=?,rating=?,language=?,director=?,cast_names=?,poster=?,status=? WHERE id=?", parameters) == 1, "Movie not found");
        }
    }

    static void saveCinema(Connection c, String[] a) throws SQLException {
        require(a.length == 3, "Expected cinema fields");
        String name = required(a[1], 100);
        String city = required(a[2], 100);
        if (a[0].isBlank()) insert(c, "INSERT INTO cinemas(name,city) VALUES(?,?)", name, city);
        else require(update(c, "UPDATE cinemas SET name=?,city=? WHERE id=?", name, city, id(a[0])) == 1, "Cinema not found");
    }

    static long room(Connection c, long cinema, String name, int rowCount, int columns,
                     Set<String> vip, Set<String> unavailable) throws SQLException {
        long room = insert(c, "INSERT INTO rooms(cinema_id,name,row_count,column_count) VALUES(?,?,?,?)",
            cinema, name, rowCount, columns);
        configureSeats(c,room,rowCount,columns,vip,unavailable);
        return room;
    }

    static void updateRoom(Connection c,long room,long cinema,String name,int rowCount,int columns,
                           Set<String> vip,Set<String> unavailable) throws SQLException {
        require(rows(c,"SELECT id FROM screenings WHERE room_id=?",room).length==0,
            "Seat layout is locked after a screening has been scheduled");
        require(update(c,"UPDATE rooms SET cinema_id=?,name=?,row_count=?,column_count=? WHERE id=?",
            cinema,name,rowCount,columns,room)==1,"Room not found");
        update(c,"DELETE FROM seats WHERE room_id=?",room);
        configureSeats(c,room,rowCount,columns,vip,unavailable);
    }

    private static void configureSeats(Connection c,long room,int rowCount,int columns,
                                       Set<String> vip,Set<String> unavailable) throws SQLException {
        Set<String> labels = new LinkedHashSet<>();
        for (int row = 0; row < rowCount; row++) {
            for (int column = 1; column <= columns; column++) labels.add((char)('A' + row) + String.valueOf(column));
        }
        require(labels.containsAll(vip) && labels.containsAll(unavailable) && Collections.disjoint(vip, unavailable),
            "Invalid room seat categories");
        for (String seat : labels) {
            String category = vip.contains(seat) ? "VIP" : unavailable.contains(seat) ? "UNAVAILABLE" : "STANDARD";
            update(c, "INSERT INTO seats(room_id,label,category) VALUES(?,?,?)", room, seat, category);
        }
    }

    static long saveScreening(Connection c, String[] a) throws SQLException {
        require(a.length == 6, "Expected screening fields");
        long screening = a[0].isBlank() ? 0 : id(a[0]);
        long movie = id(a[1]);
        long room = id(a[2]);
        long starts = Long.parseLong(a[3]);
        require(starts > System.currentTimeMillis() && starts < System.currentTimeMillis() + 366L*86_400_000,
            "Choose a future screening within one year");
        int price = integer(a[4], 1, 1_000_000);
        String format = choice(a[5], "STANDARD", "3D", "PREMIUM", "VIP");
        var selectedMovie = rows(c, "SELECT minutes FROM movies WHERE id=? AND status<>'ARCHIVED'", movie);
        require(selectedMovie.length == 1, "Movie not found");
        require(rows(c, "SELECT id FROM rooms WHERE id=? FOR UPDATE", room).length == 1, "Room not found");
        long end = starts + (Integer.parseInt(selectedMovie[0][0]) + 15L) * 60_000;
        require(rows(c, "SELECT id FROM screenings WHERE room_id=? AND NOT cancelled AND id<>? AND starts<? AND ends_at>?",
            room, screening, end, starts).length == 0, "Room already has an overlapping screening");
        if (screening == 0) {
            screening = insert(c, "INSERT INTO screenings(movie_id,room_id,starts,ends_at,price,format) VALUES(?,?,?,?,?,?)",
                movie, room, starts, end, price, format);
        } else {
            require(rows(c, "SELECT id FROM reservations WHERE screening_id=?", screening).length == 0,
                "Cannot edit a screening with booking history");
            require(update(c, "UPDATE screenings SET movie_id=?,room_id=?,starts=?,ends_at=?,price=?,format=? WHERE id=? AND NOT cancelled",
                movie, room, starts, end, price, format, screening) == 1, "Screening not found");
        }
        event(c, "SCREENING_CHANGED", screening);
        return screening;
    }
}
